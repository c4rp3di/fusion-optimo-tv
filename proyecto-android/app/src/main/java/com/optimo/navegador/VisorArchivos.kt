package com.optimo.navegador

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.webkit.WebResourceResponse
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/**
 * Visor de PDFs y textos en una pestaña (1.66.0), con las herramientas de Android y sin librerías: el PDF lo dibuja `PdfRenderer` página a
 * página (solo las que se ven: las imágenes de la página cargan de forma perezosa) y los textos salen como texto plano.
 *
 * El archivo se baja a la caché con las cookies de la pestaña y se abre en una pestaña normal con una dirección falsa
 * `https://visor.optimo-visor.invalid/<token>/` que ClienteWebPagina responde con [responder]. Desde la propia pestaña se puede descargar.
 */
object VisorArchivos {
    const val HOST = "visor.optimo-visor.invalid"
    private const val MAX_PDF = 80L * 1024 * 1024
    private const val MAX_TEXTO = 5L * 1024 * 1024

    private class Entrada(val archivo: File, val nombre: String, val mime: String, val pdf: Boolean) {
        var pdfd: ParcelFileDescriptor? = null
        var render: PdfRenderer? = null
        var protegido = false
    }

    private val entradas = LinkedHashMap<String, Entrada>()
    private var app: Context? = null

    fun esVisor(url: String?): Boolean = url != null && url.startsWith("https://$HOST/")

    private val EXT_TEXTO = setOf(
        "txt", "csv", "tsv", "log", "md", "json", "xml", "yml", "yaml", "ini", "conf", "cfg", "srt", "vtt", "sql", "js", "css", "java", "kt",
        "py", "sh", "c", "h", "cpp", "rs", "go", "php", "rb", "gradle", "properties", "toml", "gpx", "geojson"
    )

    fun esPdf(url: String, mime: String?): Boolean =
        (mime ?: "").lowercase().contains("application/pdf") || url.substringBefore('?').substringBefore('#').lowercase().endsWith(".pdf")

    fun esTexto(url: String, mime: String?): Boolean {
        val m = (mime ?: "").lowercase()
        if (m.startsWith("text/html") || m.startsWith("text/calendar") || m.startsWith("text/x-vcard")) return false
        if (m.startsWith("text/") || m.contains("json") || m.contains("xml") || m.contains("javascript") || m.contains("x-sh") || m.contains("yaml")) return true
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        return (m.isEmpty() || m == "application/octet-stream") && ext in EXT_TEXTO
    }

    /**
     * Llamado desde el DownloadListener de las pestañas. True si se encarga el visor (PDF o texto de un tamaño razonable, ajuste activado,
     * pestaña no privada); [normal] hace la descarga de siempre si el archivo no resulta ser lo que parecía o es demasiado grande.
     */
    fun intentar(
        act: Activity, ajustes: Ajustes, g: AnfitrionControlDescargas, url: String, ua: String?, disposicion: String?, mime: String?,
        tamano: Long, privada: Boolean, normal: () -> Unit
    ): Boolean {
        app = act.applicationContext
        if (esVisor(url)) {
            descargarDesdeVisor(act, ajustes, g, url)
            return true
        }
        if (!ajustes.visorArchivos || privada) return false
        if (!(url.startsWith("https://") || url.startsWith("http://"))) return false
        if (url.startsWith("http://")) {
            val h = Omnibox.hostDe(url).lowercase()
            if (!g.httpPermitido(h) && !Omnibox.esLocal(h)) return false
        }
        val pdf = esPdf(url, mime)
        val texto = !pdf && esTexto(url, mime)
        if (!pdf && !texto) return false
        val limite = if (pdf) MAX_PDF else MAX_TEXTO
        if (tamano > limite) return false
        g.avisar(if (pdf) "Abriendo el PDF…" else "Abriendo el archivo…")
        val nombre = android.webkit.URLUtil.guessFileName(url, disposicion, mime)
        val hostOrigen = RedSegura.hostDe(g.paginaActual().ifEmpty { url })
        Thread {
            var f: File? = null
            try {
                val dir = File(act.cacheDir, "visor")
                dir.mkdirs()
                val arch = File(dir, "v" + System.nanoTime())
                f = arch
                // Redirecciones una a una y cookies solo del sitio de cada salto (nunca las del primero al siguiente).
                val c = DescargaSegura.abrir(url, hostOrigen, false, { h -> g.httpPermitido(h) || Omnibox.esLocal(h) }) { cx, salto ->
                    cx.connectTimeout = 10000
                    cx.readTimeout = 20000
                    if (!ua.isNullOrEmpty()) cx.setRequestProperty("User-Agent", ua)
                    val ck = g.cookiesDe(salto, false)
                    if (!ck.isNullOrEmpty()) cx.setRequestProperty("Cookie", ck)
                }
                if (c.responseCode != 200) throw Exception("HTTP")
                var total = 0L
                c.inputStream.use { ins ->
                    arch.outputStream().use { out ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > limite) throw Exception("grande")
                            out.write(buf, 0, n)
                        }
                    }
                }
                val cab = ByteArray(1024)
                val k = arch.inputStream().use { it.read(cab) }
                val bien = if (pdf) (k >= 4 && String(cab, 0, 4, Charsets.ISO_8859_1) == "%PDF") else (0 until maxOf(k, 0)).none { cab[it].toInt() == 0 }
                if (!bien) throw Exception("tipo")
                val token = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
                val e = Entrada(arch, nombre, if (pdf) "application/pdf" else (mime?.substringBefore(';')?.ifEmpty { null } ?: "text/plain"), pdf)
                registrar(token, e)
                act.runOnUiThread { g.abrirEnPestana("https://$HOST/$token/") }
            } catch (e: Throwable) {
                try { f?.delete() } catch (x: Exception) { }
                act.runOnUiThread { normal() }
            }
        }.start()
        return true
    }

    @Synchronized
    private fun registrar(token: String, e: Entrada) {
        entradas[token] = e
        while (entradas.size > 12) {
            val k = entradas.keys.first()
            cerrar(entradas.remove(k))
        }
    }

    private fun cerrar(e: Entrada?) {
        if (e == null) return
        try { e.render?.close() } catch (x: Exception) { }
        try { e.pdfd?.close() } catch (x: Exception) { }
        try { e.archivo.delete() } catch (x: Exception) { }
    }

    private fun descargarDesdeVisor(act: Activity, ajustes: Ajustes, g: AnfitrionControlDescargas, url: String) {
        val token = url.removePrefix("https://$HOST/").substringBefore('/')
        val e = synchronized(this) { entradas[token] }
        if (e == null) { g.avisar("El archivo ya no está disponible: ábrelo de nuevo"); return }
        if (!g.permisoAlmacenamiento { descargarDesdeVisor(act, ajustes, g, url) }) return
        Thread {
            val ok = RegistroEnDescargas.copiar(act, ajustes, e.archivo, e.nombre, e.mime, "Visor")
            act.runOnUiThread { g.avisar(if (ok) "Descargado en Descargas: " + e.nombre else "No se pudo guardar el archivo") }
        }.start()
    }

    // ---------------------------------------------------------------- respuestas de la pestaña visor

    private fun html(cuerpo: String, titulo: String): WebResourceResponse {
        val t = escapar(titulo)
        val doc = "<!doctype html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>$t</title><style>" +
            "body{margin:0;font-family:sans-serif;background:#e8eaed;color:#202124}" +
            ".b{position:sticky;top:0;z-index:2;background:#202124;color:#e8eaed;padding:10px 14px;display:flex;gap:12px;align-items:center;font-size:14px}" +
            ".b span{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.b a{color:#8ab4f8;text-decoration:none;font-weight:600}" +
            "img{display:block;width:100%;max-width:900px;height:auto;margin:8px auto;background:#fff}" +
            "pre{margin:0;padding:14px;white-space:pre-wrap;word-break:break-word;font:13px/1.45 monospace;background:#fff}" +
            "@media (prefers-color-scheme:dark){body{background:#3c3f43}pre{background:#181b20;color:#e8eaed}}" +
            ".m{padding:24px;font-size:15px;line-height:1.5}</style></head><body>$cuerpo</body></html>"
        return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(doc.toByteArray(Charsets.UTF_8)))
    }

    private fun escapar(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun noDisponible() = html("<div class=\"m\">Este archivo ya no está disponible (el visor lo guarda solo mientras Optimo está abierto). Vuelve a abrirlo desde su enlace.</div>", "Archivo no disponible")

    fun responder(uri: android.net.Uri): WebResourceResponse? {
        if (uri.host != HOST) return null
        val seg = (uri.path ?: "/").trim('/').split('/')
        val e = synchronized(this) { entradas[seg.firstOrNull() ?: ""] } ?: return noDisponible()
        val que = seg.getOrNull(1) ?: ""
        if (que == "descargar") {
            val r = WebResourceResponse("application/octet-stream", null, 200, "OK",
                mapOf("Content-Disposition" to "attachment; filename=\"" + e.nombre.replace("\"", "") + "\""), e.archivo.inputStream())
            return r
        }
        if (e.pdf && que.matches(Regex("p\\d+\\.jpg"))) return pagina(e, que.substring(1, que.length - 4).toInt())
        return if (e.pdf) paginaPdf(e) else paginaTexto(e)
    }

    @Synchronized
    private fun abrirPdf(e: Entrada): PdfRenderer? {
        e.render?.let { return it }
        if (e.protegido) return null
        return try {
            val fd = ParcelFileDescriptor.open(e.archivo, ParcelFileDescriptor.MODE_READ_ONLY)
            e.pdfd = fd
            PdfRenderer(fd).also { e.render = it }
        } catch (x: Throwable) {
            e.protegido = true
            null
        }
    }

    @Synchronized
    private fun paginaPdf(e: Entrada): WebResourceResponse {
        val r = abrirPdf(e) ?: return html("<div class=\"m\">No se pudo abrir este PDF (puede estar protegido con contraseña o dañado). Pulsa «Descargar» en la barra de arriba para abrirlo con otra aplicación.</div>" +
            cabecera(e, "PDF"), e.nombre)
        val sb = StringBuilder(cabecera(e, r.pageCount.toString() + (if (r.pageCount == 1) " página" else " páginas")))
        for (i in 0 until r.pageCount) {
            var w = 595
            var h = 842
            try {
                val pg = r.openPage(i)
                try { w = pg.width; h = pg.height } finally { pg.close() }
            } catch (x: Throwable) { }
            sb.append("<img ").append(if (i == 0) "" else "loading=\"lazy\" ").append("src=\"p").append(i).append(".jpg\" width=\"").append(w).append("\" height=\"").append(h).append("\" alt=\"Página ").append(i + 1).append("\">")
        }
        return html(sb.toString(), e.nombre)
    }

    private fun cabecera(e: Entrada, detalle: String): String =
        "<div class=\"b\"><span>" + escapar(e.nombre) + " · " + detalle + "</span><a href=\"descargar\" download=\"" + escapar(e.nombre) + "\">Descargar</a></div>"

    @Synchronized
    private fun pagina(e: Entrada, n: Int): WebResourceResponse? {
        val r = abrirPdf(e) ?: return null
        if (n < 0 || n >= r.pageCount) return null
        return try {
            val p = r.openPage(n)
            try {
                val ancho = minOf(1500, maxOf(800, (p.width * 2.2f).toInt()))
                val alto = (ancho.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                val b = Bitmap.createBitmap(ancho, alto, Bitmap.Config.ARGB_8888)
                b.eraseColor(Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val o = ByteArrayOutputStream()
                b.compress(Bitmap.CompressFormat.JPEG, 88, o)
                b.recycle()
                WebResourceResponse("image/jpeg", null, ByteArrayInputStream(o.toByteArray()))
            } finally {
                p.close()
            }
        } catch (x: Throwable) {
            null
        }
    }

    private fun paginaTexto(e: Entrada): WebResourceResponse {
        val bytes = try { e.archivo.readBytes() } catch (x: Exception) { return noDisponible() }
        val texto = try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        } catch (x: Exception) {
            String(bytes, Charsets.ISO_8859_1)
        }
        return html(cabecera(e, "texto") + "<pre>" + escapar(texto) + "</pre>", e.nombre)
    }
}
