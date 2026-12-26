package com.optimo.navegador

import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient

/** Lo que el cliente web de las páginas necesita de MainActivity (navegación, bloqueo, descargas de medios, certificados, historial). */
interface AnfitrionWeb : ConAviso {
    fun paleta(): Paleta
    fun uaEscritorio(): String
    fun controlMedios(): ControlMedios
    fun anuncios(): MotorAnuncios
    fun httpPermitido(): MutableSet<String>
    fun esActual(p: Pestana): Boolean

    fun nuevaPestana(url: String)
    fun cargarUrl(p: Pestana, w: WebView, url: String, esEnlace: Boolean)
    fun vigilarEmergente(p: Pestana, uri: Uri): Boolean
    fun bloquearNavegacionAutomatica(p: Pestana, uri: Uri, request: WebResourceRequest): Boolean
    fun prepararNavegacion(p: Pestana, w: WebView, host: String)
    fun preguntarHttp(p: Pestana, w: WebView, url: String, motivo: String?, esEnlace: Boolean)
    fun abrirAspecto(pagina: String)
    fun abrirCentro()
    fun abrirAppInstalada(id: String)

    /** La página terminó de cargar (para mirar si se puede instalar como aplicación). */
    fun paginaLista(p: Pestana, w: WebView, url: String)

    fun abrirMarcadorLocal(url: String)

    fun bloqueoPausadoEn(url: String): Boolean
    fun hostDePagina(url: String): String
    fun solicitarRefrescoEscudo(p: Pestana)
    fun fijarUrl(p: Pestana, url: String?)
    fun actualizarUi()
    fun activar(p: Pestana)
    fun quitarVista(v: WebView)
    fun nuevoDialogo(): DialogoHoja

    fun detenerLecturaDe(p: Pestana)
    fun agenteAlEmpezar(w: WebView)
    fun silenciadorAlEmpezar(w: WebView, silenciada: Boolean)
    fun devAlNavegar(p: Pestana)
    fun devAlCargada(p: Pestana)
    fun agregarHistorial(titulo: String, url: String)

    /** Se tocó un enlace a un archivo .user.js: en vez de abrirlo como texto, se ofrece instalarlo. */
    fun ofrecerUserscript(p: Pestana, url: String) {}
}

/**
 * Cliente web de cada página: decide qué navegaciones se permiten (enlaces, medios, emergentes, esquemas), intercepta las peticiones
 * (aplicación web local, anuncios, detección de medios), sigue la carga, gestiona los errores de red y de certificado y recrea la
 * pestaña si el proceso de render muere.
 */
class ClienteWebPagina(private val p: Pestana, private val ajustes: Ajustes, private val g: AnfitrionWeb) : WebViewClient() {

    private var dialogoSsl = false

    companion object {
        /** Ancho de maquetación (px) que se fuerza en la versión de escritorio, como hace Chrome con «Sitio para ordenador». */
        private const val ANCHO_ESCRITORIO = 1280

        private const val JS_VISTA_ESCRITORIO =
            "(function(){var m=document.querySelectorAll('meta[name=\"viewport\"]');" +
                "if(!m.length){var x=document.createElement('meta');x.name='viewport';(document.head||document.documentElement).appendChild(x);m=[x];}" +
                "for(var i=0;i<m.length;i++)m[i].setAttribute('content','width=" + ANCHO_ESCRITORIO + "');})()"
    }

    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
        if (view == null || request == null) return false
        val uri = request.url
        val esquema = uri.scheme?.lowercase() ?: return false
        if (esquema == "http" || esquema == "https") {
            if (p.sinConexion) {
                // Visor sin red: un enlace tocado se abre de verdad en una pestaña normal.
                if (request.isForMainFrame && request.hasGesture()) g.nuevaPestana(uri.toString())
                return true
            }
            // Una página de internet no puede llevarte sola (script o redirección) a un equipo de tu red local: tocar tú un enlace sí vale,
            // y escribir la dirección tampoco pasa por aquí.
            if (request.isForMainFrame && ajustes.bloquearRedLocal && !p.appWeb && !p.sinConexion && p.url.startsWith("http") &&
                (!request.hasGesture() || request.isRedirect)
            ) {
                val destino = (uri.host ?: "").lowercase()
                if (Omnibox.esLocal(destino) && !Omnibox.esLocal(Omnibox.hostDe(p.url).lowercase())) {
                    g.avisar("Bloqueado: la página intentó llevarte a un equipo de tu red local")
                    return true
                }
            }
            // Enlace tocado a un userscript (.user.js): se ofrece instalarlo tras revisarlo.
            if (request.isForMainFrame && request.hasGesture() && !p.appWeb && (uri.path ?: "").lowercase().endsWith(".user.js")) {
                g.ofrecerUserscript(p, uri.toString())
                return true
            }
            // Enlace tocado a un vídeo/audio/torrent: según Ajustes se abre aquí, se pregunta o va a otra app.
            if (request.isForMainFrame && request.hasGesture() && ajustes.modoMedio != 1) {
                val u = uri.toString()
                // Mega: se pregunta salvo que ya estés navegando por Mega (ahí los enlaces son de su propia web).
                if (ReproductorExterno.esMedio(u, null) || (ReproductorExterno.esMega(u) && !ReproductorExterno.esHostMega(p.url))) {
                    // loadUrl no vuelve a pasar por aquí, así que «abrir en el navegador» no pregunta dos veces.
                    g.controlMedios().gestionar(u, null, p, view.settings.userAgentString, null, "Abrir en el navegador") {
                        view.post { g.cargarUrl(p, view, u, true) }
                    }
                    return true
                }
            }
            // Con proxy, una pestaña privada no se garantiza que lo use (perfil aislado): no se sigue navegando en ella.
            if (request.isForMainFrame && p.privada && Anonimato.configurado && !ajustes.anonPrivadasProxy) {
                g.avisar("Con proxy activo las pestañas privadas no navegan (no se garantiza que usen el proxy)")
                return true
            }
            // Direcciones .onion: solo con Tor activo; sin él no se resuelve el nombre en ningún sitio (ni siquiera en el DNS local).
            if (request.isForMainFrame && Anonimato.esOnion(uri.host ?: "") && !Anonimato.tor) {
                g.avisar("Las direcciones .onion necesitan Tor: activa «Proxy o Tor» (Tor con SOCKS) en el escudo")
                return true
            }
            // Enlaces limpios (1.90.0): sin utm_*, fbclid, gclid… La dirección ya limpia no vuelve a cambiar, así que no hay bucle.
            if (request.isForMainFrame && ajustes.anonLimpiarUrl && !p.appWeb && !p.sinConexion) {
                val limpia = Anonimato.limpiarUrl(uri.toString())
                if (limpia != null) {
                    view.post { g.cargarUrl(p, view, limpia, true) }
                    return true
                }
            }
            if (request.isForMainFrame) {
                if (p.esEmergente && !p.libre) {
                    if (g.vigilarEmergente(p, uri)) return true
                } else if (!p.esEmergente && g.bloquearNavegacionAutomatica(p, uri, request)) {
                    return true
                }
            }
            val host = (uri.host ?: "").lowercase()
            // YouTube tocado o buscado desde otra página: lo carga cargarUrl, que estrena WebView (ver cargarEnWebLimpia).
            if (request.isForMainFrame && request.hasGesture() && request.method == "GET" && !p.esEmergente && !p.appWeb &&
                (host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be")
            ) {
                val anterior = Omnibox.hostDe(view.url ?: "").lowercase()
                if (!(anterior == "youtube.com" || anterior.endsWith(".youtube.com"))) {
                    view.post { g.cargarUrl(p, view, uri.toString(), true) }
                    return true
                }
            }
            if (request.isForMainFrame) g.prepararNavegacion(p, view, host)
            if (esquema == "http" && request.isForMainFrame &&
                !g.httpPermitido().contains(host) && !Omnibox.esLocal(host)
            ) {
                g.cargarUrl(p, view, uri.toString(), true)
                return true
            }
            return false
        }
        if (esquema == "optimo") {
            if (uri.toString() == Paginas.URL_PERSONALIZAR) g.abrirAspecto(PanelAspecto.INICIO)
            else if (uri.toString() == Paginas.URL_PROTECCION) g.abrirCentro()
            else if (p.inicio && uri.host == "app" && request.hasGesture()) g.abrirAppInstalada(uri.lastPathSegment ?: "")
            else if (p.inicio && uri.host == "local" && request.hasGesture()) g.abrirMarcadorLocal(uri.toString())
            return true
        }
        // data: y javascript: como página principal solo si los tocas tú (una web no puede llevarte sola a un data:text/html falso).
        if ((esquema == "data" || esquema == "javascript") && request.isForMainFrame && !request.hasGesture() && !p.sinConexion && !p.appWeb) return true
        if (esquema == "about" || esquema == "blob" || esquema == "data" || esquema == "javascript") return false
        if (esquema == "file" || esquema == "content") return true
        if (esquema == "magnet") {
            if (request.hasGesture()) g.controlMedios().gestionar(uri.toString(), null, p, null, null, null, null)
            return true
        }
        if (request.hasGesture()) g.controlMedios().abrirExterno(uri.toString())
        return true
    }

    override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
        // Visor de PDFs y textos (VisorArchivos): su dirección falsa se responde desde aquí.
        if (request != null && request.url.host == VisorArchivos.HOST) return VisorArchivos.responder(request.url)
        // Aplicación web local: el archivo se sirve solo a la pestaña que lo abrió y solo para su propio origen.
        if (request != null && p.appWeb && request.url.host == p.appHost) return AppLocal.respuesta(request.url)
        // Una web de internet no puede pedir cosas a tu red local (router, NAS, localhost) desde dentro de la página; navegar tú a ellas sí.
        if (request != null && !request.isForMainFrame && ajustes.bloquearRedLocal && !p.appWeb && !p.sinConexion && p.url.startsWith("http")) {
            val destino = (request.url.host ?: "").lowercase()
            if ((Omnibox.esLocal(destino) || destino == "0.0.0.0") && !Omnibox.esLocal(Omnibox.hostDe(p.url).lowercase())) {
                return WebResourceResponse("text/plain", "utf-8", 403, "Bloqueado", emptyMap<String, String>(), java.io.ByteArrayInputStream(ByteArray(0)))
            }
        }
        if (request != null && request.isForMainFrame && p.esEmergente && !p.libre && g.vigilarEmergente(p, request.url)) {
            // Emergente de anuncios: no llega a salir la petición.
            return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
        }
        if (request != null) {
            val u = request.url.toString()
            if (ReproductorExterno.esMedio(u, null) && !ReproductorExterno.esMagnet(u) && ReproductorExterno.esDetectable(u)) {
                // Un manifiesto (m3u8/mpd) manda sobre un mp4 suelto (suelen ser anuncios o miniaturas).
                val previo = p.medioDetectado
                if (previo == null || !ReproductorExterno.esManifiesto(previo) || ReproductorExterno.esManifiesto(u)) {
                    p.medioDetectado = u
                }
            }
        }
        // Reglas «Bloquear URL» del usuario: valen aunque el bloqueo de anuncios esté desactivado (no con «Ver sin protección»).
        if (request != null && !request.isForMainFrame && ReglasUsuario.listaUrls().isNotEmpty() && !g.bloqueoPausadoEn(p.url)) {
            val paginaHost = g.hostDePagina(p.url)
            if (ReglasUsuario.urlBloqueada(paginaHost, request.url.toString())) {
                p.bloqueados.incrementAndGet()
                p.dev.bloqueo(request.url.toString(), request.method ?: "GET")
                if (!p.privada) EstadisticasBloqueo.registrar(EstadisticasBloqueo.ANUNCIO, ReglasUsuario.clave(paginaHost), request.url.host)
                g.solicitarRefrescoEscudo(p)
                return g.anuncios().respuestaUrlBloqueada(request)
            }
        }
        if (request != null && ajustes.bloquearAnuncios && !request.isForMainFrame && !g.bloqueoPausadoEn(p.url)) {
            var categoria = EstadisticasBloqueo.ANUNCIO
            val paginaHost = g.hostDePagina(p.url)
            val respuesta = g.anuncios().interceptar(request, paginaHost) { c -> categoria = c }
            if (respuesta != null) {
                p.bloqueados.incrementAndGet()
                p.dev.bloqueo(request.url.toString(), request.method ?: "GET")
                if (!p.privada) EstadisticasBloqueo.registrar(categoria, ReglasUsuario.clave(paginaHost), request.url.host)
                g.solicitarRefrescoEscudo(p)
                return respuesta
            }
        }
        return null
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        if (p.lectura) {
            p.lectura = false
            g.detenerLecturaDe(p)
        }
        if (view != null && !p.appWeb) g.anuncios().alEmpezar(view, url)
        if (view != null) g.agenteAlEmpezar(view)
        if (view != null) g.silenciadorAlEmpezar(view, p.silenciada)
        p.dev.limpiar()
        g.devAlNavegar(p)
        p.progreso = 0
        p.bloqueados.set(0)
        p.emergentesBloqueados.set(0)
        p.medioDetectado = null
        g.fijarUrl(p, url)
        if (view != null && !p.inicio) view.setBackgroundColor(g.paleta().fondo)
        if (g.esActual(p)) g.actualizarUi()
    }

    /** En escritorio se fuerza el ancho de maquetación en cuanto la página se ve (el WebView, a diferencia de Chrome, respeta el `viewport` de la web). */
    override fun onPageCommitVisible(view: WebView?, url: String?) {
        super.onPageCommitVisible(view, url)
        if (view != null && !p.lectura && url != null && url.startsWith("http") && view.settings.userAgentString == g.uaEscritorio()) {
            view.evaluateJavascript(JS_VISTA_ESCRITORIO, null)
        }
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        p.progreso = 100
        g.devAlCargada(p)
        p.mejoradoDesde = null
        g.fijarUrl(p, url)
        val titulo = view?.title ?: ""
        if (titulo.isNotEmpty() && !p.inicio) p.titulo = titulo
        if (ajustes.guardarHistorial && !p.privada && !p.inicio && !p.appWeb && url != null && !VisorArchivos.esVisor(url) && titulo != Paginas.TITULO_ERROR &&
            (url.startsWith("http://") || url.startsWith("https://"))
        ) {
            val limpia = Omnibox.sinCredenciales(url)
            g.agregarHistorial(if (titulo.isNotEmpty()) titulo else limpia, limpia)
        }
        if (g.esActual(p)) g.actualizarUi()
        if (view != null && url != null) g.paginaLista(p, view, url)
    }

    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
        super.doUpdateVisitedHistory(view, url, isReload)
        g.fijarUrl(p, url)
        if (g.esActual(p)) g.actualizarUi()
    }

    override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
        super.onReceivedHttpError(view, request, errorResponse)
        if (request != null && errorResponse != null) {
            p.dev.errorHttp(request.url.toString(), request.method ?: "GET", errorResponse.statusCode, errorResponse.reasonPhrase ?: "")
        }
    }

    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
        super.onReceivedError(view, request, error)
        if (request != null && !request.isForMainFrame) {
            p.dev.errorHttp(request.url.toString(), request.method ?: "GET", 0, error?.description?.toString() ?: "Error de red")
        }
        if (view == null || request == null || !request.isForMainFrame) return
        val fallida = request.url.toString()
        val descripcion = error?.description?.toString() ?: "Error de red"
        if (descripcion.contains("ERR_ABORTED")) return
        val original = p.mejoradoDesde
        if (original != null && fallida.startsWith("https://") &&
            Omnibox.hostDe(original).equals(request.url.host ?: "", ignoreCase = true) &&
            !descripcion.contains("ERR_CERT") && !descripcion.contains("ERR_SSL")
        ) {
            // El sitio no responde por https: se ofrece http, pero solo si la persona lo confirma.
            p.mejoradoDesde = null
            g.preguntarHttp(p, view, original, descripcion, false)
            return
        }
        view.loadDataWithBaseURL(
            fallida,
            Paginas.error(g.paleta().colores, fallida, descripcion),
            "text/html",
            "utf-8",
            fallida
        )
    }

    override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
        if (handler == null) return
        val urlError = error?.url ?: ""
        val host = Omnibox.hostDe(urlError).lowercase()
        // Si ya se está mostrando la página de error, un fallo de certificado es de un recurso suelto (p. ej. el favicon, que se pide con la
        // dirección base de la web real): no es la página principal y no debe volver a cargar la página de error (bucle).
        val mostrandoError = view?.title == Paginas.TITULO_ERROR
        val esPrincipal = !mostrandoError && host.isNotEmpty() && host == Omnibox.hostDe(p.url).lowercase()
        val motivos = if (error != null) Certificados.motivos(error) else Certificados.OTRO
        val motivo = Certificados.frase(motivos)
        // Un fallo de certificado jamás debe acabar degradado a http.
        if (esPrincipal) p.mejoradoDesde = null

        // Internet: nunca se continúa con un certificado inválido (sin excepción ni botón para saltarlo).
        if (!Omnibox.esLocal(host)) {
            handler.cancel()
            if (esPrincipal && view != null) {
                view.post {
                    view.loadDataWithBaseURL(
                        urlError,
                        Paginas.error(g.paleta().colores, urlError, motivo + " La conexión se ha bloqueado por seguridad."),
                        "text/html",
                        "utf-8",
                        urlError
                    )
                }
            }
            return
        }

        // Red local (router, NAS...): solo la página principal y tras confirmar. La autorización queda atada al sitio, a la huella
        // SHA-256 del certificado exacto y a los motivos del fallo: otro certificado, o un fallo nuevo, vuelven a preguntar.
        val sitio = ExcepcionesSsl.clave(urlError)
        val huella = Certificados.huella(error?.certificate)
        if (huella != null && ExcepcionesSsl.permite(sitio, huella, motivos, p.privada)) {
            handler.proceed()
            return
        }
        if (!esPrincipal) {
            handler.cancel()
            return
        }
        if (huella == null) {
            // Sin huella no se puede atar la autorización a un certificado concreto: no se ofrece continuar.
            handler.cancel()
            if (view != null) {
                view.post {
                    view.loadDataWithBaseURL(
                        urlError,
                        Paginas.error(g.paleta().colores, urlError, motivo + " No se ha podido identificar el certificado, así que no se puede autorizar."),
                        "text/html",
                        "utf-8",
                        urlError
                    )
                }
            }
            return
        }
        // Si ya hay un aviso de certificado abierto en esta pestaña, los errores que lleguen mientras tanto se cancelan sin apilar avisos.
        if (dialogoSsl) {
            handler.cancel()
            return
        }
        val cambiado = ExcepcionesSsl.hayOtraHuella(sitio, huella, p.privada)
        val ahora = System.currentTimeMillis()
        val duracion = Certificados.duracionRecordar(motivos)
        val sb = StringBuilder()
        if (cambiado) {
            sb.append("⚠ El certificado de este equipo es distinto del que autorizaste antes. Puede ser otro dispositivo haciéndose pasar por él.\n\n")
        }
        sb.append(sitio.substringBeforeLast(':')).append("\n\n")
        sb.append(Certificados.explicacion(motivos)).append("\n\n")
        sb.append("Huella SHA-256:\n").append(huella).append("\n\n")
        sb.append("Es un equipo de tu red local. Continúa solo si reconoces esta huella.")
        val dialogo = g.nuevoDialogo()
            .setTitle("Certificado no válido")
            .setMessage(sb.toString())
            .setPositiveButton("Volver") { _, _ -> dialogoSsl = false; handler.cancel() }
            .setNegativeButton("Solo esta sesión") { _, _ ->
                dialogoSsl = false
                ExcepcionesSsl.anadir(ExcepcionSsl(sitio, huella, motivos, ahora, 0L, p.privada))
                handler.proceed()
            }
            .setOnCancelListener { dialogoSsl = false; handler.cancel() }
        dialogoSsl = true
        if (!p.privada) {
            dialogo.setNeutralButton("Recordar " + Certificados.etiquetaDuracion(duracion)) { _, _ ->
                dialogoSsl = false
                ExcepcionesSsl.anadir(ExcepcionSsl(sitio, huella, motivos, ahora, ahora + duracion, false))
                handler.proceed()
            }
        }
        dialogo.show()
    }

    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
        // El proceso de render murio: se destruye el WebView y se recrea al reactivar la pestaña.
        if (view == null || view !== p.web) return true
        val url = p.url
        g.quitarVista(view)
        view.destroy()
        p.web = null
        p.cargada = false
        p.pendiente = if (url.isEmpty()) null else url
        p.inicio = url.isEmpty()
        p.progreso = 100
        Handler(Looper.getMainLooper()).post {
            if (g.esActual(p)) g.activar(p)
        }
        return true
    }
}
