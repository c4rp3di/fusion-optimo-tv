package com.optimo.navegador

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat

/**
 * La ventana de una aplicación instalada (1.63.0). Es una actividad aparte de MainActivity —otra tarea en Recientes, con el nombre y el
 * icono de la aplicación— y no comparte con ella pestañas, sesión ni datos: su WebView usa el perfil `optimo_app_<id>`.
 *
 * Sin barras: el panel (Recargar, Compartir, En Optimo, Información) se despliega tirando desde el borde superior o con «atrás» cuando no
 * hay historial. Con «barra mínima» hay una fina barra fija con atrás, recargar y el mismo panel.
 * Lo que queda fuera del ámbito de la aplicación se abre en Optimo si el usuario lo toca; las redirecciones automáticas (inicio de
 * sesión, pagos) se quedan dentro.
 */
class VentanaApp : Activity() {

    private companion object {
        const val REQ_ARCHIVO = 201
        const val REQ_PERMISOS = 202
    }

    private lateinit var app: AppInstalada
    private lateinit var ajustes: Ajustes
    private lateinit var paleta: Paleta
    private lateinit var raiz: FrameLayout
    private lateinit var zonaWeb: FrameLayout
    private lateinit var web: WebView
    private lateinit var panel: FrameLayout
    private var cookies: CookieManager? = null
    private var motor: MotorAnuncios? = null
    private var vistaCompleta: View? = null
    private var callbackCompleta: WebChromeClient.CustomViewCallback? = null
    private var selector: ValueCallback<Array<Uri>>? = null
    private var pendientePermisos: (() -> Unit)? = null
    private var pendienteNegar: (() -> Unit)? = null
    private var tituloPagina = ""
    private lateinit var blob: BlobApp
    private var versionCargada = 0

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppsInstaladas.iniciar(this)
        val id = intent?.data?.host ?: intent?.getStringExtra("app_id") ?: ""
        val a = AppsInstaladas.obtener(id)
        if (a == null) {
            Toast.makeText(this, "Esa aplicación ya no está instalada", Toast.LENGTH_LONG).show()
            finishAndRemoveTask()
            return
        }
        app = a
        ajustes = Ajustes(this)
        val noche = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        paleta = Paleta(noche)
        try { ListasManager.iniciar(this, ajustes) } catch (e: Throwable) { }
        motor = try { MotorAnuncios(this, ajustes) } catch (e: Throwable) { null }

        val tema = if (app.colorTema != 0) app.colorTema else paleta.barra
        window.statusBarColor = tema
        if (Build_ok()) window.decorView.systemUiVisibility =
            if (AppsInstaladas.luminancia(tema) > 0.6f) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        @Suppress("DEPRECATION")
        setTaskDescription(ActivityManager.TaskDescription(app.nombre, AppsInstaladas.icono(app), tema))

        raiz = FrameLayout(this)
        raiz.setBackgroundColor(paleta.fondo)
        raiz.fitsSystemWindows = true
        val columna = LinearLayout(this)
        columna.orientation = LinearLayout.VERTICAL
        if (app.modo == 1) columna.addView(barraMinima(tema), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        zonaWeb = FrameLayout(this)
        columna.addView(zonaWeb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        raiz.addView(columna, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        crearWeb()
        crearBordeYPanel()
        setContentView(raiz)
        versionCargada = AppsInstaladas.version(app.id)
        if (savedInstanceState != null) web.restoreState(savedInstanceState) else {
            val volver = app.recordar && app.ultima.isNotEmpty() && AppsInstaladas.dentroDelAmbito(app.ambito, app.ultima)
            web.loadUrl(if (volver) app.ultima else app.inicio)
        }
    }

    /**
     * Cámara, micrófono y ubicación solo para la página que se está viendo en la aplicación (origen exacto, sin equivalencia «www»)
     * y solo si esa página está dentro del ámbito de la aplicación. Un iframe de otro origen no recibe permisos.
     */
    private fun origenAutorizado(origen: String): Boolean {
        val actual = web.url ?: return false
        return AppsInstaladas.origenExacto(actual, origen) && AppsInstaladas.dentroDelAmbito(app.ambito, actual)
    }

    private fun Build_ok(): Boolean = android.os.Build.VERSION.SDK_INT >= 23

    // ---------------------------------------------------------------- WebView

    private fun crearWeb() {
        web = WebView(this)
        // Debe ir antes que cualquier otra llamada: los datos de esta aplicación viven en su propio perfil.
        if (PerfilesApps.ok) {
            try { WebViewCompat.setProfile(web, app.perfil) } catch (e: Throwable) { }
            cookies = try { ProfileStore.getInstance().getOrCreateProfile(app.perfil).cookieManager } catch (e: Throwable) { null }
        } else {
            Toast.makeText(this, "Tu WebView no admite perfiles: los datos de esta aplicación se comparten con Optimo", Toast.LENGTH_LONG).show()
        }
        val cm = cookies ?: CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(web, true)
        web.setBackgroundColor(paleta.fondo)
        val s = web.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false
        s.allowContentAccess = false
        MotorWeb.sinCabeceraApp(s)
        s.userAgentString = s.userAgentString.replace("; wv)", ")")
        blob = BlobApp(this, app)
        blob.instalar(web)
        if (app.local && PerfilesApps.ok) serviceWorkers()
        web.setDownloadListener { url, ua, cd, mime, _ ->
            if (url.startsWith("blob:")) blob.descargar(web, url, cd, mime) else descargar(url, ua, cd, mime)
        }
        web.webViewClient = cliente()
        web.webChromeClient = chrome()
        zonaWeb.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Service workers de una aplicación local: sus peticiones (el propio script y lo que pidan) también salen del paquete. */
    private fun serviceWorkers() {
        try {
            val ctl = ProfileStore.getInstance().getOrCreateProfile(app.perfil).serviceWorkerController
            ctl.setServiceWorkerClient(object : android.webkit.ServiceWorkerClient() {
                override fun shouldInterceptRequest(r: WebResourceRequest): WebResourceResponse? =
                    PaquetesLocales.servir(this@VentanaApp, app, r.url)
            })
        } catch (e: Throwable) {
            // Sin service workers: la aplicación funciona igual, sin lo que dependa de ellos.
        }
    }

    private fun esHttp(u: String) = u.startsWith("https://") || u.startsWith("http://")

    private fun abrirEnOptimo(url: String) {
        try {
            startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo abrir en Optimo", Toast.LENGTH_SHORT).show()
        }
    }

    private fun cliente() = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val url = r.url.toString()
            if (!r.isForMainFrame) return false
            if (esHttp(url)) {
                if (AppsInstaladas.dentroDelAmbito(app.ambito, url)) return false
                // Fuera del ámbito: con toque se abre en Optimo; una redirección automática (inicio de sesión, pago) se queda aquí.
                if (r.hasGesture() && !r.isRedirect) {
                    abrirEnOptimo(url)
                    return true
                }
                return false
            }
            val es = (r.url.scheme ?: "").lowercase()
            if (es == "tel" || es == "mailto" || es == "sms" || es == "geo" || es == "market") {
                try { startActivity(Intent(Intent.ACTION_VIEW, r.url)) } catch (e: Exception) { }
            }
            return true
        }

        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            if (app.local) PaquetesLocales.servir(this@VentanaApp, app, r.url)?.let { return it }
            if (!ajustes.bloquearAnuncios) return null
            return try { motor?.interceptar(r, app.host) } catch (e: Throwable) { null }
        }

        override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: android.net.http.SslError) {
            h.cancel()
        }

        override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
            if (!r.isForMainFrame) return
            val url = r.url.toString().replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
            val fondo = String.format("#%06X", 0xFFFFFF and paleta.fondo)
            val texto = String.format("#%06X", 0xFFFFFF and paleta.texto)
            val html = "<meta name=viewport content='width=device-width'><body style='background:$fondo;color:$texto;font-family:sans-serif;padding:32px'>" +
                "<h2>No se pudo cargar</h2><p>Comprueba la conexión.</p><p><a style='color:inherit' href=\"$url\">Reintentar</a></p>"
            v.loadDataWithBaseURL(r.url.toString(), html, "text/html", "utf-8", r.url.toString())
        }
    }

    private fun chrome() = object : WebChromeClient() {
        override fun onReceivedTitle(v: WebView?, t: String?) {
            tituloPagina = t ?: ""
        }

        override fun onCreateWindow(v: WebView, dialogo: Boolean, gesto: Boolean, msg: Message): Boolean {
            // Ventana emergente: se mira a dónde va y se lleva a esta ventana (dentro del ámbito) o a Optimo.
            val t = WebView(this@VentanaApp)
            t.webViewClient = object : WebViewClient() {
                private var hecho = false
                private fun destino(u: String) {
                    if (hecho || !esHttp(u)) return
                    hecho = true
                    if (AppsInstaladas.dentroDelAmbito(app.ambito, u)) web.loadUrl(u) else if (gesto) abrirEnOptimo(u)
                    t.post { t.destroy() }
                }
                override fun shouldOverrideUrlLoading(v2: WebView, r: WebResourceRequest): Boolean { destino(r.url.toString()); return true }
                override fun onPageStarted(v2: WebView, u: String, f: Bitmap?) { destino(u) }
            }
            (msg.obj as WebView.WebViewTransport).webView = t
            msg.sendToTarget()
            return true
        }

        override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: WebChromeClient.FileChooserParams): Boolean {
            selector?.onReceiveValue(null)
            selector = cb
            return try {
                startActivityForResult(p.createIntent(), REQ_ARCHIVO)
                true
            } catch (e: Exception) {
                selector = null
                false
            }
        }

        override fun onPermissionRequest(r: PermissionRequest) {
            runOnUiThread {
                if (!origenAutorizado(r.origin.toString())) { r.deny(); return@runOnUiThread }
                val necesarios = ArrayList<String>()
                val dar = ArrayList<String>()
                for (x in r.resources) when (x) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> { necesarios.add(Manifest.permission.CAMERA); dar.add(x) }
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> { necesarios.add(Manifest.permission.RECORD_AUDIO); dar.add(x) }
                }
                if (dar.isEmpty()) { r.deny(); return@runOnUiThread }
                val faltan = necesarios.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                val conceder = { r.grant(dar.toTypedArray()) }
                if (faltan.isEmpty()) conceder() else pedirPermisos(faltan, conceder) { r.deny() }
            }
        }

        override fun onGeolocationPermissionsShowPrompt(origen: String, cb: GeolocationPermissions.Callback) {
            runOnUiThread {
                if (!origenAutorizado(origen)) { cb.invoke(origen, false, false); return@runOnUiThread }
                val p = Manifest.permission.ACCESS_FINE_LOCATION
                if (checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) cb.invoke(origen, true, false)
                else pedirPermisos(listOf(p), { cb.invoke(origen, true, false) }) { cb.invoke(origen, false, false) }
            }
        }

        override fun onShowCustomView(vista: View, cb: WebChromeClient.CustomViewCallback) {
            if (vistaCompleta != null) { cb.onCustomViewHidden(); return }
            vistaCompleta = vista
            callbackCompleta = cb
            vista.setBackgroundColor(Color.BLACK)
            raiz.addView(vista, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }

        override fun onHideCustomView() {
            quitarCompleta()
        }
    }

    private fun quitarCompleta() {
        val v = vistaCompleta ?: return
        raiz.removeView(v)
        vistaCompleta = null
        callbackCompleta?.onCustomViewHidden()
        callbackCompleta = null
        val tema = if (app.colorTema != 0) app.colorTema else paleta.barra
        window.decorView.systemUiVisibility = if (Build_ok() && AppsInstaladas.luminancia(tema) > 0.6f) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
    }

    private fun pedirPermisos(lista: List<String>, alDar: () -> Unit, alNegar: () -> Unit) {
        pendientePermisos = alDar
        pendienteNegar = alNegar
        requestPermissions(lista.toTypedArray(), REQ_PERMISOS)
    }

    override fun onRequestPermissionsResult(codigo: Int, permisos: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(codigo, permisos, res)
        if (codigo != REQ_PERMISOS) return
        val ok = res.isNotEmpty() && res.all { it == PackageManager.PERMISSION_GRANTED }
        val dar = pendientePermisos
        val negar = pendienteNegar
        pendientePermisos = null
        pendienteNegar = null
        if (ok) dar?.invoke() else negar?.invoke()
    }

    override fun onActivityResult(codigo: Int, res: Int, datos: Intent?) {
        super.onActivityResult(codigo, res, datos)
        if (codigo == REQ_ARCHIVO) {
            val cb = selector
            selector = null
            cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, datos))
        }
    }

    private fun descargar(url: String, ua: String?, cd: String?, mime: String?) {
        if (!esHttp(url)) {
            Toast.makeText(this, "Esta descarga no se puede hacer desde una aplicación. Ábrela en Optimo.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            if (Anonimato.configurado) {
                // El gestor de descargas de Android no usa el proxy: saldría con tu IP real.
                Toast.makeText(this, "Con proxy activo no se puede descargar desde aquí (saldría sin proxy)", Toast.LENGTH_LONG).show()
                return
            }
            val nombre = URLUtil.guessFileName(url, cd, mime)
            val r = DownloadManager.Request(Uri.parse(url))
            if (!mime.isNullOrEmpty()) r.setMimeType(mime)
            val ck = (cookies ?: CookieManager.getInstance()).getCookie(url)
            if (!ck.isNullOrEmpty()) r.addRequestHeader("Cookie", ck)
            if (!ua.isNullOrEmpty()) r.addRequestHeader("User-Agent", ua)
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, nombre)
            (getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(r)
            Toast.makeText(this, "Descargando " + nombre, Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "No se pudo descargar", Toast.LENGTH_LONG).show()
        }
    }

    // ---------------------------------------------------------------- barra mínima, borde y panel

    private fun texto(t: String, tam: Float, color: Int): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = tam
        v.setTextColor(color)
        v.gravity = Gravity.CENTER
        return v
    }

    private fun barraMinima(tema: Int): View {
        val claro = AppsInstaladas.luminancia(tema) > 0.6f
        val c = if (claro) Color.parseColor("#202124") else Color.WHITE
        val b = LinearLayout(this)
        b.orientation = LinearLayout.HORIZONTAL
        b.gravity = Gravity.CENTER_VERTICAL
        b.setBackgroundColor(tema)
        val atras = texto("‹", 24f, c)
        atras.setOnClickListener { if (web.canGoBack()) web.goBack() }
        val rec = texto("⟳", 20f, c)
        rec.setOnClickListener { web.reload() }
        val nombre = texto(app.nombre, 15f, c)
        nombre.gravity = Gravity.CENTER_VERTICAL
        nombre.setSingleLine(true)
        nombre.ellipsize = android.text.TextUtils.TruncateAt.END
        val menu = texto("⋮", 22f, c)
        menu.setOnClickListener { mostrarPanel(true) }
        b.addView(atras, LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        b.addView(rec, LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        b.addView(nombre, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        b.addView(menu, LinearLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        return b
    }

    private fun boton(icono: String, etiqueta: String, accion: () -> Unit): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        val f = GradientDrawable()
        f.cornerRadius = dp(12).toFloat()
        f.setColor(paleta.campo)
        col.background = f
        col.addView(texto(icono, 20f, paleta.texto))
        col.addView(texto(etiqueta, 12f, paleta.texto))
        col.isClickable = true
        col.setOnClickListener { mostrarPanel(false); accion() }
        return col
    }

    private fun crearBordeYPanel() {
        // Borde superior: tirar hacia abajo despliega el panel.
        if (app.modo == 0) {
            val borde = View(this)
            borde.setOnTouchListener(object : View.OnTouchListener {
                private var y0 = 0f
                override fun onTouch(v: View, e: MotionEvent): Boolean {
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> { y0 = e.rawY; return true }
                        MotionEvent.ACTION_MOVE -> if (e.rawY - y0 > dp(36)) { y0 = Float.MAX_VALUE; mostrarPanel(true) }
                    }
                    return true
                }
            })
            raiz.addView(borde, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(18), Gravity.TOP))
        }
        panel = FrameLayout(this)
        panel.setBackgroundColor(Color.argb(110, 0, 0, 0))
        panel.visibility = View.GONE
        panel.setOnClickListener { mostrarPanel(false) }
        val tarjeta = LinearLayout(this)
        tarjeta.orientation = LinearLayout.VERTICAL
        tarjeta.setPadding(dp(14), dp(12), dp(14), dp(14))
        val fondo = GradientDrawable()
        fondo.cornerRadius = dp(18).toFloat()
        fondo.setColor(paleta.barra)
        tarjeta.background = fondo
        tarjeta.isClickable = true
        val cab = LinearLayout(this)
        cab.orientation = LinearLayout.HORIZONTAL
        cab.gravity = Gravity.CENTER_VERTICAL
        val ic = android.widget.ImageView(this)
        ic.setImageBitmap(AppsInstaladas.icono(app))
        val marco = GradientDrawable()
        marco.cornerRadius = dp(8).toFloat()
        ic.background = marco
        ic.clipToOutline = true
        cab.addView(ic, LinearLayout.LayoutParams(dp(32), dp(32)))
        val nom = LinearLayout(this)
        nom.orientation = LinearLayout.VERTICAL
        nom.setPadding(dp(10), 0, 0, 0)
        val n1 = texto(app.nombre, 15f, paleta.texto); n1.gravity = Gravity.START
        val n2 = texto(app.host, 12f, paleta.tenue); n2.gravity = Gravity.START
        nom.addView(n1)
        nom.addView(n2)
        cab.addView(nom, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tarjeta.addView(cab)
        val fila = LinearLayout(this)
        fila.orientation = LinearLayout.HORIZONTAL
        val sep = dp(4)
        fun add(v: View) {
            val lp = LinearLayout.LayoutParams(0, dp(60), 1f)
            lp.setMargins(sep, 0, sep, 0)
            fila.addView(v, lp)
        }
        add(boton("⟳", "Recargar") { web.reload() })
        add(boton("⤴", "Compartir") {
            if (app.local) { Toast.makeText(this, "Esta aplicación es un archivo local: no tiene dirección que compartir", Toast.LENGTH_SHORT).show(); return@boton }
            val u = web.url ?: app.inicio
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u), null))
        })
        add(boton("↗", "En Optimo") {
            if (app.local) Toast.makeText(this, "Esta aplicación es un archivo local: solo se abre aquí", Toast.LENGTH_SHORT).show() else abrirEnOptimo(web.url ?: app.inicio)
        })
        add(boton("ⓘ", "Información") { informacion() })
        val lpf = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpf.topMargin = dp(12)
        tarjeta.addView(fila, lpf)
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        lp.setMargins(dp(12), dp(8), dp(12), 0)
        panel.addView(tarjeta, lp)
        raiz.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun mostrarPanel(ver: Boolean) {
        panel.visibility = if (ver) View.VISIBLE else View.GONE
    }

    private fun informacion() {
        val u = web.url ?: app.inicio
        val seguro = u.startsWith("https://")
        val h = Hoja(this, paleta, false)
        h.encabezado(app.nombre)
        if (app.local) h.dato("Origen", "archivos guardados en Optimo") else {
            h.dato("Dirección", u)
            h.dato("Conexión", if (seguro) "segura (https)" else "NO segura (http)")
        }
        h.dato("Ámbito", app.ambito)
        h.dato("Datos", if (PerfilesApps.ok) "aislados (perfil propio)" else "compartidos con Optimo (tu WebView no admite perfiles)")
        h.dato("Manifiesto", if (app.manifiestoCreado) "creado por Optimo" else "el de la propia aplicación")
        h.nota("Se desinstala o se borran sus datos desde Optimo › Menú › General › Aplicaciones instaladas.")
        h.boton("Cerrar") { h.cerrar() }
        h.mostrar()
    }

    // ---------------------------------------------------------------- ciclo de vida

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val panelVisible = ::panel.isInitialized && panel.visibility == View.VISIBLE
        val historial = ::web.isInitialized && web.canGoBack()
        when {
            vistaCompleta != null -> quitarCompleta()
            panelVisible -> if (historial) mostrarPanel(false) else finish()
            historial -> web.goBack()
            ::panel.isInitialized && app.modo == 0 -> mostrarPanel(true)
            else -> finish()
        }
    }

    override fun onSaveInstanceState(salida: Bundle) {
        super.onSaveInstanceState(salida)
        if (::web.isInitialized) web.saveState(salida)
    }

    override fun onResume() {
        super.onResume()
        if (::web.isInitialized) {
            web.onResume()
            val v = AppsInstaladas.version(app.id)
            if (v != versionCargada) {
                versionCargada = v
                web.loadUrl(app.inicio)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::web.isInitialized) {
            web.onPause()
            web.url?.let { if (app.recordar && AppsInstaladas.dentroDelAmbito(app.ambito, it)) AppsInstaladas.guardarUltima(app, it) }
            try { (cookies ?: CookieManager.getInstance()).flush() } catch (e: Throwable) { }
        }
    }

    override fun onDestroy() {
        if (::web.isInitialized) {
            zonaWeb.removeView(web)
            web.destroy()
        }
        super.onDestroy()
    }
}
