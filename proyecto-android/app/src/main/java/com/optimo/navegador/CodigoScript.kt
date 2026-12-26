package com.optimo.navegador

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset

/**
 * Leer el código de un script de la página (pestaña «Script» de las herramientas): descarga con tope, trocea para mostrarlo y
 * da formato. Todo en la app: la página no recibe nada ni se mezcla con sus cookies.
 */
object CodigoScript {
    /** Más que esto no se muestra: se ofrece descargarlo al dispositivo. */
    const val MAX_VER = 2 * 1024 * 1024
    /** El portapapeles de Android falla con textos muy grandes. */
    const val MAX_COPIAR = 500_000
    /** Dar formato por encima de esto tarda y gasta memoria. */
    const val MAX_FORMATO = 500_000
    /** Caracteres por página al mostrarlo (un TextView con medio millón de caracteres se arrastra). */
    const val PAGINA = 30_000

    sealed class Resultado {
        class Texto(val texto: String, val bytes: Long) : Resultado()
        /** Pesa más que [MAX_VER]; [bytes] es -1 si el servidor no dijo cuánto. */
        class Grande(val bytes: Long) : Resultado()
        class Error(val motivo: String) : Resultado()
    }

    fun tam(bytes: Long): String = when {
        bytes < 0 -> "tamaño desconocido"
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0)
    }

    /**
     * Descarga el script (bloqueante: llamar desde un hilo). Sin cookies, sin pasar por la página; una dirección de red local solo
     * se pide si la propia página también es local (RedSegura).
     */
    fun bajar(url: String, hostOrigen: String, ua: String?): Resultado {
        var destino = url
        try {
            for (salto in 0..3) {
                if (!(destino.startsWith("https://") || destino.startsWith("http://"))) return Resultado.Error("dirección no válida")
                if (!RedSegura.permitido(RedSegura.hostDe(destino), hostOrigen)) return Resultado.Error("es una dirección de red local y la página no lo es")
                val c = ClienteSeguro.abrir(destino, hostOrigen)
                try {
                    c.connectTimeout = 8000
                    c.readTimeout = 10000
                    c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", ua ?: "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
                    c.setRequestProperty("Accept", "*/*")
                    val cod = c.responseCode
                    if (cod in 300..399) {
                        val sig = c.getHeaderField("Location") ?: return Resultado.Error("redirección sin destino")
                        destino = URL(URL(destino), sig).toString()
                        continue
                    }
                    if (cod != 200) return Resultado.Error("el servidor respondió $cod")
                    val declarado = c.contentLengthLong
                    val comprimido = !(c.contentEncoding ?: "").isEmpty()
                    if (!comprimido && declarado > MAX_VER) return Resultado.Grande(declarado)
                    val sal = java.io.ByteArrayOutputStream()
                    c.inputStream.use { ins ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            sal.write(buf, 0, n)
                            if (sal.size() > MAX_VER) return Resultado.Grande(if (comprimido) -1L else declarado)
                        }
                    }
                    val bytes = sal.toByteArray()
                    return Resultado.Texto(String(bytes, charsetDe(c.contentType)), bytes.size.toLong())
                } finally {
                    c.disconnect()
                }
            }
            return Resultado.Error("demasiadas redirecciones")
        } catch (e: Exception) {
            return Resultado.Error(e.message ?: "no se pudo descargar")
        }
    }

    private fun charsetDe(tipo: String?): Charset {
        val m = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(tipo ?: "")
        return try { if (m != null) Charset.forName(m.groupValues[1]) else Charsets.UTF_8 } catch (e: Exception) { Charsets.UTF_8 }
    }

    /** Parte el texto en páginas de unos [PAGINA] caracteres, cortando por saltos de línea cuando los hay. */
    fun paginar(texto: String): List<String> {
        if (texto.length <= PAGINA) return listOf(texto)
        val r = ArrayList<String>()
        var i = 0
        while (i < texto.length) {
            var fin = minOf(i + PAGINA, texto.length)
            if (fin < texto.length) {
                val nl = texto.lastIndexOf('\n', fin)
                if (nl > i + PAGINA / 2) fin = nl + 1
            }
            r.add(texto.substring(i, fin))
            i = fin
        }
        return r
    }
}

/**
 * Da formato a un JavaScript en un WebView vacío, sin red y sin acceso a archivos: el código se pasa como un texto y solo se
 * trocea (assets/devtools/formatear.js), nunca se ejecuta. Se crea y se destruye en cada uso.
 */
class FormateadorJs(private val ctx: Context) {
    private val h = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    fun formatear(js: String, fin: (String?) -> Unit) {
        val fuente = try { ctx.assets.open("devtools/formatear.js").bufferedReader().use { it.readText() } } catch (e: Exception) { "" }
        if (fuente.isEmpty()) {
            fin(null)
            return
        }
        val web = try { WebView(ctx.applicationContext) } catch (e: Exception) { null }
        if (web == null) {
            fin(null)
            return
        }
        var terminado = false
        fun cerrar(r: String?) {
            if (terminado) return
            terminado = true
            h.removeCallbacksAndMessages(null)
            try { web.destroy() } catch (e: Exception) { }
            fin(r)
        }
        val s = web.settings
        s.javaScriptEnabled = true
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.blockNetworkLoads = true
        s.domStorageEnabled = false
        s.cacheMode = WebSettings.LOAD_NO_CACHE
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView?, url: String?) {
                if (terminado) return
                val guion = "(function(){try{" + fuente + ";return window.__formatearJs(" + JSONObject.quote(js) + ");}catch(e){return null;}})()"
                web.evaluateJavascript(guion) { raw -> cerrar(DevFormato.desenvolver(raw)) }
            }
        }
        h.postDelayed({ cerrar(null) }, 20000)
        web.loadDataWithBaseURL(null, "<html><body></body></html>", "text/html", "utf-8", null)
    }
}
