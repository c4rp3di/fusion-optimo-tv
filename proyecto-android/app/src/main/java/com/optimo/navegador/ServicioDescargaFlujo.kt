package com.optimo.navegador

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.widget.Toast
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

/**
 * Una descarga de vídeo por trozos (HLS o DASH): baja las pistas elegidas a archivos temporales, las une en un solo archivo
 * (MediaMuxer, sin librerías) y lo guarda en Descargas. Se ejecuta en un hilo de fondo; el progreso se lee de [fraccion] y [texto].
 */
class TrabajoFlujo(
    val urlLista: String,
    val ua: String?,
    val referer: String?,
    val cookie: String?,
    val nombre: String,
    val registrar: Boolean,
    val plan: PlanFlujo,
    val video: PistaFlujo?,
    val audio: PistaFlujo?
) {
    @Volatile var cancelado = false
    @Volatile var fraccion = -1f
    @Volatile var texto = "Preparando…"

    /** Dónde quedó el vídeo guardado (vacío si no se guardó), para ofrecer «Abrir» en la notificación final. */
    @Volatile var ubicacion = ""
    @Volatile var nombreGuardado = ""
    @Volatile var mimeGuardado = ""

    class Resultado(val aviso: String)

    private var bytesBajados = 0L
    private var trozosHechos = 0
    private var trozosTotal = 0
    private var estimado = 0L

    private fun actualizar() {
        fraccion = if (estimado > 0L && trozosTotal <= 4) minOf(0.9f, 0.9f * bytesBajados / estimado)
        else if (trozosTotal > 0) 0.9f * trozosHechos / trozosTotal
        else -1f
    }

    private fun bajar(red: RedFlujo, p: PistaFlujo, destino: File) {
        val todos = ArrayList<SegFlujo>()
        p.inicio?.let { todos.add(it) }
        todos.addAll(p.segmentos)
        FileOutputStream(destino, false).use { out ->
            for (s in todos) {
                if (cancelado) throw Cancelado()
                red.volcar(s, out, { cancelado }) { n -> bytesBajados += n; actualizar() }
                trozosHechos++
                actualizar()
            }
        }
    }

    fun ejecutar(ctx: Context): Resultado {
        val red = RedFlujo(ua, referer, cookie, urlLista)
        val dir = ctx.externalCacheDir ?: ctx.cacheDir
        val pistas = listOfNotNull(video, audio)
        if (pistas.isEmpty()) throw ErrorFlujo("No hay nada que guardar")
        // HLS: la lista de trozos de cada pista se lee ahora.
        for (p in pistas) {
            val u = p.urlLista
            if (u != null && p.segmentos.isEmpty()) {
                texto = "Leyendo la lista…"
                val r = ParseHls.leerLista(red.texto(u), u)
                p.inicio = r.inicio
                p.segmentos = r.segmentos
                p.extension = r.extension
                p.duracionS = r.duracionS
            }
        }
        val durS = pistas.maxOf { if (it.duracionS > 0.0) it.duracionS else plan.duracionS }
        estimado = pistas.sumOf { (it.bandwidth.toDouble() * durS / 8.0).toLong() }
        trozosTotal = pistas.sumOf { it.segmentos.size + (if (it.inicio != null) 1 else 0) }
        if (estimado > 0L) {
            val libre = try { StatFs(dir.path).availableBytes } catch (e: Exception) { Long.MAX_VALUE }
            if (libre < (estimado * 2.3).toLong()) {
                throw ErrorFlujo("No hay espacio suficiente: hacen falta unos " + (estimado * 23 / 10 / 1048576L) + " MB libres")
            }
        }
        val marca = System.currentTimeMillis().toString()
        val archivos = ArrayList<File>()
        try {
            texto = "Descargando…"
            for ((i, p) in pistas.withIndex()) {
                val f = File(dir, "flujo_" + marca + "_" + i + "." + p.extension)
                archivos.add(f)
                bajar(red, p, f)
            }
            if (cancelado) throw Cancelado()
            // Unir. Con una sola pista de .ts se intenta pasar a mp4; con dos (vídeo y audio) siempre.
            var salida: File? = null
            var ext = pistas[0].extension
            var aviso = ""
            val necesitaUnir = archivos.size > 1 || ext == "ts"
            if (necesitaUnir) {
                texto = "Uniendo el vídeo y el audio…"
                fraccion = 0.92f
                val webm = pistas.any { it.extension == "webm" }
                val f = File(dir, "flujo_" + marca + "_unido." + (if (webm) "webm" else "mp4"))
                try {
                    UnirPistas.unir(archivos, f, webm, { cancelado }) { x -> fraccion = 0.9f + 0.07f * x }
                    salida = f
                    ext = if (webm) "webm" else "mp4"
                    for (a in archivos) a.delete()
                    archivos.clear()
                    archivos.add(f)
                } catch (e: Cancelado) {
                    f.delete()
                    throw e
                } catch (e: Exception) {
                    f.delete()
                    if (archivos.size > 1) {
                        // No se pudieron unir: se guardan las pistas por separado.
                        aviso = "No se pudieron unir el vídeo y el audio; se guardaron por separado"
                    }
                }
            }
            texto = "Guardando en Descargas…"
            fraccion = 0.97f
            val base = nombre
            if (salida != null || archivos.size == 1) {
                val f = salida ?: archivos[0]
                guardar(ctx, f, base + "." + ext, mimeDe(ext, tieneVideo = pistas.any { it.tipo == "video" }))
            } else {
                guardar(ctx, archivos[0], base + " (vídeo)." + pistas[0].extension, mimeDe(pistas[0].extension, true))
                if (archivos.size > 1) guardar(ctx, archivos[1], base + " (audio)." + pistas[1].extension, mimeDe(pistas[1].extension, false))
            }
            fraccion = 1f
            return Resultado(aviso)
        } finally {
            for (a in archivos) a.delete()
        }
    }

    private fun mimeDe(ext: String, tieneVideo: Boolean): String = when (ext) {
        "webm" -> if (tieneVideo) "video/webm" else "audio/webm"
        "ts" -> "video/mp2t"
        "aac" -> "audio/aac"
        "mp3" -> "audio/mpeg"
        else -> if (tieneVideo) "video/mp4" else "audio/mp4"
    }

    private fun guardar(ctx: Context, f: File, nombreFinal: String, mime: String) {
        val esc = EscritorDescarga(ctx, nombreFinal, mime)
        if (!esc.abrir()) throw ErrorFlujo("No se pudo crear el archivo en Descargas")
        try {
            FileInputStream(f).use { ent ->
                val buf = ByteArray(262144)
                while (true) {
                    if (cancelado) throw Cancelado()
                    val n = ent.read(buf)
                    if (n < 0) break
                    esc.escribir(if (n == buf.size) buf else buf.copyOf(n))
                }
            }
        } catch (e: Exception) {
            esc.abortar()
            throw e
        }
        if (!esc.cerrar()) throw ErrorFlujo("No se pudo guardar el archivo")
        ubicacion = esc.ubicacion
        nombreGuardado = esc.nombre
        mimeGuardado = esc.mime
        if (registrar) {
            val ahora = System.currentTimeMillis()
            try {
                if (Build.VERSION.SDK_INT >= 29) {
                    ListaDescargas.agregar(
                        RegistroDescarga(-ahora - (esc.bytes % 1000L), esc.nombre, "", esc.mime, Omnibox.hostDe(urlLista).lowercase().removePrefix("www."), ahora, referer ?: "", true, esc.ubicacion, esc.bytes)
                    )
                } else {
                    val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    @Suppress("DEPRECATION")
                    val id = dm.addCompletedDownload(esc.nombre, esc.nombre, true, esc.mime, esc.ubicacion, esc.bytes, false)
                    ListaDescargas.agregar(RegistroDescarga(id, esc.nombre, "", esc.mime, Omnibox.hostDe(urlLista).lowercase().removePrefix("www."), ahora, referer ?: ""))
                }
            } catch (e: Exception) {
                // Sin registro: el archivo está igualmente en Descargas.
            }
        }
    }
}

/** Une varios archivos con pistas de vídeo y audio en uno solo, sin recodificar (MediaExtractor + MediaMuxer). */
object UnirPistas {
    fun unir(entradas: List<File>, salida: File, webm: Boolean, cancelado: () -> Boolean, alAvance: (Float) -> Unit) {
        val extractores = ArrayList<MediaExtractor>()
        val mapas = ArrayList<HashMap<Int, Int>>()
        var mux: MediaMuxer? = null
        var iniciado = false
        try {
            mux = MediaMuxer(salida.absolutePath, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var duracionUs = 0L
            var tamano = 4 * 1024 * 1024
            for (f in entradas) {
                val ex = MediaExtractor()
                extractores.add(ex)
                ex.setDataSource(f.absolutePath)
                val mapa = HashMap<Int, Int>()
                for (i in 0 until ex.trackCount) {
                    val fmt = ex.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                    if (!mime.startsWith("video/") && !mime.startsWith("audio/")) continue
                    ex.selectTrack(i)
                    mapa[i] = mux.addTrack(fmt)
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) duracionUs = maxOf(duracionUs, fmt.getLong(MediaFormat.KEY_DURATION))
                    if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) tamano = maxOf(tamano, fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
                mapas.add(mapa)
            }
            if (mapas.all { it.isEmpty() }) throw ErrorFlujo("No se encontraron pistas de vídeo ni de audio")
            mux.start()
            iniciado = true
            val buf = ByteBuffer.allocate(tamano)
            val info = MediaCodec.BufferInfo()
            var contador = 0
            while (true) {
                if (cancelado()) throw Cancelado()
                // Se escribe siempre la muestra más antigua de las entradas, para que el archivo quede entrelazado.
                var mejor = -1
                var tMejor = Long.MAX_VALUE
                for (i in extractores.indices) {
                    val t = extractores[i].sampleTime
                    if (t >= 0L && t < tMejor) {
                        tMejor = t
                        mejor = i
                    }
                }
                if (mejor < 0) break
                val ex = extractores[mejor]
                val destino = mapas[mejor][ex.sampleTrackIndex]
                if (destino == null) {
                    ex.advance()
                    continue
                }
                buf.clear()
                val n = ex.readSampleData(buf, 0)
                if (n < 0) break
                info.set(0, n, tMejor, if ((ex.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                mux.writeSampleData(destino, buf, info)
                ex.advance()
                contador++
                if (duracionUs > 0L && contador % 300 == 0) alAvance((tMejor.toFloat() / duracionUs).coerceIn(0f, 1f))
            }
            if (contador == 0) throw ErrorFlujo("No se pudo leer ninguna muestra")
        } finally {
            for (e in extractores) try { e.release() } catch (x: Exception) { }
            if (mux != null) {
                try { if (iniciado) mux.stop() } catch (x: Exception) { }
                try { mux.release() } catch (x: Exception) { }
            }
        }
    }
}

/**
 * Servicio en primer plano que mantiene vivas las descargas de vídeo por trozos: notificación con progreso y botón Cancelar.
 * Solo hay una a la vez.
 */
class ServicioDescargaFlujo : Service() {

    private val principal = Handler(Looper.getMainLooper())
    @Volatile private var vivo = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACCION_CANCELAR) {
            actual?.cancelado = true
            return START_NOT_STICKY
        }
        val t = pendiente
        if (t == null || actual != null) {
            if (actual == null) stopSelf()
            return START_NOT_STICKY
        }
        pendiente = null
        comenzar(t)
        return START_NOT_STICKY
    }

    /** Empieza [t] (el servicio pasa a primer plano). Al terminar un vídeo se empieza el siguiente de la cola, si lo hay. */
    private fun comenzar(t: TrabajoFlujo) {
        actual = t
        crearCanales()
        val n = construir(t)
        if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(ID, n)
        vivo = true
        principal.removeCallbacks(pulso)
        principal.postDelayed(pulso, 1000L)
        val ctx = applicationContext
        Thread({ correr(ctx, t) }, "optimo-flujo").start()
    }

    private val pulso = object : Runnable {
        override fun run() {
            val t = actual
            if (!vivo || t == null) return
            try {
                (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(ID, construir(t))
            } catch (e: Exception) { }
            principal.postDelayed(this, 1000L)
        }
    }

    private fun correr(ctx: Context, t: TrabajoFlujo) {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val bloqueo = try {
            pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "optimo:flujo").also { it.acquire(6L * 3600_000L) }
        } catch (e: Exception) {
            null
        }
        var mensaje: String
        var bien = false
        try {
            val r = t.ejecutar(ctx)
            bien = true
            mensaje = if (r.aviso.isEmpty()) "Vídeo guardado en Descargas: " + t.nombre else r.aviso
        } catch (e: Cancelado) {
            mensaje = "Descarga cancelada"
        } catch (e: ErrorFlujo) {
            mensaje = e.message ?: "No se pudo guardar el vídeo"
        } catch (e: Throwable) {
            mensaje = "No se pudo guardar el vídeo" + (e.message?.let { " ($it)" } ?: "")
        } finally {
            try { bloqueo?.release() } catch (e: Exception) { }
        }
        val texto = mensaje
        val exito = bien
        principal.post {
            vivo = false
            principal.removeCallbacks(pulso)
            actual = null
            stopForeground(STOP_FOREGROUND_REMOVE)
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val b = Notification.Builder(this, CANAL_FIN)
                    .setSmallIcon(if (exito) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                    .setContentTitle(if (exito) "Vídeo guardado" else "Descarga de vídeo")
                    .setContentText(texto)
                    .setStyle(Notification.BigTextStyle().bigText(texto))
                    .setAutoCancel(true)
                // Con el vídeo guardado, tocar la notificación lo abre; si no, lleva a Optimo.
                val idFin = ID + 1 + (t.hashCode() and 0xFF)
                val abrir = if (exito && t.ubicacion.startsWith("content://")) NotifDescargas.abrirArchivo(this, idFin, t.ubicacion, t.nombreGuardado, t.mimeGuardado)
                    else NotifDescargas.abrirOptimo(this)
                if (abrir != null) b.setContentIntent(abrir)
                nm.notify(idFin, b.build())
            } catch (e: Exception) { }
            try { Toast.makeText(applicationContext, texto, Toast.LENGTH_LONG).show() } catch (e: Exception) { }
            val proximo = siguiente()
            if (proximo != null) comenzar(proximo) else stopSelf()
        }
    }

    private fun construir(t: TrabajoFlujo): Notification {
        val cancelar = PendingIntent.getService(
            this, 1, Intent(this, ServicioDescargaFlujo::class.java).setAction(ACCION_CANCELAR), PendingIntent.FLAG_IMMUTABLE
        )
        val f = t.fraccion
        val b = Notification.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(t.nombre)
            .setContentText(t.texto + (if (f >= 0f) " " + (f * 100).toInt() + " %" else ""))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", cancelar)
        if (f >= 0f) b.setProgress(100, (f * 100).toInt(), false) else b.setProgress(0, 0, true)
        return b.build()
    }

    private fun crearCanales() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CANAL) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL, "Descargas de vídeo en curso", NotificationManager.IMPORTANCE_LOW))
        }
        if (nm.getNotificationChannel(CANAL_FIN) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL_FIN, "Descargas de vídeo terminadas", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    override fun onDestroy() {
        vivo = false
        principal.removeCallbacks(pulso)
        super.onDestroy()
    }

    companion object {
        private const val ID = 7301
        private const val CANAL = "optimo_flujo"
        private const val CANAL_FIN = "optimo_flujo_fin"
        private const val ACCION_CANCELAR = "com.optimo.navegador.CANCELAR_FLUJO"

        @Volatile private var pendiente: TrabajoFlujo? = null
        @Volatile private var actual: TrabajoFlujo? = null

        /** Vídeos esperando su turno: se descargan de uno en uno, en el orden en que se pidieron. */
        private val cola = java.util.ArrayDeque<TrabajoFlujo>()

        private fun siguiente(): TrabajoFlujo? = synchronized(cola) { cola.pollFirst() }

        fun ocupado(): Boolean = pendiente != null || actual != null

        fun iniciar(c: Context, t: TrabajoFlujo): Boolean {
            if (ocupado()) {
                synchronized(cola) { cola.addLast(t) }
                return true
            }
            pendiente = t
            try {
                c.startForegroundService(Intent(c, ServicioDescargaFlujo::class.java))
            } catch (e: Exception) {
                pendiente = null
                return false
            }
            return true
        }
    }
}
