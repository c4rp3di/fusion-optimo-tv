package com.optimo.navegador

import android.app.DownloadManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.OpenableColumns
import android.webkit.CookieManager
import android.webkit.WebSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** Lo que hace falta para empezar una descarga con el descargador de Optimo. */
class PeticionDescarga(
    val url: String, val nombre: String, val mime: String, val ua: String?, val referer: String?,
    val privada: Boolean, val pagina: String, val host: String
)

/** Una descarga del descargador de Optimo: su estado, lo descargado y lo necesario para reanudarla. */
class DescargaPropia(
    val id: Long, val url: String, @Volatile var nombre: String, @Volatile var mime: String, val ua: String?, val referer: String?,
    val privada: Boolean, val pagina: String, val host: String, val fecha: Long
) {
    /** Uno de los `STATUS_*` de [DownloadManager], para que la pantalla de Descargas trate igual las dos clases de descarga. */
    @Volatile var estado: Int = DownloadManager.STATUS_PENDING
    @Volatile var razon: Int = 0
    @Volatile var total: Long = -1L
    @Volatile var actual: Long = 0L
    @Volatile var etag: String? = null
    @Volatile var modificado: String? = null
    /** Dirección con la que se abre el archivo ya guardado (MediaStore, o la del gestor de Android en versiones antiguas). */
    @Volatile var uriAbrir: String = ""
    @Volatile var idDm: Long = -1L
    @Volatile var pausaUsuario = false
    @Volatile var permitirHttp = false
    @Volatile var gen = 0
    @Volatile var corriendo = false
    @Volatile var intentos = 0
    @Volatile var noAntes = 0L
    @Volatile var conexion: HttpURLConnection? = null

    val terminada: Boolean get() = estado == DownloadManager.STATUS_SUCCESSFUL || estado == DownloadManager.STATUS_FAILED

    /** Mantiene vivo el servicio: descargando, en cola o esperando red, Wi-Fi o un reintento (no si la pausó el usuario). */
    val enMarcha: Boolean
        get() = estado == DownloadManager.STATUS_RUNNING || estado == DownloadManager.STATUS_PENDING ||
            (estado == DownloadManager.STATUS_PAUSED && razon != RazonDescarga.USUARIO)

    fun comoEstado(): EstadoDescarga = EstadoDescarga(estado, total.coerceAtLeast(0L), actual, razon, uriAbrir.ifEmpty { null }, nombre)
}

/**
 * Descargador propio de Optimo. Las descargas normales (las que antes hacía el gestor de Android) pasan por aquí: hasta tres a la
 * vez y el resto en cola, pausar y reanudar, reintentos solos con espera, reanudación por rango tras un corte o un cierre, «Solo con
 * Wi-Fi», y la misma red segura que el resto de Optimo ([ClienteSeguro]). Lo descargado se guarda en una carpeta de la app como
 * «.part» y, al terminar, se copia a Descargas con [EscritorDescarga] (MediaStore en Android 10 o superior). La lista de las que no son
 * de pestañas privadas se conserva en el dispositivo (cifrada) para reanudarlas al volver a abrir Optimo.
 */
object MotorDescargas {
    const val SIMULTANEAS = 3
    private const val MAX_INTENTOS = 6

    private class Interrumpida : Exception()

    private val mapa = LinkedHashMap<Long, DescargaPropia>()
    private val lock = Any()
    private val ultimoId = AtomicLong(0L)
    private val principal = Handler(Looper.getMainLooper())
    private val ejecutor = Executors.newFixedThreadPool(SIMULTANEAS) { r -> Thread(r, "optimo-descarga").also { it.isDaemon = true } }
    private val auxiliar = Executors.newSingleThreadExecutor { r -> Thread(r, "optimo-descarga-aux").also { it.isDaemon = true } }

    @Volatile private var ctx: Context? = null
    @Volatile private var ajustes: Ajustes? = null
    private var carpeta: File? = null
    private var archivo: File? = null
    private var anfitrion: WeakReference<AnfitrionControlDescargas>? = null
    @Volatile private var ultimoGuardado = 0L
    @Volatile private var replanificando = false

    /** Se llama (en el hilo principal) cuando una descarga termina bien. */
    @Volatile var alTerminar: ((DescargaPropia) -> Unit)? = null

    // ---------------------------------------------------------------- arranque

    @Synchronized
    fun iniciar(c: Context, a: Ajustes) {
        ajustes = a
        if (ctx != null) return
        val app = c.applicationContext
        ctx = app
        carpeta = (app.getExternalFilesDir("descargas") ?: File(app.filesDir, "descargas")).also { it.mkdirs() }
        archivo = File(app.filesDir, "descargas_motor.json")
        cargar()
        registrarRed(app)
    }

    /** Enlaza con la actividad (cookies del navegador, hosts http permitidos); solo una referencia débil. */
    fun enlazar(g: AnfitrionControlDescargas, alAcabar: (DescargaPropia) -> Unit) {
        anfitrion = WeakReference(g)
        alTerminar = alAcabar
    }

    /** Al abrir Optimo: retoma lo que quedó a medias (lo pausado por el usuario sigue pausado). */
    fun reanudarPendientes() {
        val c = ctx ?: return
        planificar()
        if (hayTrabajo()) ServicioDescargas.asegurar(c)
    }

    private fun registrarRed(app: Context) {
        try {
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = replanificar()
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = replanificar()
            })
        } catch (e: Exception) {
            // Sin aviso de cambios de red: se reintenta por tiempo.
        }
    }

    private fun replanificar() {
        if (replanificando) return
        replanificando = true
        principal.postDelayed({
            replanificando = false
            planificar()
        }, 700L)
    }

    // ---------------------------------------------------------------- consultas

    fun contiene(id: Long): Boolean = synchronized(lock) { mapa.containsKey(id) }

    fun estadoDe(id: Long): EstadoDescarga? = synchronized(lock) { mapa[id] }?.comoEstado()

    fun uriAbrir(id: Long): String? = synchronized(lock) { mapa[id] }?.uriAbrir?.ifEmpty { null }

    fun lista(): List<DescargaPropia> = synchronized(lock) { ArrayList(mapa.values) }

    /** Las que no han terminado (en marcha, esperando o pausadas por el usuario). */
    fun activas(): List<DescargaPropia> = lista().filter { !it.terminada }

    fun hayTrabajo(): Boolean = lista().any { it.enMarcha }

    /** 0 = hay red; 1 = sin red; 2 = hay red pero es de datos y «Solo con Wi-Fi» está activo. */
    fun estadoRed(c: Context): Int {
        return try {
            val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val net = cm.activeNetwork ?: return 1
            val caps = cm.getNetworkCapabilities(net) ?: return 1
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return 1
            if (ajustes?.descargaSoloWifi == true && !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) 2 else 0
        } catch (e: Exception) {
            0
        }
    }

    // ---------------------------------------------------------------- acciones

    private fun nuevoId(): Long {
        val ahora = System.currentTimeMillis() * 1000L
        while (true) {
            val previo = ultimoId.get()
            val sig = if (ahora > previo) ahora else previo + 1L
            if (ultimoId.compareAndSet(previo, sig)) return sig
        }
    }

    /** Pone una descarga en la cola. [registrar]: se anota en la lista de Descargas (no en pestañas privadas). */
    fun encolar(p: PeticionDescarga, registrar: Boolean): DescargaPropia? {
        val c = ctx ?: return null
        val agente = p.ua?.ifEmpty { null } ?: try { WebSettings.getDefaultUserAgent(c) } catch (e: Exception) { null }
        val d = DescargaPropia(nuevoId(), p.url, p.nombre, p.mime, agente, p.referer, p.privada, p.pagina, p.host, System.currentTimeMillis())
        d.permitirHttp = p.url.startsWith("http://")
        synchronized(lock) { mapa[d.id] = d }
        if (registrar) ListaDescargas.agregar(RegistroDescarga(d.id, p.nombre, p.url, p.mime, p.host, d.fecha, p.pagina))
        guardar()
        planificar()
        ServicioDescargas.asegurar(c)
        return d
    }

    fun pausar(id: Long) {
        val d = synchronized(lock) { mapa[id] } ?: return
        if (d.terminada) return
        synchronized(lock) {
            d.pausaUsuario = true
            d.gen++
            d.estado = DownloadManager.STATUS_PAUSED
            d.razon = RazonDescarga.USUARIO
            d.noAntes = 0L
        }
        auxiliar.execute { try { d.conexion?.disconnect() } catch (e: Exception) { } }
        guardar()
    }

    fun reanudar(id: Long) {
        val d = synchronized(lock) { mapa[id] } ?: return
        synchronized(lock) {
            if (d.estado == DownloadManager.STATUS_SUCCESSFUL || d.estado == DownloadManager.STATUS_RUNNING) return
            d.pausaUsuario = false
            d.intentos = 0
            d.noAntes = 0L
            d.estado = DownloadManager.STATUS_PENDING
            d.razon = 0
        }
        guardar()
        planificar()
        ctx?.let { ServicioDescargas.asegurar(it) }
    }

    /** Cancela y olvida la descarga: se borra lo descargado a medias y, si [borrarArchivo], también el archivo ya guardado. */
    fun cancelar(id: Long, borrarArchivo: Boolean) {
        val d = synchronized(lock) { mapa.remove(id) } ?: return
        val eraExito = d.estado == DownloadManager.STATUS_SUCCESSFUL
        d.pausaUsuario = true
        d.gen++
        val c = ctx
        auxiliar.execute {
            try { d.conexion?.disconnect() } catch (e: Exception) { }
            try { parcialDe(d).delete() } catch (e: Exception) { }
            if (borrarArchivo && eraExito && c != null) borrarGuardado(c, d)
        }
        guardar()
        if (c != null) NotifDescargas.quitar(c, d.id)
    }

    private fun borrarGuardado(c: Context, d: DescargaPropia) {
        try {
            if (d.idDm > 0L) {
                (c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(d.idDm)
            } else if (d.uriAbrir.isNotEmpty()) {
                c.contentResolver.delete(Uri.parse(d.uriAbrir), null, null)
            }
        } catch (e: Exception) {
            // Ya no estaba.
        }
    }

    // ---------------------------------------------------------------- cola

    fun planificar() {
        val c = ctx ?: return
        val lanzar = ArrayList<Pair<DescargaPropia, Int>>()
        var cambio = false
        synchronized(lock) {
            val ahora = SystemClock.elapsedRealtime()
            var activas = mapa.values.count { it.corriendo }
            val red = estadoRed(c)
            for (d in mapa.values) {
                if (d.corriendo || d.pausaUsuario) continue
                val pendiente = d.estado == DownloadManager.STATUS_PENDING ||
                    (d.estado == DownloadManager.STATUS_PAUSED && d.razon != RazonDescarga.USUARIO)
                if (!pendiente) continue
                if (red != 0) {
                    val r = if (red == 1) DownloadManager.PAUSED_WAITING_FOR_NETWORK else DownloadManager.PAUSED_QUEUED_FOR_WIFI
                    if (d.estado != DownloadManager.STATUS_PAUSED || d.razon != r) {
                        d.estado = DownloadManager.STATUS_PAUSED
                        d.razon = r
                        cambio = true
                    }
                    continue
                }
                if (d.noAntes > ahora) continue
                if (activas >= SIMULTANEAS) {
                    if (d.estado != DownloadManager.STATUS_PENDING) {
                        d.estado = DownloadManager.STATUS_PENDING
                        d.razon = 0
                        cambio = true
                    }
                    continue
                }
                d.corriendo = true
                d.estado = DownloadManager.STATUS_RUNNING
                d.razon = 0
                d.noAntes = 0L
                d.gen++
                activas++
                lanzar.add(Pair(d, d.gen))
                cambio = true
            }
        }
        for ((d, g) in lanzar) ejecutor.execute { correr(d, g) }
        if (cambio) guardarSuave()
    }

    private fun correr(d: DescargaPropia, gen: Int) {
        try {
            bajar(d, gen)
            publicar(d, gen)
            exito(d, gen)
        } catch (e: Interrumpida) {
            // Pausada o cancelada: quien lo pidió ya dejó anotado el estado.
        } catch (e: ErrorHttp) {
            if (e.codigo == 408 || e.codigo == 429 || e.codigo in 500..599) reintentarLuego(d, gen) else fallar(d, gen, e.codigo)
        } catch (e: ErrorDescarga) {
            fallar(d, gen, e.razon)
        } catch (e: IOException) {
            if (esSinEspacio(e)) fallar(d, gen, DownloadManager.ERROR_INSUFFICIENT_SPACE) else reintentarLuego(d, gen)
        } catch (e: Throwable) {
            fallar(d, gen, DownloadManager.ERROR_UNKNOWN)
        } finally {
            synchronized(lock) { d.corriendo = false }
            principal.post { planificar() }
        }
    }

    private fun esSinEspacio(e: Exception): Boolean {
        val m = e.message ?: return false
        return m.contains("ENOSPC") || m.contains("No space left", ignoreCase = true)
    }

    private fun reintentarLuego(d: DescargaPropia, gen: Int) {
        if (d.gen != gen) return
        val c = ctx ?: return
        if (estadoRed(c) == 1) {
            synchronized(lock) {
                d.estado = DownloadManager.STATUS_PAUSED
                d.razon = DownloadManager.PAUSED_WAITING_FOR_NETWORK
            }
            guardarSuave()
            return
        }
        d.intentos++
        if (d.intentos > MAX_INTENTOS) {
            fallar(d, gen, DownloadManager.ERROR_HTTP_DATA_ERROR)
            return
        }
        val espera = minOf(60000L, 2000L shl (d.intentos - 1))
        synchronized(lock) {
            d.estado = DownloadManager.STATUS_PAUSED
            d.razon = DownloadManager.PAUSED_WAITING_TO_RETRY
            d.noAntes = SystemClock.elapsedRealtime() + espera
        }
        guardarSuave()
        principal.postDelayed({ planificar() }, espera + 100L)
    }

    private fun fallar(d: DescargaPropia, gen: Int, razon: Int) {
        if (d.gen != gen) return
        synchronized(lock) {
            d.estado = DownloadManager.STATUS_FAILED
            d.razon = razon
        }
        guardar()
        ctx?.let { NotifDescargas.fallo(it, d, MotivosDescarga.de(DownloadManager.STATUS_FAILED, razon)) }
    }

    private fun exito(d: DescargaPropia, gen: Int) {
        if (d.gen != gen) return
        synchronized(lock) {
            d.estado = DownloadManager.STATUS_SUCCESSFUL
            d.razon = 0
            d.intentos = 0
        }
        podar()
        guardar()
        ctx?.let { NotifDescargas.exito(it, d) }
        principal.post { alTerminar?.invoke(d) }
    }

    // ---------------------------------------------------------------- la descarga

    private fun parcialDe(d: DescargaPropia): File = File(carpeta ?: File("."), d.id.toString() + ".part")

    private fun cookies(url: String, privada: Boolean): String? {
        val g = anfitrion?.get()
        return try {
            if (g != null) g.cookiesDe(url, privada) else if (!privada) CookieManager.getInstance().getCookie(url) else null
        } catch (e: Exception) {
            null
        }
    }

    private fun rangoDe(h: String?): Pair<Long, Long>? {
        if (h == null) return null
        val m = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""").find(h) ?: return null
        return Pair(m.groupValues[1].toLong(), m.groupValues[3].toLongOrNull() ?: -1L)
    }

    /** Baja el archivo a la carpeta de la app, continuando por donde iba si hay algo ya descargado. */
    private fun bajar(d: DescargaPropia, gen: Int) {
        val parcial = parcialDe(d)
        val red = RedDescarga(
            d.ua, d.referer, d.url, { u -> cookies(u, d.privada) },
            { h -> (d.permitirHttp && h == RedSegura.hostDe(d.url)) || (anfitrion?.get()?.httpPermitido(h) == true) }
        )
        for (vuelta in 0..1) {
            if (d.gen != gen) throw Interrumpida()
            var desde = if (parcial.exists()) parcial.length() else 0L
            if (d.total > 0L && desde > d.total) {
                parcial.delete()
                desde = 0L
            }
            if (d.total > 0L && desde == d.total) {
                d.actual = desde
                return
            }
            val validador = d.etag?.takeIf { !it.startsWith("W/") } ?: d.modificado
            // Sin ETag fuerte ni Last-Modified no se sabe si el archivo es el mismo: desde cero.
            if (desde > 0L && validador == null) {
                parcial.delete()
                desde = 0L
                d.actual = 0L
                d.total = -1L
            }
            val c = red.abrir(d.url, if (desde > 0L) "bytes=$desde-" else null, if (desde > 0L) validador else null)
            d.conexion = c
            try {
                if (d.gen != gen) throw Interrumpida()
                val codigo = c.responseCode
                if (codigo == 416 && desde > 0L) {
                    // Rango imposible: el archivo cambió o ya estaba entero; se empieza de nuevo.
                    parcial.delete()
                    d.actual = 0L
                    d.total = -1L
                    d.etag = null
                    d.modificado = null
                    continue
                }
                if (codigo != 200 && codigo != 206) throw ErrorHttp(codigo)
                if (codigo == 200 && desde > 0L) {
                    // El servidor no admite reanudar (o el archivo cambió): desde cero.
                    parcial.delete()
                    desde = 0L
                }
                if (codigo == 206) {
                    val r = rangoDe(c.getHeaderField("Content-Range"))
                    if (r == null || r.first != desde) {
                        parcial.delete()
                        d.actual = 0L
                        continue
                    }
                    d.total = if (r.second > 0L) r.second else (c.contentLengthLong.takeIf { it >= 0L }?.plus(desde) ?: -1L)
                } else {
                    d.total = c.contentLengthLong.takeIf { it >= 0L } ?: -1L
                }
                d.etag = c.getHeaderField("ETag")
                d.modificado = c.getHeaderField("Last-Modified")
                val tipo = c.contentType?.substringBefore(';')?.trim()?.lowercase()
                if (!tipo.isNullOrEmpty() && AbrirArchivo.esGenerico(d.mime) && !AbrirArchivo.esGenerico(tipo)) d.mime = tipo
                if (d.total > 0L) comprobarEspacio(parcial.parentFile, d.total - desde)
                d.actual = desde
                copiar(c.inputStream, FileOutputStream(parcial, desde > 0L), d, gen)
                if (d.total >= 0L && d.actual != d.total) throw IOException("incompleta")
                if (d.total < 0L) d.total = d.actual
                return
            } finally {
                d.conexion = null
                try { c.disconnect() } catch (e: Exception) { }
            }
        }
        throw IOException("no se pudo reanudar")
    }

    private fun comprobarEspacio(dir: File?, falta: Long) {
        if (dir == null || falta <= 0L) return
        val libre = try { StatFs(dir.absolutePath).availableBytes } catch (e: Exception) { return }
        if (libre < falta + 8L * 1024 * 1024) throw ErrorDescarga(DownloadManager.ERROR_INSUFFICIENT_SPACE, "Sin espacio")
    }

    private fun copiar(ent: InputStream, sal: FileOutputStream, d: DescargaPropia, gen: Int) {
        sal.use { out ->
            ent.use { inp ->
                val buf = ByteArray(65536)
                while (true) {
                    if (d.gen != gen) throw Interrumpida()
                    val n = try {
                        inp.read(buf)
                    } catch (e: IOException) {
                        if (d.gen != gen) throw Interrumpida() else throw e
                    }
                    if (n < 0) break
                    out.write(buf, 0, n)
                    d.actual += n
                    d.intentos = 0
                    guardarSuave()
                }
                out.flush()
            }
        }
    }

    /** Copia el archivo terminado a Descargas (con su nombre, sin pisar otro) y borra la copia de trabajo. */
    private fun publicar(d: DescargaPropia, gen: Int) {
        val c = ctx ?: throw ErrorDescarga(DownloadManager.ERROR_UNKNOWN, "Sin contexto")
        val parcial = parcialDe(d)
        if (!parcial.exists()) throw ErrorDescarga(DownloadManager.ERROR_FILE_ERROR, "Falta el archivo descargado")
        val tipo = AbrirArchivo.tipoPara(d.nombre, d.mime).let { if (it == "*/*") "application/octet-stream" else it }
        val esc = EscritorDescarga(c, d.nombre, tipo)
        if (!esc.abrir()) throw ErrorDescarga(DownloadManager.ERROR_FILE_ERROR, "No se pudo crear el archivo en Descargas")
        try {
            FileInputStream(parcial).use { ent ->
                val buf = ByteArray(262144)
                while (true) {
                    if (d.gen != gen) throw Interrumpida()
                    val n = ent.read(buf)
                    if (n < 0) break
                    esc.escribir(if (n == buf.size) buf else buf.copyOf(n))
                }
            }
        } catch (e: Interrumpida) {
            esc.abortar()
            throw e
        } catch (e: Exception) {
            esc.abortar()
            throw if (esSinEspacio(e)) ErrorDescarga(DownloadManager.ERROR_INSUFFICIENT_SPACE, "Sin espacio") else ErrorDescarga(DownloadManager.ERROR_FILE_ERROR, "No se pudo guardar el archivo")
        }
        if (!esc.cerrar()) throw ErrorDescarga(DownloadManager.ERROR_FILE_ERROR, "No se pudo guardar el archivo")
        parcial.delete()
        d.nombre = nombreFinal(c, esc)
        d.mime = esc.mime
        d.actual = esc.bytes
        d.total = esc.bytes
        if (Build.VERSION.SDK_INT >= 29) {
            d.uriAbrir = esc.ubicacion
        } else {
            // Antes de Android 10 el archivo se registra en el gestor del sistema para poder abrirlo y compartirlo con seguridad.
            try {
                val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                @Suppress("DEPRECATION")
                val id = dm.addCompletedDownload(d.nombre, d.nombre, true, esc.mime, esc.ubicacion, esc.bytes, false)
                d.idDm = id
                d.uriAbrir = dm.getUriForDownloadedFile(id)?.toString() ?: ""
            } catch (e: Exception) {
                d.uriAbrir = ""
            }
        }
    }

    /** El nombre con el que quedó (Android puede haber añadido «(1)» si ya existía otro). */
    private fun nombreFinal(c: Context, esc: EscritorDescarga): String {
        if (Build.VERSION.SDK_INT >= 29 && esc.ubicacion.startsWith("content://")) {
            try {
                c.contentResolver.query(Uri.parse(esc.ubicacion), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { q ->
                    if (q.moveToFirst()) {
                        val n = q.getString(0)
                        if (!n.isNullOrEmpty()) return n
                    }
                }
            } catch (e: Exception) {
                // Se queda con el nombre pedido.
            }
        }
        return esc.nombre
    }

    // ---------------------------------------------------------------- persistencia

    fun guardarSuave() {
        if (SystemClock.elapsedRealtime() - ultimoGuardado > 3000L) guardar()
    }

    private fun guardar() {
        val f = archivo ?: return
        try {
            val a = JSONArray()
            for (d in lista()) {
                if (d.privada) continue
                a.put(
                    JSONObject().put("i", d.id).put("u", d.url).put("n", d.nombre).put("m", d.mime).put("a", d.ua ?: "").put("r", d.referer ?: "")
                        .put("g", d.pagina).put("h", d.host).put("f", d.fecha).put("e", d.estado).put("z", d.razon).put("t", d.total)
                        .put("b", d.actual).put("x", d.etag ?: "").put("l", d.modificado ?: "").put("o", d.uriAbrir).put("dm", d.idDm)
                        .put("pu", d.pausaUsuario).put("hp", d.permitirHttp)
                )
            }
            AlmacenSeguro.escribirTexto(f, a.toString())
        } catch (e: Exception) {
            // Sin espacio o sin permiso: se pierde solo esta escritura.
        }
        ultimoGuardado = SystemClock.elapsedRealtime()
    }

    private fun cargar() {
        try {
            val f = archivo ?: return
            val texto = AlmacenSeguro.leerTexto(f)
            if (texto != null) {
                val a = JSONArray(texto)
                val enLista = ListaDescargas.todas().map { it.id }.toSet()
                synchronized(lock) {
                    for (i in 0 until a.length()) {
                        val o = a.getJSONObject(i)
                        val d = DescargaPropia(
                            o.optLong("i"), o.optString("u"), o.optString("n"), o.optString("m"), o.optString("a").ifEmpty { null },
                            o.optString("r").ifEmpty { null }, false, o.optString("g"), o.optString("h"), o.optLong("f")
                        )
                        d.estado = o.optInt("e", DownloadManager.STATUS_PENDING)
                        d.razon = o.optInt("z")
                        d.total = o.optLong("t", -1L)
                        d.actual = o.optLong("b")
                        d.etag = o.optString("x").ifEmpty { null }
                        d.modificado = o.optString("l").ifEmpty { null }
                        d.uriAbrir = o.optString("o")
                        d.idDm = o.optLong("dm", -1L)
                        d.pausaUsuario = o.optBoolean("pu")
                        d.permitirHttp = o.optBoolean("hp")
                        // Lo que estaba en marcha al cerrarse vuelve a la cola; lo pausado por el usuario sigue pausado.
                        if (d.estado == DownloadManager.STATUS_RUNNING || (d.estado == DownloadManager.STATUS_PAUSED && d.razon != RazonDescarga.USUARIO)) {
                            d.estado = DownloadManager.STATUS_PENDING
                            d.razon = 0
                        }
                        if (d.terminada && enLista.isNotEmpty() && d.id !in enLista) continue
                        mapa[d.id] = d
                    }
                }
            }
        } catch (e: Exception) {
            // Archivo dañado: se empieza de cero.
        }
        podar()
        limpiarHuerfanos()
    }

    /** Se guardan como mucho 100 descargas ya terminadas (las más antiguas se olvidan). */
    private fun podar() {
        synchronized(lock) {
            val viejas = mapa.values.filter { it.terminada }.sortedBy { it.fecha }
            if (viejas.size > 100) for (d in viejas.take(viejas.size - 100)) mapa.remove(d.id)
        }
    }

    /** Borra las copias de trabajo que ya no son de ninguna descarga (p. ej. de pestañas privadas que se cerraron a medias). */
    private fun limpiarHuerfanos() {
        try {
            val ids = synchronized(lock) { mapa.values.filter { !it.terminada }.map { it.id }.toSet() }
            carpeta?.listFiles()?.forEach { f ->
                val id = f.name.removeSuffix(".part").toLongOrNull()
                if (id == null || id !in ids) f.delete()
            }
        } catch (e: Exception) {
            // Se limpiará otra vez.
        }
    }
}
