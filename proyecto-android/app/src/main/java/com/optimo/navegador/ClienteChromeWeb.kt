package com.optimo.navegador

import android.Manifest
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView

/** Lo que el cliente de Chrome de las páginas necesita de MainActivity. */
interface AnfitrionChrome : ConAviso {
    fun mensajeLectura(p: Pestana, texto: String)

    /** True si el mensaje de la consola es del agente de desarrollo (ya lo recoge él: no se duplica). */
    fun esMensajeDelAgente(msg: String): Boolean
    fun progresoCambiado(p: Pestana)
    fun contarEmergente(p: Pestana)

    /** Crea la pestaña de una ventana emergente abierta desde [p]; null si no se pudo. */
    fun crearPestanaEmergente(p: Pestana, libre: Boolean): Pestana?
    fun mostrarEmergenteTras(nueva: Pestana, ms: Long)
    fun webDe(p: Pestana): WebView
    fun cerrarSiExiste(p: Pestana)

    /** Abre el selector de archivos del sistema; false si no se pudo. */
    fun elegirArchivos(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean
    fun tienePermiso(permiso: String): Boolean
    fun pedirPermisosWeb(request: PermissionRequest, recursos: Array<String>, faltan: List<String>)
    fun pedirUbicacion(callback: GeolocationPermissions.Callback, origen: String)
    fun nuevoDialogo(): DialogoHoja
    fun elegirDuracionPermiso(sitio: String, tipos: List<String>, conceder: () -> Unit, denegar: () -> Unit)
    fun mostrarVistaCompleta(view: View, callback: WebChromeClient.CustomViewCallback?)
    fun ocultarVistaCompleta()
}

/**
 * Cliente de Chrome de cada página: consola, progreso, título, ventanas emergentes (con los límites y modos de bloqueo), selector
 * de archivos, permisos de cámara, micrófono y ubicación (preguntando o recordando) y vídeo a pantalla completa.
 */
class ClienteChromeWeb(private val p: Pestana, private val ajustes: Ajustes, private val g: AnfitrionChrome) : WebChromeClient() {

        override fun onConsoleMessage(m: ConsoleMessage?): Boolean {
            if (m == null) return false
            val msg = m.message() ?: return false
            // Con el agente de desarrollo activo, console.log reenvía cada mensaje con una marca delante («\u2063clave\u2063texto»):
            // sin quitarla, los mensajes de la vista de lectura (voz, cerrar, preferencias) no se reconocían.
            var directo = msg
            if (directo.startsWith("\u2063")) {
                val fin = directo.indexOf('\u2063', 1)
                if (fin > 0) directo = directo.substring(fin + 1)
            }
            if (directo.startsWith("optimo-lectura:")) {
                g.mensajeLectura(p, directo.substring(15))
                return true
            }
            // Lo que ya tiene el agente (marcado con el valor aleatorio) no se duplica.
            if (g.esMensajeDelAgente(msg)) return false
            val nivel = when (m.messageLevel()) {
                ConsoleMessage.MessageLevel.ERROR -> "error"
                ConsoleMessage.MessageLevel.WARNING -> "warn"
                ConsoleMessage.MessageLevel.DEBUG -> "debug"
                ConsoleMessage.MessageLevel.TIP -> "info"
                else -> "log"
            }
            val src = m.sourceId() ?: ""
            val origen = if (src.isEmpty()) null else src + ":" + m.lineNumber()
            p.dev.consola(nivel, msg, origen)
            return false
        }

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            p.progreso = newProgress
            g.progresoCambiado(p)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (!title.isNullOrEmpty() && !p.inicio) p.titulo = title
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            if (resultMsg == null) return false
            if (!isUserGesture) {
                // Una página que abre pestañas sin que toques nada: siempre bloqueado.
                g.contarEmergente(p)
                return false
            }
            val modoEm = ajustes.emergentesEfectivo(Omnibox.hostDe(p.url))
            val libre = modoEm == 2
            var enlace: String? = null
            if (!libre) {
                val ahora = android.os.SystemClock.uptimeMillis()
                // Límite: una emergente por toque y como mucho una cada 4 s (las ráfagas de 3 o 4 pestañas son anuncios).
                if ((p.toqueMs != 0L && p.emergenteDelToque == p.toqueMs) || ahora - p.ultimoEmergenteMs < 4000L) {
                    g.contarEmergente(p)
                    g.avisar("Pestaña emergente bloqueada")
                    return false
                }
                if (modoEm == 1) {
                    // Estricto: tiene que ser un enlace que has tocado de verdad.
                    val r = view?.hitTestResult
                    val tipo = r?.type
                    if (tipo != WebView.HitTestResult.SRC_ANCHOR_TYPE && tipo != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) {
                        g.contarEmergente(p)
                        g.avisar("Pestaña emergente bloqueada")
                        return false
                    }
                    if (tipo == WebView.HitTestResult.SRC_ANCHOR_TYPE) enlace = Omnibox.hostDe(r?.extra ?: "").lowercase().ifEmpty { null }
                }
                p.emergenteDelToque = p.toqueMs
                p.ultimoEmergenteMs = ahora
            }
            // Si no es de confianza, la pestaña nace oculta hasta ver su primera dirección (si es de anuncios se cierra sin parpadeos).
            val nueva = g.crearPestanaEmergente(p, libre) ?: return false
            nueva.esEmergente = true
            nueva.abiertaPor = p
            nueva.libre = libre
            nueva.nacidoMs = android.os.SystemClock.uptimeMillis()
            nueva.enlaceEsperado = enlace
            if (!libre) {
                nueva.oculta = true
                g.mostrarEmergenteTras(nueva, 1500L)
            }
            val transporte = resultMsg.obj as WebView.WebViewTransport
            transporte.webView = g.webDe(nueva)
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView?) {
            g.cerrarSiExiste(p)
        }

        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean {
            if (filePathCallback == null || fileChooserParams == null) return false
            return g.elegirArchivos(filePathCallback, fileChooserParams)
        }

        override fun onPermissionRequest(request: PermissionRequest?) {
            if (request == null) return
            val soportados = ArrayList<String>()
            val permisosAndroid = ArrayList<String>()
            val etiquetas = ArrayList<String>()
            val tipos = ArrayList<String>()
            for (r in request.resources) {
                if (r == PermissionRequest.RESOURCE_VIDEO_CAPTURE) {
                    soportados.add(r)
                    permisosAndroid.add(Manifest.permission.CAMERA)
                    etiquetas.add("la cámara")
                    tipos.add("camara")
                } else if (r == PermissionRequest.RESOURCE_AUDIO_CAPTURE) {
                    soportados.add(r)
                    permisosAndroid.add(Manifest.permission.RECORD_AUDIO)
                    etiquetas.add("el micrófono")
                    tipos.add("microfono")
                }
            }
            if (soportados.isEmpty()) {
                request.deny()
                return
            }
            val origen = ajustes.claveOrigen(request.origin.toString())
            val nombreOrigen = origen.ifEmpty { request.origin.host ?: "" }
            val recursos = soportados.toTypedArray()
            val conceder: () -> Unit = {
                val faltan = ArrayList<String>()
                for (perm in permisosAndroid) {
                    if (!g.tienePermiso(perm)) faltan.add(perm)
                }
                if (faltan.isEmpty()) {
                    request.grant(recursos)
                } else {
                    g.pedirPermisosWeb(request, recursos, faltan)
                }
            }
            // Permiso que dejaste concedido «siempre» a este sitio (nunca en pestañas privadas).
            if (!p.privada && tipos.all { t -> ajustes.permisoRecordado(origen, t) }) {
                conceder()
                return
            }
            val b = g.nuevoDialogo()
                .setTitle("Permiso del sitio")
                .setMessage(nombreOrigen + " quiere usar " + etiquetas.joinToString(" y ") + ".")
                .setPositiveButton("Permitir") { _, _ -> conceder() }
            if (!p.privada && origen.isNotEmpty()) {
                b.setNeutralButton("Recordar…") { _, _ ->
                    g.elegirDuracionPermiso(origen, tipos, conceder) { request.deny() }
                }
            }
            b.setNegativeButton("Denegar") { _, _ -> request.deny() }
                .setOnCancelListener { request.deny() }
                .show()
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String?,
            callback: GeolocationPermissions.Callback?
        ) {
            if (origin == null || callback == null) return
            val sitio = ajustes.claveOrigen(origin)
            val nombreSitio = sitio.ifEmpty { Omnibox.hostDe(origin) }
            val conceder: () -> Unit = {
                if (g.tienePermiso(Manifest.permission.ACCESS_FINE_LOCATION)) {
                    callback.invoke(origin, true, false)
                } else {
                    g.pedirUbicacion(callback, origin)
                }
            }
            if (!p.privada && ajustes.permisoRecordado(sitio, "ubicacion")) {
                conceder()
                return
            }
            val b = g.nuevoDialogo()
                .setTitle("Ubicación")
                .setMessage(nombreSitio + " quiere conocer tu ubicación.")
                .setPositiveButton("Permitir") { _, _ -> conceder() }
            if (!p.privada && sitio.isNotEmpty()) {
                b.setNeutralButton("Recordar…") { _, _ ->
                    g.elegirDuracionPermiso(sitio, listOf("ubicacion"), conceder) { callback.invoke(origin, false, false) }
                }
            }
            b.setNegativeButton("Denegar") { _, _ -> callback.invoke(origin, false, false) }
                .setOnCancelListener { callback.invoke(origin, false, false) }
                .show()
        }

        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            if (view == null) return
            g.mostrarVistaCompleta(view, callback)
        }

        override fun onHideCustomView() {
            g.ocultarVistaCompleta()
        }
    }
