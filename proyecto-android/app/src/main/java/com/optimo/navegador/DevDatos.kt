package com.optimo.navegador

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Una línea de la consola: del agente (página) o nativa (el WebView: errores, red, avisos del navegador). */
class EntradaConsola(
    val ts: Long,
    /** log, info, warn, error, debug, in (lo escrito por el usuario) u out (el resultado). */
    val nivel: String,
    val texto: String,
    val origen: String?,
    val nativa: Boolean
)

/** Una petición de red tal como la ve el agente, o sintetizada con lo que solo sabe la app. */
class EntradaRed(val i: Long) {
    var ts = 0L
    var tipo = "otro"
    var metodo = "GET"
    var url = ""
    var estado = 0
    var ms = -1
    var tam = -1L
    var err: String? = null
    var pendiente = false
    var bloqueado = false
    var nota: String? = null
    var sintetica = false
}

class BloqueoNativo(val url: String, val metodo: String, val ts: Long)
class ErrorNativo(val url: String, val metodo: String, val estado: Int, val texto: String, val ts: Long)

/**
 * Datos de herramientas de desarrollo de una pestaña. Los registros nativos se escriben desde el WebView
 * (algunos desde hilos de red), por eso van con candado; lo del agente solo se toca en el hilo principal.
 */
class DatosDev {
    private val lock = Any()
    private val consola = ArrayList<EntradaConsola>()
    private val bloqueos = ArrayList<BloqueoNativo>()
    private val errores = ArrayList<ErrorNativo>()

    // Solo hilo principal.
    val agenteConsola = ArrayList<EntradaConsola>()
    var agenteUltimoI = 0L
    val agenteRed = LinkedHashMap<Long, EntradaRed>()
    var agenteUltimaV = 0L

    fun limpiar() {
        synchronized(lock) {
            consola.clear()
            bloqueos.clear()
            errores.clear()
        }
        agenteConsola.clear()
        agenteUltimoI = 0L
        agenteRed.clear()
        agenteUltimaV = 0L
    }

    fun consola(nivel: String, texto: String, origen: String?) {
        synchronized(lock) {
            consola.add(EntradaConsola(System.currentTimeMillis(), nivel, texto, origen, true))
            if (consola.size > MAX) consola.removeAt(0)
        }
    }

    fun bloqueo(url: String, metodo: String) {
        synchronized(lock) {
            bloqueos.add(BloqueoNativo(url, metodo, System.currentTimeMillis()))
            if (bloqueos.size > MAX) bloqueos.removeAt(0)
        }
    }

    fun errorHttp(url: String, metodo: String, estado: Int, texto: String) {
        synchronized(lock) {
            errores.add(ErrorNativo(url, metodo, estado, texto, System.currentTimeMillis()))
            if (errores.size > MAX) errores.removeAt(0)
        }
    }

    fun copiaConsola(): List<EntradaConsola> = synchronized(lock) { ArrayList(consola) }
    fun copiaBloqueos(): List<BloqueoNativo> = synchronized(lock) { ArrayList(bloqueos) }
    fun copiaErrores(): List<ErrorNativo> = synchronized(lock) { ArrayList(errores) }

    /** Dominios bloqueados en la página actual con su número de peticiones, de más a menos (el registro guarda las últimas [MAX]). */
    fun bloqueadosPorHost(): List<Pair<String, Int>> {
        val mapa = HashMap<String, Int>()
        for (b in copiaBloqueos()) {
            val h = try {
                android.net.Uri.parse(b.url).host
            } catch (e: Exception) {
                null
            }
            if (h.isNullOrEmpty()) continue
            mapa[h] = (mapa[h] ?: 0) + 1
        }
        return mapa.entries.sortedByDescending { it.value }.map { Pair(it.key, it.value) }
    }

    fun vaciarConsola() {
        synchronized(lock) { consola.clear() }
        agenteConsola.clear()
    }

    fun vaciarRed() {
        synchronized(lock) {
            bloqueos.clear()
            errores.clear()
        }
        agenteRed.clear()
    }

    companion object {
        const val MAX = 500
    }
}

/** Funciones puras de formato y de lectura de las respuestas del agente. */
object DevFormato {

    /** evaluateJavascript devuelve el texto como literal JSON entre comillas, o «null». */
    fun desenvolver(raw: String?): String? {
        if (raw == null || raw == "null") return null
        return try {
            val v = JSONTokener(raw).nextValue()
            if (v is String) v else null
        } catch (e: Exception) {
            null
        }
    }

    fun objeto(s: String?): JSONObject? {
        if (s == null) return null
        return try { JSONObject(s) } catch (e: Exception) { null }
    }

    fun arreglo(s: String?): JSONArray? {
        if (s == null) return null
        return try { JSONArray(s) } catch (e: Exception) { null }
    }

    fun tam(b: Long): String = when {
        b < 0 -> "—"
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f KB", b / 1024.0)
        else -> String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
    }

    fun tiempo(ms: Int): String = when {
        ms < 0 -> "—"
        ms < 1000 -> "$ms ms"
        else -> String.format(java.util.Locale.US, "%.2f s", ms / 1000.0)
    }

    fun nombreUrl(url: String): String {
        return try {
            val u = Uri.parse(url)
            val seg = u.lastPathSegment
            val q = u.encodedQuery
            val base = if (seg.isNullOrEmpty()) (u.host ?: url) else seg
            if (q.isNullOrEmpty()) base else base + "?" + (if (q.length > 24) q.substring(0, 24) + "…" else q)
        } catch (e: Exception) {
            url
        }
    }

    /**
     * Trozo de URL que sugiere «Bloquear URL»: el nombre del archivo sin extensión y sin el sufijo con hash que cambia en cada versión
     * de la web (`ConstraintsModal-lpai5NADDAqLGxNW.js` → `ConstraintsModal-`). Sin hash reconocible, el nombre entero.
     */
    fun patronUrl(url: String): String {
        val seg = try { Uri.parse(url).lastPathSegment } catch (e: Exception) { null }
        if (seg.isNullOrEmpty()) return hostUrl(url)
        val nombre = if (seg.contains('.')) seg.substringBeforeLast('.') else seg
        for (i in 1 until nombre.length) {
            val c = nombre[i]
            if (c != '-' && c != '_' && c != '.') continue
            if (pareceHash(nombre.substring(i + 1))) return nombre.substring(0, i + 1)
        }
        return nombre
    }

    private fun pareceHash(t: String): Boolean {
        if (t.length < 6 || !t.any { it.isDigit() }) return false
        if (t.all { it in '0'..'9' || it in 'a'..'f' }) return t.length >= 8
        return t.any { it.isUpperCase() } && t.any { it.isLowerCase() }
    }

    fun hostUrl(url: String): String = try { Uri.parse(url).host ?: "" } catch (e: Exception) { "" }

    fun cortar(s: String, n: Int): String = if (s.length > n) s.substring(0, n) + "…" else s

    // --- redacción de secretos al compartir (patrones probados con java.util.regex)

    private val PARAM_SENSIBLE = Regex(
        "([?&;#][^=&#\\s]*(?:token|secret|passw|pwd|apikey|api_key|api-key|auth|signature|session|credential|jwt)[^=&#\\s]*=|[?&;#](?:key|sig|sid|code)=)[^&#\\s]*",
        RegexOption.IGNORE_CASE
    )
    /** Credenciales dentro de la URL: «usuario:clave@» o un token suelto como «ghp_xxx@». */
    private val USERINFO = Regex("(https?://)[^/\\s@]+@", RegexOption.IGNORE_CASE)
    private val BEARER = Regex("\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}", RegexOption.IGNORE_CASE)
    private val JWT = Regex("\\beyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*")
    private val CLAVE_VALOR = Regex(
        "\\b(password|passwd|pwd|secret|token|api[_-]?key|authorization|cookie)\\b(\\s*[:=]\\s*)[\"']?(?:(?:Bearer|Basic)\\s+)?[^\\s\"',;&]+[\"']?",
        RegexOption.IGNORE_CASE
    )
    private val LARGA = Regex("(?=[A-Za-z0-9+/_=-]*\\d)(?=[A-Za-z0-9+/_=-]*[A-Za-z])[A-Za-z0-9+/_=-]{32,}")

    /** La URL sin credenciales, sin «?consulta» y sin «#fragmento» (los tokens OAuth suelen ir en el fragmento). */
    fun sinParametros(url: String): String {
        var s = USERINFO.replace(url, "\$1")
        val i = s.indexOfAny(charArrayOf('?', '#'))
        if (i >= 0) s = s.substring(0, i)
        return s
    }

    /** Conserva la URL pero tapa credenciales y los valores de parámetros que suelen ser secretos. */
    fun redactarUrl(url: String): String {
        val s = USERINFO.replace(url, "\$1[redactado]@")
        return PARAM_SENSIBLE.replace(s, "\$1[redactado]")
    }

    /** Para texto libre (consola, título): además de las URL, Bearer/Basic, JWT, «clave: valor» sensibles y cadenas largas. */
    fun redactarTexto(t: String): String {
        var s = redactarUrl(t)
        s = BEARER.replace(s, "\$1 [redactado]")
        s = JWT.replace(s, "[jwt redactado]")
        s = CLAVE_VALOR.replace(s, "\$1\$2[redactado]")
        s = LARGA.replace(s, "[…redactado]")
        return s
    }

    /** Reconstruye la petición como orden curl (solo las cabeceras que puso la página). */
    fun curl(metodo: String, url: String, cabeceras: Map<String, String>): String {
        fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"
        val sb = StringBuilder("curl ").append(q(url))
        if (metodo != "GET") sb.append(" -X ").append(metodo)
        for ((k, v) in cabeceras) sb.append(" -H ").append(q("$k: $v"))
        return sb.toString()
    }

    fun mapa(o: JSONObject?): LinkedHashMap<String, String> {
        val res = LinkedHashMap<String, String>()
        if (o == null) return res
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            res[k] = o.optString(k)
        }
        return res
    }
}
