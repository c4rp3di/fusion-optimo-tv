package com.optimo.navegador

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.net.http.SslError
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/**
 * Ventana privada de Optimo TV. Corre en su propio proceso (:privada) con su propia carpeta de datos del WebView:
 * cookies, almacenamiento y caché separados de Optimo, que se borran al cerrarla y al arrancar el proceso.
 * Es una ventana sencilla: sin historial, marcadores, descargas, permisos ni capturas de pantalla.
 * Mantiene el bloqueo de anuncios y las reglas de Optimo en solo lectura.
 */
class VentanaPrivadaTV : Activity() {

    private lateinit var paleta: Paleta
    private lateinit var ajustes: Ajustes
    private lateinit var anuncios: MotorAnuncios
    private lateinit var web: WebView
    private lateinit var campo: EditText
    private lateinit var progreso: ProgressBar
    private lateinit var raiz: FrameLayout
    private var vistaCompleta: View? = null
    private var callbackCompleta: WebChromeClient.CustomViewCallback? = null
    private val httpPermitido = HashSet<String>()
    private var cerrando = false

    private val cierre = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            cerrar()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        abiertas++
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!AplicacionTV.privadaDisponible) {
            Toast.makeText(this, "No se pudo separar los datos: la ventana privada no está disponible", Toast.LENGTH_LONG).show()
            cerrar()
            return
        }
        val noche = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        paleta = Paleta(noche)
        ajustes = Ajustes(this)
        try { ReglasUsuario.iniciar(this) } catch (e: Throwable) { }
        anuncios = MotorAnuncios(this, ajustes)

        window.statusBarColor = paleta.campoPrivado
        val columna = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        columna.addView(barra(), LinearLayout.LayoutParams(-1, dp(52)))
        progreso = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        columna.addView(progreso, LinearLayout.LayoutParams(-1, dp(3)))

        web = WebView(this)
        configurar(web)
        columna.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))

        raiz = FrameLayout(this)
        raiz.setBackgroundColor(paleta.fondo)
        raiz.addView(columna, FrameLayout.LayoutParams(-1, -1))
        setContentView(raiz)

        val filtro = IntentFilter(ACCION_CERRAR)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(cierre, filtro, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(cierre, filtro)

        val url = intent?.getStringExtra(EXTRA_URL)
        if (!url.isNullOrEmpty()) {
            web.loadUrl(url)
        } else {
            web.loadDataWithBaseURL(null, paginaVacia(), "text/html", "utf-8", null)
            campo.requestFocus()
        }
    }

    // ---------------------------------------------------------------- interfaz

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun boton(texto: String, accion: () -> Unit): TextView = TextView(this).apply {
        text = texto
        textSize = 20f
        setTextColor(paleta.texto)
        gravity = Gravity.CENTER
        isFocusable = true
        isClickable = true
        setPadding(dp(14), 0, dp(14), 0)
        setOnClickListener { accion() }
        setOnFocusChangeListener { v, f -> v.setBackgroundColor(if (f) paleta.acento and 0x55FFFFFF else Color.TRANSPARENT) }
    }

    private fun barra(): View {
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(paleta.barra)
        }
        b.addView(boton("◀") { if (web.canGoBack()) web.goBack() }, LinearLayout.LayoutParams(-2, -1))
        b.addView(boton("▶") { if (web.canGoForward()) web.goForward() }, LinearLayout.LayoutParams(-2, -1))
        b.addView(boton("⟳") { web.reload() }, LinearLayout.LayoutParams(-2, -1))
        campo = EditText(this).apply {
            hint = "Privada · busca o escribe una dirección"
            setTextColor(paleta.texto)
            setHintTextColor(paleta.tenue)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            // Teclado sin aprendizaje ni sugerencias en la ventana privada
            imeOptions = imeOptions or 0x1000000 // IME_FLAG_NO_PERSONALIZED_LEARNING
            setPadding(dp(14), 0, dp(14), 0)
            setBackgroundColor(paleta.campoPrivado)
            setOnEditorActionListener { _, _, ev ->
                if (ev == null || ev.action == KeyEvent.ACTION_DOWN) ir(text.toString())
                true
            }
        }
        b.addView(campo, LinearLayout.LayoutParams(0, dp(40), 1f).apply { setMargins(dp(6), 0, dp(6), 0) })
        b.addView(boton("✕ Cerrar") { cerrar() }, LinearLayout.LayoutParams(-2, -1))
        return b
    }

    private fun paginaVacia(): String {
        val fondo = String.format("#%06X", 0xFFFFFF and paleta.fondo)
        val texto = String.format("#%06X", 0xFFFFFF and paleta.texto)
        return "<meta name=viewport content='width=device-width'><body style='background:$fondo;color:$texto;" +
            "font-family:sans-serif;text-align:center;padding-top:15vh'><h1>Ventana privada</h1>" +
            "<p>Las cookies y los datos de esta ventana se borran al cerrarla.</p>" +
            "<p style='opacity:.7'>No se guarda historial. Descargas, cámara, micrófono y ubicación están desactivados.</p></body>"
    }

    // ---------------------------------------------------------------- navegación

    private fun ir(texto: String) {
        val r = Omnibox.resolver(texto, Omnibox.motor(ajustes.motor))
        val url = when (r) {
            is Omnibox.Resolucion.Navegar -> r.url
            is Omnibox.Resolucion.Buscar -> r.url
            is Omnibox.Resolucion.NoSoportado -> {
                Toast.makeText(this, "Esquema no soportado: " + r.esquema, Toast.LENGTH_SHORT).show()
                null
            }
            else -> null
        }
        if (url != null) cargar(url)
        campo.clearFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(campo.windowToken, 0)
    }

    private fun cargar(url: String) {
        if (pideConfirmarHttp(url)) return
        web.loadUrl(url)
    }

    /** http solo se abre si lo confirmas (salvo la red local). Devuelve true si se ha preguntado. */
    private fun pideConfirmarHttp(url: String): Boolean {
        if (!url.startsWith("http://", true)) return false
        val host = Omnibox.hostDe(url).lowercase()
        if (Omnibox.esLocal(host) || host in httpPermitido) return false
        AlertDialog.Builder(this)
            .setTitle("Conexión sin cifrar")
            .setMessage("$host no ofrece una conexión segura (http). ¿Abrirla igualmente?")
            .setPositiveButton("Abrir") { _, _ ->
                httpPermitido.add(host)
                web.loadUrl(url)
            }
            .setNegativeButton("Cancelar", null)
            .show()
        return true
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configurar(w: WebView) {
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
        s.setSupportMultipleWindows(false)
        s.javaScriptCanOpenWindowsAutomatically = false
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.setGeolocationEnabled(false)
        s.safeBrowsingEnabled = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        s.cacheMode = WebSettings.LOAD_NO_CACHE
        MotorWeb.sinCabeceraApp(s)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, false)
        try { anuncios.instalar(w) } catch (e: Throwable) { }

        w.setDownloadListener { _, _, _, _, _ ->
            Toast.makeText(this, "Las descargas no están disponibles en la ventana privada", Toast.LENGTH_LONG).show()
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url.toString()
                val esquema = request.url.scheme?.lowercase()
                if (esquema != "http" && esquema != "https") {
                    if (request.hasGesture()) Toast.makeText(this@VentanaPrivadaTV, "Enlace no admitido en la ventana privada", Toast.LENGTH_SHORT).show()
                    return true
                }
                // Redirecciones sin gesto del usuario hacia http: se tratan como una navegación normal
                return pideConfirmarHttp(u)
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!ajustes.bloquearAnuncios || request.isForMainFrame) return null
                return try {
                    anuncios.interceptar(request, Omnibox.hostDe(view.url ?: "").lowercase())
                } catch (e: Throwable) {
                    null
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (!campo.hasFocus()) campo.setText(if (url.startsWith("data:")) "" else url)
            }

            override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                handler.cancel()
                Toast.makeText(this@VentanaPrivadaTV, "Certificado no válido: la conexión se ha bloqueado", Toast.LENGTH_LONG).show()
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Toast.makeText(this@VentanaPrivadaTV, "La página ha dejado de responder", Toast.LENGTH_LONG).show()
                cerrar()
                return true
            }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) {
                progreso.progress = p
                progreso.visibility = if (p in 1..99) View.VISIBLE else View.GONE
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                request.deny()
            }

            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                callback.invoke(origin, false, false)
            }

            override fun onCreateWindow(view: WebView, d: Boolean, g: Boolean, m: android.os.Message): Boolean = false

            override fun onShowCustomView(view: View, cb: WebChromeClient.CustomViewCallback) {
                if (vistaCompleta != null) {
                    cb.onCustomViewHidden()
                    return
                }
                vistaCompleta = view
                callbackCompleta = cb
                view.setBackgroundColor(Color.BLACK)
                raiz.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }

            override fun onHideCustomView() {
                salirPantallaCompleta()
            }
        }
    }

    private fun salirPantallaCompleta() {
        vistaCompleta?.let { raiz.removeView(it) }
        vistaCompleta = null
        callbackCompleta?.onCustomViewHidden()
        callbackCompleta = null
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            when {
                vistaCompleta != null -> salirPantallaCompleta()
                web.canGoBack() -> web.goBack()
                else -> cerrar()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------------------------------------------------------------- cierre

    private fun cerrar() {
        if (cerrando) return
        cerrando = true
        finishAndRemoveTask()
    }

    override fun onDestroy() {
        try { unregisterReceiver(cierre) } catch (e: Throwable) { }
        abiertas--
        val ultima = abiertas <= 0
        try {
            if (::web.isInitialized) {
                if (ultima) {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                }
                web.destroy()
            }
        } catch (e: Throwable) { }
        super.onDestroy()
        // Con la última ventana el proceso privado se acaba; sus datos se borran del todo al arrancar el siguiente.
        if (ultima) android.os.Process.killProcess(android.os.Process.myPid())
    }

    companion object {
        /** Ventanas privadas abiertas en el proceso :privada. */
        private var abiertas = 0

        const val EXTRA_URL = "url"
        const val ACCION_CERRAR = "com.optimo.navegador.tv.CERRAR_PRIVADAS"

        fun abrir(c: Context, url: String?) {
            val i = Intent(c, VentanaPrivadaTV::class.java)
            if (!url.isNullOrEmpty()) i.putExtra(EXTRA_URL, url)
            c.startActivity(i)
        }

        fun cerrarTodas(c: Context) {
            c.sendBroadcast(Intent(ACCION_CERRAR).setPackage(c.packageName))
        }
    }
}
