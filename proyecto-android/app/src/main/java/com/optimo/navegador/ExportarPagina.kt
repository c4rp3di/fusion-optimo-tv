package com.optimo.navegador

import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.os.Build
import android.print.PrintAttributes
import android.print.PrintManager
import android.util.Base64
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Una parte de un archivo MHTML: un recurso de la página con su dirección original. */
class ParteMht(val url: String, val mime: String, val charset: String, val datos: ByteArray)

/** Lector de MHTML (lo que escribe `WebView.saveWebArchive`): partes MIME con base64 o quoted-printable. */
object Mht {
    private const val MAX = 60L * 1024 * 1024

    fun leer(f: File): List<ParteMht> {
        if (f.length() > MAX) throw Exception("La página es demasiado grande (más de 60 MB)")
        val t = String(f.readBytes(), Charsets.ISO_8859_1)
        val cab = t.take(4000)
        val b = Regex("boundary\\s*=\\s*\"?([^\"\\s;]+)\"?", RegexOption.IGNORE_CASE).find(cab)?.groupValues?.get(1)
            ?: throw Exception("Archivo de página no válido")
        val delim = "--$b"
        val partes = ArrayList<ParteMht>()
        var pos = t.indexOf(delim)
        while (pos >= 0) {
            val ini = pos + delim.length
            if (t.startsWith("--", ini)) break
            val sig = t.indexOf(delim, ini)
            if (sig < 0) break
            leerParte(t.substring(ini, sig))?.let { partes.add(it) }
            pos = sig
        }
        if (partes.isEmpty()) throw Exception("No se encontró contenido en la página")
        return partes
    }

    private fun leerParte(crudo: String): ParteMht? {
        var s = crudo
        if (s.startsWith("\r\n")) s = s.substring(2) else if (s.startsWith("\n")) s = s.substring(1)
        var fin = s.indexOf("\r\n\r\n")
        var salto = 4
        if (fin < 0) { fin = s.indexOf("\n\n"); salto = 2 }
        if (fin < 0) return null
        val cab = s.substring(0, fin).replace(Regex("\r?\n[ \t]+"), " ")
        var cuerpo = s.substring(fin + salto)
        if (cuerpo.endsWith("\r\n")) cuerpo = cuerpo.dropLast(2) else if (cuerpo.endsWith("\n")) cuerpo = cuerpo.dropLast(1)
        val h = HashMap<String, String>()
        for (l in cab.split(Regex("\r?\n"))) {
            val i = l.indexOf(':')
            if (i > 0) h[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        val url = h["content-location"] ?: return null
        if (url.startsWith("cid:")) return null
        val tipo = h["content-type"] ?: "application/octet-stream"
        val mime = tipo.substringBefore(';').trim().lowercase()
        val cs = Regex("charset\\s*=\\s*\"?([^\";\\s]+)", RegexOption.IGNORE_CASE).find(tipo)?.groupValues?.get(1) ?: "utf-8"
        val datos = when ((h["content-transfer-encoding"] ?: "").lowercase()) {
            "base64" -> try { Base64.decode(cuerpo, Base64.DEFAULT) } catch (e: Exception) { return null }
            "quoted-printable" -> qp(cuerpo)
            else -> cuerpo.toByteArray(Charsets.ISO_8859_1)
        }
        return ParteMht(url, mime, cs, datos)
    }

    private fun qp(s: String): ByteArray {
        val o = ByteArrayOutputStream(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=') {
                if (i + 1 < s.length && (s[i + 1] == '\n' || s[i + 1] == '\r')) {
                    i += if (s[i + 1] == '\r' && i + 2 < s.length && s[i + 2] == '\n') 3 else 2
                    continue
                }
                if (i + 2 < s.length) {
                    val v = s.substring(i + 1, i + 3).toIntOrNull(16)
                    if (v != null) { o.write(v); i += 3; continue }
                }
            }
            o.write(c.code and 0xFF)
            i++
        }
        return o.toByteArray()
    }
}

/** Convierte las partes de una página en un único .html (recursos como data:) o en un .html + carpeta de recursos (para el .zip). */
class ConversorPagina(private val partes: List<ParteMht>, private val zip: Boolean, private val sinScripts: Boolean) {
    private val porUrl = HashMap<String, ParteMht>()
    private val nombres = HashMap<ParteMht, String>()
    private val cssListos = HashMap<ParteMht, ByteArray>()
    private val enCurso = HashSet<ParteMht>()
    val recursos = LinkedHashMap<String, ByteArray>()
    private var total = 0L

    init {
        for ((i, p) in partes.withIndex()) {
            porUrl[sinFragmento(p.url)] = p
            if (i > 0) nombres[p] = String.format("%03d_", i) + seguro(p.url.substringBefore('?').substringAfterLast('/'), p.mime)
        }
    }

    private fun sinFragmento(u: String) = u.substringBefore('#')

    private fun seguro(n: String, mime: String): String {
        var r = n.replace(Regex("[^A-Za-z0-9._-]"), "_").take(60).ifEmpty { "recurso" }
        if (!r.contains('.')) {
            val e = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            if (!e.isNullOrEmpty()) r += ".$e"
        }
        return r
    }

    private fun resolver(base: String, v: String): String? {
        val t = v.trim()
        if (t.isEmpty() || t.startsWith("#") || t.startsWith("data:") || t.startsWith("javascript:") || t.startsWith("mailto:") || t.startsWith("blob:")) return null
        return try { sinFragmento(URL(URL(base), t).toString()) } catch (e: Exception) { null }
    }

    /** Qué escribir en lugar de [v] (relativo a [base]); null si el recurso no está entre los guardados. [desdeCss]: la referencia está en un .css. */
    private fun referencia(base: String, v: String, desdeCss: Boolean): String? {
        val abs = resolver(base, v.replace("&amp;", "&")) ?: return null
        val p = porUrl[abs] ?: return null
        if (p === partes[0] || p.mime == "text/html" || p.mime == "application/xhtml+xml") return null
        val datos = if (p.mime == "text/css") css(p) else p.datos
        if (!zip) {
            total += datos.size
            if (total > 45L * 1024 * 1024) throw Exception("La página es demasiado grande para un solo archivo: usa el .zip")
            return "data:" + p.mime + ";base64," + Base64.encodeToString(datos, Base64.NO_WRAP)
        }
        val n = nombres[p] ?: return null
        if (!recursos.containsKey(n)) recursos[n] = datos
        return if (desdeCss) n else "recursos/$n"
    }

    private fun css(p: ParteMht): ByteArray {
        cssListos[p]?.let { return it }
        if (!enCurso.add(p)) return p.datos
        val texto = try { String(p.datos, Charset.forName(p.charset)) } catch (e: Exception) { String(p.datos, Charsets.UTF_8) }
        val r = procesarCss(texto, p.url).toByteArray(Charsets.UTF_8)
        enCurso.remove(p)
        cssListos[p] = r
        return r
    }

    private fun procesarCss(t: String, base: String): String {
        var r = Regex("url\\(\\s*([\"']?)([^\"')]*?)\\1\\s*\\)").replace(t) { m ->
            val n = referencia(base, m.groupValues[2], true)
            if (n == null) m.value else "url(\"" + n + "\")"
        }
        r = Regex("@import\\s+([\"'])(.*?)\\1").replace(r) { m ->
            val n = referencia(base, m.groupValues[2], true)
            if (n == null) m.value else "@import \"" + n + "\""
        }
        return r
    }

    /** El HTML ya convertido; en modo zip los recursos quedan en [recursos]. */
    fun convertir(): ByteArray {
        val p0 = partes[0]
        var base = p0.url
        var h = try { String(p0.datos, Charset.forName(p0.charset)) } catch (e: Exception) { String(p0.datos, Charsets.UTF_8) }
        Regex("<base\\b[^>]*\\bhref\\s*=\\s*([\"'])(.*?)\\1[^>]*>", RegexOption.IGNORE_CASE).find(h)?.let { m ->
            resolver(base, m.groupValues[2])?.let { base = it }
        }
        h = Regex("<base\\b[^>]*>", RegexOption.IGNORE_CASE).replace(h, "")
        if (sinScripts) {
            h = Regex("<script\\b[\\s\\S]*?</script\\s*>", RegexOption.IGNORE_CASE).replace(h, "")
            h = Regex("<link\\b[^>]*\\brel\\s*=\\s*[\"']?(?:preload|modulepreload|prefetch|dns-prefetch|preconnect)[^>]*>", RegexOption.IGNORE_CASE).replace(h, "")
        }
        h = Regex("(<style\\b[^>]*>)([\\s\\S]*?)(</style>)", RegexOption.IGNORE_CASE).replace(h) { m ->
            m.groupValues[1] + procesarCss(m.groupValues[2], base) + m.groupValues[3]
        }
        h = Regex("\\bstyle\\s*=\\s*([\"'])(.*?)\\1", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).replace(h) { m ->
            "style=" + m.groupValues[1] + procesarCss(m.groupValues[2], base) + m.groupValues[1]
        }
        h = Regex("\\bsrcset\\s*=\\s*([\"'])(.*?)\\1", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).replace(h) { m ->
            val partesSrc = m.groupValues[2].split(",").joinToString(", ") { c ->
                val t = c.trim()
                val u = t.substringBefore(' ')
                val resto = t.substring(u.length)
                (referencia(base, u, false) ?: u) + resto
            }
            "srcset=" + m.groupValues[1] + partesSrc + m.groupValues[1]
        }
        h = Regex("\\b(src|href|poster|data-src)\\s*=\\s*([\"'])(.*?)\\2", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).replace(h) { m ->
            val n = referencia(base, m.groupValues[3], false)
            if (n == null) m.value else m.groupValues[1] + "=" + m.groupValues[2] + n + m.groupValues[2]
        }
        val meta = "<meta charset=\"utf-8\">"
        val cab = Regex("<head\\b[^>]*>", RegexOption.IGNORE_CASE).find(h)
        h = if (cab != null) h.substring(0, cab.range.last + 1) + meta + h.substring(cab.range.last + 1) else meta + h
        return h.toByteArray(Charsets.UTF_8)
    }
}

/** Anota un archivo guardado en Descargas en la lista de Descargas de Optimo (misma lógica que las descargas de aplicaciones web). */
object RegistroEnDescargas {
    fun anotar(c: Context, ajustes: Ajustes, esc: EscritorDescarga, origen: String) {
        if (!ajustes.descargaRecordar) return
        val ahora = System.currentTimeMillis()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                ListaDescargas.agregar(RegistroDescarga(-ahora, esc.nombre, "", esc.mime, origen, ahora, "", true, esc.ubicacion, esc.bytes))
            } else {
                val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                @Suppress("DEPRECATION")
                val id = dm.addCompletedDownload(esc.nombre, esc.nombre, true, esc.mime, esc.ubicacion, esc.bytes, false)
                ListaDescargas.agregar(RegistroDescarga(id, esc.nombre, "", esc.mime, origen, ahora, ""))
            }
        } catch (e: Exception) {
        }
    }

    /** Copia [archivo] a Descargas (hilo de fondo). */
    fun copiar(c: Context, ajustes: Ajustes, archivo: File, nombre: String, mime: String, origen: String): Boolean {
        val esc = EscritorDescarga(c, nombre, mime)
        if (!esc.abrir()) return false
        return try {
            archivo.inputStream().use { ins ->
                val buf = ByteArray(16384)
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    esc.escribir(buf.copyOf(n))
                }
            }
            val ok = esc.cerrar()
            if (ok) anotar(c, ajustes, esc, origen)
            ok
        } catch (e: Exception) {
            esc.abortar()
            false
        }
    }
}

/** «Guardar página como…»: HTML completo en un archivo, .zip con sus recursos, o PDF (por el diálogo de impresión de Android). */
object ExportarPagina {

    private fun toast(act: Activity, t: String) = Toast.makeText(act, t, Toast.LENGTH_LONG).show()

    fun mostrar(act: Activity, paleta: Paleta, ajustes: Ajustes, p: Pestana) {
        val w = p.web
        if (w == null || !p.url.startsWith("http")) { toast(act, "Esta página no se puede guardar así"); return }
        val h = Hoja(act, paleta, p.privada)
        h.encabezado("Guardar página como")
        h.fila("Página completa (.html)", "Un solo archivo con imágenes y estilos dentro", icono = "📄") { h.cerrar(); guardar(act, ajustes, p, false) }
        h.fila("Carpeta comprimida (.zip)", "index.html y sus imágenes, estilos y fuentes por separado", icono = "🗜") { h.cerrar(); guardar(act, ajustes, p, true) }
        h.fila("PDF", "Se abre el diálogo de impresión de Android: elige «Guardar como PDF»", icono = "📑") { h.cerrar(); pdf(act, p) }
        h.interruptor("Quitar los scripts", "La copia no ejecuta código de la web (recomendado: evita que se rehaga o se rompa sin conexión)", ajustes.exportarSinScripts) { v ->
            ajustes.exportarSinScripts = v
        }
        h.boton("Cancelar") { h.cerrar() }
        h.mostrar()
    }

    private fun pdf(act: Activity, p: Pestana) {
        val w = p.web ?: return
        try {
            val nombre = nombreBase(p)
            val pm = act.getSystemService(Context.PRINT_SERVICE) as PrintManager
            pm.print(nombre, w.createPrintDocumentAdapter(nombre), PrintAttributes.Builder().build())
        } catch (e: Throwable) {
            toast(act, "No se pudo preparar el PDF")
        }
    }

    private fun nombreBase(p: Pestana): String {
        val t = p.titulo.ifBlank { Omnibox.hostDe(p.url) }
        return t.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim().trim('.').take(80).ifEmpty { "pagina" }
    }

    private fun guardar(act: Activity, ajustes: Ajustes, p: Pestana, zip: Boolean) {
        val w = p.web ?: return
        if (p.progreso in 0..99) { toast(act, "Espera a que termine de cargar la página"); return }
        if (Build.VERSION.SDK_INT < 29 && act.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 204)
            toast(act, "Concede el permiso de almacenamiento y vuelve a guardar")
            return
        }
        val tmp = File(act.cacheDir, "exportar_" + System.nanoTime() + ".mht")
        val nombre = nombreBase(p)
        val sinScripts = ajustes.exportarSinScripts
        toast(act, "Preparando la copia…")
        try {
            w.saveWebArchive(tmp.absolutePath, false) { ruta ->
                if (ruta == null || !tmp.exists()) {
                    tmp.delete()
                    toast(act, "No se pudo leer la página")
                } else {
                    Thread {
                        var msg = ""
                        try {
                            val partes = Mht.leer(tmp)
                            val c = ConversorPagina(partes, zip, sinScripts)
                            val html = c.convertir()
                            val esc = EscritorDescarga(act, nombre + if (zip) ".zip" else ".html", if (zip) "application/zip" else "text/html")
                            if (!esc.abrir()) throw Exception("No se pudo crear el archivo en Descargas")
                            try {
                                if (zip) {
                                    val sal = object : OutputStream() {
                                        override fun write(b: Int) { esc.escribir(byteArrayOf(b.toByte())) }
                                        override fun write(b: ByteArray, off: Int, len: Int) { esc.escribir(b.copyOfRange(off, off + len)) }
                                    }
                                    ZipOutputStream(sal).use { z ->
                                        z.putNextEntry(ZipEntry("index.html")); z.write(html); z.closeEntry()
                                        for ((n, d) in c.recursos) { z.putNextEntry(ZipEntry("recursos/$n")); z.write(d); z.closeEntry() }
                                    }
                                } else {
                                    esc.escribir(html)
                                }
                            } catch (e: Exception) {
                                esc.abortar()
                                throw e
                            }
                            if (!esc.cerrar()) throw Exception("No se pudo guardar el archivo")
                            if (!p.privada) RegistroEnDescargas.anotar(act, ajustes, esc, "Página guardada")
                            msg = "Guardado en Descargas: " + esc.nombre
                        } catch (e: Throwable) {
                            msg = e.message ?: "No se pudo guardar la página"
                        } finally {
                            tmp.delete()
                        }
                        act.runOnUiThread { toast(act, msg) }
                    }.start()
                }
            }
        } catch (e: Throwable) {
            tmp.delete()
            toast(act, "No se pudo guardar la página")
        }
    }
}
