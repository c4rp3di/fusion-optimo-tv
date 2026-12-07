package com.optimo.navegador

/**
 * Lectura de sitemaps (`sitemap.xml`, índices de sitemaps y sitemaps de imágenes y vídeo). Solo interpreta texto: la descarga
 * está en [Rastreador]. No usa Android, para poder probarla fuera del móvil (`pruebas/rastreo`).
 */
object Sitemaps {

    /** Lo que hay en un archivo de sitemap: páginas, otros sitemaps (si era un índice) y archivos de imagen o vídeo. */
    class Contenido(val paginas: List<String>, val submapas: List<String>, val medios: List<String>)

    private val RE_SITEMAP_ROBOTS = Regex("^\\s*sitemap\\s*:\\s*(\\S+)", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val RE_INDICE = Regex("<sitemapindex\\b", RegexOption.IGNORE_CASE)
    private val RE_BLOQUE_URL = Regex("<url\\b[^>]*>(.*?)</url>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val RE_BLOQUE_MAPA = Regex("<sitemap\\b[^>]*>(.*?)</sitemap>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val RE_LOC = Regex("<loc>\\s*(?:<!\\[CDATA\\[)?\\s*(.*?)\\s*(?:\\]\\]>)?\\s*</loc>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val RE_MEDIO = Regex(
        "<(?:image:loc|video:content_loc|video:player_loc)>\\s*(?:<!\\[CDATA\\[)?\\s*(.*?)\\s*(?:\\]\\]>)?\\s*</(?:image:loc|video:content_loc|video:player_loc)>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val RE_ENTIDAD = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);")

    private fun entidades(s: String): String {
        if (s.indexOf('&') < 0) return s
        return RE_ENTIDAD.replace(s) { m ->
            val e = m.groupValues[1]
            when {
                e == "amp" -> "&"
                e == "lt" -> "<"
                e == "gt" -> ">"
                e == "quot" -> "\""
                e == "apos" -> "'"
                e.startsWith("#x") -> e.substring(2).toIntOrNull(16)?.let { if (it in 1..0x10FFFF) String(Character.toChars(it)) else "" } ?: ""
                else -> e.substring(1).toIntOrNull()?.let { if (it in 1..0x10FFFF) String(Character.toChars(it)) else "" } ?: ""
            }
        }
    }

    private fun direccion(s: String): String? {
        val u = entidades(s).trim()
        if (u.length > 2000) return null
        val m = u.lowercase()
        return if (m.startsWith("http://") || m.startsWith("https://")) u else null
    }

    /** Direcciones de sitemap que declara un `robots.txt` (líneas `Sitemap: …`). */
    fun enlacesDeRobots(texto: String): List<String> {
        val r = ArrayList<String>()
        for (m in RE_SITEMAP_ROBOTS.findAll(texto)) {
            val u = direccion(m.groupValues[1]) ?: continue
            if (!r.contains(u)) r.add(u)
            if (r.size >= 10) break
        }
        return r
    }

    /** Interpreta un sitemap ya descomprimido. [max]: tope de direcciones de cada clase. */
    fun interpretar(xml: String, max: Int): Contenido {
        val paginas = ArrayList<String>()
        val submapas = ArrayList<String>()
        val medios = ArrayList<String>()
        if (RE_INDICE.containsMatchIn(xml)) {
            for (b in RE_BLOQUE_MAPA.findAll(xml)) {
                val loc = RE_LOC.find(b.groupValues[1]) ?: continue
                val u = direccion(loc.groupValues[1]) ?: continue
                if (submapas.size < max) submapas.add(u)
            }
        } else {
            for (b in RE_BLOQUE_URL.findAll(xml)) {
                val cuerpo = b.groupValues[1]
                val loc = RE_LOC.find(cuerpo)
                if (loc != null) {
                    val u = direccion(loc.groupValues[1])
                    if (u != null && paginas.size < max) paginas.add(u)
                }
                for (m in RE_MEDIO.findAll(cuerpo)) {
                    val u = direccion(m.groupValues[1]) ?: continue
                    if (medios.size < max) medios.add(u)
                }
                if (paginas.size >= max && medios.size >= max) break
            }
        }
        return Contenido(paginas, submapas, medios)
    }
}
