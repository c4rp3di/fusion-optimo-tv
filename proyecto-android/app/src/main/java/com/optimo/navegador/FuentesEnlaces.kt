package com.optimo.navegador

/**
 * Enlaces que una página lleva fuera de sus `<a>`: imágenes (`img`, `srcset`), vídeo y audio (`video`, `audio`, `source`),
 * adjuntos de feeds (`enclosure`, `media:content`), metadatos (`og:video`, `og:audio`, `og:image`) y `contentUrl` de JSON-LD.
 * También las entradas de un feed RSS o Atom, que son páginas por seguir. Solo interpreta texto y no usa Android (se prueba en
 * `pruebas/rastreo`). Las direcciones salen tal cual están escritas: quien llama las resuelve contra la base de la página.
 */
object FuentesEnlaces {

    /** [medios]: pares (dirección, texto alternativo o título). [paginas]: entradas de un feed. */
    class Hallazgos(val medios: List<Pair<String, String>>, val paginas: List<String>)

    private const val MAX_POR_PAGINA = 600

    private val RE_ETIQUETA = Regex(
        "<(img|source|video|audio|enclosure|media:content|embed)\\b([^>]*)>",
        RegexOption.IGNORE_CASE
    )
    private val RE_META = Regex("<meta\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val RE_LINK_ATOM = Regex("<link\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val RE_LINK_RSS = Regex("<link>\\s*(?:<!\\[CDATA\\[)?\\s*(https?://[^<\\]\\s]+)\\s*(?:\\]\\]>)?\\s*</link>", RegexOption.IGNORE_CASE)
    private val RE_JSONLD = Regex("\"(?:contentUrl|embedUrl)\"\\s*:\\s*\"(https?:[^\"]+)\"", RegexOption.IGNORE_CASE)
    private val RE_ATRIBUTO = Regex("([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))")
    private val ATRIBUTOS_URL = setOf("src", "data-src", "data-original", "data-lazy-src", "poster", "url")
    private val ATRIBUTOS_SRCSET = setOf("srcset", "data-srcset")
    private val PROPIEDADES_META = setOf("og:video", "og:video:url", "og:video:secure_url", "og:audio", "og:audio:url", "og:image", "og:image:url", "twitter:player:stream")

    private fun atributos(texto: String): Map<String, String> {
        val m = HashMap<String, String>()
        for (x in RE_ATRIBUTO.findAll(texto)) {
            val nombre = x.groupValues[1].lowercase()
            val valor = x.groupValues[2].ifEmpty { x.groupValues[3].ifEmpty { x.groupValues[4] } }
            if (!m.containsKey(nombre)) m[nombre] = valor
        }
        return m
    }

    /** De un `srcset` («a.jpg 480w, b.jpg 800w»), la dirección de mayor tamaño: el resto son la misma imagen reducida. */
    fun mejorDeSrcset(srcset: String): String? {
        var mejor: String? = null
        var mejorPeso = -1.0
        for (trozo in srcset.split(',')) {
            val partes = trozo.trim().split(Regex("\\s+"))
            val url = partes[0]
            if (url.isEmpty() || url.startsWith("data:")) continue
            var peso = 1.0
            if (partes.size > 1) {
                val d = partes[1].lowercase()
                val n = d.dropLast(1).toDoubleOrNull()
                if (n != null && (d.endsWith("w") || d.endsWith("x"))) peso = n
            }
            if (peso > mejorPeso) {
                mejorPeso = peso
                mejor = url
            }
        }
        return mejor
    }

    private fun sinEscapes(s: String): String = s.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&")

    /** Extrae lo que hay en [html] (una página HTML o un feed). Hasta [MAX_POR_PAGINA] direcciones de cada clase. */
    fun extraer(html: String): Hallazgos {
        val medios = ArrayList<Pair<String, String>>()
        val paginas = ArrayList<String>()
        val vistos = HashSet<String>()
        fun medio(u: String, texto: String) {
            val x = u.trim()
            if (x.isEmpty() || x.startsWith("data:") || x.startsWith("blob:") || x.startsWith("#")) return
            if (medios.size < MAX_POR_PAGINA && vistos.add(x)) medios.add(Pair(x, texto.trim().take(120)))
        }
        for (m in RE_ETIQUETA.findAll(html)) {
            val a = atributos(m.groupValues[2])
            val texto = a["alt"] ?: a["title"] ?: ""
            for (k in ATRIBUTOS_URL) {
                val v = a[k] ?: continue
                // En <embed> y <enclosure> solo importan src y url; en las demás, también poster y data-src.
                medio(v, texto)
            }
            for (k in ATRIBUTOS_SRCSET) {
                val v = a[k] ?: continue
                val mejor = mejorDeSrcset(v) ?: continue
                medio(mejor, texto)
            }
        }
        for (m in RE_META.findAll(html)) {
            val a = atributos(m.groupValues[1])
            val clave = (a["property"] ?: a["name"] ?: "").lowercase()
            val contenido = a["content"] ?: continue
            if (PROPIEDADES_META.contains(clave)) medio(contenido, "")
        }
        for (m in RE_JSONLD.findAll(html)) medio(sinEscapes(m.groupValues[1]), "")
        // Feeds: los adjuntos ya salen de <enclosure> y <media:content>; las entradas son páginas por seguir.
        for (m in RE_LINK_RSS.findAll(html)) {
            if (paginas.size < MAX_POR_PAGINA) paginas.add(m.groupValues[1])
        }
        for (m in RE_LINK_ATOM.findAll(html)) {
            val a = atributos(m.groupValues[1])
            val href = a["href"] ?: continue
            val rel = (a["rel"] ?: "alternate").lowercase()
            if (rel == "enclosure") medio(href, a["title"] ?: "")
            else if (rel == "alternate" && (a["type"] ?: "text/html").lowercase().contains("html") && html.contains("<entry", true)) {
                if (paginas.size < MAX_POR_PAGINA) paginas.add(href)
            }
        }
        return Hallazgos(medios, paginas)
    }
}
