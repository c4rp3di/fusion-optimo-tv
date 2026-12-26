package com.optimo.navegador

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.webkit.URLUtil
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/** Lo que el control de descargas necesita de MainActivity. */
interface AnfitrionControlDescargas : ConAviso, ConCopia, ConMenu {
    /** True si ese host puede descargarse sin cifrar (lo autorizó el usuario o es local). */
    fun httpPermitido(host: String): Boolean

    /** Cookies de la descarga: las del perfil normal o, en pestañas privadas, las del perfil privado. */
    fun cookiesDe(url: String, privada: Boolean): String?

    /** True si ya se puede escribir en Descargas; si no, pide el permiso y llama a [reintentar] cuando se conceda. */
    fun permisoAlmacenamiento(reintentar: () -> Unit): Boolean
    fun paginaActual(): String
    fun appActual(): Pestana?
    fun abrirEnPestana(url: String)

    /** Aviso con un botón (p. ej. «Abrir» al terminar una descarga). Si el anfitrión no lo sabe hacer, queda un aviso normal. */
    fun avisarConAccion(texto: String, boton: String, accion: () -> Unit) = avisar(texto)
}

/** Descarga de una aplicación web en curso: nombre, bytes guardados y total (0 si la página no lo dijo). */
class ProgresoBlob(val nombre: String, val bytes: Long, val total: Long)

/**
 * Descargas de Optimo: las normales (con el gestor de descargas de Android: comprueba la dirección, pide confirmar y el nombre si
 * se ha pedido, solo con Wi-Fi si se ha pedido) y las de las aplicaciones web locales (blob:, a través del puente de la página).
 * Las dos se anotan en la lista de Descargas, salvo en pestañas privadas.
 */
class ControlDescargas(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val g: AnfitrionControlDescargas
) {
    init {
        MotorDescargas.iniciar(act.applicationContext, ajustes)
        // Referencia débil: el descargador vive más que esta actividad.
        val yo = java.lang.ref.WeakReference(this)
        MotorDescargas.enlazar(g) { d -> yo.get()?.avisoTerminada(d.nombre, d.uriAbrir, d.mime) }
    }

    /** «Descargado X» con el botón «Abrir» (si se sabe dónde quedó el archivo). */
    private fun avisoTerminada(nombre: String, uri: String, mime: String) {
        if (!uri.startsWith("content://")) {
            g.avisar("Descargado: $nombre")
            return
        }
        g.avisarConAccion("Descargado: $nombre", "Abrir") {
            if (!AbrirArchivo.abrir(act, Uri.parse(uri), nombre, mime, false)) {
                g.avisar("No hay ninguna app que lo abra; en Descargas tienes «Abrir con…» y «Compartir»")
            }
        }
    }

    // ---------------------------------------------------------------- vídeo por trozos (m3u8 / mpd)

    private val flujo by lazy { DescargaFlujo(act, paleta, ajustes, g) }

    /** Guarda el vídeo de una lista .m3u8 o .mpd: baja los trozos, los une y lo deja en Descargas. */
    fun descargarFlujo(url: String, ua: String?, referer: String?, privada: Boolean, titulo: String) =
        flujo.iniciar(url, ua, referer, privada, titulo)

    // ---------------------------------------------------------------- descargas normales

    /**
     * [nombreElegido] es el nombre propuesto (o el ya confirmado); con «Confirmar antes de descargar» se pregunta siempre, salvo si
     * [sinPreguntar] (ya se confirmó, o es un reintento). [referer] es la página de la que sale el enlace.
     */
    fun descargar(
        url: String, ua: String?, disposicion: String?, mime: String?, privada: Boolean = false, nombreElegido: String? = null,
        tamano: Long = -1L, referer: String? = null, sinPreguntar: Boolean = false
    ) {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) {
            g.avisar("Este tipo de descarga no es compatible")
            return
        }
        if (url.startsWith("http://")) {
            val h = Omnibox.hostDe(url).lowercase()
            if (!g.httpPermitido(h) && !Omnibox.esLocal(h)) {
                g.avisar("Descarga sin cifrar bloqueada")
                return
            }
        }
        // «Confirmar antes de descargar»: se muestra el sitio y se deja cambiar el nombre (también si un script propone uno).
        if (!sinPreguntar && ajustes.descargaConfirmar) {
            confirmarDescarga(act, paleta, privada, nombreElegido ?: URLUtil.guessFileName(url, disposicion, mime), Omnibox.hostDe(url), mime ?: "", tamano) { n ->
                descargar(url, ua, disposicion, mime, privada, n, tamano, referer, true)
            }
            return
        }
        if (!g.permisoAlmacenamiento { descargar(url, ua, disposicion, mime, privada, nombreElegido, tamano, referer, true) }) return
        if ((ajustes.descargasPropias || Anonimato.configurado) &&
            descargarPropia(url, nombreElegido ?: URLUtil.guessFileName(url, disposicion, mime), ua, mime, privada, referer)
        ) return
        if (Anonimato.configurado) {
            // El gestor de descargas de Android no usa el proxy: saldría con tu IP real.
            g.avisar("Con proxy activo la descarga no puede hacerse con el gestor de Android (saldría sin proxy)")
            return
        }
        try {
            val nombre = nombreElegido ?: URLUtil.guessFileName(url, disposicion, mime)
            val pet = DownloadManager.Request(Uri.parse(url))
            if (!mime.isNullOrEmpty()) pet.setMimeType(mime)
            if (!ua.isNullOrEmpty()) pet.addRequestHeader("User-Agent", ua)
            val cookie = g.cookiesDe(url, privada)
            if (!cookie.isNullOrEmpty()) pet.addRequestHeader("Cookie", cookie)
            val ref = referer ?: g.paginaActual()
            if (ref.startsWith("http") && !(ref.startsWith("https://") && url.startsWith("http://"))) pet.addRequestHeader("Referer", ref)
            pet.setTitle(nombre)
            pet.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            pet.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nombre)
            if (ajustes.descargaSoloWifi) pet.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
            val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val id = dm.enqueue(pet)
            // Se anota para la pantalla de Descargas, salvo en pestañas privadas.
            if (!privada && ajustes.descargaRecordar) {
                val pagina = g.paginaActual()
                ListaDescargas.agregar(
                    RegistroDescarga(
                        id, nombre, url, mime ?: "", Omnibox.hostDe(url).lowercase().removePrefix("www."),
                        System.currentTimeMillis(), if (pagina.startsWith("http")) pagina else ""
                    )
                )
            }
            g.avisar("Descargando $nombre")
        } catch (e: Exception) {
            g.avisar("No se pudo iniciar la descarga")
        }
    }

    /** Descarga con el descargador de Optimo: va a la cola y se ve en las notificaciones y en la pantalla de Descargas. */
    private fun descargarPropia(url: String, nombre: String, ua: String?, mime: String?, privada: Boolean, referer: String?): Boolean {
        val pagina = (referer ?: g.paginaActual()).let { if (it.startsWith("http")) it else "" }
        val host = Omnibox.hostDe(url).lowercase().removePrefix("www.")
        val d = MotorDescargas.encolar(
            PeticionDescarga(url, nombre, mime ?: "", ua, pagina.ifEmpty { null }, privada, pagina, host),
            !privada && ajustes.descargaRecordar
        )
        // Si el descargador no está disponible, se usa el gestor de Android.
        if (d != null) g.avisar("Descargando $nombre")
        return d != null
    }

    // ---------------------------------------------------------------- pantalla de Descargas

    /** Pantalla de Descargas de Optimo (las hechas desde aquí, con progreso, filtros y acciones). */
    fun abrirPanel(privada: Boolean) {
        PanelDescargas(act, paleta, ajustes, anfitrionPanel, privada).mostrar()
    }

    private val anfitrionPanel = object : AnfitrionDescargas {
        override fun abrirCarpeta() = abrirCarpetaDescargas()

        override fun reintentar(r: RegistroDescarga) {
            descargar(r.url, null, null, r.mime.ifEmpty { null }, false, r.nombre, -1L, r.origen.ifEmpty { null }, true)
        }

        override fun abrirEnPestana(url: String) = g.abrirEnPestana(url)
        override fun copiar(texto: String) = g.copiar(texto)
        override fun avisar(texto: String) = g.avisar(texto)
        override fun volverAlMenu() = g.volverAlMenu()
        override fun progresoBlob(): ProgresoBlob? = this@ControlDescargas.progresoBlob()
        override fun cancelarBlob() = this@ControlDescargas.cancelarBlob()
    }

    private fun abrirCarpetaDescargas() {
        // Tu gestor de archivos, en la carpeta Descargas; si no está instalado, el gestor de descargas del sistema.
        if (GestorExterno.abrirDescargas(act)) return
        try {
            act.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
        } catch (e: Exception) {
            g.avisar("No se pudo abrir las descargas")
        }
    }

    // ---------------------------------------------------------------- aplicación web local: descargas blob:

    private val ejecutor: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val MAX_DATA = 20L * 1024 * 1024
    private var descargaBlob: EscritorDescarga? = null
    private var tokenBlob: String? = null
    @Volatile private var totalBlob: Long = 0L

    /** La descarga de aplicación web que hay ahora mismo, o null. */
    fun progresoBlob(): ProgresoBlob? {
        val e = descargaBlob ?: return null
        return ProgresoBlob(e.nombre, e.bytes, totalBlob)
    }

    /** Cancela la descarga de aplicación web en curso (se descarta lo escrito). */
    fun cancelarBlob() {
        if (descargaBlob != null || tokenBlob != null) abortarBlob("Descarga cancelada")
    }

    private val soportaPuente: Boolean by lazy {
        try { WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) } catch (e: Throwable) { false }
    }
    private val soportaInicio: Boolean by lazy {
        try { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) } catch (e: Throwable) { false }
    }

    /** Instala (antes de cargar nada) el script de blobs y el puente de descargas, ambos restringidos a los orígenes de aplicaciones web. */
    fun instalarPuente(w: WebView) {
        if (!soportaPuente || !soportaInicio) return
        try {
            WebViewCompat.addDocumentStartJavaScript(w, AppLocal.GUION_INICIO, setOf(AppLocal.REGLA_ORIGEN))
            WebViewCompat.addWebMessageListener(w, AppLocal.NOMBRE_PUENTE, setOf(AppLocal.REGLA_ORIGEN)) { _, mensaje, origen, _, respuesta ->
                alMensaje(origen, mensaje.data, respuesta)
            }
        } catch (e: Exception) {
            // Sin puente: la aplicación funciona igual, solo fallan las descargas blob:.
        }
    }

    /**
     * Descarga de una URL `data:` (p. ej. `<a download href="data:application/zip;base64,...">`): se decodifica aquí y se escribe en
     * Descargas con [EscritorDescarga], sin red. Respeta «Confirmar antes de descargar». Máximo 20 MB.
     */
    fun descargarData(url: String, disposicion: String?, mime: String?, privada: Boolean, nombreElegido: String? = null) {
        val coma = url.indexOf(',')
        if (!url.startsWith("data:", true) || coma < 0) {
            g.avisar("Este tipo de descarga no es compatible")
            return
        }
        val cabecera = url.substring(5, coma)
        val esBase64 = cabecera.endsWith(";base64", true)
        val tipo = cabecera.substringBefore(';').trim().lowercase().ifEmpty { null } ?: mime?.ifEmpty { null } ?: "application/octet-stream"
        val estimado = if (esBase64) (url.length - coma - 1L) * 3L / 4L else (url.length - coma - 1L)
        if (estimado > MAX_DATA) {
            g.avisar("El archivo es demasiado grande (máximo 20 MB)")
            return
        }
        val nombreBase = if (disposicion != null && disposicion.contains("filename", true)) URLUtil.guessFileName(url, disposicion, tipo) else "descarga"
        if (nombreElegido == null && ajustes.descargaConfirmar) {
            confirmarDescarga(act, paleta, privada, nombreBase, "este documento", tipo, estimado) { n ->
                descargarData(url, disposicion, mime, privada, n)
            }
            return
        }
        if (!g.permisoAlmacenamiento { descargarData(url, disposicion, mime, privada, nombreElegido) }) return
        val nombre = nombreElegido ?: nombreBase
        ejecutor.execute {
            var esc: EscritorDescarga? = null
            val ok = try {
                val carga = url.substring(coma + 1)
                val bytes = if (esBase64) {
                    android.util.Base64.decode(if (carga.contains('%')) Uri.decode(carga) else carga, android.util.Base64.DEFAULT)
                } else {
                    Uri.decode(carga).toByteArray(Charsets.UTF_8)
                }
                if (bytes.size > MAX_DATA) {
                    false
                } else {
                    val e = EscritorDescarga(act, nombre, tipo)
                    esc = e
                    if (!e.abrir()) {
                        false
                    } else {
                        e.escribir(bytes)
                        e.cerrar()
                    }
                }
            } catch (e: Exception) {
                esc?.abortar()
                false
            }
            act.runOnUiThread {
                val e = esc
                if (ok && e != null) {
                    if (!privada) registrarLocal(e, "Página del dispositivo")
                    avisoTerminada(e.nombre, e.ubicacion, e.mime)
                } else {
                    g.avisar("No se pudo guardar el archivo")
                }
            }
        }
    }

    // ---------------------------------------------------------------- páginas web normales: descargas blob: con confirmación (1.78.0)

    /** Descarga `blob:` anunciada por el script de una página (llega antes que el aviso del WebView); [proxy] responde a ese marco. */
    private class PendienteWeb(val url: String, val nombre: String, val origen: String, val proxy: androidx.webkit.JavaScriptReplyProxy, val ms: Long, val tamano: Long = 0L)

    private val pendientesWeb = ArrayList<PendienteWeb>()
    @Volatile private var blobWeb = false
    private var blobWebPrivada = false
    private var blobWebOrigen = ""

    /** Instala en una pestaña normal el script y el puente de descargas blob:; nada se guarda sin que el usuario lo confirme. */
    fun instalarPuenteWeb(w: WebView) {
        if (!soportaPuente || !soportaInicio) return
        try {
            WebViewCompat.addDocumentStartJavaScript(w, AppLocal.GUION_WEB, setOf("*"))
            WebViewCompat.addWebMessageListener(w, AppLocal.NOMBRE_PUENTE, setOf("*")) { _, mensaje, origen, _, respuesta ->
                alMensajeWeb(origen, mensaje.data, respuesta)
            }
        } catch (e: Exception) {
            // Sin puente: la web funciona igual, solo fallan las descargas blob:.
        }
    }

    private fun alMensajeWeb(origen: Uri, texto: String?, respuesta: androidx.webkit.JavaScriptReplyProxy) {
        val j = try { JSONObject(texto ?: return) } catch (e: Exception) { return }
        if (j.optString("a") == "pedir") {
            val u = j.optString("u")
            if (!u.startsWith("blob:") || u.length > 2000) return
            val ahora = android.os.SystemClock.uptimeMillis()
            pendientesWeb.removeAll { ahora - it.ms > 60000L || it.url == u }
            while (pendientesWeb.size >= 8) pendientesWeb.removeAt(0)
            val host = origen.host?.removePrefix("www.").orEmpty()
            val sitio = if (host.isNotEmpty()) host else "una página web"
            pendientesWeb.add(PendienteWeb(u, j.optString("n").take(200), sitio, respuesta, ahora, j.optLong("s", 0L).coerceAtLeast(0L)))
            return
        }
        alMensaje(origen, texto, respuesta)
    }

    /** Una página web normal pide guardar un `blob:`: se pregunta (nombre y origen) y solo entonces se pasa el archivo, con un token de un solo uso. */
    fun descargarBlobWeb(w: WebView, url: String, disposicion: String?, mime: String?, privada: Boolean, intento: Int = 0) {
        if (!soportaPuente) {
            g.avisar("Este WebView no admite estas descargas; actualiza Android System WebView")
            return
        }
        val ahora = android.os.SystemClock.uptimeMillis()
        pendientesWeb.removeAll { ahora - it.ms > 60000L }
        val pen = pendientesWeb.firstOrNull { it.url == url }
        if (pen == null) {
            // El aviso de la página puede llegar unos milisegundos después que el del WebView.
            if (intento < 4) w.postDelayed({ descargarBlobWeb(w, url, disposicion, mime, privada, intento + 1) }, 300L)
            else g.avisar("Este tipo de descarga no es compatible")
            return
        }
        if (tokenBlob != null || descargaBlob != null) {
            g.avisar("Ya hay una descarga en curso")
            return
        }
        val tipo = mime?.ifEmpty { null } ?: "application/octet-stream"
        val sugerido = if (pen.nombre.isNotEmpty()) pen.nombre
            else if (disposicion != null && disposicion.contains("filename", true)) URLUtil.guessFileName(url, disposicion, tipo)
            else "descarga"
        confirmarDescarga(act, paleta, privada, sugerido, pen.origen, tipo, if (pen.tamano > 0L) pen.tamano else -1L) { nombre ->
            if (tokenBlob != null || descargaBlob != null) {
                g.avisar("Ya hay una descarga en curso")
                return@confirmarDescarga
            }
            if (!g.permisoAlmacenamiento { descargarBlobWeb(w, url, disposicion, mime, privada) }) return@confirmarDescarga
            val token = java.util.UUID.randomUUID().toString()
            tokenBlob = token
            blobWeb = true
            blobWebPrivada = privada
            blobWebOrigen = pen.origen
            pendientesWeb.remove(pen)
            // Si el marco no empieza a mandar datos en 30 s, se olvida el intento.
            w.postDelayed({ if (tokenBlob == token && descargaBlob == null) { tokenBlob = null; blobWeb = false } }, 30000L)
            try {
                pen.proxy.postMessage(JSONObject().put("go", 1).put("t", token).put("u", url).put("n", nombre).toString())
            } catch (e: Exception) {
                tokenBlob = null
                blobWeb = false
                g.avisar("No se pudo iniciar la descarga")
            }
        }
    }

    fun descargarBlob(w: WebView, url: String, disposicion: String?, mime: String?) {
        if (!soportaPuente) {
            g.avisar("Este WebView no admite descargas de la aplicación; actualiza Android System WebView")
            return
        }
        if (tokenBlob != null || descargaBlob != null) {
            g.avisar("Ya hay una descarga en curso")
            return
        }
        if (!g.permisoAlmacenamiento { descargarBlob(w, url, disposicion, mime) }) return
        val token = java.util.UUID.randomUUID().toString()
        tokenBlob = token
        // Si la página no empieza a mandar datos en 30 s, se olvida el intento.
        w.postDelayed({ if (tokenBlob == token && descargaBlob == null) tokenBlob = null }, 30000)
        val nombre = if (disposicion != null && disposicion.contains("filename", true)) URLUtil.guessFileName(url, disposicion, mime) else ""
        w.evaluateJavascript(AppLocal.guionDescarga(token, url, nombre), null)
    }

    private fun abortarBlob(mensaje: String) {
        val esc = descargaBlob
        descargaBlob = null
        tokenBlob = null
        blobWeb = false
        if (esc != null) ejecutor.execute { esc.abortar() }
        g.avisar(mensaje)
    }

    /** Mensajes de la página durante una descarga blob: solo de un origen de aplicación web y solo con el token de la descarga en curso. */
    private fun alMensaje(origen: Uri, texto: String?, respuesta: androidx.webkit.JavaScriptReplyProxy) {
        // Aplicación web local: solo de su origen. Página web normal (1.78.0): vale el token de un solo uso, que solo conoce el marco al que se mandó.
        val esApp = origen.scheme == "https" && AppLocal.esHostApp(origen.host?.lowercase())
        if (!esApp && !blobWeb) return
        val j = try { JSONObject(texto ?: return) } catch (e: Exception) { return }
        val token = tokenBlob ?: return
        if (j.optString("t") != token) return
        when (j.optString("a")) {
            "ini" -> {
                if (descargaBlob != null) return
                val esc = EscritorDescarga(act, j.optString("n"), j.optString("m").ifEmpty { "application/octet-stream" })
                if (!esc.abrir()) {
                    abortarBlob("No se pudo crear el archivo en Descargas")
                    return
                }
                descargaBlob = esc
                totalBlob = j.optLong("s")
                respuesta.postMessage("ok")
            }
            "dat" -> {
                val esc = descargaBlob ?: return
                val datos = j.optString("d")
                ejecutor.execute {
                    val ok = try {
                        esc.escribir(android.util.Base64.decode(datos, android.util.Base64.DEFAULT))
                        true
                    } catch (e: Exception) {
                        false
                    }
                    act.runOnUiThread {
                        if (descargaBlob !== esc) return@runOnUiThread
                        if (ok) respuesta.postMessage("ok") else abortarBlob("No se pudo escribir el archivo")
                    }
                }
            }
            "fin" -> {
                val esc = descargaBlob ?: return
                val eraWeb = blobWeb
                val eraPrivada = blobWebPrivada
                val origenWeb = blobWebOrigen
                descargaBlob = null
                tokenBlob = null
                blobWeb = false
                ejecutor.execute {
                    val ok = esc.cerrar()
                    act.runOnUiThread {
                        if (ok && !(eraWeb && eraPrivada)) registrarLocal(esc, if (eraWeb) origenWeb else null)
                        if (ok) avisoTerminada(esc.nombre, esc.ubicacion, esc.mime) else g.avisar("No se pudo guardar el archivo")
                    }
                }
            }
            "err" -> abortarBlob("No se pudo leer el archivo de la página")
        }
    }

    /** Anota en la lista de Descargas un archivo guardado desde una aplicación web local. */
    private fun registrarLocal(esc: EscritorDescarga, origenFijo: String? = null) {
        if (!ajustes.descargaRecordar) return
        val app = g.appActual()
        val origen = origenFijo ?: ("Aplicación web" + (if (app != null && app.appNombre.isNotEmpty()) " · " + app.appNombre.take(30) else ""))
        val ahora = System.currentTimeMillis()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                // Android 10+: el archivo está en MediaStore; se guarda su dirección.
                ListaDescargas.agregar(RegistroDescarga(-ahora, esc.nombre, "", esc.mime, origen, ahora, "", true, esc.ubicacion, esc.bytes))
            } else {
                // Antes: se registra en el gestor de descargas del sistema para poder abrirlo y compartirlo con seguridad.
                val dm = act.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                @Suppress("DEPRECATION")
                val id = dm.addCompletedDownload(esc.nombre, esc.nombre, true, esc.mime, esc.ubicacion, esc.bytes, false)
                ListaDescargas.agregar(RegistroDescarga(id, esc.nombre, "", esc.mime, origen, ahora, ""))
            }
        } catch (e: Exception) {
            // Sin registro: el archivo está igualmente en Descargas.
        }
    }
}
