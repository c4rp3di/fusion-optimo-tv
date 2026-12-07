package com.optimo.navegador

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import android.webkit.WebResourceResponse
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipFile

/** Un paquete ya descomprimido en una carpeta temporal, listo para instalar: [inicioRel] es la página de arranque dentro de [dir]. */
class PaqueteLocal(val dir: File, val inicioRel: String, val info: InfoPwa)

/**
 * Aplicaciones desde archivos del dispositivo (1.64.0): un .zip con `index.html` (y manifiesto, iconos, JS, CSS…) o un .html suelto.
 * Se guardan en `filesDir/pwa_paquetes/<id>/` y la ventana de la aplicación las sirve con una dirección falsa
 * `https://app-<id>.optimo-local.invalid/` (como [AppLocal]): al ser https es un contexto seguro y las rutas relativas funcionan.
 */
object PaquetesLocales {
    private const val MAX_TOTAL = 150L * 1024 * 1024
    private const val MAX_ENTRADAS = 8000
    private const val MAX_MANIFIESTO = 256 * 1024

    private val MIMES = mapOf(
        "js" to "text/javascript", "mjs" to "text/javascript", "css" to "text/css", "html" to "text/html", "htm" to "text/html",
        "json" to "application/json", "webmanifest" to "application/manifest+json", "wasm" to "application/wasm",
        "svg" to "image/svg+xml", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "webp" to "image/webp",
        "ico" to "image/x-icon", "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf", "txt" to "text/plain",
        "mp3" to "audio/mpeg", "mp4" to "video/mp4", "webm" to "video/webm"
    )

    fun dirDe(c: Context, id: String): File = File(c.filesDir, "pwa_paquetes/$id")

    private fun tmpNuevo(c: Context): File {
        val d = File(c.filesDir, "pwa_paquetes/tmp_" + AppsInstaladas.nuevoId())
        d.mkdirs()
        return d
    }

    fun descartar(p: PaqueteLocal) {
        try { p.dir.deleteRecursively() } catch (e: Exception) { }
    }

    fun borrar(c: Context, id: String) {
        try { dirDe(c, id).deleteRecursively() } catch (e: Exception) { }
    }

    /** Limpia carpetas temporales de instalaciones que no se terminaron (al arrancar). */
    fun limpiarTemporales(c: Context) {
        try {
            File(c.filesDir, "pwa_paquetes").listFiles()?.filter { it.name.startsWith("tmp_") }?.forEach { it.deleteRecursively() }
        } catch (e: Exception) { }
    }

    private fun nombreDe(c: Context, uri: Uri): String {
        var n: String? = null
        try {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { q ->
                if (q.moveToFirst()) n = q.getString(0)
            }
        } catch (e: Exception) { }
        return (n ?: uri.lastPathSegment ?: "archivo").trim()
    }

    /** Lee el archivo elegido (.zip o .html) y lo deja descomprimido y analizado. Lanza [Exception] con un mensaje para el usuario. Hilo de fondo. */
    fun preparar(c: Context, uri: Uri): PaqueteLocal {
        val nombre = nombreDe(c, uri)
        val bruto = File.createTempFile("paquete", ".tmp", c.cacheDir)
        var tmp: File? = null
        try {
            var total = 0L
            (c.contentResolver.openInputStream(uri) ?: throw Exception("No se pudo abrir el archivo")).use { ins ->
                FileOutputStream(bruto).use { out ->
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_TOTAL) throw Exception("El archivo es demasiado grande (máximo 150 MB)")
                        out.write(buf, 0, n)
                    }
                }
            }
            val cab = ByteArray(4)
            FileInputStream(bruto).use { it.read(cab) }
            val esZip = cab[0] == 'P'.code.toByte() && cab[1] == 'K'.code.toByte()
            val d = tmpNuevo(c)
            tmp = d
            var raiz = d
            if (esZip) {
                extraer(bruto, d)
                raiz = buscarRaiz(d) ?: throw Exception("El zip no tiene ningún index.html")
                if (raiz != d) {
                    val sube = File(d.parentFile, d.name + "_r")
                    if (!raiz.renameTo(sube)) throw Exception("No se pudo preparar el paquete")
                    d.deleteRecursively()
                    tmp = sube
                    raiz = sube
                }
            } else {
                val l = nombre.lowercase()
                if (!(l.endsWith(".html") || l.endsWith(".htm") || l.endsWith(".xhtml"))) throw Exception("Elige un .zip o un .html")
                if (bruto.length() > 20L * 1024 * 1024) throw Exception("El .html es demasiado grande (máximo 20 MB)")
                bruto.copyTo(File(d, "index.html"), true)
            }
            return analizar(raiz, nombre)
        } catch (e: Exception) {
            tmp?.let { try { it.deleteRecursively() } catch (x: Exception) { } }
            throw e
        } finally {
            bruto.delete()
        }
    }

    /** Un .html que ya está en Optimo (copia de una aplicación web guardada: `optimo://local/<id>.html`) preparado como paquete. */
    fun prepararCopiaLocal(c: Context, copia: String, nombre: String): PaqueteLocal {
        val n = copia.removePrefix("optimo://local/").substringBefore('#')
        if (!Regex("[A-Za-z0-9._-]+").matches(n)) throw Exception("La copia guardada no es válida")
        val f = File(File(c.filesDir, "locales"), n)
        if (!f.isFile) throw Exception("La copia guardada de este archivo ya no existe")
        val d = tmpNuevo(c)
        try {
            f.copyTo(File(d, "index.html"), true)
            return analizar(d, nombre)
        } catch (e: Exception) {
            d.deleteRecursively()
            throw e
        }
    }

    private fun extraer(zip: File, destino: File) {
        val base = destino.canonicalPath + File.separator
        var n = 0
        var total = 0L
        ZipFile(zip).use { z ->
            val es = z.entries()
            while (es.hasMoreElements()) {
                val e = es.nextElement()
                if (++n > MAX_ENTRADAS) throw Exception("El zip tiene demasiados archivos")
                val nombre = e.name.replace('\\', '/')
                if (nombre.startsWith("__MACOSX/") || nombre.endsWith(".DS_Store")) continue
                val dest = File(destino, nombre)
                if (!dest.canonicalPath.startsWith(base)) throw Exception("El zip contiene rutas no válidas")
                if (e.isDirectory) { dest.mkdirs(); continue }
                dest.parentFile?.mkdirs()
                z.getInputStream(e).use { ins ->
                    FileOutputStream(dest).use { out ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val k = ins.read(buf)
                            if (k < 0) break
                            total += k
                            if (total > MAX_TOTAL) throw Exception("El contenido del zip es demasiado grande (máximo 150 MB)")
                            out.write(buf, 0, k)
                        }
                    }
                }
            }
        }
    }

    /** La carpeta con el index.html más cercano a la raíz (hasta 4 niveles). */
    private fun buscarRaiz(d: File): File? {
        var nivel = listOf(d)
        for (i in 0..3) {
            nivel.firstOrNull { File(it, "index.html").isFile }?.let { return it }
            nivel = nivel.flatMap { it.listFiles()?.filter { f -> f.isDirectory }?.sortedBy { f -> f.name } ?: emptyList() }
            if (nivel.isEmpty()) break
        }
        return null
    }

    /** Un archivo dentro del paquete a partir de una referencia (del manifiesto o del HTML); null si no existe o se sale de la carpeta. */
    private fun resolver(raiz: File, base: File, ref: String): File? {
        val r = ref.substringBefore('#').substringBefore('?').trim()
        if (r.isEmpty() || r.contains("://") || r.startsWith("data:")) return null
        val f = if (r.startsWith("/")) File(raiz, r.trimStart('/')) else File(base, r)
        return try {
            if (f.isFile && f.canonicalPath.startsWith(raiz.canonicalPath + File.separator)) f else null
        } catch (e: Exception) { null }
    }

    private fun atributo(etiqueta: String, nombre: String): String? =
        Regex(nombre + "\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(etiqueta)?.groupValues?.get(1)

    private fun analizar(raiz: File, nombreArchivo: String): PaqueteLocal {
        val html = try { File(raiz, "index.html").readText().take(400_000) } catch (e: Exception) { "" }
        val titulo = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.trim()?.take(40) ?: ""
        val etiquetas = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE).findAll(html).map { it.value }.toList()
        var tema = Pwa.colorDe(
            Regex("<meta\\b[^>]*name\\s*=\\s*[\"']theme-color[\"'][^>]*>", RegexOption.IGNORE_CASE).find(html)?.value?.let { atributo(it, "content") } ?: ""
        )
        // Manifiesto: un archivo con nombre típico, o el que enlaza el index.html.
        var mf: File? = listOf("manifest.webmanifest", "manifest.json", "site.webmanifest").map { File(raiz, it) }.firstOrNull { it.isFile }
        if (mf == null) {
            for (t in etiquetas) {
                if ((atributo(t, "rel") ?: "").lowercase().contains("manifest")) {
                    mf = resolver(raiz, raiz, atributo(t, "href") ?: "")
                    if (mf != null) break
                }
            }
        }
        var nombre = ""
        var inicioRel = "index.html"
        var display = ""
        val iconos = ArrayList<Pair<String, Int>>()
        var tieneManifiesto = false
        if (mf != null && mf.length() <= MAX_MANIFIESTO) {
            val j = try { JSONObject(mf.readText()) } catch (e: Exception) { null }
            if (j != null) {
                tieneManifiesto = true
                nombre = j.optString("name").ifBlank { j.optString("short_name") }.trim().take(40)
                display = j.optString("display")
                val st = j.optString("start_url").substringBefore('#').trim()
                if (st.isNotEmpty() && !st.contains("://")) {
                    val rel = st.trimStart('.', '/')
                    if (rel.isEmpty()) inicioRel = "index.html"
                    else if (resolver(raiz, raiz, rel.substringBefore('?')) != null) inicioRel = rel
                }
                val tc = Pwa.colorDe(j.optString("theme_color"))
                if (tc != 0) tema = tc
                val arr = j.optJSONArray("icons")
                val dirM = mf.parentFile ?: raiz
                if (arr != null) for (i in 0 until arr.length()) {
                    val ic = arr.optJSONObject(i) ?: continue
                    val f = resolver(raiz, dirM, ic.optString("src")) ?: continue
                    val t = ic.optString("sizes").split(' ').mapNotNull { it.substringBefore('x').toIntOrNull() }.maxOrNull() ?: 0
                    iconos.add(Pair(f.absolutePath, t))
                }
            }
        }
        val rutas = iconos.sortedByDescending { it.second }.map { it.first }.toMutableList()
        for (t in etiquetas) {
            val rel = (atributo(t, "rel") ?: "").lowercase()
            if (rel.contains("icon")) resolver(raiz, raiz, atributo(t, "href") ?: "")?.let { if (!rutas.contains(it.absolutePath)) rutas.add(it.absolutePath) }
        }
        for (n in listOf("favicon.png", "favicon.ico", "icon.png", "apple-touch-icon.png")) {
            File(raiz, n).takeIf { it.isFile }?.let { if (!rutas.contains(it.absolutePath)) rutas.add(it.absolutePath) }
        }
        if (nombre.isEmpty()) nombre = titulo.ifBlank { nombreArchivo.substringBeforeLast('.').take(40) }
        val info = InfoPwa(
            "", tieneManifiesto, tieneManifiesto && rutas.isNotEmpty(), nombre, inicioRel, "", tema, rutas
        )
        return PaqueteLocal(raiz, inicioRel, info)
    }

    /** Un icono del paquete (ruta absoluta), a un tamaño razonable. Null si no es una imagen que Android sepa leer (p. ej. SVG). */
    fun leerIcono(ruta: String): Bitmap? = try {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        BitmapFactory.decodeFile(ruta, o)
        var muestra = 1
        while (o.outWidth / muestra > 1024) muestra *= 2
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = muestra
        BitmapFactory.decodeFile(ruta, o2)
    } catch (e: Throwable) {
        null
    }

    /** Respuesta de la aplicación local a una petición a su dirección falsa; null si la petición no es suya. */
    fun servir(c: Context, x: AppInstalada, uri: Uri): WebResourceResponse? {
        if (!x.local || uri.host != x.hostLocal) return null
        val raiz = dirDe(c, x.id)
        val rel = Uri.decode(uri.encodedPath ?: "/").trimStart('/')
        var f = if (rel.isEmpty()) File(raiz, "index.html") else File(raiz, rel)
        try {
            val base = raiz.canonicalPath
            val ruta = f.canonicalPath
            if (ruta != base && !ruta.startsWith(base + File.separator)) return noEncontrado()
        } catch (e: Exception) {
            return noEncontrado()
        }
        if (f.isDirectory) f = File(f, "index.html")
        if (!f.isFile) return noEncontrado()
        val ext = f.extension.lowercase()
        val mime = MIMES[ext] ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        val texto = mime.startsWith("text/") || mime.endsWith("json") || mime.endsWith("javascript") || mime.contains("svg") || mime.contains("xml")
        return try {
            WebResourceResponse(
                mime, if (texto) "utf-8" else null, 200, "OK",
                mapOf("Cache-Control" to "no-cache", "Access-Control-Allow-Origin" to "*"), FileInputStream(f)
            )
        } catch (e: Exception) {
            noEncontrado()
        }
    }

    private fun noEncontrado() =
        WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, ByteArrayInputStream("404".toByteArray()))
}
