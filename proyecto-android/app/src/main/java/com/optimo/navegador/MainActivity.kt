package com.optimo.navegador

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Optimo: navegador sobre el WebView del sistema. Pestañas (normales y privadas), omnibox con
 * busqueda, marcadores, historial, descargas, buscar en la pagina, bloqueo basico de anuncios,
 * HTTPS primero, modo escritorio, permisos de camara/microfono/ubicacion y pantalla completa.
 * Sin dependencias externas: todo con APIs del sistema.
 */
class MainActivity : Activity() {

    companion object {
        /** Máximo de pestañas que «Mantener activa» deja vivas a la vez (cada una gasta batería, datos y memoria). */
        private const val MAX_ACTIVAS = 3
        private const val REQ_ARCHIVO = 101
        private const val REQ_PERMISOS_WEB = 102
        private const val REQ_UBICACION = 103
        private const val REQ_ALMACENAMIENTO = 104
        private const val REQ_NOTIFICACIONES = 105
        private const val REQ_EXPORTAR_ENLACES = 108
        private const val REQ_EXPORTAR_SCRIPT = 112
        private const val MAX_PESTANAS = 20
        private const val MAX_CERRADAS = 10
        private val NOMBRES_AUDIO_PESTANAS = listOf("preguntar", "seguir sonando", "pausar")
        private val NOMBRES_AHORRO = listOf("desactivado", "siempre", "solo con datos móviles")
        private val NOMBRES_OSCURO_SITIO = listOf("según ajustes", "siempre", "nunca", "claro")
        private val NOMBRES_EMERGENTES_SITIO = listOf("según ajustes", "recomendado", "estricto", "permitir todas")
        private val NOMBRES_COOKIES_SITIO = listOf("según ajustes", "permitir", "bloquear")
        private val NOMBRES_IMAGENES_SITIO = listOf("según ajustes", "cargar siempre", "sin imágenes")

        /** Cuenta lo guardado por la página; IndexedDB y Cache Storage rellenan su cifra al resolverse. Formato: ls,ss,idb,cache (-1 = no disponible). */
        private const val JS_ALMACEN_CONTAR =
            "(function(){try{var o=[0,0,-1,-1];" +
                "try{o[0]=localStorage.length}catch(e){}try{o[1]=sessionStorage.length}catch(e){}" +
                "function g(){window.__optAlm=o.join(',')}g();" +
                "try{if(window.indexedDB&&indexedDB.databases)indexedDB.databases().then(function(l){o[2]=l.length;g()}).catch(function(){})}catch(e){}" +
                "try{if(window.caches)caches.keys().then(function(l){o[3]=l.length;g()}).catch(function(){})}catch(e){}" +
                "}catch(e){}})()"
        private const val JS_ALMACEN_LEER =
            "(function(){var v=window.__optAlm;try{delete window.__optAlm}catch(e){}return v||null})()"

        /** Instantánea del DOM ya renderizado (para guardar la página); null si supera el máximo. */
        private const val JS_DOM_INSTANTANEA =
            "(function(){try{var h='<!doctype html>'+document.documentElement.outerHTML;return h.length>3000000?null:h}catch(e){return null}})()"

        /** 1 si algún vídeo o audio de la página suena de verdad (no en silencio). */
        private const val JS_SUENA =
            "(function(){try{if(window.__optimoMudo)return 0;if(window.__optimoSuena)return window.__optimoSuena();" +
                "var v=document.querySelectorAll('video,audio');for(var i=0;i<v.length;i++){var e=v[i];" +
                "if(!e.paused&&!e.ended&&e.readyState>2&&!e.muted&&e.volume>0)return 1;}}catch(x){}return 0;})()"

        /**
         * Antes de suspender una pestaña: 0 = se puede; 1 = suena; 2 = hay texto escrito sin enviar (formularios, campos editables);
         * 3 = un vídeo largo empezado (su posición no se conserva).
         */
        private const val JS_PUEDE_SUSPENDER =
            "(function(){try{if(!window.__optimoMudo){if(window.__optimoSuena&&window.__optimoSuena())return 1;" +
                "var v=document.querySelectorAll('video,audio');for(var i=0;i<v.length;i++){var e=v[i];" +
                "if(!e.paused&&!e.ended&&e.readyState>2&&!e.muted&&e.volume>0)return 1;" +
                "if(e.currentTime>5&&!e.ended&&isFinite(e.duration)&&e.duration>120)return 3;}}" +
                "var c=document.querySelectorAll('input:not([type=hidden]):not([type=submit]):not([type=button]),textarea');" +
                "for(var j=0;j<c.length;j++){var x=c[j];if(x.type==='checkbox'||x.type==='radio'){if(x.checked!==x.defaultChecked)return 2;}" +
                "else if(x.value!==x.defaultValue)return 2;}" +
                "var ce=document.querySelectorAll('[contenteditable]');for(var k=0;k<ce.length;k++){" +
                "if(ce[k].isContentEditable&&(ce[k].textContent||'').trim().length>0)return 2;}}catch(x){}return 0;})()"

        /** Título, artista e imagen de lo que suena: mediaSession de la página, o og:image / póster como respaldo. */
        private const val JS_META =
            "(function(){try{var r={t:'',a:'',i:'',j:'',p:-1,d:-1};var m=navigator.mediaSession&&navigator.mediaSessio" +
                "n.metadata;if(m){r.t=m.title||'';r.a=m.artist||'';var al=m.artwork||[],best='',bw=-1,small='',sw=1e9;for(" +
                "var k=0;k<al.length;k++){var src=al[k].src;if(!src)continue;var s=parseInt((al[k].sizes||'0').split('x')[" +
                "0],10)||0;if(s<=640&&s>=bw){best=src;bw=s;}if(s<sw){small=src;sw=s;}}r.i=best||small;}var id='';try{var h" +
                "=location.hostname,q=null;if(/(^|[.])(youtube[.]com|youtube-nocookie[.]com)$/.test(h)){q=/[?&]v=([A-Za-z0" +
                "-9_-]{11})/.exec(location.search)||/^[/](shorts|embed|live)[/]([A-Za-z0-9_-]{11})/.exec(location.pathname" +
                ");if(q)q=[0,q[q.length-1]];}else if(/(^|[.])youtu[.]be$/.test(h)){q=/^[/]([A-Za-z0-9_-]{11})/.exec(locati" +
                "on.pathname);}if(q)id=q[1];}catch(x){}if(id){r.j='https://i.ytimg.com/vi/'+id+'/hqdefault.jpg';if(!r.i)r." +
                "i='https://i.ytimg.com/vi/'+id+'/maxresdefault.jpg';}if(!r.i){var vp=document.querySelector('video[poster" +
                "]');if(vp)r.i=vp.poster||'';}if(!r.i&&!id){var og=document.querySelector('meta[property=\"og:image\"]');if(" +
                "og)r.i=og.content||'';}if(r.i){try{r.i=new URL(r.i,location.href).href;}catch(x){}}if(!r.t)r.t=(document." +
                "title||'').replace(/^[(][0-9]+[)] */,'').replace(/ +- +YouTube( Music)?$/,'');var vv=document.querySelect" +
                "orAll('video,audio'),v=null;for(var n=0;n<vv.length;n++){if(!vv[n].paused&&vv[n].readyState>1){v=vv[n];br" +
                "eak;}}if(!v&&vv.length)v=vv[0];if(v){r.p=Math.round((v.currentTime||0)*1000);r.d=isFinite(v.duration)?Mat" +
                "h.round(v.duration*1000):-1;}return JSON.stringify(r);}catch(e){return '';}})()"

        /** Perfil de WebView (cookies, almacenamiento, caché) exclusivo de las pestañas privadas. */
        private const val PERFIL_PRIVADO = "optimo_privado"
    }

    private lateinit var paleta: Paleta
    private val correo by lazy { PanelCorreo(this, { paleta }, { actual?.web }, { actual?.privada == true }) }
    private lateinit var ajustes: Ajustes
    private lateinit var anuncios: MotorAnuncios
    private lateinit var anonimato: Anonimato
    private lateinit var silenciador: Silenciador
    private val manejadorPrincipal = Handler(Looper.getMainLooper())
    private lateinit var agenteDev: AgenteDev
    private lateinit var herramientas: PanelDev
    private lateinit var marcadores: Marcadores
    private lateinit var historial: ListaPersistente
    private lateinit var uaEscritorio: String

    private val pestanas = ArrayList<Pestana>()
    private var actual: Pestana? = null
    private var siguienteId = 1

    /** Hosts a los que el usuario confirmó entrar por http (solo hasta cerrar la app). */
    private val httpPermitido = HashSet<String>()

    /** El WebView del sistema admite perfiles separados (necesario para aislar las pestañas privadas). */
    private val perfilesOk: Boolean by lazy {
        try { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) } catch (e: Throwable) { false }
    }

    // Vistas
    private lateinit var principal: LinearLayout
    private lateinit var pantallaCompleta: FrameLayout
    private lateinit var contenedor: FrameLayout
    private lateinit var raizVista: FrameLayout
    private lateinit var candado: TextView
    private lateinit var omnibox: EditText
    private lateinit var progreso: ProgressBar
    private lateinit var barraBuscar: LinearLayout
    private lateinit var campoBuscar: EditText
    private lateinit var contadorBuscar: TextView
    private lateinit var btnAtras: TextView
    private lateinit var btnAdelante: TextView
    private lateinit var btnRecargar: TextView
    private lateinit var btnMarcador: TextView
    private lateinit var btnPestanas: TextView
    private lateinit var btnAltavoz: TextView
    private lateinit var btnEscudo: android.widget.FrameLayout
    private lateinit var escudoIcono: VistaEscudo
    private lateinit var escudoNum: TextView
    private lateinit var envPestanas: View
    private lateinit var btnMenu: TextView
    private lateinit var cajaOmnibox: android.widget.FrameLayout
    private val escudoPendiente = java.util.concurrent.atomic.AtomicBoolean(false)
    private lateinit var barraSuperior: LinearLayout
    private lateinit var borrarTexto: TextView
    private lateinit var avisoPwa: AvisoPwa
    private lateinit var barraInferior: LinearLayout
    private lateinit var asaSup: AsaBarra
    private lateinit var asaInf: AsaBarra
    private var barraSupPlegada = false
    private var barraInfPlegada = false

    // Modo «página completa»: oculta barras de Optimo y del sistema; se sale con doble pulsación de atrás.
    private var paginaCompleta = false
    private var ultimoAtras = 0L

    // Estado de peticiones pendientes
    private var selectorArchivos: ValueCallback<Array<Uri>>? = null
    private var pendientePermisosWeb: Pair<PermissionRequest, Array<String>>? = null
    private var pendienteUbicacion: Pair<GeolocationPermissions.Callback, String>? = null
    private var pendienteDescarga: (() -> Unit)? = null
    private var vistaCompleta: View? = null
    private var callbackCompleta: WebChromeClient.CustomViewCallback? = null

    // ---------------------------------------------------------------- ciclo de vida

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val noche = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        paleta = Paleta(noche)
        ajustes = Ajustes(this)
        borrarPerfilPrivado()
        anuncios = MotorAnuncios(this, ajustes)
        anonimato = Anonimato(ajustes)
        anonimato.aplicarProxy()
        OptimoTorControl.alCambiar = { anterior -> alEventoTor(anterior) }
        OptimoTorControl.registrar(this)
        // Con Tor ya elegido de antes, se conecta OptimoTor al abrir Optimo (con la actividad ya en marcha, no durante su creación).
        Handler(Looper.getMainLooper()).post { if (Anonimato.tor && !isFinishing) gestionarOptimoTor() }
        silenciador = Silenciador(this)
        agenteDev = AgenteDev(this, ajustes)
        ReglasUsuario.iniciar(this)
        BarraConfig.iniciar(this)
        AppLocal.iniciarRegistro(this)
        ListaDescargas.iniciar(this)
        Gestos.iniciar(this)
        EstadisticasBloqueo.iniciar(this)
        PaginasGuardadas.iniciar(this)
        ListasEnlaces.iniciar(this)
        ListasManager.iniciar(this, ajustes)
        ExcepcionesSsl.iniciar(this)
        marcadores = Marcadores(File(filesDir, "marcadores.json"), 500)
        controlLocales.limpiarLocalesHuerfanos()
        historial = ListaPersistente(File(filesDir, "historial.json"), 1000)
        limpieza.aplicarRetencion()
        if (ajustes.salidaPendiente) limpieza.limpiarAlSalir()
        uaEscritorio = calcularUaEscritorio()
        construirUi()
        AppsInstaladas.iniciar(this)
        avisoPwa = AvisoPwa(this, raizVista, cajaOmnibox, omnibox, ajustes, paleta, { actual }) { q ->
            InstalarApp.iniciar(this, paleta, ajustes, q) { avisoPwa.refrescar() }
        }
        configurarVentana()
        Miniaturas.iniciar(this)
        restaurarSesion(ajustes.arranque == 1 && savedInstanceState == null && !traeEnlace(intent))
        procesarIntent(intent)
        ServicioSegundoPlano.manejador = { orden -> controlarMedios(orden) }
        ServicioPestanasActivas.alParar = { pararPestanasActivas() }
        ServicioPestanasActivas.alVencer = { vencerPestanasActivas() }
        registrarEscuchaAudio()
        if (ajustes.segundoPlano && !ajustes.notifPedido) {
            ajustes.notifPedido = true
            pedirPermisoNotificaciones()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        salirPaginaCompleta()
        procesarIntent(intent)
    }

    /** «Toque automático»: toca solo, con un toque real, los elementos de las reglas del sitio cuando aparecen (ver ToqueAuto). */
    private val toqueAuto by lazy { ToqueAuto(this, { actual }, { t -> toast(t) }, { ajustes.toqueAviso }, { ajustes.toquePeriodoMs }, { u -> proteccionSitio.pausadoEn(u) }, { ajustes.toqueMetodo }, { w -> anuncios.canalToqueCompleto(w) }) }

    override fun onResume() {
        super.onResume()
        toqueAuto.iniciar()
        correo.reanudar()
        anuncios.alSenalToque = { v -> toqueAuto.senal(v) }
        RedScripts.acciones = accionesScripts
        toqueAuto.revisarYa()
        // De vuelta en primer plano: ya no hace falta el servicio de segundo plano.
        if (ServicioSegundoPlano.corriendo) ServicioSegundoPlano.detener(this)
        if (ServicioPestanasActivas.corriendo) ServicioPestanasActivas.detener(this)
        fondoVencido = false
        actual?.web?.onResume()
        manejadorSonando.removeCallbacks(sondeoSonido)
        manejadorSonando.postDelayed(sondeoSonido, 4000L)
        proteccionSitio.revisar() // reanuda el bloqueo donde caducó una pausa y programa la siguiente
        marcarFondo(false)
        // Al volver de otra app el sistema puede haber mostrado sus barras.
        if (paginaCompleta && vistaCompleta == null) ajustarBarrasSistema(true)
    }

    override fun onStart() {
        super.onStart()
        enPantalla = true
        if (ajustes.salidaPendiente) ajustes.salidaPendiente = false
        limpieza.aplicarRetencion()
        if (ExcepcionesSsl.limpiarCaducadas()) limpieza.olvidarSsl()
    }

    override fun onStop() {
        super.onStop()
        enPantalla = false
        rastreoUI.parar("app en segundo plano")
        revisarSuspension(false)
        EstadisticasBloqueo.guardarSiHaceFalta()
        if (ajustes.borrarAlSalir != 0 && !isChangingConfigurations) ajustes.salidaPendiente = true
    }

    /** Poca memoria (10–15) o el sistema a punto de recortar procesos (60+): se suspenden pestañas sin uso. 20 es «app oculta», que no cuenta. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level in 10..15 || level >= 60) revisarSuspension(true)
    }

    override fun onPause() {
        super.onPause()
        toqueAuto.parar()
        correo.pausar()
        manejadorSonando.removeCallbacks(sondeoSonido)
        marcarFondo(true)
        iniciarSegundoPlano()
        iniciarPestanasActivas()
        guardarSesion()
        marcadores.guardarAhora()
        historial.guardarAhora()
        CookieManager.getInstance().flush()
    }

    /** Pulsar Inicio/Recientes con un vídeo a pantalla completa lo pasa a imagen en imagen (el bloqueo de pantalla no). */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!ajustes.pip || vistaCompleta == null) return
        try {
            enterPictureInPictureMode(
                android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()
            )
        } catch (e: Exception) {
            // El sistema no admite PiP o el usuario lo desactivó para Optimo.
        }
    }

    /** Si suena audio al salir de la app o bloquear la pantalla, arranca el servicio que mantiene la reproducción. */
    private fun iniciarSegundoPlano() {
        if (!ajustes.segundoPlano || isChangingConfigurations) return
        if (!audioReciente()) return
        val p = sonando ?: actual
        val nombre = if (p == null || p.privada) {
            "Optimo" + (if (p != null && p.privada) " (pestaña privada)" else "")
        } else if (p.titulo.isBlank()) "Optimo" else p.titulo
        ServicioSegundoPlano.iniciar(this, nombre)
    }

    /** Órdenes de la notificación y de la pantalla de bloqueo: se aplican a los medios de la pestaña actual. */
    private fun controlarMedios(orden: String) {
        val w = (sonando ?: actual)?.web ?: return
        val js = when (orden) {
            "pausar" -> "window.__optimoPausa=1;(function(){var v=document.querySelectorAll('video,audio');for(var i=0;i<v.length;i++){try{v[i].pause();}catch(e){}}})()"
            "reanudar" -> "window.__optimoPausa=0;(function(){var v=document.querySelector('video,audio');if(v){try{v.play();}catch(e){}}})()"
            "ocultar" -> {
                // El audio terminó y la app sigue fuera de pantalla: el WebView vuelve a ocultarse de verdad.
                if (!enPantalla) {
                    for (q in listOfNotNull(actual, sonando)) {
                        val x = q.web
                        if (x is WebViewFondo && !x.mantener) x.ocultarAhora()
                    }
                }
                return
            }
            "metadatos" -> {
                pedirMetadatos()
                return
            }
            else -> {
                // «buscar:<ms>»: la barra de progreso de la pantalla de bloqueo / panel de control.
                if (!orden.startsWith("buscar:")) return
                val ms = orden.substring(7).toLongOrNull() ?: return
                "(function(){var vv=document.querySelectorAll('video,audio'),v=null;for(var n=0;n<vv.length;n++){" +
                    "if(!vv[n].paused&&vv[n].readyState>1){v=vv[n];break;}}if(!v&&vv.length)v=vv[0];" +
                    "if(v){try{v.currentTime=" + (ms / 1000.0) + ";}catch(e){}}})()"
            }
        }
        w.evaluateJavascript(js, null)
    }

    // ---------------------------------------------------------------- segundo plano: estado del audio

    private var enPantalla = false
    private var ultimoAudioMs = 0L
    private var escuchaAudio: android.media.AudioManager.AudioPlaybackCallback? = null

    /**
     * True si suena audio o sonó hace un instante. Cubre la carrera de salir de la app: si la página se pausa justo
     * al ocultarse, el servicio debe arrancar igualmente.
     */
    private fun audioReciente(): Boolean {
        val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
        val ahora = android.os.SystemClock.uptimeMillis()
        if (am.isMusicActive) {
            ultimoAudioMs = ahora
            return true
        }
        return ahora - ultimoAudioMs < 2000L
    }

    private fun registrarEscuchaAudio() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val cb = object : android.media.AudioManager.AudioPlaybackCallback() {
                override fun onPlaybackConfigChanged(configs: MutableList<android.media.AudioPlaybackConfiguration>?) {
                    if (am.isMusicActive) ultimoAudioMs = android.os.SystemClock.uptimeMillis()
                    // Empieza o termina algún audio: se actualiza el altavoz de la barra (y otra vez algo después,
                    // porque al saltar el aviso la página puede no haber marcado aún el vídeo como reproduciéndose).
                    comprobarSuena()
                    manejadorSonando.postDelayed({ comprobarSuena() }, 900L)
                }
            }
            am.registerAudioPlaybackCallback(cb, Handler(Looper.getMainLooper()))
            escuchaAudio = cb
        } catch (e: Exception) {
            escuchaAudio = null
        }
    }

    // ---------------------------------------------------------------- audio al cambiar de pestaña

    /** Pestaña que sigue sonando en segundo plano mientras se usa otra (su WebView sigue en pantalla, tapado por la pestaña activa). */
    private var sonando: Pestana? = null
    private val manejadorSonando = Handler(Looper.getMainLooper())

    /**
     * Mientras la app está en primer plano se pregunta cada 4 s a la página actual si suena: así el altavoz sale también cuando
     * el sonido empieza tarde (búfer, reproductor propio, anuncio) y el sistema no avisa de ningún cambio en ese momento.
     */
    private val sondeoSonido = object : Runnable {
        override fun run() {
            comprobarSuena()
            manejadorSonando.postDelayed(this, 4000L)
        }
    }
    private var sinSonar = 0

    /** Vigila la pestaña de fondo: si deja de sonar ~45 s se libera, para no mantener un WebView vivo sin motivo. */
    private val tareaSonando = object : Runnable {
        override fun run() {
            val s = sonando ?: return
            val w = s.web
            if (w == null) {
                sonando = null
                return
            }
            w.evaluateJavascript(JS_SUENA) { r ->
                if (sonando === s) {
                    if (r == "1") sinSonar = 0 else sinSonar++
                    if (sinSonar >= 3) liberarSonando() else manejadorSonando.postDelayed(this, 15000L)
                }
            }
        }
    }

    /**
     * Al volver a la pestaña que sonaba, pasa a primer plano. No se reordena quitándola y volviendo a ponerla
     * (eso pausaría el vídeo): bringToFront solo cambia el orden interno de las vistas.
     */
    private fun restaurarVista(w: WebView) {
        w.bringToFront()
    }

    private fun quitarVista(w: WebView) {
        contenedor.removeView(w)
        w.onPause()
    }

    private fun liberarSonando() {
        val s = sonando ?: return
        sonando = null
        manejadorSonando.removeCallbacks(tareaSonando)
        val w = s.web
        if (w != null && s !== actual) quitarVista(w)
    }

    /** La pestaña [a] deja de ser la activa: se pausa como siempre, salvo que esté sonando y se quiera seguir oyéndola. */
    private fun retirarAnterior(a: Pestana) {
        val wa = a.web ?: return
        // Sitio con «Mantener activa»: la pestaña sigue en su sitio, tapada por la nueva, y no se pausa.
        calcularFondo()
        if (activasFondo.contains(a)) {
            aplicarMantenerActiva()
            return
        }
        if (ajustes.audioPestanas == 2) {
            quitarVista(wa)
            return
        }
        // Mientras se decide, el WebView sigue en su sitio, a tamaño completo; la pestaña nueva se añade encima y lo tapa.
        // (En 1.7.3 se reducía a 1×1 px y transparente, y el vídeo se pausaba.)
        wa.evaluateJavascript(JS_SUENA) { r ->
            if (a === actual || a.web == null || !pestanas.contains(a)) {
                // Se volvió a ella o se cerró mientras se comprobaba: nada que hacer.
            } else if (r != "1") {
                quitarVista(wa)
            } else if (ajustes.audioPestanas == 1) {
                adoptarSonando(a)
            } else {
                preguntarSeguirSonando(a)
            }
        }
    }

    // ---------------------------------------------------------------- «Mantener activa» (por sitio)

    /** Pestañas que ahora mismo se mantienen vivas (máx. [MAX_ACTIVAS]): su sitio tiene «Mantener activa» y están cargadas. */
    private val activasFondo = LinkedHashSet<Pestana>()

    /** Se agotó el tiempo elegido fuera de la app: no se mantiene ninguna hasta volver a Optimo. */
    private var fondoVencido = false

    private fun vencerPestanasActivas() {
        fondoVencido = true
        calcularFondo()
        aplicarMantenerActiva()
        if (!enPantalla) {
            for (q in pestanas) {
                val x = q.web
                if (x is WebViewFondo && !(ajustes.segundoPlano && audioReciente())) x.ocultarAhora()
            }
        }
    }

    private fun marcadaFondo(p: Pestana): Boolean =
        !p.privada && !p.inicio && !p.appWeb && !p.sinConexion && p.url.startsWith("http") &&
            ajustes.mantenerActivoEn(Omnibox.hostDe(p.url))

    /** Recalcula [activasFondo]: la actual primero, luego las que ya lo estaban y luego el resto, hasta el tope. */
    private fun calcularFondo() {
        if (fondoVencido) {
            activasFondo.clear()
            return
        }
        val cand = pestanas.filter { it.web != null && marcadaFondo(it) }
        val act = actual
        val orden = ArrayList<Pestana>()
        if (act != null && cand.contains(act)) orden.add(act)
        for (q in cand) if (q !== act && activasFondo.contains(q)) orden.add(q)
        for (q in cand) if (q !== act && !activasFondo.contains(q)) orden.add(q)
        activasFondo.clear()
        activasFondo.addAll(orden.take(MAX_ACTIVAS))
    }

    /** Marca los WebView de las pestañas activas para que ignoren «ventana oculta» y su renderer no pierda prioridad. */
    private fun aplicarMantenerActiva() {
        for (q in pestanas) {
            val w = q.web ?: continue
            val m = activasFondo.contains(q)
            if (w is WebViewFondo) w.mantener = m
            try {
                w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !(ajustes.segundoPlano || m))
            } catch (e: Exception) {
            }
        }
    }

    /** Al salir de la app o bloquear la pantalla: si hay pestañas activas, arranca el servicio que mantiene vivo el proceso. */
    private fun iniciarPestanasActivas() {
        if (isChangingConfigurations) return
        fondoVencido = false
        calcularFondo()
        aplicarMantenerActiva()
        if (activasFondo.isEmpty()) return
        ServicioPestanasActivas.iniciar(this, activasFondo.map { Omnibox.hostDe(it.url) }.distinct(), activasFondo.size, ajustes.mantenerLimiteMs())
    }

    private fun alternarMantenerActiva() {
        val p = actual ?: return
        if (!marcadaFondo(p) && (p.privada || p.inicio || p.appWeb || p.sinConexion || !p.url.startsWith("http"))) {
            toast("Esta página no admite mantenerla activa")
            return
        }
        val host = ReglasUsuario.clave(Omnibox.hostDe(p.url))
        if (host.isEmpty()) return
        val ahora = !ajustes.mantenerActivoEn(host)
        ajustes.fijarMantenerActivoEn(host, ahora)
        calcularFondo()
        aplicarMantenerActiva()
        actualizarUi()
        toast(
            if (!ahora) "«Mantener activa» quitado en " + host
            else if (activasFondo.contains(p)) "Activa con la pantalla bloqueada: " + host
            else "Ya hay " + MAX_ACTIVAS + " pestañas activas: esta quedará sin mantener hasta que cierres otra"
        )
    }

    /** Botón «Parar» de la notificación: quita la opción en los sitios de las pestañas activas. */
    private fun pararPestanasActivas() {
        for (q in ArrayList(activasFondo)) ajustes.fijarMantenerActivoEn(Omnibox.hostDe(q.url), false)
        calcularFondo()
        aplicarMantenerActiva()
        actualizarUi()
    }

    private fun adoptarSonando(a: Pestana) {
        val previa = sonando
        if (previa != null && previa !== a) liberarSonando()
        sonando = a
        sinSonar = 0
        manejadorSonando.removeCallbacks(tareaSonando)
        manejadorSonando.postDelayed(tareaSonando, 15000L)
        actualizarUi()
    }

    private fun preguntarSeguirSonando(a: Pestana) {
        val wa = a.web ?: return
        val d = nuevoDialogo()
            .setTitle("Audio en esta pestaña")
            .setMessage("«" + tituloDe(a) + "» está sonando. ¿Quieres seguir oyéndola mientras usas otra pestaña?")
            .setPositiveButton("Seguir sonando") { _, _ ->
                if (a === actual) return@setPositiveButton
                adoptarSonando(a)
            }
            .setNegativeButton("Pausar") { _, _ ->
                if (a !== actual) quitarVista(wa)
            }
            .setNeutralButton("Siempre seguir") { _, _ ->
                ajustes.audioPestanas = 1
                if (a !== actual) adoptarSonando(a)
            }
            .create()
        d.setOnCancelListener {
            if (a !== actual && sonando !== a) quitarVista(wa)
        }
        d.show()
    }

    // ---------------------------------------------------------------- carátula y datos de lo que suena

    /** Pide a la pestaña que suena su título, artista, imagen, posición y duración y se los pasa al servicio (no en pestañas privadas). */
    private fun pedirMetadatos() {
        val p = sonando ?: actual ?: return
        if (p.privada) return
        val w = p.web ?: return
        w.evaluateJavascript(JS_META) { r ->
            try {
                val s = org.json.JSONTokener(r ?: "").nextValue() as? String
                if (!s.isNullOrEmpty()) {
                    val o = org.json.JSONObject(s)
                    ServicioSegundoPlano.metadatos(
                        o.optString("t"), o.optString("a"), o.optString("i"), o.optString("j"),
                        o.optLong("p", -1L), o.optLong("d", -1L), p.url
                    )
                }
            } catch (e: Exception) {
            }
        }
    }

    private fun quitarEscuchaAudio() {
        val cb = escuchaAudio ?: return
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.unregisterAudioPlaybackCallback(cb)
        } catch (e: Exception) {
        }
        escuchaAudio = null
    }

    /** Ajusta un WebView al ajuste «Seguir sonando» (ignorar el aviso de ventana oculta y prioridad del renderer). */
    private fun aplicarFondo(w: WebView) {
        if (w is WebViewFondo) w.activo = ajustes.segundoPlano
        try {
            w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !ajustes.segundoPlano)
        } catch (e: Exception) {
        }
    }

    /** Avisa a la página de que la app sale o vuelve: el script de segundo plano reanuda un vídeo pausado al salir. */
    private fun marcarFondo(enFondo: Boolean) {
        if (!ajustes.segundoPlano) return
        val js = if (enFondo) {
            "window.__optimoBg=1;window.__optimoBgDesde=Date.now();window.__optimoPausa=0;window.__optimoIntentos=0;"
        } else {
            "window.__optimoBg=0;window.__optimoPausa=0;"
        }
        for (q in listOfNotNull(actual, sonando)) q.web?.evaluateJavascript(js, null)
    }

    private fun pedirPermisoNotificaciones() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICACIONES)
        }
    }

    override fun onDestroy() {
        rastreoUI.parar("descartado")
        OptimoTorControl.alCambiar = null
        OptimoTorControl.quitar(this)
        if (isFinishing && OptimoTorControl.gestionado && ajustes.anonTorAuto) OptimoTorControl.detener(this)
        if (isFinishing) {
            limpieza.limpiarAlSalir()
            ExcepcionesSsl.olvidarSesion()
            limpieza.olvidarSsl()
        }
        controlLectura.cerrar()
        ServicioSegundoPlano.manejador = null
        ServicioPestanasActivas.alParar = null
        ServicioPestanasActivas.alVencer = null
        quitarEscuchaAudio()
        manejadorSonando.removeCallbacks(tareaSonando)
        for (p in pestanas) {
            val w = p.web
            if (w != null) {
                contenedor.removeView(w)
                w.destroy()
                p.web = null
            }
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (vistaCompleta != null) {
            quitarPantallaCompleta()
            return
        }
        if (paginaCompleta) {
            val ahora = android.os.SystemClock.elapsedRealtime()
            if (ahora - ultimoAtras <= 2000L) {
                ultimoAtras = 0L
                salirPaginaCompleta()
            } else {
                ultimoAtras = ahora
                toast("Pulsa atrás otra vez para salir de pantalla completa")
            }
            return
        }
        val lee = actual
        if (lee != null && lee.lectura) {
            lee.web?.evaluateJavascript("window.__optimoLectura&&window.__optimoLectura.cerrar()", null)
            lee.lectura = false
            return
        }
        if (::herramientas.isInitialized && herramientas.visible && herramientas.alAtras()) return
        if (barraBuscar.visibility == View.VISIBLE) {
            cerrarBusqueda()
            return
        }
        if (omnibox.hasFocus()) {
            omnibox.clearFocus()
            ocultarTeclado(omnibox)
            return
        }
        val p = actual
        val w = p?.web
        if (w != null && w.canGoBack()) {
            w.goBack()
            return
        }
        if (p != null && p.deFuera) {
            // Vino de otra app y ya no tiene historial: se cierra y se vuelve a esa app (no hace falta ir pestaña por pestaña).
            p.deFuera = false
            cerrarPestana(p)
            moveTaskToBack(true)
            return
        }
        if (p != null && pestanas.size > 1) {
            cerrarPestana(p)
            return
        }
        super.onBackPressed()
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (InstalarApp.resultado(this, requestCode, resultCode, data)) return
        if (requestCode == REQ_ARCHIVO) {
            val cb = selectorArchivos
            selectorArchivos = null
            cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data))
        } else if (requestCode == ControlCopia.REQ_EXPORTAR && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) controlCopia.escribir(uri)
        } else if (requestCode == ControlCopia.REQ_IMPORTAR && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) controlCopia.leer(uri)
        } else if (requestCode == ControlCopia.REQ_EXPORTAR_SITIO) {
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) controlCopia.escribirSitio(uri)
        } else if (requestCode == ControlCopia.REQ_IMPORTAR_SITIO && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) controlCopia.leerSitio(uri)
        } else if (requestCode == ImportarUserscript.REQ_IMPORTAR_SCRIPT) {
            importarScript.leer(if (resultCode == RESULT_OK) data?.data else null)
        } else if (requestCode == REQ_EXPORTAR_SCRIPT) {
            val contenido = scriptPorExportar
            scriptPorExportar = null
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null && contenido != null) escribirScript(uri, contenido)
        } else if (requestCode == REQ_EXPORTAR_ENLACES) {
            val contenido = enlacesPorExportar
            enlacesPorExportar = null
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null && contenido != null) escribirEnlaces(uri, contenido)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        var todos = grantResults.isNotEmpty()
        for (r in grantResults) {
            if (r != PackageManager.PERMISSION_GRANTED) todos = false
        }
        when (requestCode) {
            REQ_PERMISOS_WEB -> {
                val par = pendientePermisosWeb
                pendientePermisosWeb = null
                if (par != null) {
                    if (todos) par.first.grant(par.second) else par.first.deny()
                }
            }
            REQ_UBICACION -> {
                val par = pendienteUbicacion
                pendienteUbicacion = null
                if (par != null) par.first.invoke(par.second, todos, false)
            }
            REQ_NOTIFICACIONES -> {
                if (!todos) toast("Sin permiso de notificaciones: seguirá sonando, pero sin controles en la barra")
            }
            REQ_ALMACENAMIENTO -> {
                val tarea = pendienteDescarga
                pendienteDescarga = null
                if (todos && tarea != null) tarea() else toast("Sin permiso para guardar archivos")
            }
        }
    }

    // ---------------------------------------------------------------- interfaz

    private fun Int.dp(): Int = (this * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(texto: String) {
        Toast.makeText(this, texto, Toast.LENGTH_SHORT).show()
    }

    private fun fondoRedondeado(color: Int, radio: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.setCornerRadius(radio.toFloat())
        return g
    }

    private fun ripple(v: View) {
        val tv = TypedValue()
        if (theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true)) {
            v.setBackgroundResource(tv.resourceId)
        }
    }

    private fun boton(texto: String, tam: Float = 20f, accion: () -> Unit): TextView {
        val t = TextView(this)
        t.text = texto
        t.textSize = tam
        t.gravity = Gravity.CENTER
        t.setTextColor(paleta.texto)
        t.isClickable = true
        t.setOnClickListener { accion() }
        ripple(t)
        return t
    }

    private fun construirUi() {
        val raiz = FrameLayout(this)
        raizVista = raiz
        raiz.setBackgroundColor(paleta.fondo)

        principal = LinearLayout(this)
        principal.setOrientation(LinearLayout.VERTICAL)

        // Barra superior: indicador de seguridad + omnibox
        val barraSup = BarraPlegable(this, true) { plegarBarra(true) }
        barraSup.setOrientation(LinearLayout.VERTICAL)
        barraSup.setGravity(Gravity.CENTER_VERTICAL)
        barraSup.setBackgroundColor(paleta.barra)
        barraSup.setPadding(8.dp(), 6.dp(), 8.dp(), 6.dp())

        candado = TextView(this)
        candado.textSize = 16f
        candado.gravity = Gravity.CENTER
        candado.isClickable = true
        candado.setOnClickListener { mostrarInfoSitio() }
        // Los botones de la barra se colocan en aplicarBarra() según Ajustes › Aspecto › Barras.

        omnibox = EditText(this)
        omnibox.hint = "Busca o escribe una dirección"
        omnibox.setHintTextColor(paleta.tenue)
        omnibox.setTextColor(paleta.texto)
        omnibox.textSize = 15f
        omnibox.setSingleLine(true)
        omnibox.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        omnibox.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        omnibox.setSelectAllOnFocus(true)
        omnibox.setPadding(16.dp(), 0, 34.dp(), 0)
        omnibox.background = fondoRedondeado(paleta.campo, 20.dp())
        omnibox.setOnEditorActionListener { _, accion, evento ->
            if (accion == EditorInfo.IME_ACTION_GO ||
                (evento != null && evento.keyCode == KeyEvent.KEYCODE_ENTER && evento.action == KeyEvent.ACTION_DOWN)
            ) {
                ir(omnibox.text.toString())
                true
            } else {
                false
            }
        }
        omnibox.setOnFocusChangeListener { _, tiene ->
            actualizarBotonBorrar()
            if (!tiene) actualizarUi()
        }
        omnibox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                actualizarBotonBorrar()
            }
        })

        // ✕ dentro del omnibox (a la derecha): borra lo escrito y deja el teclado listo
        borrarTexto = TextView(this)
        borrarTexto.text = "✕"
        borrarTexto.textSize = 15f
        borrarTexto.gravity = Gravity.CENTER
        borrarTexto.setTextColor(paleta.tenue)
        borrarTexto.visibility = View.GONE
        borrarTexto.setOnClickListener {
            omnibox.setText("")
            omnibox.requestFocus()
            mostrarTeclado(omnibox)
        }
        cajaOmnibox = FrameLayout(this)
        cajaOmnibox.addView(omnibox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        cajaOmnibox.addView(
            borrarTexto,
            FrameLayout.LayoutParams(36.dp(), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL)
        )
        // Altavoz: solo aparece si la pestaña suena o está silenciada (tocar para silenciar / activar el sonido)
        btnAltavoz = boton("🔊", 17f) { actual?.let { alternarSilencio(it) } }
        btnAltavoz.visibility = View.GONE
        // Escudo: estado de la protección en la página activa (toca para ver el panel)
        btnEscudo = android.widget.FrameLayout(this)
        btnEscudo.isClickable = true
        ripple(btnEscudo)
        btnEscudo.setOnClickListener { alPulsarEscudo() }
        escudoIcono = VistaEscudo(this)
        btnEscudo.addView(escudoIcono, android.widget.FrameLayout.LayoutParams(22.dp(), 22.dp(), Gravity.CENTER))
        escudoNum = TextView(this)
        escudoNum.textSize = 9f
        escudoNum.setTextColor(Color.WHITE)
        escudoNum.gravity = Gravity.CENTER
        escudoNum.setPadding(4.dp(), 0, 4.dp(), 0)
        escudoNum.background = fondoRedondeado(paleta.seguro, 8.dp())
        escudoNum.visibility = View.GONE
        btnEscudo.addView(escudoNum, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, 14.dp(), Gravity.TOP or Gravity.END))
        barraSuperior = barraSup
        principal.addView(
            barraSup,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        asaSup = AsaBarra(this, paleta, true) { desplegarBarra(true) }
        asaSup.visibility = View.GONE
        principal.addView(asaSup, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20.dp()))

        // Barra de progreso con alto fijo explicito (3 dp)
        progreso = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progreso.max = 100
        progreso.isIndeterminate = false
        progreso.progressTintList = ColorStateList.valueOf(paleta.acento)
        progreso.progressBackgroundTintList = ColorStateList.valueOf(paleta.campo)
        progreso.visibility = View.INVISIBLE
        principal.addView(
            progreso,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 3.dp())
        )

        // Barra de buscar en la pagina
        barraBuscar = LinearLayout(this)
        barraBuscar.setOrientation(LinearLayout.HORIZONTAL)
        barraBuscar.setGravity(Gravity.CENTER_VERTICAL)
        barraBuscar.setBackgroundColor(paleta.barra)
        barraBuscar.setPadding(8.dp(), 4.dp(), 4.dp(), 4.dp())
        barraBuscar.visibility = View.GONE
        campoBuscar = EditText(this)
        campoBuscar.hint = "Buscar en la página"
        campoBuscar.setHintTextColor(paleta.tenue)
        campoBuscar.setTextColor(paleta.texto)
        campoBuscar.textSize = 15f
        campoBuscar.setSingleLine(true)
        campoBuscar.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        campoBuscar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                buscarEnPagina(s?.toString() ?: "")
            }
        })
        campoBuscar.setOnEditorActionListener { _, _, _ ->
            actual?.web?.findNext(true)
            true
        }
        contadorBuscar = TextView(this)
        contadorBuscar.textSize = 13f
        contadorBuscar.setTextColor(paleta.tenue)
        contadorBuscar.setPadding(8.dp(), 0, 8.dp(), 0)
        barraBuscar.addView(campoBuscar, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        barraBuscar.addView(contadorBuscar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        barraBuscar.addView(boton("▲", 16f) { actual?.web?.findNext(false) }, LinearLayout.LayoutParams(40.dp(), 40.dp()))
        barraBuscar.addView(boton("▼", 16f) { actual?.web?.findNext(true) }, LinearLayout.LayoutParams(40.dp(), 40.dp()))
        barraBuscar.addView(boton("✕", 16f) { cerrarBusqueda() }, LinearLayout.LayoutParams(40.dp(), 40.dp()))
        principal.addView(
            barraBuscar,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // Contenido (el WebView de la pestaña activa)
        contenedor = FrameLayout(this)
        contenedor.setBackgroundColor(paleta.fondo)
        principal.addView(contenedor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Herramientas de desarrollo: panel acoplado bajo la página (oculto hasta abrirlo desde el menú)
        herramientas = PanelDev(
            this, paleta, ajustes, agenteDev, contenedor,
            { actual?.web }, { actual }, { w -> gestorCookies(w) }, { nuevoDialogoNativo() },
            { t -> toast(t) }, { t -> copiar(t) }, { reinstalarDev() },
            { modo, a, b -> reglaDevTools(modo, a, b) },
            { actual?.let { controlLectura.abrir(it) } },
            { actual?.let { if (!it.privada) proteccionSitio.alternar(it.url) } },
            { val q = actual; q != null && !q.privada && ajustes.bloquearAnuncios && !proteccionSitio.pausadoEn(q.url) },
            { dominio, todos -> permitirDominioDevTools(dominio, todos) },
            {
                // «CSS propio de este sitio» desde las herramientas: el mismo editor que «Personalizar este sitio».
                val p = actual
                val w = p?.web
                if (p != null && w != null) {
                    val host = (try { Uri.parse(w.url ?: p.url).host } catch (e: Exception) { null } ?: "").lowercase()
                    val sitio = ReglasUsuario.clave(host)
                    if (sitio.isEmpty()) toast("Solo se guardan reglas en páginas http/https") else editarCssSitio(p, sitio)
                }
            },
            {
                // «Mis scripts» desde las herramientas: la misma lista que en «Esta página».
                val p = actual
                val w = p?.web
                if (p != null && w != null) {
                    val host = (try { Uri.parse(w.url ?: p.url).host } catch (e: Exception) { null } ?: "").lowercase()
                    val sitio = ReglasUsuario.clave(host)
                    if (sitio.isEmpty()) toast("Solo se guardan scripts en páginas http/https") else editarJsSitio(p, sitio)
                }
            },
            { reinstalarAnuncios() },
            { url -> controlDescargas.descargar(url, actual?.web?.settings?.userAgentString, null, "text/javascript", actual?.privada == true) },
            { actual?.web?.settings?.userAgentString },
            { sel, txt ->
                val p = actual
                val host = (try { Uri.parse(p?.web?.url ?: p?.url ?: "").host } catch (e: Exception) { null } ?: "").lowercase()
                val sitio = ReglasUsuario.clave(host)
                if (p == null || sitio.isEmpty()) toast("Solo se guardan scripts en páginas http/https")
                else AsistenteScripts(this, paleta, anfitrionScripts, p, sitio).mostrar(sel, txt)
            }
        )
        principal.addView(herramientas.vista, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 5f))

        // Barra inferior: por defecto atrás, adelante, recargar/parar, marcador, pestañas y menú; los botones se colocan en aplicarBarra().
        val barraInf = BarraPlegable(this, false) { plegarBarra(false) }
        barraInf.setOrientation(LinearLayout.VERTICAL)
        barraInf.setGravity(Gravity.CENTER_VERTICAL)
        barraInf.setBackgroundColor(paleta.barra)
        barraInferior = barraInf

        btnAtras = boton("←") {
            val w = actual?.web
            if (w != null && w.canGoBack()) w.goBack()
        }
        btnAdelante = boton("→") {
            val w = actual?.web
            if (w != null && w.canGoForward()) w.goForward()
        }
        btnRecargar = boton("↻") { recargarOParar() }
        btnMarcador = boton("☆") { alternarMarcador() }
        btnMarcador.setOnLongClickListener {
            editarMarcadorActual()
            true
        }

        btnPestanas = TextView(this)
        btnPestanas.text = "1"
        btnPestanas.textSize = 12f
        btnPestanas.gravity = Gravity.CENTER
        btnPestanas.setTextColor(paleta.texto)
        val cajaPestanas = GradientDrawable()
        cajaPestanas.setColor(Color.TRANSPARENT)
        cajaPestanas.setStroke(2.dp(), paleta.texto)
        cajaPestanas.setCornerRadius(6.dp().toFloat())
        btnPestanas.background = cajaPestanas
        val envoltorio = FrameLayout(this)
        envPestanas = envoltorio
        envoltorio.isClickable = true
        envoltorio.setOnClickListener { mostrarPestanas() }
        ripple(envoltorio)
        envoltorio.addView(btnPestanas, FrameLayout.LayoutParams(26.dp(), 22.dp(), Gravity.CENTER))

        btnMenu = boton("⋮", 22f) { mostrarMenu() }

        asaInf = AsaBarra(this, paleta, false) { desplegarBarra(false) }
        asaInf.visibility = View.GONE
        principal.addView(asaInf, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 20.dp()))
        principal.addView(
            barraInf,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        aplicarBarra()

        pantallaCompleta = FrameLayout(this)
        pantallaCompleta.setBackgroundColor(Color.BLACK)
        pantallaCompleta.visibility = View.GONE

        raiz.addView(principal, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        raiz.addView(pantallaCompleta, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(raiz)
    }

    @Suppress("DEPRECATION")
    private fun configurarVentana() {
        window.setStatusBarColor(paleta.barra)
        window.setNavigationBarColor(paleta.barra)
        if (!paleta.oscuro) {
            var f = window.decorView.systemUiVisibility
            f = f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            f = f or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = f
        }
    }

    private fun tituloDe(p: Pestana): String {
        if (p.titulo.isNotEmpty()) return p.titulo
        if (p.url.isNotEmpty()) return p.url
        return "Nueva pestaña"
    }

    private fun actualizarUi() {
        val p = actual ?: return
        if (::avisoPwa.isInitialized) avisoPwa.refrescar()
        aplicarPantallaSegura(p.privada)
        if (!omnibox.hasFocus()) {
            omnibox.setText(if (p.inicio) "" else if (p.appWeb) "file:///" + p.appNombre else p.url)
        }
        omnibox.background = fondoRedondeado(if (p.privada) paleta.campoPrivado else paleta.campo, 20.dp())
        if (p.privada) {
            candado.text = "🕶"
            candado.setTextColor(paleta.texto)
        } else if (p.sinConexion || p.appWeb) {
            candado.text = "📄"
            candado.setTextColor(paleta.tenue)
        } else if (p.url.startsWith("https://")) {
            if (ExcepcionesSsl.hayParaSitio(ExcepcionesSsl.clave(p.url), p.privada)) {
                // Cifrada, pero con un certificado no válido que el usuario autorizó: no es un candado verde.
                candado.text = "⚠"
                candado.setTextColor(paleta.advertencia)
            } else {
                candado.text = "🔒"
                candado.setTextColor(paleta.seguro)
            }
        } else if (p.url.startsWith("http://")) {
            candado.text = "⚠"
            candado.setTextColor(paleta.advertencia)
        } else {
            candado.text = "🔍"
            candado.setTextColor(paleta.tenue)
        }
        // «Mantener activa»: fondo rojo detrás del icono del candado mientras esta pestaña se mantiene viva.
        calcularFondo()
        if (activasFondo.contains(p)) {
            candado.background = fondoRedondeado(Color.parseColor("#D32F2F"), 16.dp())
            candado.setTextColor(Color.WHITE)
        } else {
            candado.background = null
        }
        val w = p.web
        btnAtras.alpha = if (w != null && w.canGoBack()) 1f else 0.35f
        btnAdelante.alpha = if (w != null && w.canGoForward()) 1f else 0.35f
        val urlM = controlLocales.urlMarcador(p, false)
        val guardado = urlM.isNotEmpty() && marcadores.contiene(urlM)
        btnMarcador.text = if (guardado) "★" else "☆"
        btnMarcador.setTextColor(if (guardado) paleta.acento else paleta.texto)
        // Mismo número que «Pestañas · N» del gestor: la entrada permanente «Nueva pestaña» (inicio no privado) no cuenta.
        btnPestanas.text = pestanas.count { !(it.inicio && !it.privada) }.toString()
        val verAltavoz = p.silenciada || p.suena
        btnAltavoz.visibility = if (verAltavoz) View.VISIBLE else View.GONE
        btnAltavoz.text = if (p.silenciada) "🔇" else "🔊"
        btnAltavoz.setTextColor(if (p.silenciada) paleta.advertencia else paleta.texto)
        actualizarEscudo(p)
        actualizarProgreso()
    }

    // ---------------------------------------------------------------- barra de direcciones configurable y escudo

    /** Vista de un botón del catálogo: los que tienen estado propio son siempre la misma; el resto se crea al colocarlo. */
    private fun vistaBoton(e: EntradaBarra): View? {
        val def = BarraConfig.definicion(e.id) ?: return null
        return when (e.id) {
            "candado" -> candado
            "escudo" -> btnEscudo
            "altavoz" -> btnAltavoz
            "atras" -> btnAtras
            "adelante" -> btnAdelante
            "recargar" -> btnRecargar
            "marcador" -> btnMarcador
            "pestanas" -> envPestanas
            "menu" -> btnMenu
            else -> boton(def.icono, def.texto) { pulsarBoton(def) }.also { t ->
                t.setOnLongClickListener {
                    toast(def.nombre)
                    true
                }
            }
        }
    }

    /** Acción de un botón genérico del catálogo. */
    private fun pulsarBoton(def: ElementoBarra) {
        val a = def.accion
        if (a != null) {
            ejecutarMenu(a)
            return
        }
        when (def.id) {
            "subir" -> actual?.web?.pageUp(true)
            "bajar" -> actual?.web?.pageDown(true)
            "cerrar" -> actual?.let { cerrarPestana(it) }
        }
    }

    /** Tamaño del símbolo de un botón: el suyo si tiene ancho fijo, o el que le toca por defecto si se reparte el ancho. */
    private fun fijarTextoBoton(v: View, e: EntradaBarra, def: ElementoBarra) {
        if (v is TextView && v !== btnPestanas) v.textSize = if (e.tamano > 0) e.tamano * 0.45f else def.texto
    }

    /** Monta las dos barras según [BarraConfig]: botones, filas, orden, tamaños, separación y alto. */
    private fun aplicarBarra() {
        if (!::barraSuperior.isInitialized || !::barraInferior.isInitialized || !::btnMenu.isInitialized) return
        for (b in listOf(BarraConfig.sup, BarraConfig.inf)) {
            val barra = if (b.arriba) barraSuperior else barraInferior
            for (k in 0 until barra.childCount) (barra.getChildAt(k) as? LinearLayout)?.removeAllViews()
            barra.removeAllViews()
            val alto = b.alto.dp()
            for (fila in b.filas) {
                val caja = LinearLayout(this)
                caja.orientation = LinearLayout.HORIZONTAL
                caja.gravity = Gravity.CENTER_VERTICAL
                var primero = true
                for (e in fila) {
                    val v: View
                    val lp: LinearLayout.LayoutParams
                    if (e.id == BarraConfig.OMNIBOX) {
                        v = cajaOmnibox
                        lp = LinearLayout.LayoutParams(0, alto, 1f)
                    } else {
                        val def = BarraConfig.definicion(e.id) ?: continue
                        v = vistaBoton(e) ?: continue
                        lp = if (e.tamano > 0) LinearLayout.LayoutParams(e.tamano.dp(), alto) else LinearLayout.LayoutParams(0, alto, 1f)
                        fijarTextoBoton(v, e, def)
                        if (e.id == "escudo") {
                            val lado = (if (e.tamano > 0) e.tamano * 0.58f else 22f).toInt().dp()
                            escudoIcono.layoutParams = android.widget.FrameLayout.LayoutParams(lado, lado, Gravity.CENTER)
                        }
                    }
                    if (!primero) lp.leftMargin = b.separacion.dp()
                    primero = false
                    (v.parent as? ViewGroup)?.removeView(v)
                    caja.addView(v, lp)
                }
                barra.addView(caja, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }
        aplicarPlegado()
        if (actual != null) actualizarUi()
    }

    private fun estadoEscudo(p: Pestana): EstadoEscudo {
        if (p.inicio || p.appWeb || p.sinConexion || p.archivoLocal || !p.url.startsWith("http")) return EstadoEscudo.NO_APLICA
        if (!ajustes.bloquearAnuncios) return EstadoEscudo.APAGADO
        if (proteccionSitio.pausadoEn(p.url)) return EstadoEscudo.PAUSADO
        return EstadoEscudo.ACTIVO
    }

    private fun actualizarEscudo(p: Pestana) {
        val estado = estadoEscudo(p)
        when (estado) {
            EstadoEscudo.ACTIVO -> escudoIcono.fijar(paleta.seguro, true, false, true)
            EstadoEscudo.PAUSADO -> escudoIcono.fijar(paleta.advertencia, false, true, false)
            EstadoEscudo.APAGADO -> escudoIcono.fijar(paleta.tenue, false, true, false)
            EstadoEscudo.NO_APLICA -> escudoIcono.fijar(paleta.tenue, false, false, false)
        }
        btnEscudo.alpha = if (estado == EstadoEscudo.NO_APLICA) 0.5f else 1f
        val n = p.bloqueados.get() + p.emergentesBloqueados.get()
        if (estado == EstadoEscudo.ACTIVO && n > 0 && BarraConfig.contador) {
            escudoNum.text = if (n > 99) "99+" else n.toString()
            escudoNum.visibility = View.VISIBLE
        } else if (Anonimato.configurado) {
            // Indicador de proxy activo: «Tor» o «P» en la insignia del escudo cuando no hay contador.
            escudoNum.text = if (Anonimato.tor) "Tor" else "P"
            escudoNum.visibility = View.VISIBLE
        } else {
            escudoNum.visibility = View.GONE
        }
    }

    /** Desde cualquier hilo: refresca el contador del escudo como mucho cada 0,7 s. */
    private fun solicitarRefrescoEscudo(p: Pestana) {
        if (p.privada && !BarraConfig.contador) return
        if (!escudoPendiente.compareAndSet(false, true)) return
        manejadorPrincipal.postDelayed({
            escudoPendiente.set(false)
            val a = actual
            if (a != null && a === p) actualizarEscudo(a)
        }, 700L)
    }

    /** Cuenta una emergente o redirección bloqueada (cualquier hilo): contador de la página y estadísticas. */
    private fun contarEmergente(p: Pestana?, redireccion: Boolean = false) {
        if (p == null) return
        p.emergentesBloqueados.incrementAndGet()
        if (!p.privada) {
            EstadisticasBloqueo.registrar(
                if (redireccion) EstadisticasBloqueo.REDIRECCION else EstadisticasBloqueo.EMERGENTE,
                ReglasUsuario.clave(hostDePagina(p.url)), null
            )
        }
        solicitarRefrescoEscudo(p)
    }

    private fun alPulsarEscudo() {
        val p = actual ?: return
        if (estadoEscudo(p) == EstadoEscudo.NO_APLICA) abrirCentro() else PanelProteccion(this, paleta, ajustes, anfitrion, p).mostrar()
    }

    private fun abrirCentro() {
        CentroProteccion(this, paleta, ajustes, anfitrion, actual?.privada == true).mostrar()
    }

    /** Lo que el panel del escudo y el centro de protección piden a esta pantalla. */
    /**
     * Lo que casi todos los anfitriones piden igual (aviso, copiar, compartir, volver al menú, reinstalar anuncios): se implementa
     * aquí una vez y cada anfitrión lo recibe por delegación. Debe declararse antes que ellos: se usa al crearlos.
     */
    private val comun = object : ConAviso, ConCopia, ConMenu, ConAnuncios, ConCompartir {
        override fun avisar(texto: String) = toast(texto)
        override fun copiar(texto: String) = this@MainActivity.copiar(texto)
        override fun volverAlMenu() = abrirMenuLateral()
        override fun reinstalarAnuncios() = this@MainActivity.reinstalarAnuncios()
        override fun compartir(url: String) = this@MainActivity.compartir(url)
    }

    private val anfitrion = object : AnfitrionProteccion, ConAviso by comun, ConMenu by comun {
        override fun estado(p: Pestana) = estadoEscudo(p)

        override fun fijarBloqueoGlobal(activo: Boolean) {
            ajustes.bloquearAnuncios = activo
            reinstalarAnuncios()
            actual?.let { actualizarEscudo(it) }
        }

        override fun fijarCookiesTerceros(activas: Boolean) {
            ajustes.cookiesTerceros = activas
            for (q in pestanas) {
                val w = q.web
                if (w != null) aplicarAjustesWeb(w)
            }
        }

        override fun aplicarAnonimato() {
            val ok = anonimato.aplicarProxy()
            // Dejar de usar Tor (o desactivar el proxy) apaga OptimoTor si la encendió Optimo.
            if (!Anonimato.tor && OptimoTorControl.gestionado && ajustes.anonTorAuto) OptimoTorControl.detener(this@MainActivity)
            for (q in pestanas) {
                val w = q.web ?: continue
                w.settings.safeBrowsingEnabled = !Anonimato.configurado
                w.settings.setGeolocationEnabled(!Anonimato.configurado && !q.sinConexion)
            }
            reinstalarAnuncios()
            actual?.let { actualizarEscudo(it) }
            val privadas = Anonimato.configurado && !ajustes.anonPrivadasProxy && pestanas.any { it.privada && it.web != null }
            if (Anonimato.configurado && ok && !privadas && Anonimato.tor) {
                if (!gestionarOptimoTor()) avisarSiOrbotParado()
                return
            }
            toast(
                if (Anonimato.configurado && !ok) "El proxy no es válido o este WebView no lo admite: no se navegará hasta corregirlo"
                else if (privadas) "Cierra las pestañas privadas abiertas: con proxy no se garantiza que lo usen"
                else if (Anonimato.configurado) "Proxy activo: si no conecta, comprueba que el proxy esté en marcha"
                else "Anonimato actualizado. Recarga las páginas abiertas"
            )
        }

        override fun alternarPausa(p: Pestana, alTerminar: () -> Unit) {
            proteccionSitio.alternar(p.url) {
                actualizarEscudo(p)
                alTerminar()
            }
        }

        override fun recargarConAjustes(p: Pestana, host: String) {
            val w = p.web
            if (w != null) {
                prepararNavegacion(p, w, host)
                w.reload()
            }
            actualizarEscudo(p)
        }

        override fun elegirEmergentes(p: Pestana, host: String, alTerminar: () -> Unit) = elegirEmergentesSitio(p, host, alTerminar)
        override fun quitarCapa(p: Pestana) = quitarMuros(p)
        override fun elegirElemento(p: Pestana) = iniciarSeleccion(p)
        override fun bloquearSitio(p: Pestana) = this@MainActivity.bloquearSitio(p)
        override fun desbloquearSitio(p: Pestana) = this@MainActivity.desbloquearSitio(p)
        override fun datosDelSitio(host: String) = abrirPrivacidad(CentroPrivacidad.SITIO, host)
        override fun personalizar(p: Pestana) = mostrarPersonalizarSitio(p)
        override fun conexion() = mostrarInfoSitio()
        override fun verBloqueados(p: Pestana, host: String) = mostrarBloqueadosPagina(p, host)

        override fun permitirDominio(p: Pestana, dominio: String) {
            val items = ArrayList<Pair<String, () -> Unit>>()
            items.add(Pair<String, () -> Unit>("Permitir solo en este sitio", {
                toast(permitirDominioDevTools(dominio, false))
                p.web?.reload()
            }))
            items.add(Pair<String, () -> Unit>("Permitir en todos los sitios", {
                toast(permitirDominioDevTools(dominio, true))
                p.web?.reload()
            }))
            items.add(Pair<String, () -> Unit>("Cancelar", { }))
            opciones("Permitir " + dominio, items)
        }

        override fun abrirCentro() = this@MainActivity.abrirCentro()
        override fun pestanaActual(): Pestana? = actual

        override fun abrir(destino: Destino) {
            when (destino) {
                Destino.LISTAS -> mostrarListas()
                Destino.TECNICAS -> elegirTecnicasAnuncios()
                Destino.REGLAS -> mostrarReglasUsuario()
                Destino.DOMINIOS -> mostrarDominiosPropios()
                Destino.PAUSADOS -> proteccionSitio.mostrarPausados()
                Destino.POR_SITIO -> abrirPrivacidad(CentroPrivacidad.SITIOS, "", CentroPrivacidad.F_AJUSTES)
                Destino.EMERGENTES_MODO -> elegirModoEmergentes()
                Destino.EMERGENTES_SITIOS -> editarSitiosEmergentes()
                Destino.PRIVACIDAD -> abrirPrivacidad()
                Destino.COPIA -> controlCopia.mostrar()
                Destino.CERTIFICADOS -> abrirPrivacidad(CentroPrivacidad.CERTIFICADOS)
                Destino.PERMISOS -> abrirPrivacidad(CentroPrivacidad.SITIOS, "", CentroPrivacidad.F_PERMISOS)
                Destino.BARRA -> abrirAspecto(PanelAspecto.BARRA)
            }
        }

        override fun confirmar(titulo: String, mensaje: String, boton: String, accion: () -> Unit) {
            nuevoDialogo()
                .setTitle(titulo)
                .setMessage(mensaje)
                .setPositiveButton(boton) { _, _ -> accion() }
                .setNegativeButton("Cancelar", null)
                .show()
        }
    }

    // ---------------------------------------------------------------- silenciar pestañas

    /** Silencia o devuelve el sonido a una pestaña (se aplica a la página actual y a las siguientes de esa pestaña). */
    private fun alternarSilencio(p: Pestana) {
        p.silenciada = !p.silenciada
        if (p.silenciada) p.suena = false
        p.web?.let { silenciador.poner(it, p.silenciada) }
        toast(if (p.silenciada) "Pestaña silenciada" else "Sonido activado")
        if (p === actual) actualizarUi()
        if (!p.silenciada) comprobarSuena()
    }

    /** Pregunta a todas las pestañas con página viva si suenan (para el altavoz del gestor de pestañas; no solo la actual). */
    private fun comprobarSuenanTodas() {
        for (p in pestanas.toList()) {
            val w = p.web ?: continue
            if (p.silenciada || p.suspendida) continue
            w.evaluateJavascript(JS_SUENA) { r ->
                val s = r == "1"
                if (p.suena != s) {
                    p.suena = s
                    if (p === actual) actualizarUi()
                }
            }
        }
    }

    /** Comprueba si la pestaña actual suena (por JavaScript) para mostrar u ocultar el altavoz de la barra. */
    private fun comprobarSuena() {
        val p = actual ?: return
        val w = p.web ?: return
        if (p.silenciada) return
        w.evaluateJavascript(JS_SUENA) { r ->
            val s = r == "1"
            if (p.suena != s) {
                p.suena = s
                if (p === actual) actualizarUi()
            }
        }
    }

    /** Candado: lo que sale al pulsarlo lo elige el usuario (Aspecto › Interfaz de Optimo › Candado); el panel está en PanelCandado.kt. */
    private fun mostrarInfoSitio() {
        val p = actual ?: return
        PanelCandado(this, paleta, ajustes, anfitrionCandado, p).mostrar()
    }

    private val anfitrionCandado = object : AnfitrionCandado, ConAviso by comun, ConCopia by comun, ConCompartir by comun {
        override fun correoTemporal() = correo.abrir()
        override fun silenciar(p: Pestana) = alternarSilencio(p)
        override fun mantenidaActiva(p: Pestana) = marcadaFondo(p)
        override fun alternarMantenerActiva() = this@MainActivity.alternarMantenerActiva()
        override fun certificado(p: Pestana) = mostrarCertificado(p)

        override fun resumenCertificado(p: Pestana): String? {
            val c: android.net.http.SslCertificate? = try {
                p.web?.certificate
            } catch (e: Exception) {
                null
            }
            if (c == null) return null
            return "Certificado de " + nombreDn(c.issuedBy) + " · caduca " + fechaCert(c.validNotAfterDate)
        }

        override fun privacidadSitio(host: String) = abrirPrivacidad(CentroPrivacidad.SITIO, ReglasUsuario.clave(host))
        override fun bloquear(p: Pestana) = bloquearSitio(p)
        override fun desbloquear(p: Pestana) = desbloquearSitio(p)
        override fun abrirProteccion() = alPulsarEscudo()
        override fun abrirCentro() = this@MainActivity.abrirCentro()

        override fun alternarTor() {
            val quitar = ajustes.anonProxy.trim().isNotEmpty()
            ajustes.anonProxy = if (quitar) "" else Anonimato.PROXY_TOR_SOCKS
            // Es la misma ruta que el centro de protección: aplica el proxy, conecta o apaga OptimoTor y avisa.
            anfitrion.aplicarAnonimato()
            if (quitar) toast("Proxy desactivado: conexión directa. Recarga las páginas abiertas")
        }

        override fun alternarEscritorio() = this@MainActivity.alternarEscritorio()
        override fun personalizar(p: Pestana) = mostrarPersonalizarSitio(p)
        override fun cargar(p: Pestana, url: String) = cargarEn(p, url)
        override fun opciones(titulo: String, items: List<Pair<String, () -> Unit>>) = this@MainActivity.opciones(titulo, items)
    }

    private fun nombreDn(d: android.net.http.SslCertificate.DName?): String {
        if (d == null) return "—"
        val cn = d.cName ?: ""
        val o = d.oName ?: ""
        return when {
            cn.isNotEmpty() && o.isNotEmpty() && cn != o -> cn + " (" + o + ")"
            cn.isNotEmpty() -> cn
            o.isNotEmpty() -> o
            else -> "—"
        }
    }

    private fun fechaCert(d: java.util.Date?): String =
        if (d == null) "—" else java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(d)

    /** Certificado de la conexión de la página abierta (lo que expone el WebView) y, si existe, la autorización que diste. */
    private fun mostrarCertificado(p: Pestana) {
        val sitio = ExcepcionesSsl.clave(p.url)
        val c: android.net.http.SslCertificate? = try {
            p.web?.certificate
        } catch (e: Exception) {
            null
        }
        val sb = StringBuilder()
        sb.append(Omnibox.hostDe(p.url)).append("\n\n")
        var huella: String? = null
        if (c == null) {
            sb.append("Optimo no ha recibido el certificado de esta página (puede venir de la caché o de una página guardada).")
        } else {
            huella = Certificados.huella(c)
            sb.append("Emitido para: ").append(nombreDn(c.issuedTo)).append("\n")
            sb.append("Emitido por: ").append(nombreDn(c.issuedBy)).append("\n")
            sb.append("Válido desde: ").append(fechaCert(c.validNotBeforeDate)).append("\n")
            sb.append("Válido hasta: ").append(fechaCert(c.validNotAfterDate)).append("\n")
            sb.append("\nHuella SHA-256:\n").append(huella ?: "no disponible")
        }
        val h = huella
        val exc = if (h == null) null else ExcepcionesSsl.todas().firstOrNull { e -> e.sitio == sitio && e.huella == h }
        if (exc != null) {
            sb.append("\n\n⚠ Autorizaste este certificado a pesar de: ").append(Certificados.etiqueta(exc.motivos))
                .append(" (").append(Certificados.vigencia(exc)).append(").")
        } else if (p.privada && ExcepcionesSsl.hayParaSitio(sitio, true)) {
            sb.append("\n\n⚠ Autorizaste continuar con un certificado no válido en esta sesión privada.")
        }
        sb.append("\n\nEl cifrado solo protege la conexión: no garantiza que el sitio sea de confianza.")
        val b = nuevoDialogo().setTitle("Certificado").setMessage(sb.toString()).setPositiveButton("Cerrar", null)
        if (h != null) b.setNeutralButton("Copiar huella") { _, _ -> copiar(h) }
        b.show()
    }

    private fun actualizarProgreso() {
        val p = actual ?: return
        progreso.progress = p.progreso
        progreso.visibility = if (p.progreso in 0..99) View.VISIBLE else View.INVISIBLE
        btnRecargar.text = if (p.progreso in 0..99) "✕" else "↻"
    }

    private fun ocultarTeclado(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun mostrarTeclado(v: View) {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
    }

    /** Con una pestaña privada visible no se permiten capturas de pantalla ni miniatura en «recientes». */
    private fun aplicarPantallaSegura(privada: Boolean) {
        if (privada) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun hayPrivadas(): Boolean {
        for (q in pestanas) {
            if (q.privada) return true
        }
        return false
    }

    /** Los diálogos son ventanas aparte: si hay pestañas privadas abiertas (p. ej. el selector de pestañas) también son seguros. */
    private fun nuevoDialogo(): DialogoHoja = DialogoHoja(this, paleta, hayPrivadas())

    /** El diálogo nativo del sistema: solo para los que llevan listas con adaptador o los que reciben otras clases. */
    private fun nuevoDialogoNativo(): AlertDialog.Builder {
        val tema = if (paleta.oscuro) android.R.style.Theme_Material_Dialog_Alert
        else android.R.style.Theme_Material_Light_Dialog_Alert
        return object : AlertDialog.Builder(this@MainActivity, tema) {
            override fun create(): AlertDialog {
                val d = super.create()
                if (hayPrivadas()) d.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                return d
            }
        }
    }

    private fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>) {
        val h = Hoja(this, paleta, actual?.privada == true, true)
        h.barraTitulo(titulo ?: "Opciones", null) { h.cerrar() }
        for (par in items) {
            h.fila(par.first) {
                h.cerrar()
                par.second()
            }
        }
        h.mostrar()
    }

    // ---------------------------------------------------------------- pestañas

    private fun calcularUaEscritorio(): String {
        val base = WebSettings.getDefaultUserAgent(this)
        // Sin «Version/4.0» (marca de WebView que el Chrome de escritorio no lleva), sin «Mobile» y con plataforma Linux.
        return base.replace(Regex("\\(Linux; Android[^)]*\\)"), "(X11; Linux x86_64)").replace(" Version/4.0", "").replace(" Mobile", "")
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun webDe(p: Pestana): WebView {
        val existente = p.web
        if (existente != null) return existente
        // Modo «Claro» del sitio (experimental): el WebView lee el tema de su contexto, y con uno claro las webs reciben prefers-color-scheme: light.
        val urlInicial = p.pendiente ?: p.url
        val claro = urlInicial.startsWith("http") && claroPara(Omnibox.hostDe(urlInicial).lowercase())
        p.temaClaro = claro
        val w = WebViewFondo(if (claro) android.view.ContextThemeWrapper(this, R.style.TemaWebClaro) else this)
        w.audioActivo = { audioReciente() }
        // Debe ir antes que cualquier otra llamada al WebView: la pestaña privada usa su propio perfil aislado.
        if (p.privada && perfilesOk) WebViewCompat.setProfile(w, PERFIL_PRIVADO)
        w.setBackgroundColor(paleta.fondo)
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.setDisplayZoomControls(false)
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false
        s.allowContentAccess = false
        // Con proxy, ni ubicación ni Safe Browsing (consulta a Google fuera del proxy).
        s.setGeolocationEnabled(!Anonimato.configurado)
        s.safeBrowsingEnabled = !Anonimato.configurado
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        MotorWeb.sinCabeceraApp(s)
        s.cacheMode = if (p.privada) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        if (p.sinConexion) {
            // Visor de una página guardada o de un .html local: solo lee su archivo. Sin red (ni imágenes, ni enlaces) y sin almacenamiento;
            // sin JavaScript salvo que el usuario lo permita para un archivo local.
            s.allowFileAccess = true
            // Que un archivo local no pueda leer otros archivos (ya es el valor por defecto; se deja explícito).
            @Suppress("DEPRECATION")
            run {
                s.allowFileAccessFromFileURLs = false
                s.allowUniversalAccessFromFileURLs = false
            }
            s.javaScriptEnabled = p.permitirJs
            s.domStorageEnabled = false
            s.databaseEnabled = false
            s.blockNetworkLoads = true
            s.setGeolocationEnabled(false)
        }
        if (p.escritorio == true) s.userAgentString = uaEscritorio
        aplicarFondo(w)
        w.setWebViewClient(ClienteWebPagina(p, ajustes, anfitrionWeb))
        w.setWebChromeClient(ClienteChromeWeb(p, ajustes, anfitrionChrome))
        w.setDownloadListener { url, ua, disposicion, mime, longitud ->
            if (url.startsWith("data:", true)) {
                // Enlaces <a download href="data:..."> (también en el visor de .html sin JavaScript): se decodifican y se guardan en Descargas.
                controlDescargas.descargarData(url, disposicion, mime, p.privada)
                return@setDownloadListener
            }
            if (url.startsWith("blob:")) {
                // Descargas blob:: en una aplicación web local, directas; en una web normal, tras confirmar (1.78.0).
                if (p.appWeb) controlDescargas.descargarBlob(w, url, disposicion, mime) else controlDescargas.descargarBlobWeb(w, url, disposicion, mime, p.privada)
                return@setDownloadListener
            }
            val descargaNormal = { controlDescargas.descargar(url, ua, disposicion, mime, p.privada, null, longitud) }
            if (VisorArchivos.intentar(this, ajustes, anfitrionControlDescargas, url, ua, disposicion, mime, longitud, p.privada, descargaNormal)) {
                return@setDownloadListener
            }
            if (ReproductorExterno.esMedio(url, mime)) {
                // Vídeo, audio o torrent: según Ajustes › «Enlaces multimedia y magnets», se descarga, se pregunta o va a otra app.
                controlMedios.gestionar(url, mime, p, ua, URLUtil.guessFileName(url, disposicion, mime), "Descargar") {
                    controlDescargas.descargar(url, ua, disposicion, mime, p.privada, null, longitud)
                }
            } else {
                controlDescargas.descargar(url, ua, disposicion, mime, p.privada, null, longitud)
            }
        }
        w.setFindListener { ordinal, total, _ ->
            contadorBuscar.text = if (total == 0) "0/0" else "${ordinal + 1}/$total"
        }
        w.setOnTouchListener { v, ev -> alTocar(v as WebView, p, ev) }
        w.setOnLongClickListener { v -> menuContextual(v as WebView, p) }
        aplicarAjustesWeb(w)
        if (p.appWeb) {
            controlDescargas.instalarPuente(w)
        } else {
            anuncios.instalar(w)
            anonimato.instalar(w)
            controlDescargas.instalarPuenteWeb(w)
        }
        agenteDev.instalar(w)
        silenciador.instalar(w, p.silenciada)
        silenciador.instalarDetector(w)
        p.web = w
        return w
    }

    @Suppress("DEPRECATION")
    private fun aplicarAjustesWeb(w: WebView) {
        val u = w.url
        val hostWeb = if (u == null) "" else Omnibox.hostDe(u).lowercase()
        aplicarOscuro(w, oscuroPara(hostWeb))
        w.settings.blockNetworkImage = imagenesBloqueadas(w, hostWeb)
        w.settings.textZoom = ajustes.textoZoomEfectivo(hostWeb)
        gestorCookies(w).setAcceptThirdPartyCookies(w, ajustes.bloqueoPausadoEn(hostWeb) || ajustes.cookiesTercerosEn(hostWeb))
    }

    private fun aplicarOscuro(w: WebView, oscuro: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) {
            w.settings.isAlgorithmicDarkeningAllowed = oscuro
        } else if (Build.VERSION.SDK_INT >= 29) {
            w.settings.forceDark = if (oscuro) WebSettings.FORCE_DARK_ON else WebSettings.FORCE_DARK_OFF
        }
    }

    /** ¿Debe el WebView de [host] usar el tema claro (modo «Claro»)? La regla del sitio manda; sin regla, el ajuste general de Aspecto. */
    private fun claroPara(host: String): Boolean = when (ajustes.modoOscuroEn(host)) {
        3 -> true
        1, 2 -> false
        else -> ajustes.modoPaginas == 2
    }

    /** Oscurecer páginas en [host]: la regla del sitio (siempre / nunca) manda sobre el ajuste general. */
    private fun oscuroPara(host: String): Boolean = when (ajustes.modoOscuroEn(host)) {
        1 -> true
        2, 3 -> false
        else -> ajustes.oscurecerPaginas
    }

    /** Ahorro de datos activo ahora: siempre, o solo si la conexión actual es de datos limitados (móvil). */
    private fun ahorroActivo(): Boolean = when (ajustes.ahorroDatos) {
        1 -> true
        2 -> try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager).isActiveNetworkMetered
        } catch (e: Exception) {
            false
        }
        else -> false
    }

    /** El ahorro de datos no se aplica al visor de páginas guardadas (sus recursos vienen del archivo, no de la red). */
    private fun imagenesBloqueadas(w: WebView, host: String): Boolean {
        if (w.settings.blockNetworkLoads) return false
        return when (ajustes.imagenesEn(host)) {
            1 -> false
            2 -> true
            else -> ahorroActivo()
        }
    }

    private fun hostDeWeb(w: WebView): String {
        val u = w.url ?: return ""
        return Omnibox.hostDe(u).lowercase()
    }

    /**
     * Antes de cargar una página (escrita, enlace o redirección de la web): versión de escritorio, modo oscuro y ahorro de datos
     * según las reglas del sitio y los ajustes. Se llama solo al empezar a navegar, sin temporizadores.
     */
    private fun prepararNavegacion(p: Pestana, w: WebView, host: String) {
        val h = host.lowercase()
        val escritorio = p.escritorio ?: (h.isNotEmpty() && ajustes.escritorioEn(h))
        revisarTemaClaro(p, h)
        if (escritorio != (w.settings.userAgentString == uaEscritorio)) {
            w.settings.userAgentString = if (escritorio) uaEscritorio else null
            w.settings.useWideViewPort = true
            w.settings.loadWithOverviewMode = true
        }
        aplicarOscuro(w, oscuroPara(h))
        w.settings.blockNetworkImage = imagenesBloqueadas(w, h)
        w.settings.textZoom = ajustes.textoZoomEfectivo(h)
        gestorCookies(w).setAcceptThirdPartyCookies(w, ajustes.bloqueoPausadoEn(h) || ajustes.cookiesTercerosEn(h))
    }

    /** Hosts por pestaña para los que ya se ofreció cambiar el tema del WebView (un solo aviso por sitio y pestaña). */
    private val avisoTemaPara = HashMap<Int, String>()

    /**
     * El modo «Claro» de un sitio se fija al crear el WebView. Si en esta pestaña se navega a un sitio que quiere otro tema que el del
     * WebView actual, se ofrece recrear la pestaña (un aviso por sitio); al abrir el sitio en una pestaña nueva ya sale bien.
     */
    private fun revisarTemaClaro(p: Pestana, h: String) {
        if (h.isEmpty() || p.sinConexion || p.appWeb || p.lectura || p.inicio) return
        val quiere = claroPara(h)
        if (quiere == p.temaClaro || avisoTemaPara[p.id] == h) return
        avisoTemaPara[p.id] = h
        avisoAccion.mostrar(
            if (quiere) "«Claro» está activado en " + h + ". Aplicarlo recarga la pestaña" else "Esta pestaña sigue en modo claro. Volver al tema normal recarga la pestaña",
            if (quiere) "Aplicar" else "Volver", 7000L
        ) { recrearWeb(p) }
    }

    /** Crea de nuevo el WebView de la pestaña (el tema claro o normal se fija al crearlo) y vuelve a cargar su página. */
    private fun recrearWeb(p: Pestana) {
        val w = p.web ?: return
        if (p.sinConexion || p.appWeb || p.lectura || p.inicio) return
        val u = w.url?.takeIf { it.startsWith("http") } ?: p.url
        if (u.isEmpty()) return
        contenedor.removeView(w)
        w.stopLoading()
        w.destroy()
        p.web = null
        p.url = u
        p.suspendida = true
        p.estadoSuspendida = null
        if (p === actual) activar(p)
    }

    /** Gestor de cookies del perfil al que pertenece el WebView (el privado tiene el suyo). */
    private fun gestorCookies(w: WebView): CookieManager {
        if (perfilesOk) {
            try {
                return WebViewCompat.getProfile(w).cookieManager
            } catch (e: Throwable) {
                // Se usa el gestor general.
            }
        }
        return CookieManager.getInstance()
    }

    private fun gestorCookiesPrivado(): CookieManager? {
        if (!perfilesOk) return null
        return try {
            ProfileStore.getInstance().getOrCreateProfile(PERFIL_PRIVADO).cookieManager
        } catch (e: Throwable) {
            null
        }
    }

    /** Borra cookies, almacenamiento y caché de las pestañas privadas (el perfil entero). No hace nada si sigue en uso. */
    private fun borrarPerfilPrivado() {
        ExcepcionesSsl.olvidarPrivadas()
        if (!perfilesOk) return
        try {
            ProfileStore.getInstance().deleteProfile(PERFIL_PRIVADO)
        } catch (e: Throwable) {
            // En uso o inexistente: se reintenta al cerrar la última pestaña privada o al arrancar.
        }
    }

    private fun crearPestana(privada: Boolean, url: String?, cargada: Boolean, activarYa: Boolean = true): Pestana? {
        if (privada && !perfilesOk) {
            // Sin perfiles separados: la navegación privada va a una ventana propia, en otro proceso y con datos aparte.
            VentanaPrivadaTV.abrir(this, url)
            return null
        }
        if (pestanas.size >= MAX_PESTANAS) {
            toast("Has alcanzado el máximo de pestañas")
            return null
        }
        val p = Pestana(siguienteId++, privada)
        p.cargada = cargada
        p.pendiente = url
        p.inicio = (url == null && !cargada)
        pestanas.add(p)
        asegurarInicio()
        if (activarYa) activar(p)
        return p
    }

    /**
     * La entrada «Nueva pestaña» (la pantalla de inicio) está SIEMPRE en la lista de pestañas y siempre en último lugar: si falta se crea
     * (vacía, sin cargar nada hasta que se abra) y si otra pestaña quedó detrás se vuelve a colocar al final. Solo cuenta la normal;
     * la privada se crea al pedirla.
     */
    private fun asegurarInicio() {
        var h = pestanas.firstOrNull { it.inicio && !it.privada }
        if (h == null) {
            h = Pestana(siguienteId++, false)
            h.cargada = false
            h.pendiente = null
            h.inicio = true
            pestanas.add(h)
        } else if (pestanas.last() !== h) {
            pestanas.remove(h)
            pestanas.add(h)
        }
    }

    private fun nuevaPestana(url: String?, privada: Boolean = false): Pestana? {
        if (url != null && controlLocales.esMarcadorLocal(url)) {
            if (privada && url.contains("#app=")) {
                // Una aplicación web local guarda datos en el perfil normal: no se abre en una pestaña privada.
                toast("Las aplicaciones web locales no se abren en pestañas privadas")
                return null
            }
            controlLocales.abrirMarcadorLocal(url)
            return null
        }
        return crearPestana(privada, url, false)
    }

    /**
     * Solo existe UNA pantalla de inicio por tipo (normal y privada): si ya hay una pestaña mostrándola se va a ella; si no, se abre
     * en una pestaña nueva. Nunca se carga el inicio encima de la pestaña activa ni se duplica.
     */
    private fun abrirInicio(privada: Boolean = false) {
        val existente = pestanas.firstOrNull { it.inicio && it.privada == privada }
        if (existente != null) {
            if (existente !== actual) activar(existente)
        } else {
            nuevaPestana(null, privada)
        }
    }

    private fun activar(p: Pestana) {
        val anterior = actual
        val ahoraUso = android.os.SystemClock.elapsedRealtime()
        if (anterior != null) anterior.ultimoUsoMs = ahoraUso
        p.ultimoUsoMs = ahoraUso
        if (anterior != null && anterior !== p) {
            anterior.deFuera = false
            Miniaturas.capturar(anterior)
            retirarAnterior(anterior)
        }
        actual = p
        // La pantalla de inicio necesita la barra de direcciones: se despliegan las barras plegadas.
        if (p.inicio && (barraSupPlegada || barraInfPlegada)) {
            barraSupPlegada = false
            barraInfPlegada = false
            aplicarPlegado()
        }
        if (p === sonando) {
            // Se vuelve a la pestaña que sonaba en segundo plano: recupera su tamaño normal.
            sonando = null
            manejadorSonando.removeCallbacks(tareaSonando)
            p.web?.let { restaurarVista(it) }
        } else if (p.web?.parent != null) {
            // Pestaña mantenida activa: seguía debajo de las demás; se trae al frente sin recrearla.
            p.web?.let { restaurarVista(it) }
        }
        val w = webDe(p)
        if (w.parent == null) {
            contenedor.addView(
                w,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }
        if (p.suspendida) restaurarSuspendida(p, w)
        w.onResume()
        calcularFondo()
        aplicarMantenerActiva()
        toqueAuto.revisarYa()
        // Una pestaña abierta antes de cambiar el modo «Claro» (global o del sitio) ofrece recrearse al volver a ella.
        if (p.cargada && p.url.startsWith("http")) revisarTemaClaro(p, Omnibox.hostDe(p.url).lowercase())
        if (!p.cargada) {
            p.cargada = true
            val pend = p.pendiente
            p.pendiente = null
            if (pend != null) {
                p.inicio = false
                p.url = pend
                cargarUrl(p, w, pend)
            } else {
                mostrarInicio(p)
            }
        }
        cerrarBusqueda()
        actualizarUi()
        comprobarSuena()
        if (::herramientas.isInitialized) herramientas.alCambiarPestana()
        revisarSuspension(false)
    }

    // ---------------------------------------------------------------- suspender pestañas inactivas

    private val revisandoSuspension = HashSet<Int>()

    /**
     * Una pestaña se puede suspender si no es la activa, no suena ni se está leyendo en voz alta, no es privada ni la página de inicio,
     * ya terminó de cargar y es una web normal.
     */
    private fun elegibleSuspension(p: Pestana): Boolean =
        p !== actual && p !== sonando && !controlLectura.leyendoVozDe(p) && !p.privada && !p.inicio && !p.sinConexion && !p.appWeb && !p.lectura && !p.suena &&
            !p.eligiendo && !p.oculta && p.web != null && p.progreso >= 100 && p.url.startsWith("http") &&
            !ajustes.noSuspenderEn(Omnibox.hostDe(p.url)) && !ajustes.mantenerActivoEn(Omnibox.hostDe(p.url))

    /**
     * Se llama solo con eventos (cambio de pestaña, app oculta, poca memoria del sistema), nunca con un temporizador.
     * [urgente]: el sistema pide memoria; basta con 2 min sin usar la pestaña. Con el ajuste desactivado no hace nada.
     */
    private fun revisarSuspension(urgente: Boolean) {
        val minutos = ajustes.suspenderMin
        if (minutos <= 0) return
        val umbral = if (urgente) 2L * 60_000L else minutos * 60_000L
        val ahora = android.os.SystemClock.elapsedRealtime()
        for (p in ArrayList(pestanas)) {
            if (!elegibleSuspension(p) || ahora - p.ultimoUsoMs < umbral) continue
            val w = p.web ?: continue
            if (!revisandoSuspension.add(p.id)) continue
            w.evaluateJavascript(JS_PUEDE_SUSPENDER) { r ->
                revisandoSuspension.remove(p.id)
                if (r == "0" && p.web === w && pestanas.contains(p) && elegibleSuspension(p)) suspender(p)
            }
        }
    }

    /** Destruye el WebView de la pestaña conservando su historial, scroll y datos de formulario que guarda Chromium (en memoria). */
    private fun suspender(p: Pestana) {
        val w = p.web ?: return
        if (!elegibleSuspension(p)) return
        val estado = android.os.Bundle()
        val guardado = try {
            w.saveState(estado)
        } catch (e: Exception) {
            null
        }
        val u = w.url
        if (u != null && u.startsWith("http")) p.url = u
        contenedor.removeView(w)
        w.stopLoading()
        w.destroy()
        p.web = null
        p.suena = false
        p.suspendida = true
        p.estadoSuspendida = if (guardado != null) estado else null
    }

    /** Al volver a una pestaña suspendida: se restaura su estado; si no se puede, se vuelve a cargar su dirección. */
    private fun restaurarSuspendida(p: Pestana, w: WebView) {
        p.suspendida = false
        val estado = p.estadoSuspendida
        p.estadoSuspendida = null
        var ok = false
        if (estado != null) {
            ok = try {
                w.restoreState(estado) != null
            } catch (e: Exception) {
                false
            }
        }
        if (!ok && p.url.isNotEmpty()) cargarUrl(p, w, p.url)
    }

    private fun nombreSuspension(min: Int): String = if (min <= 0) "desactivado" else if (min < 60) "$min min" else "1 h"

    private fun cerrarPestana(p: Pestana) {
        val idx = pestanas.indexOf(p)
        if (idx < 0) return
        recordarCerrada(p)
        Miniaturas.olvidar(p)
        if (p.appWeb && p.archivoRuta.isNotEmpty()) AppLocal.liberar(p.url, File(p.archivoRuta))
        pestanas.removeAt(idx)
        asegurarInicio()
        if (p === sonando) {
            sonando = null
            manejadorSonando.removeCallbacks(tareaSonando)
        }
        val w = p.web
        if (w != null) {
            contenedor.removeView(w)
            w.stopLoading()
            w.destroy()
            p.web = null
        }
        if (p === actual) {
            actual = null
            if (pestanas.isEmpty()) {
                nuevaPestana(null)
            } else {
                activar(pestanas[minOf(idx, pestanas.size - 1)])
            }
        } else {
            actualizarUi()
        }
        if (p.privada) {
            var quedan = false
            for (q in pestanas) {
                if (q.privada) quedan = true
            }
            if (!quedan) {
                // Última pestaña privada: se destruye su perfil (cookies, almacenamiento y caché).
                borrarPerfilPrivado()
                Handler(Looper.getMainLooper()).postDelayed({
                    if (!hayPrivadas()) borrarPerfilPrivado()
                }, 1500L)
            }
        }
    }

    private fun cargarEn(p: Pestana, url: String) {
        p.suspendida = false
        p.estadoSuspendida = null
        p.cargada = true
        p.pendiente = null
        p.inicio = false
        p.url = url
        p.titulo = ""
        asegurarInicio()
        cargarUrl(p, webDe(p), url)
        if (p === actual) actualizarUi()
    }

    /**
     * Con Tor elegido y OptimoTor instalada: la conecta (si no lo está ya). Devuelve true si OptimoTor se encarga (aunque haya fallado
     * con un aviso) y false si no aplica (ajuste apagado u OptimoTor no instalada: entonces vale Orbot).
     */
    private fun gestionarOptimoTor(): Boolean {
        if (!ajustes.anonTorAuto || !OptimoTorControl.instalado(this)) return false
        if (!OptimoTorControl.permitido(this)) {
            toast("OptimoTor está instalada pero Optimo no tiene permiso para controlarla: instálalas con la misma firma, OptimoTor primero")
            return true
        }
        val e = OptimoTorControl.estado
        if (e == OptimoTorControl.CONECTADO || e == OptimoTorControl.INICIANDO) {
            OptimoTorControl.gestionado = true
            return true
        }
        if (OptimoTorControl.iniciar(this)) toast("Conectando Tor con OptimoTor… las páginas se abrirán al terminar")
        else toast("No se pudo abrir OptimoTor para conectar Tor")
        return true
    }

    /** OptimoTor avisa de un cambio: al conectar se ajustan los puertos si son otros y se avisa; si falla, se dice. */
    private fun alEventoTor(anterior: String) {
        val e = OptimoTorControl.estado
        if (e == OptimoTorControl.CONECTADO) {
            if (Anonimato.configurado && Anonimato.direccionEfectiva(ajustes.anonProxy) != Anonimato.direccionAplicada) anonimato.aplicarProxy()
            actual?.let { actualizarEscudo(it) }
            if (anterior != e && Anonimato.tor) {
                val salida = if (OptimoTorControl.ip.isNotEmpty()) ". Sales por " + OptimoTorControl.ip +
                    (if (OptimoTorControl.pais.isNotEmpty()) " (" + OptimoTorControl.pais + ")" else "") else ""
                toast("Tor conectado$salida")
            }
        } else if (e == OptimoTorControl.ERROR && anterior != e && Anonimato.tor) {
            toast("OptimoTor no pudo conectar Tor: ábrela para ver el motivo")
        }
    }

    /** Con proxy Tor activado: si Orbot no está escuchando, lo dice con un botón para abrirlo; si lo está, lo confirma. */
    private fun avisarSiOrbotParado() {
        val dir = ajustes.anonProxy
        Thread {
            val abiertos = OrbotControl.puertosAbiertos(dir)
            runOnUiThread {
                if (abiertos.isNotEmpty()) {
                    toast("Proxy Tor activo (Orbot en marcha). Recarga las páginas abiertas")
                } else if (!OrbotControl.instalado(this)) {
                    toast("Proxy Tor activo, pero Orbot no está instalado: no cargará nada")
                } else {
                    avisoAccion.mostrar("Orbot no está en marcha: sin él no carga nada", "Abrir Orbot", 8000L) {
                        if (!OrbotControl.abrir(this)) toast("No se pudo abrir Orbot")
                    }
                }
            }
        }.also { it.isDaemon = true }.start()
    }

    /**
     * Punto único para cargar una URL. Un sitio por http (salvo la red local) nunca se abre sin más:
     * con «HTTPS primero» se intenta https y, si falla, se pregunta; sin él, se pregunta directamente.
     */
    /** Reglas de anonimato antes de cargar: .onion solo con Tor, y con proxy configurado nada sale por la conexión directa. */
    private fun anonimatoPermiteCargar(p: Pestana, w: WebView, url: String, esEnlace: Boolean): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return true
        if (Anonimato.esOnion(Omnibox.hostDe(url)) && !Anonimato.tor) {
            toast("Las direcciones .onion necesitan Tor: activa «Proxy o Tor» (Tor con SOCKS) en el escudo")
            return false
        }
        if (Anonimato.configurado && Anonimato.esOnion(Omnibox.hostDe(url)) && url.startsWith("http://", ignoreCase = true) &&
            ajustes.anonProxy.trim() == Anonimato.PROXY_TOR_HTTP
        ) {
            toast("Con el túnel HTTP de Tor las direcciones .onion por http:// pueden no abrir: usa «Tor (SOCKS)»")
        }
        if (!Anonimato.configurado) return true
        if (Anonimato.proxyJava == null || Anonimato.webViewSinProxy) {
            toast("El proxy no es válido o este WebView no lo admite: corrígelo en el escudo › Anonimato")
            return false
        }
        if (p.privada && !ajustes.anonPrivadasProxy) {
            toast("Con proxy activo las pestañas privadas no se abren (no se garantiza que usen el proxy). Se puede permitir en Anonimato")
            return false
        }
        if (!Anonimato.puedeNavegar()) {
            // El proxy del WebView aún se está aplicando (o Tor conectando): se espera en vez de salir por la conexión directa.
            if (Anonimato.torEnArranque) toast("Tor está conectando: la página se abrirá en cuanto termine")
            Anonimato.cuandoListo(Runnable { cargarUrl(p, w, url, esEnlace) })
            return false
        }
        return true
    }

    private fun cargarUrl(p: Pestana, w: WebView, url: String, esEnlace: Boolean = false) {
        if (!anonimatoPermiteCargar(p, w, url, esEnlace)) return
        if (cargarEnWebLimpia(p, w, url)) return
        val sinCifrar = url.startsWith("http://", ignoreCase = true)
        val host = Omnibox.hostDe(url).lowercase()
        prepararNavegacion(p, w, host)
        if (!sinCifrar || httpPermitido.contains(host) || Omnibox.esLocal(host)) {
            w.loadUrl(url, anonimato.cabeceras())
            return
        }
        if (ajustes.httpsPrimero) {
            p.mejoradoDesde = url
            w.loadUrl("https://" + url.substring(7), anonimato.cabeceras())
        } else {
            preguntarHttp(p, w, url, null, esEnlace)
        }
    }

    /**
     * YouTube no carga si se llega desde otra página en el mismo WebView, pero sí en uno recién creado (como al abrir en
     * pestaña nueva): se recrea el de la pestaña. Se pierde el historial de «atrás» de esa pestaña.
     */
    private fun cargarEnWebLimpia(p: Pestana, w: WebView, url: String): Boolean {
        if (p.web !== w || p.sinConexion || p.appWeb || p.lectura || p.esEmergente) return false
        // Un WebView sin estrenar no tiene dirección: así no se recrea en bucle.
        val anterior = w.url ?: return false
        if (!esHostYoutube(Omnibox.hostDe(url)) || esHostYoutube(Omnibox.hostDe(anterior))) return false
        contenedor.removeView(w)
        w.stopLoading()
        w.destroy()
        p.web = null
        p.inicio = false
        p.url = url
        p.pendiente = url
        p.cargada = false
        p.suspendida = false
        p.estadoSuspendida = null
        if (p === actual) activar(p)
        return true
    }

    private fun esHostYoutube(host: String): Boolean {
        val h = host.lowercase()
        return h == "youtube.com" || h.endsWith(".youtube.com") || h == "youtu.be"
    }

    private fun preguntarHttp(p: Pestana, w: WebView, url: String, motivo: String?, esEnlace: Boolean) {
        val host = Omnibox.hostDe(url).lowercase()
        val aviso = StringBuilder()
        aviso.append(host).append(" no ofrece una conexión cifrada (HTTPS).")
        if (motivo != null) aviso.append(" (").append(motivo).append(")")
        aviso.append("\n\nSi continúas, lo que veas o envíes puede ser leído o modificado por terceros. No escribas contraseñas ni datos personales.")
        val volver: () -> Unit = {
            if (!esEnlace) mostrarBloqueoHttp(w, url, motivo)
        }
        nuevoDialogo()
            .setTitle("Conexión sin cifrar")
            .setMessage(aviso.toString())
            .setPositiveButton("Volver") { _, _ -> volver() }
            .setNegativeButton("Continuar sin cifrar") { _, _ ->
                httpPermitido.add(host)
                w.loadUrl(url)
            }
            .setOnCancelListener { volver() }
            .show()
    }

    private fun mostrarBloqueoHttp(w: WebView, url: String, motivo: String?) {
        val destino = if (motivo != null) "https://" + url.substring(7) else url
        val texto = motivo ?: "Conexión sin cifrar bloqueada."
        w.loadDataWithBaseURL(destino, Paginas.error(paleta.colores, destino, texto), "text/html", "utf-8", destino)
    }

    private fun mostrarInicio(p: Pestana) {
        p.cargada = true
        p.pendiente = null
        p.inicio = true
        p.url = ""
        p.titulo = "Nueva pestaña"
        p.progreso = 100
        val w = webDe(p)
        w.setBackgroundColor(Color.parseColor(coloresInicio().fondo))
        w.loadDataWithBaseURL("optimo://inicio", paginaInicio(), "text/html", "utf-8", "optimo://inicio")
        if (p === actual) actualizarUi()
    }

    private fun paginaInicio(): String {
        val max = ajustes.inicioMaxAccesos
        val atajos = AccesosInicio.efectivos(ajustes, marcadores)
        val cfg = Paginas.ConfigInicio(
            ajustes.inicioTitulo, ajustes.inicioSubtitulo, ajustes.inicioBuscador, ajustes.inicioAccesos,
            max, ajustes.inicioCuadrados, ajustes.inicioEnlacePersonalizar, ajustes.inicioEscudo,
            if (ajustes.inicioApps == 2) emptyList() else AppsInstaladas.paraInicio(), ajustes.inicioApps == 0
        )
        return Paginas.inicio(coloresInicio(), Omnibox.motor(ajustes.motor), atajos, cfg)
    }

    /** Colores de la página de inicio según el tema elegido (por defecto, los del sistema). */
    private fun coloresInicio(): Colores {
        return when (ajustes.inicioTema) {
            "auto" -> paleta.colores
            "personalizado" -> Paginas.coloresPersonalizados(
                ajustes.inicioColorFondo, ajustes.inicioColorTexto, ajustes.inicioColorAcento, ajustes.inicioColorSuperficie
            )
            else -> Paginas.TEMAS_INICIO.firstOrNull { it.id == ajustes.inicioTema }?.colores ?: paleta.colores
        }
    }

    /** Vuelve a pintar las pestañas que muestran la página de inicio (tras cambiar su configuración). */
    private fun refrescarInicio() {
        for (q in pestanas) {
            val w = q.web ?: continue
            if (q.inicio) {
                w.setBackgroundColor(Color.parseColor(coloresInicio().fondo))
                w.loadDataWithBaseURL("optimo://inicio", paginaInicio(), "text/html", "utf-8", "optimo://inicio")
            }
        }
    }

    private fun fijarUrl(p: Pestana, url: String?) {
        if (url == null || p.sinConexion) return
        // Dirección interna que el WebView da a las páginas generadas por la app: nunca se muestra en la barra.
        if (url == "data:text/html;charset=utf-8;base64,") return
        if (p.appWeb && url.startsWith("http") && !AppLocal.esHostApp(Omnibox.hostDe(url).lowercase())) {
            // La pestaña salió de la aplicación web hacia otra web: vuelve a ser una pestaña normal.
            p.appWeb = false
            p.archivoLocal = false
        }
        if (url.startsWith("optimo://") || ((url.startsWith("data:") || url == "about:blank") && p.inicio)) {
            p.inicio = true
            p.url = ""
        } else {
            p.inicio = false
            p.url = url
            asegurarInicio()
        }
    }

    private fun ir(texto: String) {
        val r = Omnibox.resolver(texto, Omnibox.motor(ajustes.motor))
        when (r) {
            is Omnibox.Resolucion.Vacio -> return
            is Omnibox.Resolucion.Navegar -> cargarEnActual(r.url)
            is Omnibox.Resolucion.Buscar -> cargarEnActual(r.url)
            is Omnibox.Resolucion.Externo -> controlMedios.abrirExterno(r.url)
            is Omnibox.Resolucion.NoSoportado -> toast("Esquema no soportado: " + r.esquema)
        }
        omnibox.clearFocus()
        ocultarTeclado(omnibox)
    }

    private fun cargarEnActual(url: String) {
        if (controlLocales.esMarcadorLocal(url)) {
            controlLocales.abrirMarcadorLocal(url)
            return
        }
        val p = actual
        if (p == null) {
            nuevaPestana(url)
        } else {
            cargarEn(p, url)
            p.web?.requestFocus()
        }
    }

    private fun recargarOParar() {
        val p = actual ?: return
        val w = p.web ?: return
        if (p.progreso in 0..99) {
            w.stopLoading()
            p.progreso = 100
            actualizarUi()
        } else if (p.inicio) {
            mostrarInicio(p)
        } else {
            w.reload()
        }
    }

    private fun alternarMarcador() {
        val p = actual ?: return
        if (p.inicio || p.url.isEmpty()) {
            toast("No hay nada que guardar")
            return
        }
        val urlM = controlLocales.urlMarcador(p, false)
        if (urlM.isNotEmpty() && marcadores.contiene(urlM)) {
            controlLocales.quitarMarcadorUrl(urlM)
            toast("Marcador eliminado")
        } else {
            val nueva = controlLocales.urlMarcador(p, true)
            if (nueva.isEmpty()) return
            if (marcadores.contiene(nueva)) {
                toast("Ya estaba en marcadores")
            } else if (marcadores.agregar(tituloDe(p), nueva, 0L)) {
                toast("Marcador guardado (mantén pulsada ☆ para elegir carpeta)")
            } else {
                toast("Has alcanzado el máximo de marcadores")
            }
        }
        actualizarUi()
    }

    /** Lo que se está usando de verdad: la elección de esta pestaña o, si no hay, la regla del sitio. */
    private fun escritorioEfectivo(p: Pestana): Boolean = p.escritorio ?: ajustes.escritorioEn(hostDePagina(p.url))

    private fun alternarEscritorio() {
        val p = actual ?: return
        val ahora = !escritorioEfectivo(p)
        // Si coincide con la regla del sitio, la pestaña vuelve a seguir la regla (antes, con una regla de escritorio, no se podía quitar).
        p.escritorio = if (ahora == ajustes.escritorioEn(hostDePagina(p.url))) null else ahora
        val w = p.web ?: return
        w.settings.userAgentString = if (ahora) uaEscritorio else null
        w.settings.useWideViewPort = true
        w.settings.loadWithOverviewMode = true
        if (p.inicio) mostrarInicio(p) else w.reload()
        val host = ReglasUsuario.clave(hostDePagina(p.url))
        val pagina = !p.inicio && p.url.startsWith("http") && host.isNotEmpty() && !p.privada
        if (pagina && ahora != ajustes.escritorioEn(host)) {
            // Solo vale para esta pestaña: se ofrece dejarlo fijado para el sitio (así también vale en pestañas nuevas).
            avisoAccion.mostrar(
                if (ahora) "Versión de escritorio solo en esta pestaña" else "Versión móvil solo en esta pestaña", "Recordar en " + host, 7000L
            ) {
                ajustes.fijarEscritorioEn(host, ahora)
                p.escritorio = null
                toast((if (ahora) "Escritorio" else "Móvil") + " recordado para " + host)
            }
        } else {
            toast(if (ahora) "Versión de escritorio" else "Versión móvil")
        }
    }

    // ---------------------------------------------------------------- buscar en la pagina

    private fun mostrarBusqueda() {
        barraBuscar.visibility = View.VISIBLE
        campoBuscar.setText("")
        contadorBuscar.text = ""
        campoBuscar.requestFocus()
        mostrarTeclado(campoBuscar)
    }

    private fun buscarEnPagina(q: String) {
        val w = actual?.web ?: return
        if (q.isEmpty()) {
            w.clearMatches()
            contadorBuscar.text = ""
        } else {
            w.findAllAsync(q)
        }
    }

    private fun cerrarBusqueda() {
        if (barraBuscar.visibility == View.VISIBLE) {
            actual?.web?.clearMatches()
            barraBuscar.visibility = View.GONE
            ocultarTeclado(campoBuscar)
        }
    }

    // ---------------------------------------------------------------- menus y dialogos

    private fun si(b: Boolean): String = if (b) "sí" else "no"

    // ---------------------------------------------------------------- menú lateral (sustituye al menú ⋮ y a Ajustes)

    private fun mostrarMenu() {
        abrirMenuLateral()
    }

    private fun abrirMenuLateral(destino: String = MenuLateral.RAIZ) {
        MenuLateral(this, paleta, anfitrionMenu, ajustes, destino).mostrar()
    }

    /** Lo que el menú lateral pregunta y pide a esta pantalla. */
    private val anfitrionMenu = object : AnfitrionMenu {
        override fun pestana(): Pestana? = actual
        override fun ejecutar(a: AccionMenu) = ejecutarMenu(a)
        override fun estado(p: Pestana): EstadoEscudo = estadoEscudo(p)
        override fun cerradas(): Int = this@MainActivity.cerradas.size
        override fun paginasGuardadas(): Int = PaginasGuardadas.todas().size
        override fun listasEnlaces(): Int = ListasEnlaces.todas().size
        override fun enlacesRastreo(): Int = rastreoUI.enlacesAhora()

        override fun hayMedio(p: Pestana): Boolean {
            val m = p.medioDetectado
            return m != null && AppsMedia.apps(this@MainActivity, m, null).isNotEmpty()
        }

        override fun hayMega(p: Pestana): Boolean =
            !p.privada && ReproductorExterno.esMega(p.url) && AppsMedia.apps(this@MainActivity, p.url, null).isNotEmpty()

        override fun imagenesBloqueadas(p: Pestana): Boolean = p.web?.settings?.blockNetworkImage == true
        override fun escritorio(p: Pestana): Boolean = escritorioEfectivo(p)
        override fun mantenerActiva(p: Pestana): Boolean = marcadaFondo(p)
        override fun buscador(): String = Omnibox.motor(ajustes.motor).nombre
        override fun arranque(): String = nombreArranque()
        override fun htmlLocales(): String = nombreModoHtmlLocal()
        override fun abrirApp(url: String) = cargarEnActual(url)
        override fun oscurecer(): Boolean = ajustes.oscurecerPaginas
        override fun ahorro(): String = NOMBRES_AHORRO[ajustes.ahorroDatos]
        override fun devCaptura(): Boolean = ajustes.devCaptura
        override fun buscarTodo(consulta: String) = abrirBuscador(consulta)
    }

    // ---------------------------------------------------------------- buscador universal (BuscadorUniversal.kt)

    private fun abrirBuscador(consulta: String = "") {
        BuscadorUniversal(this, paleta, anfitrionBuscador, actual?.privada == true, consulta).mostrar()
    }

    private val anfitrionBuscador = object : AnfitrionBuscador, ConCopia by comun, ConCompartir by comun {
        override fun pestanas(): List<Pestana> = ArrayList(pestanas)
        override fun activa(): Pestana? = actual
        override fun activar(p: Pestana) = this@MainActivity.activar(p)
        override fun cerrar(p: Pestana) = cerrarPestana(p)
        override fun cerradas(): List<Pair<String, String>> = ArrayList(this@MainActivity.cerradas)

        override fun reabrirCerrada(url: String) {
            this@MainActivity.cerradas.removeAll { it.first == url }
            nuevaPestana(url)
        }

        override fun marcadores(): Marcadores = this@MainActivity.marcadores
        override fun historial(): List<Entrada> = this@MainActivity.historial.todos()
        override fun descargas(): List<RegistroDescarga> = ListaDescargas.todas()

        override fun abrirUrl(url: String, donde: Int) {
            when (donde) {
                0 -> cargarEnActual(url)
                1 -> nuevaPestana(url)
                else -> nuevaPestana(url, true)
            }
        }

        override fun editarMarcador(m: Marcador) {
            editorMarcador.editar("Editar marcador", m.titulo, m.url, m.carpeta) { t, u, c ->
                val ok = marcadores.actualizar(m, t, u, c)
                if (!ok) toast("Ya existe un marcador con esa dirección")
                actualizarUi()
                ok
            }
        }

        override fun abrirDescarga(r: RegistroDescarga) {
            if (!GestorDescargas(this@MainActivity).abrir(r, false)) toast("No se puede abrir este archivo")
        }

        override fun compartirDescarga(r: RegistroDescarga) {
            if (!GestorDescargas(this@MainActivity).compartir(listOf(r))) toast("No se puede compartir este archivo")
        }

        override fun abrirGuardada(pg: PaginaGuardada) = abrirSinConexion(pg)
        override fun verLista(l: ListaEnlaces) = anfitrionGuardados.verLista(l)
        override fun editarRegla(host: String) = mostrarReglasUsuario(host.ifEmpty { null })
        override fun ejecutar(a: AccionMenu) = ejecutarMenu(a)
        override fun abrirMenu(pagina: String) = abrirMenuLateral(pagina)
    }

    // ---------------------------------------------------------------- privacidad y datos (CentroPrivacidad.kt)

    private val limpieza by lazy {
        LimpiezaDatos(this, ajustes, historial, { pestanas.mapNotNull { q -> q.web } }, { cerradas.clear() })
    }

    private fun nuevoCentroPrivacidad(
        pagina: String = CentroPrivacidad.RESUMEN, sitio: String = "", filtro: Int = 0
    ): CentroPrivacidad = CentroPrivacidad(this, paleta, ajustes, historial, limpieza, anfitrionPrivacidad, pagina, sitio, filtro)

    private fun abrirPrivacidad(pagina: String = CentroPrivacidad.RESUMEN, sitio: String = "", filtro: Int = 0) {
        nuevoCentroPrivacidad(pagina, sitio, filtro).mostrar()
    }

    private val anfitrionPrivacidad = object : AnfitrionPrivacidad, ConAviso by comun, ConCopia by comun, ConMenu by comun, ConAnuncios by comun {
        override fun pestana(): Pestana? = actual
        override fun paginasGuardadas() = abrirGuardados(PantallaGuardados.PAGINAS)
        override fun listasEnlaces() = abrirGuardados(PantallaGuardados.LISTAS)
        override fun reglasDe(sitio: String) = mostrarReglasUsuario(sitio)
        override fun almacenamientoDe(p: Pestana) = inspeccionarAlmacenamiento(p)
        override fun borrarSesionGuardada() = this@MainActivity.borrarSesionGuardada()

        override fun hostsAbiertos(): List<String> =
            pestanas.filter { q -> !q.privada && !q.inicio && q.url.startsWith("http") }
                .map { q -> ReglasUsuario.clave(Omnibox.hostDe(q.url)) }

        override fun paginaAbiertaEn(host: String): Pestana? =
            pestanas.firstOrNull { q ->
                !q.privada && !q.inicio && q.web != null && q.url.startsWith("http") &&
                    dominioBase(Omnibox.hostDe(q.url)) == dominioBase(host)
            }
    }

    // ---------------------------------------------------------------- aspecto (Aspecto.kt) y pestañas (GestorPestanas.kt)

    private fun abrirAspecto(pagina: String = PanelAspecto.RAIZ) {
        PanelAspecto(this, paleta, ajustes, anfitrionAspecto, pagina).mostrar()
    }

    private fun mostrarPestanas() {
        GestorPestanas(this, paleta, anfitrionPestanas, actual?.privada == true).mostrar()
    }

    /** Activa el modo de tocar un elemento de la página para ocultarlo o cambiarlo. */
    private fun ocultarElementoTocando() {
        val p = actual
        if (p == null || p.inicio) {
            toast("Abre una página primero")
            return
        }
        p.eligiendo = true
        p.eligiendoElemento = true
        toast("Toca el elemento que quieres ocultar o cambiar")
    }

    /** Aplica a las páginas abiertas el alto contraste, las animaciones y el zoom forzado, y a las nuevas por script de inicio. */
    private fun aplicarVisibilidadWeb() {
        reinstalarAnuncios()
        for (q in pestanas) {
            val w = q.web ?: continue
            w.evaluateJavascript(anuncios.guionAccesibilidad(), null)
        }
    }

    private val anfitrionAspecto = object : AnfitrionAspecto, ConAviso by comun, ConMenu by comun {
        override fun pestana(): Pestana? = actual
        override fun ocultarElemento() = ocultarElementoTocando()

        override fun quitarCapa() {
            val p = actual
            if (p != null) quitarMuros(p)
        }

        override fun reglasDe(sitio: String) = mostrarReglasUsuario(sitio)

        override fun aplicarTexto() {
            for (q in pestanas) {
                val w = q.web ?: continue
                val h = if (q.url.startsWith("http")) ReglasUsuario.clave(Omnibox.hostDe(q.url)) else ""
                w.settings.textZoom = ajustes.textoZoomEfectivo(h)
            }
        }

        override fun aplicarVisibilidad() = aplicarVisibilidadWeb()

        override fun aplicarOscurecer() {
            avisoTemaPara.clear()
            for (q in pestanas) {
                val w = q.web
                if (w != null) aplicarAjustesWeb(w)
            }
            actual?.let { q -> if (q.url.startsWith("http")) revisarTemaClaro(q, Omnibox.hostDe(q.url).lowercase()) }
        }

        override fun aplicarBarra() = this@MainActivity.aplicarBarra()
        override fun nombreAhorro(): String = NOMBRES_AHORRO[ajustes.ahorroDatos]

        override fun ciclarAhorro() {
            ajustes.ahorroDatos = (ajustes.ahorroDatos + 1) % 3
            for (q in pestanas) {
                val w = q.web
                if (w != null) w.settings.blockNetworkImage = imagenesBloqueadas(w, hostDeWeb(w))
            }
            toast("Se aplica a las páginas que cargues desde ahora")
        }

        override fun refrescarInicio() = this@MainActivity.refrescarInicio()
        override fun accesosActuales(): List<Pair<String, String>> =
            AccesosInicio.efectivos(ajustes, marcadores).filter { AccesosInicio.valido(it.second) }.take(ajustes.inicioMaxAccesos)
        override fun coloresInicio(): Colores = this@MainActivity.coloresInicio()
        override fun normalizarUrl(texto: String): String? = this@MainActivity.normalizarUrl(texto)
    }

    private val anfitrionPestanas = object : AnfitrionPestanas, ConAviso by comun, ConCopia by comun, ConCompartir by comun {
        override fun pestanas(): List<Pestana> = ArrayList(this@MainActivity.pestanas)
        override fun actual(): Pestana? = this@MainActivity.actual
        override fun titulo(p: Pestana): String = tituloDe(p)
        override fun sonando(): Pestana? = this@MainActivity.sonando
        override fun activar(p: Pestana) = this@MainActivity.activar(p)
        override fun cerrar(p: Pestana) = cerrarPestana(p)
        override fun silenciar(p: Pestana) = alternarSilencio(p)

        override fun dormir(p: Pestana, alTerminar: (Boolean) -> Unit) {
            val w = p.web
            if (w == null || !elegibleSuspension(p)) {
                alTerminar(false)
                return
            }
            w.evaluateJavascript(JS_PUEDE_SUSPENDER) { r ->
                val ok = r == "0" && p.web === w && pestanas.contains(p) && elegibleSuspension(p)
                if (ok) suspender(p)
                alTerminar(ok)
            }
        }

        override fun nueva(privada: Boolean) {
            abrirInicio(privada)
        }

        override fun cerradas(): Int = this@MainActivity.cerradas.size
        override fun reabrir() = mostrarCerradas()
        override fun cerrarTodas() = this@MainActivity.cerrarTodas()
        override fun mover(p: Pestana, indice: Int) = GruposPestanas.mover(this@MainActivity.pestanas, p, indice)
        override fun fijar(p: Pestana, fija: Boolean) = GruposPestanas.fijar(this@MainActivity.pestanas, p, fija)

        override fun marcar(p: Pestana): Boolean {
            val u = p.url
            return u.startsWith("http") && !marcadores.contiene(u) && marcadores.agregar(tituloDe(p), u, 0L)
        }

        override fun miniatura(p: Pestana): android.graphics.Bitmap? = Miniaturas.obtener(p)

        override fun capturarActual() {
            val a = this@MainActivity.actual
            if (a != null) Miniaturas.capturar(a)
        }

        override fun comprobarSonido(alCambiar: () -> Unit) {
            comprobarSuenanTodas()
            manejadorPrincipal.postDelayed({ alCambiar() }, 700L)
        }

        override fun usoHace(p: Pestana): Long = android.os.SystemClock.elapsedRealtime() - p.ultimoUsoMs
    }

    // ---------------------------------------------------------------- guardados (Guardados.kt)

    private val editorMarcador by lazy {
        EditorMarcador(this, paleta, marcadores, anfitrionGuardados) { actual?.privada == true }
    }

    private fun abrirGuardados(pestana: String = PantallaGuardados.MARCADORES, carpeta: Long = 0L) {
        PantallaGuardados(
            this, paleta, marcadores, historial, anfitrionGuardados, editorMarcador, actual?.privada == true, pestana, carpeta
        ).mostrar()
    }

    private val anfitrionGuardados = object : AnfitrionGuardados, ConAviso by comun, ConCopia by comun, ConMenu by comun, ConCompartir by comun {
        override fun abrir(url: String) = cargarEnActual(url)

        override fun abrirNueva(url: String) {
            nuevaPestana(url)
        }

        override fun quitarMarcador(url: String) = controlLocales.quitarMarcadorUrl(url)
        override fun esLocal(url: String): Boolean = controlLocales.esMarcadorLocal(url)

        override fun descripcionLocal(url: String): String =
            if (url.contains("#app=")) "Archivo del dispositivo (aplicación web)" else "Archivo del dispositivo (sin conexión)"

        override fun normalizarUrl(texto: String): String? = this@MainActivity.normalizarUrl(texto)
        override fun refrescarUi() = actualizarUi()
        override fun abrirSinConexion(pg: PaginaGuardada) = this@MainActivity.abrirSinConexion(pg)

        override fun verLista(l: ListaEnlaces) {
            val p = actual
            rastreoUI.mostrarEnlaces(p?.privada == true, l.nombre, l.fuente, l.items, nueva = false, deRastreo = false)
        }

        override fun rastrearDeNuevo(l: ListaEnlaces) {
            rastreoUI.configurar(l.fuente, false, l.items.map { it.url }.toSet())
        }

        override fun descargas() = abrirDescargas()
        override fun ajustesHistorial() = abrirPrivacidad(CentroPrivacidad.HISTORIAL)
        override fun borrarPorRango(volver: () -> Unit) = nuevoCentroPrivacidad().elegirRangoBorrado(volver)
        override fun borrarHistorialDe(sitio: String) = limpieza.quitarHistorialDe(sitio)
        override fun cerradas(): Int = this@MainActivity.cerradas.size
        override fun reabrir() = mostrarCerradas()

        override fun borrarDatosApp(espacio: String) = limpieza.borrarDatosSitio(AppLocal.host(espacio))
        override fun quitarApp(espacio: String) = controlLocales.quitarAppRegistrada(espacio)
        override fun datosConservados(espacio: String): Boolean = (ajustes.conservadoDe(AppLocal.host(espacio)) and Conservar.DATOS) != 0

        override fun conservarDatos(espacio: String, v: Boolean) {
            val h = AppLocal.host(espacio)
            val b = ajustes.conservadoDe(h)
            ajustes.fijarConservadoDe(h, if (v) b or Conservar.DATOS else b and Conservar.DATOS.inv())
        }
    }

    private fun ejecutarMenu(a: AccionMenu) {
        val p = actual
        when (a) {
            AccionMenu.NUEVA -> abrirInicio(false)
            AccionMenu.PRIVADA -> abrirInicio(true)
            AccionMenu.MARCADORES -> abrirGuardados(PantallaGuardados.MARCADORES)
            AccionMenu.HISTORIAL -> abrirGuardados(PantallaGuardados.HISTORIAL)
            AccionMenu.DESCARGAS -> abrirDescargas()
            AccionMenu.COMPARTIR -> if (p != null) compartir(p.url)
            AccionMenu.COPIAR_DIRECCION -> if (p != null) copiar(p.url)
            AccionMenu.IR_INICIO -> abrirInicio(p?.privada == true)
            AccionMenu.PROTECCION_PAGINA -> alPulsarEscudo()
            AccionMenu.CENTRO -> abrirCentro()
            AccionMenu.PRIVACIDAD -> abrirPrivacidad()
            AccionMenu.BUSCAR_PAGINA -> mostrarBusqueda()
            AccionMenu.LEER -> if (p != null) controlLectura.abrir(p)
            AccionMenu.ESCRITORIO -> alternarEscritorio()
            AccionMenu.MANTENER_ACTIVA -> alternarMantenerActiva()
            AccionMenu.PANTALLA -> entrarPaginaCompleta()
            AccionMenu.GUARDAR_SIN_CONEXION -> if (p != null) guardarSinConexion(p)
            AccionMenu.EXPORTAR_PAGINA -> if (p != null) ExportarPagina.mostrar(this, paleta, ajustes, p)
            AccionMenu.BUSCAR_ENLACES -> if (p != null) buscarEnlaces(p)
            AccionMenu.RASTREAR -> if (p != null) {
                if (rastreoUI.enMarcha) rastreoUI.verProgreso() else rastreoUI.configurar(p.url, p.privada)
            }
            AccionMenu.VER_RASTREO -> if (rastreoUI.enMarcha) rastreoUI.verProgreso() else rastreoUI.verUltimo()
            AccionMenu.CARGAR_IMAGENES -> {
                val w = p?.web
                if (w != null) {
                    w.settings.blockNetworkImage = false
                    w.reload()
                }
            }
            AccionMenu.PERSONALIZAR -> if (p != null) mostrarPersonalizarSitio(p)
            AccionMenu.COMPARTIR_REGLAS -> {
                if (p != null && !p.inicio && p.url.startsWith("http")) controlCopia.compartirSitio(ReglasUsuario.clave(Omnibox.hostDe(p.url)))
                else toast("Abre primero una página web")
            }
            AccionMenu.CORREO_TEMPORAL -> correo.abrir()
            AccionMenu.HERRAMIENTAS -> herramientas.alternar()
            AccionMenu.REPRODUCIR_MEDIO -> {
                val medio = p?.medioDetectado
                if (p != null && medio != null) controlMedios.elegirApp(medio, null, p, p.web?.settings?.userAgentString, p.titulo)
            }
            AccionMenu.GUARDAR_MEDIO -> {
                val medio = p?.medioDetectado
                if (p == null || medio == null || !EnlacesArchivo.esDescargable(medio) || ReproductorExterno.esMagnet(medio)) {
                    toast("No hay un vídeo que se pueda guardar en esta página")
                } else if (ReproductorExterno.esManifiesto(medio)) {
                    controlDescargas.descargarFlujo(medio, p.web?.settings?.userAgentString, p.url, p.privada, p.titulo)
                } else {
                    controlDescargas.descargar(EnlacesArchivo.destino(medio), p.web?.settings?.userAgentString, null, null, p.privada)
                }
            }
            AccionMenu.ABRIR_MEGA -> if (p != null) controlMedios.elegirApp(p.url, null, p, null, p.titulo)
            AccionMenu.PAGINAS_GUARDADAS -> abrirGuardados(PantallaGuardados.PAGINAS)
            AccionMenu.APPS_LOCALES -> abrirGuardados(PantallaGuardados.APPS)
            AccionMenu.INSTALAR_APP -> if (p != null) InstalarApp.iniciar(this, paleta, ajustes, p) { avisoPwa.refrescar() }
            AccionMenu.LISTAS_ENLACES -> abrirGuardados(PantallaGuardados.LISTAS)
            AccionMenu.REABRIR -> mostrarCerradas()
            AccionMenu.CERRAR_TODAS -> cerrarTodas()
            AccionMenu.SALIR -> cerrarOptimo()
            AccionMenu.MEDIA -> mostrarAjustesMedia()
            AccionMenu.SEGUNDO_PLANO -> mostrarSegundoPlano()
            AccionMenu.LECTURA_VOZ -> mostrarAjustesLectura()
            AccionMenu.BARRA -> abrirAspecto(PanelAspecto.BARRA)
            AccionMenu.ASPECTO -> abrirAspecto()
            AccionMenu.OCULTAR_ELEMENTO -> ocultarElementoTocando()
            AccionMenu.QUITAR_CAPA -> if (p != null) quitarMuros(p)
            AccionMenu.PESTANAS -> mostrarPestanas()
            AccionMenu.INICIO_AJUSTES -> abrirAspecto(PanelAspecto.INICIO)
            AccionMenu.OSCURECER -> {
                // Interruptor entre «Normal» y «Oscurecer»; desde «Claro» pasa a «Oscurecer».
                ajustes.modoPaginas = if (ajustes.modoPaginas == 1) 0 else 1
                avisoTemaPara.clear()
                for (q in pestanas) {
                    val w = q.web
                    if (w != null) aplicarAjustesWeb(w)
                }
                actual?.let { q -> if (q.url.startsWith("http")) revisarTemaClaro(q, Omnibox.hostDe(q.url).lowercase()) }
                toast("Páginas web: " + listOf("normal", "oscurecer", "claro")[ajustes.modoPaginas])
            }
            AccionMenu.AHORRO -> {
                ajustes.ahorroDatos = (ajustes.ahorroDatos + 1) % 3
                for (q in pestanas) {
                    val w = q.web
                    if (w != null) w.settings.blockNetworkImage = imagenesBloqueadas(w, hostDeWeb(w))
                }
                toast("Se aplica a las páginas que cargues desde ahora")
            }
            AccionMenu.MOTOR -> elegirMotor()
            AccionMenu.ARRANQUE -> elegirArranque()
            AccionMenu.DEV_CAPTURA -> {
                ajustes.devCaptura = !ajustes.devCaptura
                reinstalarDev()
                toast("Recarga las páginas abiertas para aplicarlo")
            }
            AccionMenu.COPIA -> controlCopia.mostrar()
            AccionMenu.ACERCA -> acercaDe()
            AccionMenu.BUSCADOR -> abrirBuscador()
            AccionMenu.SCRIPTS_GLOBALES -> if (p != null) ScriptsSitio(this, paleta, anfitrionScripts, p, ReglasUsuario.GLOBAL).mostrar()
            AccionMenu.SCRIPTS_SITIO -> {
                val sitio = if (p != null && !p.inicio && p.url.startsWith("http")) ReglasUsuario.clave(Omnibox.hostDe(p.url)) else ""
                if (p != null && sitio.isNotEmpty()) editarJsSitio(p, sitio) else toast("Abre primero una página web")
            }
        }
    }

    // ---------------------------------------------------------------- ventanas emergentes y redirecciones

    private fun mismoSitio(a: String, b: String): Boolean = dominioBase(a) == dominioBase(b)

    /** La emergente oculta pasa el control: se muestra. */
    private fun mostrarEmergente(q: Pestana) {
        if (!q.oculta || !pestanas.contains(q)) return
        q.oculta = false
        activar(q)
    }

    /** Cierra una emergente bloqueada y devuelve a la pestaña de origen. Se puede llamar desde cualquier hilo. */
    private fun cerrarEmergente(q: Pestana) {
        if (q.cerrando) return
        q.cerrando = true
        val origen = q.abiertaPor
        contarEmergente(origen)
        manejadorPrincipal.post {
            if (!pestanas.contains(q)) return@post
            val eraActual = q === actual
            q.oculta = false
            cerrarPestana(q)
            if (eraActual && origen != null && pestanas.contains(origen)) activar(origen)
            toast("Pestaña emergente bloqueada")
            if (origen === actual) actualizarUi()
        }
    }

    /**
     * Vigila una emergente no confiable en sus primeros segundos: se cierra si va a un dominio de anuncios o, en modo estricto,
     * a un sitio distinto del enlace que se tocó. Devuelve true si se ha cerrado. Si la dirección pasa, se muestra la pestaña.
     * Se llama desde el hilo de red (shouldInterceptRequest) y desde el principal.
     */
    private fun vigilarEmergente(q: Pestana, uri: Uri): Boolean {
        if (android.os.SystemClock.uptimeMillis() - q.nacidoMs > 15000L) return false
        val host = (uri.host ?: "").lowercase()
        if (host.isEmpty()) return false
        // «Ver sin protección»: no se cierra nada en los sitios pausados (la emergente cuenta con el sitio de la pestaña que la abrió o con el suyo).
        if (proteccionSitio.pausadoEn(q.url) || ajustes.bloqueoPausadoEn(host)) return false
        val anuncio = ajustes.bloquearAnuncios && AdBlock.bloquea(host)
        val esperado = q.enlaceEsperado
        val otroSitio = esperado != null && !mismoSitio(host, esperado)
        if (anuncio || otroSitio) {
            cerrarEmergente(q)
            return true
        }
        q.enlaceEsperado = null
        if (q.oculta) manejadorPrincipal.post { mostrarEmergente(q) }
        return false
    }

    /**
     * Navegación de la propia pestaña que inicia la página (no tú): se bloquea si va a un dominio de anuncios o, sin que hayas
     * tocado nada en 5 s, a otro sitio. Los redirects HTTP normales (acortadores, inicio de sesión) y los sitios con permiso pasan.
     */
    private fun bloquearNavegacionAutomatica(p: Pestana, uri: Uri, request: WebResourceRequest): Boolean {
        if (request.isRedirect) return false
        if (p.inicio || p.url.isEmpty()) return false
        val host = (uri.host ?: "").lowercase()
        if (host.isEmpty()) return false
        val actualHost = Omnibox.hostDe(p.url).lowercase()
        if (ajustes.bloqueoPausadoEn(actualHost)) return false // «Ver sin protección»
        // El modo del sitio (si lo tiene) manda: «permitir todas» deja pasar; recomendado y estricto bloquean aunque el ajuste general no.
        val modoSitio = ajustes.emergentesEn(actualHost)
        if (modoSitio == 2) return false
        if (modoSitio < 0 && (!ajustes.bloquearRedirecciones || ajustes.emergentes == 2)) return false
        val aAnuncio = ajustes.bloquearAnuncios && !mismoSitio(host, actualHost) && AdBlock.bloquea(host)
        val sinTocar = !request.hasGesture() && !mismoSitio(host, actualHost) &&
            android.os.SystemClock.uptimeMillis() - p.toqueMs > 5000L
        if (!aAnuncio && !sinTocar) return false
        contarEmergente(p, true)
        toast(if (aAnuncio) "Redirección a anuncios bloqueada" else "Redirección automática bloqueada (" + host + ")")
        if (p === actual) actualizarUi()
        return true
    }

    private fun mostrarAjustesEmergentes() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        val modos = listOf(
            "Bloquear las de anuncios (recomendado)",
            "Estricto: solo si tocas un enlace",
            "Permitir todas (como antes)"
        )
        items.add(Pair("Pestañas emergentes: " + modos[ajustes.emergentes]) { elegirModoEmergentes() })
        items.add(Pair("Bloquear redirecciones automáticas: " + si(ajustes.bloquearRedirecciones)) {
            ajustes.bloquearRedirecciones = !ajustes.bloquearRedirecciones
            mostrarAjustesEmergentes()
        })
        items.add(Pair("Sitios con permiso (" + ajustes.emergentesPermitidos().size + ")…") { editarSitiosEmergentes() })
        opciones("Ventanas emergentes y redirecciones", items)
    }

    private fun elegirModoEmergentes() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun modo(n: Int, texto: String) {
            items.add(Pair((if (ajustes.emergentes == n) "● " else "") + texto) {
                ajustes.emergentes = n
                mostrarAjustesEmergentes()
            })
        }
        modo(0, "Bloquear las de anuncios (recomendado): cierra las pestañas que van a dominios de las listas y limita a una por toque y cada 4 s")
        modo(1, "Estricto: solo se abren si tocas un enlace y la pestaña va a ese mismo sitio (puede romper algún inicio de sesión)")
        modo(2, "Permitir todas (como antes de 1.9.1)")
        opciones("Pestañas emergentes", items)
    }

    private fun editarSitiosEmergentes() {
        val sitios = ajustes.emergentesPermitidos().sorted()
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (h in sitios) {
            items.add(Pair("✕ " + h) {
                ajustes.permitirEmergentes(h, false)
                editarSitiosEmergentes()
            })
        }
        items.add(Pair("Listo") { mostrarAjustesEmergentes() })
        opciones(if (sitios.isEmpty()) "Ningún sitio con permiso (se añaden desde el menú ⋮ de cada página)" else "Sitios con permiso (toca uno para quitarlo)", items)
    }

    // ---------------------------------------------------------------- ajustes de la pantalla de inicio


    /** Como pedirTexto, pero admite dejar el campo vacío (para quitar el título o el subtítulo). */
    private fun pedirTextoOpcional(titulo: String, inicial: String, alAceptar: (String) -> Unit) {
        Dialogos.texto(this, paleta, actual?.privada == true, titulo, inicial, true) { t -> alAceptar(t.take(80)) }
    }

    private fun abrirMultimedia(pagina: String) {
        PanelMultimedia(this, paleta, ajustes, anfitrionMultimedia, pagina).mostrar()
    }

    private fun mostrarAjustesMedia() = abrirMultimedia(PanelMultimedia.MEDIA)
    private fun mostrarSegundoPlano() = abrirMultimedia(PanelMultimedia.SEGUNDO_PLANO)
    private fun mostrarAjustesLectura() = abrirMultimedia(PanelMultimedia.LECTURA)

    private val anfitrionWeb = object : AnfitrionWeb, ConAviso by comun {
        override fun ofrecerUserscript(p: Pestana, url: String) { this@MainActivity.ofrecerUserscript(p, url) }

        override fun paleta(): Paleta = paleta
        override fun uaEscritorio(): String = uaEscritorio
        override fun controlMedios(): ControlMedios = this@MainActivity.controlMedios
        override fun anuncios(): MotorAnuncios = this@MainActivity.anuncios
        override fun httpPermitido(): MutableSet<String> = this@MainActivity.httpPermitido
        override fun esActual(p: Pestana): Boolean = p === actual

        override fun nuevaPestana(url: String) {
            this@MainActivity.nuevaPestana(url)
        }

        override fun cargarUrl(p: Pestana, w: WebView, url: String, esEnlace: Boolean) = this@MainActivity.cargarUrl(p, w, url, esEnlace)
        override fun vigilarEmergente(p: Pestana, uri: Uri): Boolean = this@MainActivity.vigilarEmergente(p, uri)
        override fun bloquearNavegacionAutomatica(p: Pestana, uri: Uri, request: WebResourceRequest): Boolean =
            this@MainActivity.bloquearNavegacionAutomatica(p, uri, request)

        override fun prepararNavegacion(p: Pestana, w: WebView, host: String) = this@MainActivity.prepararNavegacion(p, w, host)
        override fun preguntarHttp(p: Pestana, w: WebView, url: String, motivo: String?, esEnlace: Boolean) =
            this@MainActivity.preguntarHttp(p, w, url, motivo, esEnlace)

        override fun abrirAspecto(pagina: String) = this@MainActivity.abrirAspecto(pagina)
        override fun abrirCentro() = this@MainActivity.abrirCentro()
        override fun abrirMarcadorLocal(url: String) = controlLocales.abrirMarcadorLocal(url)
        override fun abrirAppInstalada(id: String) {
            val x = AppsInstaladas.obtener(id)
            if (x != null) startActivity(AppsInstaladas.intentAbrir(this@MainActivity, x))
        }
        override fun paginaLista(p: Pestana, w: WebView, url: String) {
            if (::avisoPwa.isInitialized) avisoPwa.alTerminarPagina(p, w, url)
        }
        override fun bloqueoPausadoEn(url: String): Boolean = proteccionSitio.pausadoEn(url)
        override fun hostDePagina(url: String): String = this@MainActivity.hostDePagina(url)
        override fun solicitarRefrescoEscudo(p: Pestana) = this@MainActivity.solicitarRefrescoEscudo(p)
        override fun fijarUrl(p: Pestana, url: String?) = this@MainActivity.fijarUrl(p, url)
        override fun actualizarUi() = this@MainActivity.actualizarUi()
        override fun activar(p: Pestana) = this@MainActivity.activar(p)
        override fun quitarVista(v: WebView) = contenedor.removeView(v)
        override fun nuevoDialogo(): DialogoHoja = this@MainActivity.nuevoDialogo()

        override fun detenerLecturaDe(p: Pestana) = controlLectura.alNavegar(p)

        override fun agenteAlEmpezar(w: WebView) = agenteDev.alEmpezar(w)
        override fun silenciadorAlEmpezar(w: WebView, silenciada: Boolean) = silenciador.alEmpezar(w, silenciada)

        override fun devAlNavegar(p: Pestana) {
            if (p === actual && ::herramientas.isInitialized) herramientas.alNavegar()
        }

        override fun devAlCargada(p: Pestana) {
            if (p === actual && ::herramientas.isInitialized) herramientas.alCargada()
        }

        override fun agregarHistorial(titulo: String, url: String) {
            historial.agregar(Entrada(titulo, url, System.currentTimeMillis()))
        }
    }

    private val anfitrionChrome = object : AnfitrionChrome, ConAviso by comun {
        override fun mensajeLectura(p: Pestana, texto: String) = controlLectura.alMensaje(p, texto)

        override fun esMensajeDelAgente(msg: String): Boolean =
            msg.startsWith(agenteDev.marca) || msg.take(40).contains(agenteDev.nonce)

        override fun progresoCambiado(p: Pestana) {
            if (p === actual) actualizarProgreso()
        }

        override fun contarEmergente(p: Pestana) = this@MainActivity.contarEmergente(p)
        override fun crearPestanaEmergente(p: Pestana, libre: Boolean): Pestana? = crearPestana(p.privada, null, true, libre)

        override fun mostrarEmergenteTras(nueva: Pestana, ms: Long) {
            manejadorPrincipal.postDelayed({ mostrarEmergente(nueva) }, ms)
        }

        override fun webDe(p: Pestana): WebView = this@MainActivity.webDe(p)

        override fun cerrarSiExiste(p: Pestana) {
            Handler(Looper.getMainLooper()).post {
                if (pestanas.contains(p)) cerrarPestana(p)
            }
        }

        @Suppress("DEPRECATION")
        override fun elegirArchivos(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
            selectorArchivos?.onReceiveValue(null)
            selectorArchivos = callback
            return try {
                startActivityForResult(params.createIntent(), REQ_ARCHIVO)
                true
            } catch (e: Exception) {
                selectorArchivos = null
                false
            }
        }

        override fun tienePermiso(permiso: String): Boolean = checkSelfPermission(permiso) == PackageManager.PERMISSION_GRANTED

        override fun pedirPermisosWeb(request: PermissionRequest, recursos: Array<String>, faltan: List<String>) {
            pendientePermisosWeb = Pair(request, recursos)
            requestPermissions(faltan.toTypedArray(), REQ_PERMISOS_WEB)
        }

        override fun pedirUbicacion(callback: GeolocationPermissions.Callback, origen: String) {
            pendienteUbicacion = Pair(callback, origen)
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), REQ_UBICACION)
        }

        override fun nuevoDialogo(): DialogoHoja = this@MainActivity.nuevoDialogo()

        override fun elegirDuracionPermiso(sitio: String, tipos: List<String>, conceder: () -> Unit, denegar: () -> Unit) =
            this@MainActivity.elegirDuracionPermiso(sitio, tipos, conceder, denegar)

        override fun mostrarVistaCompleta(view: View, callback: WebChromeClient.CustomViewCallback?) {
            if (vistaCompleta != null) {
                callback?.onCustomViewHidden()
                return
            }
            vistaCompleta = view
            callbackCompleta = callback
            pantallaCompleta.addView(
                view,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
            pantallaCompleta.visibility = View.VISIBLE
            principal.visibility = View.GONE
            ajustarBarrasSistema(true)
        }

        override fun ocultarVistaCompleta() = quitarPantallaCompleta()
    }

    private val anfitrionControlMedios = object : AnfitrionControlMedios, ConAviso by comun, ConCopia by comun {
        override fun pestanaActual(): Pestana? = actual
        override fun cargarEnActual(url: String) = this@MainActivity.cargarEnActual(url)
        override fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>) = this@MainActivity.opciones(titulo, items)
        override fun nuevoDialogo(): DialogoHoja = this@MainActivity.nuevoDialogo()
        override fun volverAAjustesMedia() = mostrarAjustesMedia()
    }

    private val controlMedios by lazy { ControlMedios(this, paleta, ajustes, anfitrionControlMedios) }

    private val anfitrionControlLectura = object : AnfitrionControlLectura, ConAviso by comun {}

    private val controlLectura by lazy { ControlLectura(this, ajustes, paleta, anfitrionControlLectura) }

    private val anfitrionMultimedia = object : AnfitrionMultimedia, ConMenu by comun {
        override fun descripcionMedia(magnet: Boolean): String = controlMedios.descripcionModo(magnet)
        override fun elegirModoMedia(magnet: Boolean) = controlMedios.elegirModo(magnet)
        override fun nombresAudioPestanas(): List<String> = NOMBRES_AUDIO_PESTANAS
        override fun nombreSuspension(min: Int): String = this@MainActivity.nombreSuspension(min)

        override fun fijarSegundoPlano(activo: Boolean) {
            ajustes.segundoPlano = activo
            for (q in pestanas) q.web?.let { aplicarFondo(it) }
            if (activo) pedirPermisoNotificaciones()
            reinstalarAnuncios()
            toast("Recarga la página de YouTube para aplicarlo")
        }

        override fun abrirBateria() = abrirAjustesBateria()

        override fun probarVoz() = controlLectura.probarVoz()
        override fun abrirAjustesVoz() = controlLectura.abrirAjustesVoz()
    }

    private fun abrirAjustesBateria() {
        toast("Pon el ahorro de batería de Optimo en «Sin restricciones»")
        try {
            startActivity(
                Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + packageName))
            )
        } catch (e: Exception) {
            toast("No se pudo abrir los ajustes de la app")
        }
    }

    private fun abrirBloqueo(pagina: String, sitio: String? = null) {
        PanelBloqueo(this, paleta, ajustes, anfitrionBloqueo, pagina, sitio).mostrar()
    }

    private fun mostrarListas() = abrirBloqueo(PanelBloqueo.LISTAS)
    private fun elegirTecnicasAnuncios() = abrirBloqueo(PanelBloqueo.TECNICAS)
    private fun mostrarDominiosPropios() = abrirBloqueo(PanelBloqueo.DOMINIOS)
    private fun mostrarReglasUsuario(sitio: String? = null) = abrirBloqueo(PanelBloqueo.REGLAS, sitio)

    private val anfitrionBloqueo = object : AnfitrionBloqueo, ConAviso by comun, ConAnuncios by comun {
        override fun actualizarListas(forzarCompilar: Boolean) = this@MainActivity.actualizarListas(forzarCompilar)

        override fun aplicarTecnicas() {
            reinstalarAnuncios()
            toast("Recarga la página para aplicar los cambios")
        }

        override fun volverAProteccion() = abrirCentro()
        override fun compartirReglasSitio(sitio: String) = controlCopia.compartirSitio(sitio)
        override fun importarReglasSitio(alTerminar: () -> Unit) = controlCopia.importarSitio(alTerminar)
    }

    private fun actualizarListas(forzarCompilar: Boolean) {
        toast("Actualizando listas…")
        ListasManager.actualizarAsync(forzarCompilar) { mensaje -> toast(mensaje) }
    }

    private fun reinstalarDev() {
        for (q in pestanas) {
            val w = q.web
            if (w != null) agenteDev.instalar(w)
        }
    }

    private fun reinstalarAnuncios() {
        for (q in pestanas) {
            val w = q.web
            if (w != null) {
                anuncios.instalar(w)
                if (!q.appWeb) anonimato.instalar(w)
            }
        }
    }

    private fun elegirMotor() {
        val nombres = Array(Omnibox.MOTORES.size) { i -> Omnibox.MOTORES[i].nombre }
        var elegido = 0
        for (i in Omnibox.MOTORES.indices) {
            if (Omnibox.MOTORES[i].id == ajustes.motor) elegido = i
        }
        nuevoDialogo()
            .setTitle("Buscador")
            .setSingleChoiceItems(nombres, elegido) { d, i ->
                ajustes.motor = Omnibox.MOTORES[i].id
                d.dismiss()
                abrirMenuLateral(MenuLateral.GENERAL)
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun confirmarBorrado() {
        nuevoDialogo()
            .setTitle("Borrar datos de navegación")
            .setMessage("Se borrarán el historial, la caché y las cookies (se cerrarán tus sesiones en los sitios web). Los marcadores se conservan.")
            .setPositiveButton("Borrar") { _, _ ->
                limpieza.borrarDatosNavegacion()
                toast("Datos de navegación borrados")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }


    // ---------------------------------------------------------------- rastreador de enlaces (fase 1: la página abierta)

    private var enlacesPorExportar: String? = null

    /** Interfaz del rastreador (configurar, progreso y resultados); el motor está en Rastreador.kt. */
    private val rastreoUI by lazy { RastreadorUI(this, paleta, ajustes, anfitrionRastreador) }

    private val anfitrionRastreador = object : AnfitrionRastreador, ConAviso by comun, ConCopia by comun, ConCompartir by comun {
        override fun avisarConAccion(texto: String, boton: String, accion: () -> Unit) = avisoAccion.mostrar(texto, boton, 7000L, accion)
        override fun nuevaPestana(url: String, privada: Boolean) {
            this@MainActivity.nuevaPestana(url, privada)
        }
        override fun opciones(titulo: String, items: List<Pair<String, () -> Unit>>) = this@MainActivity.opciones(titulo, items)
        override fun pedirTexto(titulo: String, inicial: String, alAceptar: (String) -> Unit) = pedirTextoOpcional(titulo, inicial, alAceptar)
        override fun exportar(contenido: String, ext: String, mime: String, titulo: String) = exportarEnlaces(contenido, ext, mime, titulo)
        override fun hayAppPara(e: EnlaceEncontrado): Boolean = AppsMedia.apps(this@MainActivity, e.url, null).isNotEmpty()
        override fun abrirConApp(e: EnlaceEncontrado, privada: Boolean) {
            val p = actual ?: return
            controlMedios.elegirApp(e.url, null, p, null, e.nombre)
        }
        override fun enPantalla(): Boolean = this@MainActivity.enPantalla
    }

    /** Extrae los enlaces de la página abierta con `assets/enlaces/extraer.js` y los muestra clasificados. Solo mira esta página. */
    private fun buscarEnlaces(p: Pestana) {
        elegirTiposEnlaces("¿Qué enlaces buscar?", "Buscar", { buscarEnlaces(p) }) { ejecutarBusquedaEnlaces(p) }
    }

    /** Casillas con los tipos de enlace a buscar (se recuerdan) y botón de filtro propio. [reabrir] vuelve a mostrar esta ventana. */
    private fun elegirTiposEnlaces(titulo: String, boton: String, reabrir: () -> Unit, alAceptar: () -> Unit) {
        val tipos = TipoEnlace.values().filter { it != TipoEnlace.PROPIO }
        val marcados = BooleanArray(tipos.size) { (ajustes.enlacesTipos shr tipos[it].ordinal) and 1 != 0 }
        nuevoDialogo()
            .setTitle(titulo)
            .setMultiChoiceItems(Array(tipos.size) { tipos[it].etiqueta }, marcados) { _, i, v -> marcados[i] = v }
            .setPositiveButton(boton) { _, _ ->
                var m = 0
                for (i in tipos.indices) if (marcados[i]) m = m or (1 shl tipos[i].ordinal)
                ajustes.enlacesTipos = m
                alAceptar()
            }
            .setNeutralButton("Filtro propio…") { _, _ ->
                var m = 0
                for (i in tipos.indices) if (marcados[i]) m = m or (1 shl tipos[i].ordinal)
                ajustes.enlacesTipos = m
                pedirTextoOpcional("Filtro propio (extensiones, texto o /regex/, separados por comas)", ajustes.enlacesPropio) { t ->
                    ajustes.enlacesPropio = t
                    reabrir()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun ejecutarBusquedaEnlaces(p: Pestana) {
        val w = p.web
        if (w == null || p.suspendida) {
            toast("Abre la página antes de buscar enlaces")
            return
        }
        if (p.progreso in 0..99) toast("La página aún está cargando: puede faltar algún enlace")
        val js = try {
            assets.open("enlaces/extraer.js").bufferedReader().use { it.readText() }.trim()
        } catch (e: Exception) {
            toast("No se pudo preparar la búsqueda")
            return
        }
        toast("Buscando enlaces…")
        w.evaluateJavascript(js) { bruto ->
            val r = Enlaces.leerResultado(bruto)
            if (r == null) {
                toast("No se pudieron leer los enlaces de esta página")
            } else {
                val host = try { Uri.parse(r.url.ifEmpty { p.url }).host ?: "" } catch (e: Exception) { "" }
                val propio = ajustes.enlacesPropio.let { if (it.isBlank()) null else FiltroPropio(it) }
                val mascara = ajustes.enlacesTipos
                val todos = Enlaces.procesar(
                    r.crudos, host, r.titulo.ifBlank { p.titulo }, propio,
                    (mascara shr TipoEnlace.OTRO.ordinal) and 1 != 0, (mascara shr TipoEnlace.PAGINA.ordinal) and 1 != 0
                )
                    .filter { it.tipo == TipoEnlace.PROPIO || (mascara shr it.tipo.ordinal) and 1 != 0 }
                if (todos.isEmpty()) {
                    nuevoDialogo()
                        .setTitle("Sin resultados")
                        .setMessage("No hay enlaces de los tipos elegidos en esta página.")
                        .setPositiveButton("Cambiar tipos") { _, _ -> buscarEnlaces(p) }
                        .setNegativeButton("Cerrar", null)
                        .show()
                } else {
                    rastreoUI.mostrarEnlaces(
                        p.privada, r.titulo.ifBlank { p.titulo }, r.url.ifEmpty { p.url }, todos, nueva = true, deRastreo = false,
                        alCambiarTipos = { buscarEnlaces(p) }, alRepetirBusqueda = { ejecutarBusquedaEnlaces(p) }
                    )
                }
            }
        }
    }

    private fun exportarEnlaces(contenido: String, ext: String, mime: String, ft: String) {
        enlacesPorExportar = contenido
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = mime
        val base = ft.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_').take(40).ifEmpty { "enlaces" }
        i.putExtra(Intent.EXTRA_TITLE, "enlaces-" + base + "." + ext)
        try {
            startActivityForResult(i, REQ_EXPORTAR_ENLACES)
        } catch (e: Exception) {
            enlacesPorExportar = null
            toast("Este móvil no tiene selector de archivos")
        }
    }

    private fun escribirEnlaces(uri: Uri, contenido: String) {
        try {
            val bytes = contenido.toByteArray(Charsets.UTF_8)
            val salida = contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("sin salida")
            salida.use { it.write(bytes) }
            toast("Lista exportada")
        } catch (e: Exception) {
            toast("No se pudo guardar el archivo")
        }
    }


    // ---------------------------------------------------------------- rastreador de enlaces (fase 2: seguir enlaces)

    // ---------------------------------------------------------------- páginas guardadas (sin conexión)

    /** Guarda la página abierta (MHTML con sus recursos + instantánea del DOM) para leerla sin conexión. Nunca en pestañas privadas. */
    private fun guardarSinConexion(p: Pestana) {
        val w = p.web ?: return
        if (p.privada || p.sinConexion || p.appWeb || !p.url.startsWith("http")) return
        if (p.progreso in 0..99) {
            toast("Espera a que termine de cargar la página")
            return
        }
        if (PaginasGuardadas.todas().size >= PaginasGuardadas.MAX_PAGINAS) {
            toast("Máximo " + PaginasGuardadas.MAX_PAGINAS + " páginas guardadas: borra alguna")
            return
        }
        val id = PaginasGuardadas.nuevoId()
        val mht = PaginasGuardadas.archivoMht(id)
        val titulo = tituloDe(p)
        val url = p.url
        toast("Guardando…")
        try {
            w.saveWebArchive(mht.absolutePath, false) { ruta ->
                if (ruta == null || !mht.exists()) {
                    mht.delete()
                    toast("No se pudo guardar la página")
                } else if (mht.length() > PaginasGuardadas.MAX_BYTES_PAGINA) {
                    mht.delete()
                    toast("La página es demasiado grande para guardarla (máx. 25 MB)")
                } else {
                    capturarHtmlYRegistrar(w, id, titulo, url)
                }
            }
        } catch (e: Exception) {
            mht.delete()
            toast("No se pudo guardar la página")
        }
    }

    private fun capturarHtmlYRegistrar(w: WebView, id: Long, titulo: String, url: String) {
        w.evaluateJavascript(JS_DOM_INSTANTANEA) { r ->
            var tieneHtml = false
            val htmlArchivo = PaginasGuardadas.archivoHtml(id)
            try {
                if (r != null && r != "null") {
                    val valor = org.json.JSONTokener(r).nextValue()
                    if (valor is String && valor.isNotEmpty() && valor.length <= PaginasGuardadas.MAX_HTML_CARACTERES) {
                        htmlArchivo.writeText(valor, Charsets.UTF_8)
                        tieneHtml = true
                    }
                }
            } catch (e: Exception) {
                htmlArchivo.delete()
            }
            val mht = PaginasGuardadas.archivoMht(id)
            val bytes = mht.length() + (if (tieneHtml) htmlArchivo.length() else 0L)
            if (PaginasGuardadas.registrar(id, titulo, url, bytes, tieneHtml) == null) {
                mht.delete()
                htmlArchivo.delete()
                toast("No se pudo guardar la página")
            } else {
                toast("Página guardada para leer sin conexión")
            }
        }
    }

    /** Abre la página guardada en una pestaña visor: sin red, sin JavaScript; los enlaces se abren en una pestaña normal. */
    private fun abrirSinConexion(pg: PaginaGuardada) {
        val archivo = PaginasGuardadas.archivoMht(pg.id)
        if (!archivo.exists()) {
            toast("El archivo de esta página ya no existe")
            return
        }
        val q = crearPestana(false, null, true, false) ?: return
        q.sinConexion = true
        q.url = pg.url
        q.titulo = pg.titulo
        activar(q)
        q.web?.loadUrl("file://" + archivo.absolutePath)
    }

    // ---------------------------------------------------------------- borrar datos al salir

    // ---------------------------------------------------------------- retención y borrado del historial por rango



    // ---------------------------------------------------------------- qué se muestra al abrir Optimo

    private fun nombreArranque(): String =
        if (!ajustes.guardarSesion) "pantalla de inicio (no se guardan pestañas)"
        else if (ajustes.arranque == 1) "pantalla de inicio"
        else "última pestaña"

    private fun elegirArranque() {
        val modoActual = if (!ajustes.guardarSesion || ajustes.arranque == 1) 1 else 0
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(Pair((if (modoActual == 0) "● " else "") + "Última pestaña: continúa donde lo dejaste, con las demás pestañas abiertas") {
            ajustes.arranque = 0
            if (!ajustes.guardarSesion) {
                ajustes.guardarSesion = true
                toast("Activado: guardar pestañas abiertas al cerrar")
            }
            abrirMenuLateral(MenuLateral.GENERAL)
        })
        items.add(Pair((if (modoActual == 1) "● " else "") + "Pantalla de inicio: se abre una pestaña de inicio nueva (las pestañas guardadas quedan detrás)") {
            ajustes.arranque = 1
            abrirMenuLateral(MenuLateral.GENERAL)
        })
        opciones("Al abrir Optimo", items)
    }

    private fun nombreModoHtmlLocal(): String = when (ajustes.htmlLocalModo) {
        1 -> "Sin JavaScript"
        2 -> "Con JavaScript"
        3 -> "Aplicación web"
        else -> "Preguntar"
    }

    // ---------------------------------------------------------------- ajustes por sitio: emergentes y resumen

    private fun elegirEmergentesSitio(p: Pestana, sitio: String, alTerminar: () -> Unit = { mostrarPersonalizarSitio(p) }) {
        val actualModo = ajustes.emergentesEn(sitio)
        val nombresGeneral = listOf("recomendado", "estricto", "permitir todas")
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun modo(n: Int, texto: String) {
            items.add(Pair((if (actualModo == n) "● " else "") + texto) {
                ajustes.fijarEmergentesEn(sitio, n)
                toast("Emergentes en " + sitio + ": " + NOMBRES_EMERGENTES_SITIO[n + 1])
                alTerminar()
            })
        }
        modo(-1, "Según ajustes (ahora: " + nombresGeneral[ajustes.emergentes] + ")")
        modo(0, "Recomendado: cierra las pestañas que van a dominios de las listas y limita a una por toque")
        modo(1, "Estricto: solo se abren si tocas un enlace y la pestaña va a ese mismo sitio")
        modo(2, "Permitir todas en este sitio (también las redirecciones)")
        opciones("Ventanas emergentes en " + sitio, items)
    }

    // ---------------------------------------------------------------- bloquear un sitio a mano (candado) y «Mis dominios bloqueados»

    /** Dos etiquetas del tipo co.uk, com.ar…: sufijos públicos que no se ofrecen como «dominio padre» a bloquear. */
    private fun pareceSufijoPublico(d: String): Boolean {
        val i = d.indexOf('.')
        if (i <= 0 || d.indexOf('.', i + 1) >= 0) return false
        val a = d.substring(0, i)
        val b = d.substring(i + 1)
        val comunes = setOf("co", "com", "org", "net", "gov", "edu", "ac", "or", "ne", "go")
        return b.length == 2 && comunes.contains(a)
    }

    /** Lo que se puede bloquear para [host]: él mismo (sin «www.») y sus dominios padre, hasta dos etiquetas y sin sufijos públicos. */
    private fun candidatosBloqueo(host: String): List<String> {
        val res = ArrayList<String>()
        var h = host.lowercase().trim('.')
        if (h.startsWith("www.")) h = h.substring(4)
        if (UtilDominio.normalizar(h) == null) return res
        var d = h
        res.add(d)
        while (d.contains('.')) {
            d = d.substring(d.indexOf('.') + 1)
            if (d.contains('.') && !pareceSufijoPublico(d)) res.add(d)
        }
        return res
    }

    /** Candado › «Bloquear este sitio…»: elige qué bloquear (el sitio o un dominio padre) y sale de la página. */
    private fun bloquearSitio(p: Pestana) {
        val candidatos = candidatosBloqueo(Omnibox.hostDe(p.url))
        if (candidatos.isEmpty()) {
            toast("No se puede bloquear esta dirección")
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (d in candidatos) {
            val etiqueta = if (d == candidatos[0]) "Este sitio: " + d else "Todo " + d + " (incluye otros subdominios)"
            items.add(Pair<String, () -> Unit>(etiqueta, { aplicarBloqueoSitio(p, d) }))
        }
        items.add(Pair<String, () -> Unit>("Cancelar", { }))
        opciones("Bloquear y salir de esta página", items)
    }

    private fun aplicarBloqueoSitio(p: Pestana, d: String) {
        if (!ReglasUsuario.agregarDominio(d)) {
            toast("No se pudo bloquear " + d + " (ya estaba bloqueado o no es válido)")
            return
        }
        val aviso = if (ajustes.bloquearAnuncios) "" else " El bloqueo de anuncios está desactivado: actívalo para que surta efecto."
        toast("Bloqueado: " + d + ". Se revierte en Protección y privacidad › Mis dominios bloqueados." + aviso)
        // La página principal nunca se bloquea: si era una página de anuncios, se sale de ella.
        val w = p.web
        if (p.esEmergente) {
            cerrarEmergente(p)
        } else if (w != null && w.canGoBack()) {
            w.goBack()
        } else if (pestanas.size > 1) {
            cerrarPestana(p)
        } else {
            mostrarInicio(p)
        }
    }

    /** Candado › «Desbloquear este sitio…»: quita de tus dominios los que cubren la página abierta. */
    private fun desbloquearSitio(p: Pestana) {
        val host = Omnibox.hostDe(p.url).lowercase()
        val coinciden = ReglasUsuario.listaDominios().filter { d -> host == d || host.endsWith("." + d) }
        if (coinciden.isEmpty()) {
            toast("Este sitio no está en tus dominios bloqueados")
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (d in coinciden) {
            items.add(Pair<String, () -> Unit>("Desbloquear " + d, {
                ReglasUsuario.quitarDominio(d)
                toast("Desbloqueado: " + d + ". Recarga la página para ver el efecto")
            }))
        }
        opciones("Desbloquear este sitio", items)
    }

    // ---------------------------------------------------------------- excepciones de certificado

    // ---------------------------------------------------------------- copia de seguridad

    // ---------------------------------------------------------------- privacidad y datos guardados


    /** «Recordar…» en un permiso: 1 hora, 24 horas o siempre. Si se cierra sin elegir, se deniega (la petición no puede quedar colgada). */
    private fun elegirDuracionPermiso(sitio: String, tipos: List<String>, conceder: () -> Unit, denegar: () -> Unit) {
        var decidido = false
        nuevoDialogo()
            .setTitle("Recordar permiso en " + sitio)
            .setItems(arrayOf("Durante 1 hora", "Durante 24 horas", "Siempre en este sitio")) { _, i ->
                decidido = true
                for (t in tipos) {
                    when (i) {
                        0 -> ajustes.recordarPermisoTemporal(sitio, t, 60L * 60L * 1000L)
                        1 -> ajustes.recordarPermisoTemporal(sitio, t, 24L * 60L * 60L * 1000L)
                        else -> ajustes.recordarPermiso(sitio, t)
                    }
                }
                conceder()
            }
            .setNegativeButton("Denegar") { _, _ ->
                decidido = true
                denegar()
            }
            .setOnCancelListener { if (!decidido) denegar() }
            .show()
    }

    /** Dominios bloqueados en la página (solo lectura; el registro guarda los últimos 500 bloqueos). */
    private fun mostrarBloqueadosPagina(p: Pestana, h: String) {
        val lista = p.dev.bloqueadosPorHost()
        if (lista.isEmpty()) {
            toast("Sin bloqueos registrados")
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for ((dominio, n) in lista.take(40)) {
            items.add(Pair<String, () -> Unit>(dominio + " — " + n, { abrirPrivacidad(CentroPrivacidad.SITIO, h) }))
        }
        opciones("Bloqueados en esta página: " + p.bloqueados.get(), items)
    }

    /**
     * Cuenta lo que la página abierta tiene guardado (localStorage, sessionStorage, IndexedDB, Cache Storage).
     * IndexedDB y Cache Storage responden de forma asíncrona: se lanza la consulta y se lee el resultado un instante después.
     * Solo informa de la página abierta: Android no permite listar el almacenamiento de otros sitios.
     */
    private fun inspeccionarAlmacenamiento(p: Pestana) {
        val w = p.web ?: return
        w.evaluateJavascript(JS_ALMACEN_CONTAR, null)
        manejadorPrincipal.postDelayed({
            if (isFinishing || p.web !== w) return@postDelayed
            w.evaluateJavascript(JS_ALMACEN_LEER) { r ->
                val v = (r ?: "").trim('"').split(',')
                if (v.size != 4 || actual !== p) return@evaluateJavascript
                fun n(i: Int): String = if (v[i] == "-1") "no disponible" else v[i]
                val items = ArrayList<Pair<String, () -> Unit>>()
                items.add(Pair<String, () -> Unit>("localStorage: " + n(0) + " → borrar", { borrarAlmacen(p, "ls") }))
                items.add(Pair<String, () -> Unit>("sessionStorage: " + n(1) + " → borrar", { borrarAlmacen(p, "ss") }))
                items.add(Pair<String, () -> Unit>("IndexedDB: " + n(2) + " → borrar", { borrarAlmacen(p, "idb") }))
                items.add(Pair<String, () -> Unit>("Cache Storage: " + n(3) + " → borrar", { borrarAlmacen(p, "cache") }))
                opciones("Almacenamiento de " + Omnibox.hostDe(p.url), items)
            }
        }, 400L)
    }

    private fun borrarAlmacen(p: Pestana, que: String) {
        val js = when (que) {
            "ls" -> "try{localStorage.clear()}catch(e){}"
            "ss" -> "try{sessionStorage.clear()}catch(e){}"
            "idb" -> "try{indexedDB.databases().then(function(l){l.forEach(function(d){indexedDB.deleteDatabase(d.name)})})}catch(e){}"
            else -> "try{caches.keys().then(function(k){k.forEach(function(n){caches.delete(n)})})}catch(e){}"
        }
        p.web?.evaluateJavascript(js, null)
        toast("Borrado. Recarga la página")
    }

    /** Versión de la app tal como está instalada (la de build.gradle), para no escribirla a mano en cada entrega. */
    private fun versionInstalada(): String =
        try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }

    private fun acercaDe() {
        nuevoDialogo()
            .setTitle("Optimo " + versionInstalada())
            .setMessage(
                "Navegador ligero sobre WebView (motor Chromium).\n" +
                    "Motor en uso: " + (MotorWeb.estado()?.detalle() ?: "desconocido") + "\n" +
                    "Funciones: " + AplicacionTV.funcionesMotor() + "\n\n" +
                    "• Bloqueador de anuncios y rastreadores por dominio (" + (AdBlock.TOTAL + ListasManager.filtro.totalDominios) + " dominios, con las listas descargadas), con técnicas extra: vídeo de anuncio sustituido por uno vacío válido, scripts sustitutos, ocultar huecos y saltar anuncios (se eligen en Ajustes). Mantén pulsado un anuncio para ocultarlo o bloquear su dominio.\n" +
                    "• Ventanas emergentes: cierra las pestañas de anuncios, limita una por toque y bloquea redirecciones automáticas (Ajustes › Protección y privacidad; por sitio desde el escudo de la barra).\n" +
                    "• Silenciar pestañas: altavoz en la barra de direcciones (aparece si la pestaña suena o está silenciada), en el candado y en la lista de pestañas.\n" +
                    "• Pantalla de inicio editable (Ajustes › Pantalla de inicio): colores, accesos o marcadores, buscador, título e iconos.\n" +
                    "• Vídeos, audios, listas .m3u/.m3u8, torrents, magnets y enlaces de Mega: pregunta si abrirlos aquí o en otra app (Optimo Play u otras); se ajusta en Ajustes.\n" +
                    "• Reproducción en segundo plano (YouTube): sigue sonando con la pantalla bloqueada y, con un vídeo a pantalla completa, pasa a imagen en imagen al salir. Se activa o desactiva en Ajustes.\n" +
                    "• HTTPS primero. Si el sitio no lo ofrece, solo se abre por http si lo confirmas. Los certificados no válidos se bloquean (solo la red local permite continuar, tras confirmar).\n" +
                    "• Navegación privada: en Optimo TV es una ventana aparte (proceso y datos propios, que se borran al cerrarla), sin historial, sin descargas y sin capturas de pantalla.\n" +
                    "• Marcadores, historial, sesión y reglas se guardan cifrados con una clave del Keystore del dispositivo.\n" +
                    "• El modo oscuro de páginas es experimental y funciona mejor con el sistema en modo oscuro."
            )
            .setPositiveButton("Cerrar", null)
            .show()
    }

    /**
     * Sale de Optimo de una vez (sin retroceder pestaña por pestaña): cierra las pestañas privadas, guarda la sesión, para el servicio de
     * segundo plano y quita la app de recientes. Al terminar la actividad corre el «Al salir, borrar…». Si no se guardan las pestañas,
     * avisa antes de que se pierdan.
     */
    private fun cerrarOptimo() {
        if (!ajustes.guardarSesion && pestanas.size > 1) {
            Dialogos.confirmar(
                this, paleta, hayPrivadas(), "Cerrar Optimo",
                "Se cerrarán las " + pestanas.size + " pestañas abiertas y no se guardarán (el guardado de pestañas está desactivado).", "Cerrar Optimo"
            ) { salirDeOptimo() }
        } else {
            salirDeOptimo()
        }
    }

    private fun salirDeOptimo() {
        for (q in ArrayList(pestanas)) {
            if (q.privada) cerrarPestana(q)
        }
        guardarSesion()
        ServicioSegundoPlano.detener(this)
        VentanaPrivadaTV.cerrarTodas(this)
        finishAndRemoveTask()
    }

    private fun cerrarTodas() {
        val copia = ArrayList<Pestana>(pestanas)
        for (q in copia) {
            if (!q.fijada && !(q.inicio && !q.privada)) cerrarPestana(q)
        }
    }

    /** Pantalla de Descargas de Optimo (el código está en ControlDescargas.kt). */
    private fun abrirDescargas() = controlDescargas.abrirPanel(actual?.privada == true)

    private fun compartir(url: String) {
        val i = Intent(Intent.ACTION_SEND)
        i.type = "text/plain"
        i.putExtra(Intent.EXTRA_TEXT, url)
        startActivity(Intent.createChooser(i, "Compartir enlace"))
    }

    private fun copiar(texto: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("url", texto))
        toast("Copiado")
    }

    private fun actualizarBotonBorrar() {
        borrarTexto.visibility = if (omnibox.hasFocus() && omnibox.text.isNotEmpty()) View.VISIBLE else View.GONE
        if (::avisoPwa.isInitialized) avisoPwa.refrescar()
    }

    // ---------------------------------------------------------------- marcadores: gestor con carpetas

    private fun normalizarUrl(texto: String): String? {
        val t = texto.trim()
        if (t.isEmpty()) return null
        val esquema = Omnibox.esquemaExplicito(t)
        val u = when {
            esquema == "http" || esquema == "https" -> t
            esquema == null && Omnibox.pareceDominio(t) ->
                (if (Omnibox.esLocal(Omnibox.hostDe(t))) "http://" else "https://") + t
            else -> return null
        }
        return if (Omnibox.hostDe(u).isNotEmpty()) u else null
    }

    private fun pedirTexto(titulo: String, inicial: String, alAceptar: (String) -> Unit) {
        Dialogos.texto(this, paleta, actual?.privada == true, titulo, inicial, false, alAceptar)
    }

    /** Pulsación larga en ☆: guardar la página eligiendo nombre y carpeta, o editar su marcador. */
    private fun editarMarcadorActual() {
        val p = actual ?: return
        if (p.inicio || p.url.isEmpty()) {
            toast("No hay nada que guardar")
            return
        }
        val urlM = controlLocales.urlMarcador(p, false)
        val existente = if (urlM.isEmpty()) null else marcadores.buscar(urlM)
        if (existente != null) {
            editorMarcador.editar("Editar marcador", existente.titulo, existente.url, existente.carpeta) { t, u, c ->
                val ok = marcadores.actualizar(existente, t, u, c)
                if (!ok) toast("Ya existe un marcador con esa dirección")
                actualizarUi()
                ok
            }
        } else {
            val nueva = controlLocales.urlMarcador(p, true)
            if (nueva.isEmpty()) return
            editorMarcador.editar("Guardar marcador", tituloDe(p), nueva, 0L) { t, u, c ->
                val ok = marcadores.agregar(t, u, c)
                if (ok) {
                    toast("Marcador guardado")
                } else {
                    toast(if (marcadores.contiene(u)) "Ya existe un marcador con esa dirección" else "Has alcanzado el máximo de marcadores")
                }
                actualizarUi()
                ok
            }
        }
    }

    /** Últimas pestañas normales cerradas. Solo en memoria: no se guardan en disco, no se anotan las privadas y se vacía al borrar el historial. */
    private val cerradas = ArrayList<Pair<String, String>>()

    private fun recordarCerrada(p: Pestana) {
        if (p.privada || p.esEmergente || p.appWeb || !ajustes.guardarHistorial) return
        val url = if (p.url.startsWith("http")) p.url else (p.pendiente ?: "")
        if (!url.startsWith("http")) return
        cerradas.removeAll { it.first == url }
        cerradas.add(0, Pair(url, p.titulo))
        while (cerradas.size > MAX_CERRADAS) cerradas.removeAt(cerradas.size - 1)
    }

    private fun mostrarCerradas() {
        if (cerradas.isEmpty()) {
            toast("No hay pestañas cerradas recientes")
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (e in ArrayList(cerradas)) {
            val etiqueta = if (e.second.isNotEmpty()) e.second + "\n" + e.first else e.first
            items.add(Pair<String, () -> Unit>(etiqueta, {
                cerradas.remove(e)
                nuevaPestana(e.first)
            }))
        }
        items.add(Pair<String, () -> Unit>("Vaciar esta lista", { cerradas.clear() }))
        opciones("Pestañas cerradas (solo en memoria)", items)
    }

    private fun menuContextual(v: WebView, p: Pestana): Boolean {
        val r = v.hitTestResult
        val extra = r.extra
        when (r.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                if (extra == null) return false
                // En la pantalla de inicio, pulsar largo un acceso lo edita (nombre, dirección, orden); no toca los marcadores.
                if (p.inicio && editarAccesoInicio(extra, p.privada)) return true
                menuEnlace(extra, null, p.privada, v, p)
                return true
            }
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val msg = Handler(Looper.getMainLooper()) { m ->
                    val enlace = m.data.getString("url")
                    if (enlace != null) menuEnlace(enlace, extra, p.privada, v, p)
                    true
                }.obtainMessage()
                v.requestFocusNodeHref(msg)
                return true
            }
            WebView.HitTestResult.IMAGE_TYPE -> {
                if (extra == null) return false
                menuEnlace(null, extra, p.privada, v, p)
                return true
            }
        }
        return false
    }

    private fun editarAccesoInicio(url: String, privada: Boolean): Boolean =
        AccesosInicio.desdeInicio(
            this, paleta, privada, ajustes, marcadores, url,
            { refrescarInicio() }, { normalizarUrl(it) }, { u -> nuevaPestana(u, privada) }
        )

    private fun menuEnlace(enlace: String?, imagen: String?, privada: Boolean, web: WebView, p: Pestana) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun add(t: String, a: () -> Unit) {
            items.add(Pair(t, a))
        }
        if (enlace != null) {
            add("Abrir en pestaña nueva") { nuevaPestana(enlace, privada) }
            add("Copiar enlace") { copiar(enlace) }
            add("Compartir enlace") { compartir(enlace) }
            if (EnlacesArchivo.esDescargable(enlace)) {
                add("Guardar en el dispositivo") {
                    controlDescargas.descargar(
                        EnlacesArchivo.destino(enlace), web.settings.userAgentString, null, null, privada
                    )
                }
            }
            if (ReproductorExterno.esMedio(enlace, null) || ReproductorExterno.esMega(enlace)) {
                if (ReproductorExterno.instalado(this)) {
                    add("Reproducir en Optimo Play") {
                        ReproductorExterno.enviar(this, enlace, null, p.url, web.settings.userAgentString)
                    }
                }
                add("Abrir con otra app…") { controlMedios.elegirApp(enlace, null, p, web.settings.userAgentString, null) }
            }
        }
        if (imagen != null) {
            add("Abrir imagen en pestaña nueva") { nuevaPestana(imagen, privada) }
            add("Descargar imagen") {
                controlDescargas.descargar(imagen, actual?.web?.settings?.userAgentString, null, null, actual?.privada == true)
            }
        }
        add("Bloquear este anuncio…") { bloquearAnuncio(web, p, imagen, p.toqueX, p.toqueY) }
        opciones(enlace ?: imagen, items)
    }

    // ---------------------------------------------------------------- reglas propias contra anuncios

    /** Registra la última pulsación y, en modo «elegir», convierte el siguiente toque en la selección. */
    private fun alTocar(v: WebView, p: Pestana, ev: android.view.MotionEvent): Boolean {
        if (ev.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
            p.toqueX = ev.x
            p.toqueY = ev.y
            p.toqueMs = android.os.SystemClock.uptimeMillis()
        }
        if (!p.eligiendo) return false
        when (ev.actionMasked) {
            android.view.MotionEvent.ACTION_UP -> {
                p.eligiendo = false
                if (p.eligiendoElemento) {
                    p.eligiendoElemento = false
                    elementos.elegir(v, p, ev.x, ev.y, 0)
                } else {
                    bloquearAnuncio(v, p, null, ev.x, ev.y)
                }
                return true
            }
            android.view.MotionEvent.ACTION_MOVE -> {
                val holgura = android.view.ViewConfiguration.get(this).scaledTouchSlop
                if (Math.abs(ev.x - p.toqueX) > holgura || Math.abs(ev.y - p.toqueY) > holgura) {
                    p.eligiendo = false
                    p.eligiendoElemento = false
                    toast("Selección cancelada")
                    return false
                }
                return true
            }
            android.view.MotionEvent.ACTION_CANCEL -> {
                p.eligiendo = false
                p.eligiendoElemento = false
                return false
            }
        }
        return true
    }

    private fun iniciarSeleccion(p: Pestana) {
        p.eligiendo = true
        toast("Toca el anuncio que quieres bloquear")
    }

    /** Identifica el anuncio en (x, y) —píxeles de pantalla— y ofrece ocultarlo y/o bloquear su dominio. */
    @Suppress("DEPRECATION")
    private fun bloquearAnuncio(web: WebView, p: Pestana, imagen: String?, x: Float, y: Float) {
        val escala = if (web.scale > 0f) web.scale else resources.displayMetrics.density
        web.evaluateJavascript(anuncios.scriptElegir(x / escala, y / escala)) { crudo ->
            var datos: org.json.JSONObject? = null
            try {
                val v = org.json.JSONTokener(crudo ?: "null").nextValue()
                if (v is String) datos = org.json.JSONObject(v)
            } catch (e: Exception) {
                datos = null
            }
            if (datos == null) {
                toast("No he encontrado un anuncio ahí. Prueba «Bloquear un anuncio (tocar)» en el menú")
                return@evaluateJavascript
            }
            elementos.ofrecerAnuncio(web, p, imagen, datos, x, y)
        }
    }

    // ---------------------------------------------------------------- personalizar un sitio: elegir elementos y estilos

    private fun mostrarPersonalizarSitio(p: Pestana) {
        val sitio = ReglasUsuario.clave(Omnibox.hostDe(p.url))
        if (sitio.isEmpty()) return
        PanelSitio(this, paleta, ajustes, anfitrionSitio, p, sitio).mostrar()
    }

    private fun editarCssSitio(p: Pestana, sitio: String) {
        capas.editarCss(p.privada, "CSS de $sitio", ReglasUsuario.cssPropio(sitio), ".ejemplo { display: none !important }", true, { css -> p.web?.let { anuncios.aplicarCssAhora(it, css) } }) { css ->
            if (ReglasUsuario.fijarCssPropio(sitio, css)) {
                reinstalarAnuncios()
                if (css.isNotBlank()) p.web?.let { anuncios.aplicarCssAhora(it, css) }
                toast(if (css.isBlank()) "CSS borrado. Recarga la página" else "Guardado. Recarga la página para quitar lo anterior")
            } else {
                toast("El CSS es demasiado largo (máximo 20 000 caracteres)")
            }
        }
    }

    /** Scripts del sitio: lista, editor e importación (ver ScriptsSitio.kt). Cada uno se ejecuta en cada visita (MotorAnuncios.guionJs). */
    private fun editarJsSitio(p: Pestana, sitio: String) {
        ScriptsSitio(this, paleta, anfitrionScripts, p, sitio).mostrar()
    }

    private val anfitrionScripts: AnfitrionScripts = object : AnfitrionScripts, ConAviso by comun {
        override fun reinstalar() {
            reinstalarAnuncios()
            // Librerías de @require que aún no estén en el móvil: se bajan una vez y se reinstalan los scripts.
            LibreriasScripts.completar(ReglasUsuario.listaJs()) { n, fallos ->
                runOnUiThread {
                    if (n > 0) {
                        reinstalarAnuncios()
                        toast(if (n == 1) "Librería del script descargada" else "$n librerías de scripts descargadas")
                    }
                    if (fallos.isNotEmpty()) toast("No se pudo bajar una librería: " + fallos[0])
                }
            }
            LibreriasScripts.limpiar(ReglasUsuario.listaJs())
        }

        override fun probar(p: Pestana, js: String, alTerminar: (String?) -> Unit) {
            val w = p.web
            if (w == null) alTerminar("no hay página abierta para probarlo") else anuncios.probarJs(w, js, alTerminar)
        }

        override fun importar(sitio: String, alVolver: () -> Unit) { importarScript.elegir(sitio, alVolver) }

        override fun exportar(nombre: String, texto: String) { exportarScript(nombre, texto) }
    }

    private var scriptPorExportar: String? = null

    /** Lo que un script con permiso puede pedirle a la app (GM_openInTab, GM_notification, GM_setClipboard, GM_download). */
    private val accionesScripts = object : AccionesScripts {
        private fun privadaDe(v: WebView?): Boolean = v != null && pestanas.any { it.web === v && it.privada }

        override fun abrirPestana(vista: WebView?, url: String, segundoPlano: Boolean) {
            val priv = privadaDe(vista)
            val p = if (segundoPlano) crearPestana(priv, url, false, false) else crearPestana(priv, url, false)
            if (p != null) {
                // En segundo plano no se activa nada: se repinta la barra para que el contador de pestañas ya la cuente.
                if (segundoPlano) actualizarUi()
                toast(if (segundoPlano) "Un script abrió una pestaña en segundo plano" else "Un script abrió una pestaña")
            }
        }

        override fun aviso(script: String, titulo: String, texto: String) {
            toast(script + ": " + (if (titulo.isNotEmpty()) "$titulo · " else "") + texto)
        }

        override fun copiar(script: String, texto: String) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("script", texto))
            toast("«$script» copió un texto")
        }

        override fun descargar(vista: WebView?, url: String, nombre: String) {
            controlDescargas.descargar(url, vista?.settings?.userAgentString, null, null, privadaDe(vista), nombre.ifEmpty { null })
        }
    }

    /** Guarda un script como archivo .user.js donde elija el usuario (selector del sistema). */
    private fun exportarScript(nombre: String, texto: String) {
        scriptPorExportar = texto
        val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "text/javascript"
        i.putExtra(Intent.EXTRA_TITLE, nombre)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_EXPORTAR_SCRIPT)
        } catch (e: Exception) {
            scriptPorExportar = null
            toast("Este móvil no tiene selector de archivos")
        }
    }

    private fun escribirScript(uri: Uri, texto: String) {
        try {
            contentResolver.openOutputStream(uri, "wt")?.use { it.write(texto.toByteArray(Charsets.UTF_8)) }
            toast("Script exportado")
        } catch (e: Exception) {
            toast("No se pudo guardar el archivo")
        }
    }

    /** Enlace tocado a un .user.js: se baja el texto (sin cookies, con ClienteSeguro) y se muestra para revisarlo antes de instalar. */
    private fun ofrecerUserscript(p: Pestana, url: String) {
        toast("Leyendo el script…")
        val ua = p.web?.settings?.userAgentString
        val origen = RedSegura.hostDe(p.url)
        Thread {
            val r = CodigoScript.bajar(url, origen, ua)
            runOnUiThread {
                when (r) {
                    is CodigoScript.Resultado.Texto -> when {
                        r.texto.isBlank() -> toast("El archivo está vacío")
                        r.texto.length > ReglasUsuario.MAX_JS -> toast("El script es demasiado largo (máximo " + ReglasUsuario.MAX_JS + " caracteres)")
                        else -> importarScript.revisarTexto(r.texto, null, null)
                    }
                    is CodigoScript.Resultado.Grande -> toast("El script pesa demasiado para instalarlo")
                    is CodigoScript.Resultado.Error -> toast("No se pudo leer el script: " + r.motivo)
                }
            }
        }.start()
    }

    private val importarScript: ImportarUserscript by lazy { ImportarUserscript(this, paleta, anfitrionScripts) }

    private val anfitrionCapas = object : AnfitrionCapas, ConAviso by comun, ConAnuncios by comun {
        override fun scriptMuros(): String = anuncios.scriptMuros()
        override fun aplicarCss(web: WebView, css: String) = anuncios.aplicarCssAhora(web, css)
    }

    private val capas by lazy { CapasPagina(this, paleta, anfitrionCapas) }

    private fun quitarMuros(p: Pestana) = capas.quitar(p)

    private fun editarCss(titulo: String, inicial: String, pista: String, puedeBorrar: Boolean, alGuardar: (String) -> Unit) =
        capas.editarCss(actual?.privada == true, titulo, inicial, pista, puedeBorrar, null, alGuardar)

    private val avisoAccion by lazy { AvisoConAccion(this, raizVista) }

    private val anfitrionElementos = object : AnfitrionElementos, ConAviso by comun, ConAnuncios by comun {
        override fun avisarConAccion(texto: String, boton: String, accion: () -> Unit) = avisoAccion.mostrar(texto, boton, 7000L, accion)

        override fun scriptElemento(x: Float, y: Float, nivel: Int): String = anuncios.scriptElemento(x, y, nivel)

        @Suppress("DEPRECATION")
        override fun escala(web: WebView): Float = if (web.scale > 0f) web.scale else resources.displayMetrics.density

        override fun aplicarReglas(web: WebView, host: String) = anuncios.aplicarAhora(web, host)
        override fun ocultarSiempre(web: WebView, host: String, sitio: String, sel: String): String =
            this@MainActivity.ocultarSiempre(web, host, sitio, sel)
        override fun aplicarCss(web: WebView, css: String) = anuncios.aplicarCssAhora(web, css)
        override fun estiloRapido(web: WebView, p: Pestana, sel: String) = herramientas.abrirEstiloRapido(sel)

        override fun editarCss(titulo: String, inicial: String, pista: String, conAyuda: Boolean, alGuardar: (String) -> Unit) =
            this@MainActivity.editarCss(titulo, inicial, pista, conAyuda, alGuardar)

    }

    private val elementos by lazy { ElementosPagina(this, paleta, anfitrionElementos) }

    private val anfitrionSitio = object : AnfitrionSitio, ConAviso by comun, ConAnuncios by comun {
        override fun recargar(p: Pestana, sitio: String) {
            val w = p.web
            if (w != null && claroPara(sitio) != p.temaClaro && !p.sinConexion && !p.appWeb && !p.lectura && !p.inicio) {
                // El modo «Claro» cambió: el WebView se crea de nuevo con el tema que toca.
                recrearWeb(p)
            } else if (w != null) {
                prepararNavegacion(p, w, sitio)
                w.reload()
            }
            actualizarUi()
        }

        override fun aplicarTexto() = anfitrionAspecto.aplicarTexto()

        override fun elegirElemento(p: Pestana) {
            p.eligiendo = true
            p.eligiendoElemento = true
            toast("Toca el elemento que quieres ocultar o cambiar")
        }

        override fun quitarCapa(p: Pestana) = quitarMuros(p)
        override fun reglasDe(sitio: String) = mostrarReglasUsuario(sitio)
        override fun editarCss(p: Pestana, sitio: String) = editarCssSitio(p, sitio)
        override fun editarJs(p: Pestana, sitio: String) = editarJsSitio(p, sitio)
        override fun datosDelSitio(sitio: String) = abrirPrivacidad(CentroPrivacidad.SITIO, sitio)
    }

    // ---------------------------------------------------------------- excepciones de bloqueo (permitir dominios)

    private fun hostDePagina(url: String): String {
        if (url.isEmpty()) return ""
        return (try { Uri.parse(url).host } catch (e: Exception) { null } ?: "").lowercase()
    }

    /** Permite [dominio] en el sitio de la pestaña activa (o en todos los sitios si [todos]). */
    private fun permitirDominioDevTools(dominio: String, todos: Boolean): String {
        val p = actual ?: return "No hay pestaña activa"
        if (p.privada) return "En pestañas privadas no se guardan excepciones"
        val sitio = if (todos) ReglasUsuario.TODOS else ReglasUsuario.clave(hostDePagina(p.url))
        if (sitio.isEmpty()) return "Solo se guardan excepciones en páginas http/https"
        if (!ReglasUsuario.agregarPermiso(sitio, dominio)) return "Esa excepción ya estaba guardada (o el dominio no es válido)"
        return if (todos) "Permitido $dominio en todos los sitios. Recarga la página" else "Permitido $dominio en $sitio. Recarga la página"
    }

    // ---------------------------------------------------------------- reglas permanentes desde las herramientas de desarrollo

    /**
     * Único flujo de «Ocultar siempre en este sitio»: lo usan el selector de «Personalizar este sitio» y las herramientas de
     * desarrollo. Guarda la regla, la aplica ya y avisa con «Deshacer». Devuelve un mensaje si no se guardó (vacío si ya avisó).
     */
    private fun ocultarSiempre(w: WebView, host: String, sitio: String, sel: String): String {
        if (!ReglasUsuario.agregarOcultar(sitio, sel)) return "Ya estaba oculto en $sitio"
        reinstalarAnuncios()
        anuncios.aplicarAhora(w, host)
        avisoAccion.mostrar("Oculto en $sitio", "Deshacer", 7000L) {
            // Se quita la regla y se recarga para que el elemento vuelva a verse (las hojas inyectadas no se pueden retirar una a una).
            ReglasUsuario.quitarOcultar(sitio, sel)
            reinstalarAnuncios()
            try {
                w.reload()
            } catch (e: Exception) {
                // La pestaña ya se cerró.
            }
            toast("Deshecho")
        }
        return ""
    }

    /** Guarda una regla del sitio abierto (la misma que «Personalizar este sitio») y la aplica ya en la página. */
    private fun reglaDevTools(modo: String, a: String, b: String): String {
        val p = actual ?: return "No hay pestaña activa"
        val w = p.web ?: return "No hay página cargada"
        if (p.privada) return "En pestañas privadas no se guardan reglas"
        if (modo == "bloquear") {
            // Desde la Auditoría: bloquea un dominio de terceros en todas las páginas (AdBlock lo consulta en cada petición).
            return if (ReglasUsuario.agregarDominio(a)) "Bloqueado: $a. Recarga la página para ver el efecto" else "No se pudo bloquear $a (ya estaba bloqueado o no es válido)"
        }
        val host = (try { Uri.parse(w.url ?: p.url).host } catch (e: Exception) { null } ?: "").lowercase()
        val sitio = ReglasUsuario.clave(host)
        if (sitio.isEmpty()) return "Solo se guardan reglas en páginas http/https"
        if (modo == "bloquearUrl") {
            // Desde la pestaña Red: a = trozo de URL que se bloquea en este sitio (no hace falta reinstalar nada: se mira en cada petición).
            return if (ReglasUsuario.agregarUrl(sitio, a)) "Bloqueado en $sitio lo que contenga «" + a.trim().lowercase() + "». Recarga la página (Reglas de este sitio)"
            else "No se guardó: ha de tener 3 caracteres o más y no estar ya guardada"
        }
        if (modo == "toque") {
            // Desde Elementos: a = texto del elemento, b = selector (uno de los dos puede ir vacío).
            return if (ReglasUsuario.agregarToque(sitio, a, b)) {
                reinstalarAnuncios()
                "Toque automático guardado para $sitio (Reglas de este sitio). Recarga la página para el aviso inmediato"
            } else "No se guardó: escribe un texto o usa el selector, y no repitas una regla"
        }
        if (modo == "jsPropio") {
            // Desde la consola de las herramientas de desarrollo: se añade al final del script «Consola» del sitio (lo crea si no existe).
            val codigo = a.trim()
            if (codigo.isEmpty()) return "No hay código que guardar"
            return when (ReglasUsuario.anexarJsConsola(sitio, codigo)) {
                1 -> "Ese código ya está en el script «" + ReglasUsuario.NOMBRE_CONSOLA + "» de $sitio"
                2 -> "No se guardó: el script es demasiado largo (máximo " + ReglasUsuario.MAX_JS + " caracteres) o hay demasiados scripts"
                else -> {
                    reinstalarAnuncios()
                    "Añadido al script «" + ReglasUsuario.NOMBRE_CONSOLA + "» de $sitio. Se ejecutará en tus visitas (Personalizar este sitio › Scripts)"
                }
            }
        }
        // Ocultar un elemento tiene un único flujo, el mismo que «Personalizar este sitio» (con «Deshacer»); vacío = ya avisó.
        if (modo == "ocultar") return ocultarSiempre(w, host, sitio, a)
        if (modo != "estilo") return "Regla desconocida"
        val css = b
        if (!ReglasUsuario.agregarCss(sitio, a, b)) return "Esa regla ya estaba guardada en $sitio"
        reinstalarAnuncios()
        if (css.isNotBlank()) anuncios.aplicarCssAhora(w, css)
        return "Guardado en $sitio. Se aplicará en tus visitas (Reglas de este sitio)"
    }

    // ---------------------------------------------------------------- protección por sitio (ProteccionSitio.kt)

    private val proteccionSitio by lazy { ProteccionSitio(ajustes, anfitrionProteccion) }

    private val anfitrionProteccion = object : AnfitrionProteccionSitio, ConAviso by comun, ConAnuncios by comun {
        override fun recargarPestanas(condicion: (String) -> Boolean) {
            for (q in pestanas) {
                val w = q.web ?: continue
                if (condicion(q.url)) w.reload()
            }
        }
        override fun opciones(titulo: String, items: List<Pair<String, () -> Unit>>) = this@MainActivity.opciones(titulo, items)
        override fun abrirCentro() = this@MainActivity.abrirCentro()
    }

    // ---------------------------------------------------------------- capas que tapan la página (muros anti-bloqueador, modales)

    // ---------------------------------------------------------------- descargas, externos, intents

    // ---------------------------------------------------------------- enlaces multimedia y magnets: ¿navegador u otra app?

    /** Una opción del diálogo de apps; [accion] recibe si se marcó «Recordar mi elección». */
    private fun procesarIntent(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_VIEW) {
            val d = i.data
            if (d != null) {
                val esquema = d.scheme?.lowercase()
                if (esquema == "content" || esquema == "file") {
                    if (ajustes.rechazarRutasPropias && controlLocales.rutaPropia(d)) toast("Archivo bloqueado por seguridad") else controlLocales.abrirArchivoLocal(d, i.type?.lowercase())
                } else {
                    abrirDesdeFuera(d.toString())
                }
            }
        } else if (i.action == Intent.ACTION_SEND) {
            val t = i.getStringExtra(Intent.EXTRA_TEXT)
            if (t != null) abrirDesdeFuera(t)
        }
    }

    // ---------------------------------------------------------------- descargas (ControlDescargas.kt)

    private val anfitrionControlDescargas = object : AnfitrionControlDescargas, ConAviso by comun, ConCopia by comun, ConMenu by comun {
        override fun httpPermitido(host: String): Boolean = httpPermitido.contains(host)

        override fun cookiesDe(url: String, privada: Boolean): String? {
            // La descarga desde una pestaña privada usa las cookies del perfil privado, nunca las de las normales.
            val gestor = if (privada) gestorCookiesPrivado() else CookieManager.getInstance()
            return gestor?.getCookie(url)
        }

        override fun permisoAlmacenamiento(reintentar: () -> Unit): Boolean {
            if (Build.VERSION.SDK_INT >= 29 || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return true
            pendienteDescarga = reintentar
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_ALMACENAMIENTO)
            return false
        }

        override fun paginaActual(): String = actual?.url ?: ""
        override fun avisarConAccion(texto: String, boton: String, accion: () -> Unit) = avisoAccion.mostrar(texto, boton, 7000L, accion)
        override fun appActual(): Pestana? = actual
        override fun abrirEnPestana(url: String) {
            nuevaPestana(url)
        }

    }

    private val controlDescargas by lazy { ControlDescargas(this, paleta, ajustes, anfitrionControlDescargas) }

    private val anfitrionControlLocales = object : AnfitrionControlLocales, ConAviso by comun {
        override fun pestanas(): List<Pestana> = pestanas
        override fun crearPestanaLocal(): Pestana? = crearPestana(false, null, true, false)
        override fun activar(p: Pestana) = this@MainActivity.activar(p)
        override fun refrescarAvisoApps() = avisoPwa.refrescar()
        override fun nuevoDialogo(): DialogoHoja = this@MainActivity.nuevoDialogo()
        override fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>) = this@MainActivity.opciones(titulo, items)
    }

    private val anfitrionControlCopia = object : AnfitrionControlCopia, ConAviso by comun, ConAnuncios by comun {
        override fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>) = this@MainActivity.opciones(titulo, items)
        override fun nuevoDialogo(): DialogoHoja = this@MainActivity.nuevoDialogo()
    }

    private val controlCopia by lazy { ControlCopia(this, ajustes, marcadores, anfitrionControlCopia) }

    private val controlLocales by lazy { ControlLocales(this, paleta, ajustes, marcadores, anfitrionControlLocales) }

    private fun abrirDesdeFuera(texto: String) {
        val r = Omnibox.resolver(texto, Omnibox.motor(ajustes.motor))
        val url: String? = when (r) {
            is Omnibox.Resolucion.Navegar -> r.url
            is Omnibox.Resolucion.Buscar -> r.url
            else -> null
        }
        if (url == null) return
        val p = actual
        if (p != null && p.inicio && pestanas.size == 1) {
            cargarEn(p, url)
            p.deFuera = true
        } else {
            nuevaPestana(url)?.deFuera = true
        }
    }

    // ---------------------------------------------------------------- sesion

    private fun borrarSesionGuardada() = SesionPestanas.borrar(this)

    private fun guardarSesion() {
        // La pestaña activa no se ha «abandonado», así que su miniatura se toma ahora para que no falte al volver.
        actual?.let { Miniaturas.capturar(it) }
        SesionPestanas.guardar(this, ajustes, pestanas, actual)
    }

    /** ¿El intent que abre Optimo trae una dirección (un enlace desde otra app)? Entonces no se añade la pantalla de inicio. */
    private fun traeEnlace(i: Intent?): Boolean {
        if (i == null) return false
        return (i.action == Intent.ACTION_VIEW && i.data != null) ||
            (i.action == Intent.ACTION_SEND && i.getStringExtra(Intent.EXTRA_TEXT) != null)
    }

    /** [irAlInicio]: «Al abrir Optimo: pantalla de inicio»; las pestañas guardadas se restauran igualmente y quedan detrás. */
    private fun restaurarSesion(irAlInicio: Boolean) {
        var restaurada = false
        val guardada = SesionPestanas.leer(this, ajustes)
        if (guardada != null) {
            for (e in guardada.entradas) {
                // Se conserva el identificador guardado para que la pestaña recupere su miniatura.
                val id = if (e.id > 0 && pestanas.none { it.id == e.id }) e.id else siguienteId
                siguienteId = maxOf(siguienteId, id) + 1
                val p = Pestana(id, false)
                if (e.url.isEmpty()) {
                    p.inicio = true
                } else {
                    p.url = e.url
                    p.pendiente = e.url
                }
                e.aplicarA(p)
                pestanas.add(p)
            }
            val activa = pestanas[if (guardada.activa in 0 until pestanas.size) guardada.activa else 0]
            // Sesiones de versiones anteriores pueden traer varias pantallas de inicio: solo se conserva una (la activa si lo es).
            val inicioElegido = if (activa.inicio) activa else pestanas.firstOrNull { it.inicio }
            pestanas.removeAll { it.inicio && it !== inicioElegido }
            asegurarInicio()
            activar(activa)
            restaurada = true
        }
        if (!restaurada) {
            pestanas.clear()
            nuevaPestana(null)
        } else if (irAlInicio && actual?.inicio != true) {
            abrirInicio(false)
        }
    }

    // ---------------------------------------------------------------- pantalla completa

    @Suppress("DEPRECATION")
    private fun ajustarBarrasSistema(ocultar: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController
            if (c != null) {
                if (ocultar) {
                    c.hide(WindowInsets.Type.systemBars())
                    c.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                } else {
                    c.show(WindowInsets.Type.systemBars())
                }
            }
        } else {
            var f = window.decorView.systemUiVisibility
            val banderas = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            f = if (ocultar) f or banderas else f and banderas.inv()
            window.decorView.systemUiVisibility = f
        }
    }

    private fun quitarPantallaCompleta() {
        val v = vistaCompleta ?: return
        pantallaCompleta.removeView(v)
        pantallaCompleta.visibility = View.GONE
        principal.visibility = View.VISIBLE
        vistaCompleta = null
        callbackCompleta?.onCustomViewHidden()
        callbackCompleta = null
        ajustarBarrasSistema(paginaCompleta)
    }

    /** Pliega una barra (arrastrándola hacia fuera); su sitio lo ocupa una tira fina que la vuelve a desplegar. */
    private fun plegarBarra(arriba: Boolean) {
        if (arriba) {
            omnibox.clearFocus()
            ocultarTeclado(omnibox)
            barraSupPlegada = true
        } else {
            barraInfPlegada = true
        }
        aplicarPlegado()
    }

    private fun desplegarBarra(arriba: Boolean) {
        if (arriba) barraSupPlegada = false else barraInfPlegada = false
        aplicarPlegado()
    }

    /** Muestra cada barra, o su tira si está plegada; en pantalla completa de la página no se ve nada. */
    private fun aplicarPlegado() {
        if (!::asaSup.isInitialized || !::asaInf.isInitialized) return
        (barraSuperior as? BarraPlegable)?.restablecer()
        (barraInferior as? BarraPlegable)?.restablecer()
        barraSuperior.visibility = if (!paginaCompleta && !barraSupPlegada) View.VISIBLE else View.GONE
        asaSup.visibility = if (!paginaCompleta && barraSupPlegada) View.VISIBLE else View.GONE
        val hayInf = BarraConfig.inf.filas.isNotEmpty()
        barraInferior.visibility = if (!paginaCompleta && !barraInfPlegada && hayInf) View.VISIBLE else View.GONE
        asaInf.visibility = if (!paginaCompleta && barraInfPlegada && hayInf) View.VISIBLE else View.GONE
    }

    private fun entrarPaginaCompleta() {
        if (paginaCompleta) return
        paginaCompleta = true
        ultimoAtras = 0L
        omnibox.clearFocus()
        ocultarTeclado(omnibox)
        cerrarBusqueda()
        aplicarPlegado()
        ajustarBarrasSistema(true)
        toast("Pantalla completa: pulsa atrás dos veces para salir")
    }

    private fun salirPaginaCompleta() {
        if (!paginaCompleta) return
        paginaCompleta = false
        aplicarPlegado()
        if (vistaCompleta == null) ajustarBarrasSistema(false)
    }

}
