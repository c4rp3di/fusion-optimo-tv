package com.optimo.navegador

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.webkit.WebView
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL

/** Lo que se sabe de una página como aplicación: su manifiesto (si lo trae) y lo que la propia página dice de sí misma. */
class InfoPwa(
    val pagina: String,
    val tieneManifiesto: Boolean,
    /** Manifiesto completo: nombre, start_url, icono y modo de visualización de aplicación. Solo estas se avisan solas. */
    val valido: Boolean,
    val nombre: String,
    val inicio: String,
    val ambito: String,
    val colorTema: Int,
    /** Direcciones de iconos candidatos (los del manifiesto primero, de mayor a menor), luego favicon y apple-touch-icon. */
    val iconos: List<String>
)

/** Detección de PWA: la página se interroga con JS y el manifiesto se descarga desde Optimo, sin cookies y sin que la web lo note. */
object Pwa {
    private const val MAX_MANIFIESTO = 256 * 1024
    private const val MAX_ICONO = 2 * 1024 * 1024

    private val JS = """(function(){try{
var d=document,o={t:d.title||'',m:null,c:null,i:[]};
var m=d.querySelector('link[rel~="manifest"]');if(m&&m.href)o.m=m.href;
var c=d.querySelector('meta[name="theme-color"]');if(c)o.c=c.content;
var l=d.querySelectorAll('link[rel~="icon"],link[rel="apple-touch-icon"],link[rel="apple-touch-icon-precomposed"]');
for(var k=0;k<l.length;k++){if(l[k].href)o.i.push({h:l[k].href,s:l[k].sizes&&l[k].sizes.value||'',a:/apple/.test(l[k].rel)?1:0});}
return JSON.stringify(o);}catch(e){return '';}})()"""

    /** Mira [w] (página ya cargada) y entrega el resultado en el hilo principal. */
    fun sondear(act: Activity, w: WebView, url: String, alTerminar: (InfoPwa?) -> Unit) {
        try {
            w.evaluateJavascript(JS) { crudo ->
                val texto = try { JSONTokener(crudo ?: "").nextValue() as? String ?: "" } catch (e: Exception) { "" }
                if (texto.isEmpty()) { alTerminar(null); return@evaluateJavascript }
                Thread {
                    val info = try { analizar(url, JSONObject(texto)) } catch (e: Throwable) { null }
                    act.runOnUiThread { alTerminar(info) }
                }.start()
            }
        } catch (e: Throwable) {
            alTerminar(null)
        }
    }

    private fun analizar(url: String, o: JSONObject): InfoPwa {
        val titulo = o.optString("t")
        var tema = colorDe(o.optString("c"))
        val iconos = ArrayList<Pair<String, Int>>()
        var nombre = ""
        var inicio = url
        var ambito = ""
        var display = ""
        var manifiesto = false
        val mUrl = o.optString("m")
        if (mUrl.isNotEmpty() && mUrl.startsWith("http")) {
            val j = try { JSONObject(descargarTexto(mUrl, MAX_MANIFIESTO, RedSegura.hostDe(url))) } catch (e: Throwable) { null }
            if (j != null) {
                manifiesto = true
                nombre = j.optString("name").ifBlank { j.optString("short_name") }.trim()
                display = j.optString("display", "browser")
                val st = j.optString("start_url")
                if (st.isNotEmpty()) inicio = resolver(mUrl, st) ?: url
                val sc = j.optString("scope")
                ambito = if (sc.isNotEmpty()) (resolver(mUrl, sc) ?: "") else ""
                val tc = colorDe(j.optString("theme_color"))
                if (tc != 0) tema = tc
                val arr = j.optJSONArray("icons")
                if (arr != null) for (i in 0 until arr.length()) {
                    val ic = arr.optJSONObject(i) ?: continue
                    val src = resolver(mUrl, ic.optString("src")) ?: continue
                    iconos.add(Pair(src, tamano(ic.optString("sizes"))))
                }
            }
        }
        val propios = iconos.sortedByDescending { it.second }.map { it.first }.toMutableList()
        val sueltos = ArrayList<Pair<String, Int>>()
        val l = o.optJSONArray("i")
        if (l != null) for (i in 0 until l.length()) {
            val x = l.optJSONObject(i) ?: continue
            sueltos.add(Pair(x.optString("h"), tamano(x.optString("s")) + if (x.optInt("a") == 1) 1000 else 0))
        }
        for (s in sueltos.sortedByDescending { it.second }) if (s.first.startsWith("http") && !propios.contains(s.first)) propios.add(s.first)
        if (nombre.isEmpty()) nombre = titulo.ifBlank { Omnibox.hostDe(url) }.take(40)
        if (ambito.isEmpty()) ambito = inicio.substringBeforeLast('/') + "/"
        // El origen del ámbito debe ser el de la página: un manifiesto no puede reclamar otro sitio.
        if (Omnibox.hostDe(ambito).removePrefix("www.") != Omnibox.hostDe(url).removePrefix("www.")) ambito = Uri.parse(url).let { (it.scheme ?: "https") + "://" + it.authority + "/" }
        if (Omnibox.hostDe(inicio).removePrefix("www.") != Omnibox.hostDe(url).removePrefix("www.")) inicio = url
        val modoApp = display == "standalone" || display == "fullscreen" || display == "minimal-ui"
        val valido = manifiesto && nombre.isNotEmpty() && propios.isNotEmpty() && modoApp && url.startsWith("https://")
        return InfoPwa(url, manifiesto, valido, nombre, inicio, ambito, tema, propios)
    }

    private fun tamano(s: String): Int {
        if (s.isBlank()) return 0
        if (s.trim() == "any") return 512
        return s.split(' ').mapNotNull { it.substringBefore('x').toIntOrNull() }.maxOrNull() ?: 0
    }

    private fun resolver(base: String, rel: String): String? {
        if (rel.isBlank()) return null
        return try {
            val u = URL(URL(base), rel).toString()
            if (u.startsWith("https://") || u.startsWith("http://")) u else null
        } catch (e: Exception) { null }
    }

    fun colorDe(s: String): Int {
        if (s.isBlank()) return 0
        return try { Color.parseColor(s.trim()) or (0xFF shl 24) } catch (e: Exception) { 0 }
    }

    /** [hostOrigen]: host de la página que originó la descarga (dato de cada análisis, no compartido). Una dirección local solo se pide si esa página también es local. */
    private fun abrir(url: String, max: Int, hostOrigen: String): ByteArray {
        var destino = url
        for (salto in 0..3) {
            if (!RedSegura.permitido(RedSegura.hostDe(destino), hostOrigen)) throw java.io.IOException("red local")
            val c = URL(destino).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            val cod = c.responseCode
            if (cod in 300..399) {
                val sig = c.getHeaderField("Location") ?: throw java.io.IOException("redirección")
                destino = URL(URL(destino), sig).toString()
                c.disconnect()
                if (!destino.startsWith("https://") && !destino.startsWith("http://")) throw java.io.IOException("esquema")
                continue
            }
            if (cod != 200) throw java.io.IOException("HTTP $cod")
            c.inputStream.use { ins ->
                val sal = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    sal.write(buf, 0, n)
                    if (sal.size() > max) throw java.io.IOException("demasiado grande")
                }
                return sal.toByteArray()
            }
        }
        throw java.io.IOException("demasiadas redirecciones")
    }

    private fun descargarTexto(url: String, max: Int, hostOrigen: String): String = String(abrir(url, max, hostOrigen), Charsets.UTF_8)

    /** Descarga un icono (hilo de fondo). Null si falla o no es una imagen. */
    fun descargarIcono(url: String, paginaOrigen: String): Bitmap? = try {
        val b = abrir(url, MAX_ICONO, RedSegura.hostDe(paginaOrigen))
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        var muestra = 1
        while (o.outWidth / muestra > 1024) muestra *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = muestra
        BitmapFactory.decodeByteArray(b, 0, b.size, o2)
    } catch (e: Throwable) {
        null
    }
}
