package com.optimo.navegador

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.webkit.URLUtil
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * Descargas `blob:` dentro de la ventana de una aplicación (1.64.1). Misma técnica que las aplicaciones web locales de Optimo
 * ([AppLocal.guionDescarga], [EscritorDescarga]), pero el puente solo existe en el origen de la propia aplicación y cada descarga lleva
 * un token de un solo uso: una página de otro origen (o un iframe) no puede escribir archivos.
 */
class BlobApp(private val act: Activity, private val app: AppInstalada) {

    private val ejecutor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var escritor: EscritorDescarga? = null
    private var token: String? = null

    private val soportado: Boolean by lazy {
        try {
            WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        } catch (e: Throwable) { false }
    }

    private fun reglas(): Set<String> {
        if (app.local) return setOf((if (app.esquemaHttp) "http://" else "https://") + app.hostLocal)
        val u = Uri.parse(app.ambito)
        val h = u.host ?: return emptySet()
        val base = (u.scheme ?: "https") + "://"
        val sin = h.removePrefix("www.")
        return setOf(base + sin, base + "www." + sin)
    }

    /** Antes de cargar nada: el script que recuerda los blobs y el puente, ambos solo en el origen de la aplicación. */
    fun instalar(w: WebView) {
        if (!soportado) return
        try {
            val r = reglas()
            if (r.isEmpty()) return
            WebViewCompat.addDocumentStartJavaScript(w, AppLocal.GUION_INICIO, r)
            WebViewCompat.addWebMessageListener(w, AppLocal.NOMBRE_PUENTE, r) { _, mensaje, origen, _, respuesta ->
                alMensaje(origen, mensaje.data, respuesta)
            }
        } catch (e: Throwable) {
            // Sin puente la aplicación funciona igual; solo fallan las descargas blob:.
        }
    }

    private fun avisar(t: String) = Toast.makeText(act, t, Toast.LENGTH_LONG).show()

    fun descargar(w: WebView, url: String, disposicion: String?, mime: String?) {
        if (!soportado) { avisar("Este WebView no admite descargas de la aplicación; actualiza Android System WebView"); return }
        if (token != null || escritor != null) { avisar("Ya hay una descarga en curso"); return }
        if (Build.VERSION.SDK_INT < 29 && act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 203)
            avisar("Concede el permiso de almacenamiento y vuelve a pulsar descargar")
            return
        }
        val t = java.util.UUID.randomUUID().toString()
        token = t
        w.postDelayed({ if (token == t && escritor == null) token = null }, 30000)
        val nombre = if (disposicion != null && disposicion.contains("filename", true)) URLUtil.guessFileName(url, disposicion, mime) else ""
        w.evaluateJavascript(AppLocal.guionDescarga(t, url, nombre), null)
    }

    private fun abortar(mensaje: String) {
        val e = escritor
        escritor = null
        token = null
        if (e != null) ejecutor.execute { e.abortar() }
        avisar(mensaje)
    }

    private fun alMensaje(origen: Uri, texto: String?, respuesta: JavaScriptReplyProxy) {
        if (!AppsInstaladas.dentroDelAmbito(app.ambito, origen.toString())) return
        val j = try { JSONObject(texto ?: return) } catch (e: Exception) { return }
        val t = token ?: return
        if (j.optString("t") != t) return
        when (j.optString("a")) {
            "ini" -> {
                if (escritor != null) return
                val e = EscritorDescarga(act, j.optString("n"), j.optString("m").ifEmpty { "application/octet-stream" })
                if (!e.abrir()) { abortar("No se pudo crear el archivo en Descargas"); return }
                escritor = e
                respuesta.postMessage("ok")
            }
            "dat" -> {
                val e = escritor ?: return
                val datos = j.optString("d")
                ejecutor.execute {
                    val ok = try { e.escribir(android.util.Base64.decode(datos, android.util.Base64.DEFAULT)); true } catch (x: Exception) { false }
                    act.runOnUiThread {
                        if (escritor !== e) return@runOnUiThread
                        if (ok) respuesta.postMessage("ok") else abortar("No se pudo escribir el archivo")
                    }
                }
            }
            "fin" -> {
                val e = escritor ?: return
                escritor = null
                token = null
                ejecutor.execute {
                    val ok = e.cerrar()
                    act.runOnUiThread { avisar(if (ok) "Descargado en Descargas: " + e.nombre else "No se pudo guardar el archivo") }
                }
            }
            "err" -> abortar("No se pudo leer el archivo de la página")
        }
    }
}
