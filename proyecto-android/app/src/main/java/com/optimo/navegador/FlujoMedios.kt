package com.optimo.navegador

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URL

/** Error con un texto que se puede enseñar tal cual al usuario. */
class ErrorFlujo(mensaje: String) : Exception(mensaje)

/** Descarga cancelada por el usuario. */
class Cancelado : Exception()

/** Un trozo del vídeo: su dirección y, si es parte de un archivo mayor, el rango de bytes (hasta = -1: hasta el final). */
class SegFlujo(val url: String, val desde: Long = -1L, val hasta: Long = -1L)

/** Una pista (vídeo o audio) de una lista m3u8 o mpd: calidad y trozos que la forman. */
class PistaFlujo(
    val tipo: String,
    val alto: Int,
    val ancho: Int,
    val bandwidth: Long,
    val idioma: String,
    /** HLS: dirección de la lista de trozos, que se lee cuando se elige la pista. */
    val urlLista: String?,
    var inicio: SegFlujo?,
    var segmentos: List<SegFlujo>,
    var extension: String,
    var duracionS: Double,
    val grupoAudio: String = "",
    val porDefecto: Boolean = false
)

class PlanFlujo(val videos: List<PistaFlujo>, val audios: List<PistaFlujo>, val duracionS: Double, val esHls: Boolean) {
    /** El audio que acompaña a [v]: en HLS el de su grupo; en DASH el de más calidad. */
    fun audioPara(v: PistaFlujo?): PistaFlujo? {
        if (audios.isEmpty()) return null
        if (esHls) {
            val g = v?.grupoAudio ?: ""
            val delGrupo = audios.filter { it.grupoAudio == g }
            if (g.isEmpty() || delGrupo.isEmpty()) return null
            return delGrupo.firstOrNull { it.porDefecto } ?: delGrupo[0]
        }
        return audios.maxByOrNull { it.bandwidth }
    }
}

/** Utilidades comunes de las listas. */
internal object FlujoUtil {
    const val MAX_SEGMENTOS = 100000

    fun resolver(base: String, rel: String): String = try { URL(URL(base), rel.trim()).toString() } catch (e: Exception) { rel.trim() }

    /** «0-999» → (0, 999); «500-» → (500, -1). */
    fun rango(texto: String?): Pair<Long, Long>? {
        if (texto == null) return null
        val a = texto.substringBefore('-').trim().toLongOrNull() ?: return null
        val b = texto.substringAfter('-', "").trim().toLongOrNull() ?: -1L
        return Pair(a, b)
    }

    fun extensionDe(url: String): String {
        val r = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            r.endsWith(".ts") -> "ts"
            r.endsWith(".m4s") || r.endsWith(".mp4") || r.endsWith(".m4v") || r.endsWith(".m4a") || r.endsWith(".cmfv") || r.endsWith(".cmfa") -> "mp4"
            r.endsWith(".aac") -> "aac"
            r.endsWith(".mp3") -> "mp3"
            r.endsWith(".webm") -> "webm"
            else -> "ts"
        }
    }
}

/** Lista de trozos de un vídeo HLS (.m3u8). */
object ParseHls {
    private val ATRIBUTO = Regex("([A-Z0-9-]+)=(\"[^\"]*\"|[^,]*)")

    private fun atributos(linea: String): Map<String, String> {
        val m = HashMap<String, String>()
        val resto = linea.substringAfter(':', "")
        for (r in ATRIBUTO.findAll(resto)) m[r.groupValues[1]] = r.groupValues[2].trim('"')
        return m
    }

    fun analizar(texto: String, urlBase: String): PlanFlujo {
        val lineas = texto.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lineas.isEmpty() || !lineas[0].startsWith("#EXTM3U")) throw ErrorFlujo("La lista del vídeo no es válida")
        if (lineas.none { it.startsWith("#EXT-X-STREAM-INF") }) {
            // Una sola lista de trozos: no hay calidades que elegir.
            val r = leerLista(texto, urlBase)
            val p = PistaFlujo("video", 0, 0, 0L, "", null, r.inicio, r.segmentos, r.extension, r.duracionS)
            return PlanFlujo(listOf(p), emptyList(), r.duracionS, true)
        }
        val videos = ArrayList<PistaFlujo>()
        val audios = ArrayList<PistaFlujo>()
        var i = 0
        while (i < lineas.size) {
            val l = lineas[i]
            if (l.startsWith("#EXT-X-STREAM-INF:")) {
                val at = atributos(l)
                var j = i + 1
                while (j < lineas.size && lineas[j].startsWith("#")) j++
                if (j < lineas.size) {
                    val res = at["RESOLUTION"] ?: ""
                    val ancho = res.substringBefore('x').toIntOrNull() ?: 0
                    val alto = res.substringAfter('x', "").toIntOrNull() ?: 0
                    val bw = at["AVERAGE-BANDWIDTH"]?.toLongOrNull() ?: at["BANDWIDTH"]?.toLongOrNull() ?: 0L
                    videos.add(
                        PistaFlujo("video", alto, ancho, bw, "", FlujoUtil.resolver(urlBase, lineas[j]), null, emptyList(), "ts", 0.0, at["AUDIO"] ?: "")
                    )
                }
                i = j
            } else if (l.startsWith("#EXT-X-MEDIA:")) {
                val at = atributos(l)
                val uri = at["URI"]
                if (at["TYPE"] == "AUDIO" && uri != null) {
                    audios.add(
                        PistaFlujo(
                            "audio", 0, 0, 0L, at["LANGUAGE"] ?: at["NAME"] ?: "", FlujoUtil.resolver(urlBase, uri), null, emptyList(), "ts", 0.0,
                            at["GROUP-ID"] ?: "", at["DEFAULT"] == "YES"
                        )
                    )
                }
            }
            i++
        }
        if (videos.isEmpty()) throw ErrorFlujo("La lista del vídeo no tiene ninguna calidad")
        return PlanFlujo(videos, audios, 0.0, true)
    }

    class ListaTrozos(val inicio: SegFlujo?, val segmentos: List<SegFlujo>, val duracionS: Double, val extension: String)

    /** Lee una lista de trozos (la de una calidad). Rechaza lo que aún no se sabe guardar: directos, cifrado y rangos de bytes. */
    fun leerLista(texto: String, urlBase: String): ListaTrozos {
        var inicio: SegFlujo? = null
        val segs = ArrayList<SegFlujo>()
        var dur = 0.0
        var fin = false
        for (raw in texto.lines()) {
            val l = raw.trim()
            if (l.isEmpty()) continue
            if (l.startsWith("#")) {
                when {
                    l.startsWith("#EXT-X-KEY:") -> {
                        val metodo = atributos(l)["METHOD"] ?: "NONE"
                        if (metodo != "NONE") throw ErrorFlujo("Este vídeo está cifrado y todavía no se puede guardar")
                    }
                    l.startsWith("#EXT-X-BYTERANGE") -> throw ErrorFlujo("Este vídeo usa rangos de bytes y todavía no se puede guardar")
                    l.startsWith("#EXT-X-MAP:") -> {
                        val u = atributos(l)["URI"]
                        if (u != null) inicio = SegFlujo(FlujoUtil.resolver(urlBase, u))
                    }
                    l.startsWith("#EXTINF:") -> dur += l.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                    l.startsWith("#EXT-X-ENDLIST") -> fin = true
                }
            } else {
                segs.add(SegFlujo(FlujoUtil.resolver(urlBase, l)))
                if (segs.size > FlujoUtil.MAX_SEGMENTOS) throw ErrorFlujo("La lista tiene demasiados trozos")
            }
        }
        if (!fin) throw ErrorFlujo("Es una emisión en directo: no se puede guardar")
        if (segs.isEmpty()) throw ErrorFlujo("La lista del vídeo no tiene trozos")
        val ext = if (inicio != null) "mp4" else FlujoUtil.extensionDe(segs[0].url)
        return ListaTrozos(inicio, segs, dur, ext)
    }
}

/** Lista de un vídeo DASH (.mpd): pistas de vídeo y de audio por separado. */
object ParseDash {
    private class Nodo(val n: String, val a: Map<String, String>) {
        val h = ArrayList<Nodo>()
        var t = ""
        fun hijos(nombre: String): List<Nodo> = h.filter { it.n == nombre }
        fun hijo(nombre: String): Nodo? = h.firstOrNull { it.n == nombre }
        fun contiene(nombre: String): Boolean = n == nombre || h.any { it.contiene(nombre) }
    }

    private fun leerXml(texto: String): Nodo? {
        val p = Xml.newPullParser()
        p.setInput(StringReader(texto))
        var raiz: Nodo? = null
        val pila = ArrayList<Nodo>()
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                val at = HashMap<String, String>()
                for (i in 0 until p.attributeCount) at[p.getAttributeName(i)] = p.getAttributeValue(i)
                val nd = Nodo(p.name.substringAfter(':'), at)
                if (pila.isEmpty()) raiz = nd else pila[pila.size - 1].h.add(nd)
                pila.add(nd)
            } else if (ev == XmlPullParser.END_TAG) {
                if (pila.isNotEmpty()) pila.removeAt(pila.size - 1)
            } else if (ev == XmlPullParser.TEXT) {
                if (pila.isNotEmpty()) pila[pila.size - 1].t += p.text
            }
            ev = p.next()
        }
        return raiz
    }

    private val DURACION = Regex("P(?:(\\d+)D)?(?:T(?:(\\d+(?:\\.\\d+)?)H)?(?:(\\d+(?:\\.\\d+)?)M)?(?:(\\d+(?:\\.\\d+)?)S)?)?")

    /** Duración ISO 8601 («PT1H11M2.5S») en segundos; 0 si falta o no se entiende. */
    private fun duracion(s: String?): Double {
        if (s == null) return 0.0
        val m = DURACION.matchEntire(s.trim()) ?: return 0.0
        val g = m.groupValues
        return (g[1].toDoubleOrNull() ?: 0.0) * 86400.0 + (g[2].toDoubleOrNull() ?: 0.0) * 3600.0 +
            (g[3].toDoubleOrNull() ?: 0.0) * 60.0 + (g[4].toDoubleOrNull() ?: 0.0)
    }

    private fun baseDe(n: Nodo, previa: String): String {
        val b = n.hijo("BaseURL")?.t?.trim()
        return if (b.isNullOrEmpty()) previa else FlujoUtil.resolver(previa, b)
    }

    private val PLANTILLA = Regex("[$](RepresentationID|Number|Bandwidth|Time)(%0(\\d+)d)?[$]")

    private fun expandir(plantilla: String, id: String, bw: Long, numero: Long, tiempo: Long): String {
        return plantilla.replace(PLANTILLA) { m ->
            val valor = when (m.groupValues[1]) {
                "RepresentationID" -> id
                "Number" -> numero.toString()
                "Bandwidth" -> bw.toString()
                else -> tiempo.toString()
            }
            val ancho = m.groupValues[3].toIntOrNull() ?: 0
            if (ancho > 0 && m.groupValues[1] != "RepresentationID") valor.padStart(ancho, '0') else valor
        }.replace("$$", "$")
    }

    fun analizar(texto: String, urlBase: String): PlanFlujo {
        val raiz = try { leerXml(texto) } catch (e: Exception) { null } ?: throw ErrorFlujo("La lista del vídeo no se pudo leer")
        if (raiz.n != "MPD") throw ErrorFlujo("La lista del vídeo no es válida")
        if (raiz.a["type"] == "dynamic") throw ErrorFlujo("Es una emisión en directo: no se puede guardar")
        val baseMpd = baseDe(raiz, urlBase)
        val periodos = raiz.hijos("Period")
        if (periodos.isEmpty()) throw ErrorFlujo("La lista del vídeo no tiene contenido")
        // Con varios periodos (suelen ser anuncios) se toma el más largo.
        var per = periodos[0]
        var mejor = -1.0
        for (p in periodos) {
            val d = duracion(p.a["duration"])
            if (d > mejor) {
                mejor = d
                per = p
            }
        }
        val totalS = duracion(raiz.a["mediaPresentationDuration"])
        val durPer = if (mejor > 0.0) mejor else totalS
        val basePer = baseDe(per, baseMpd)
        val videos = ArrayList<PistaFlujo>()
        val audios = ArrayList<PistaFlujo>()
        for (ad in per.hijos("AdaptationSet")) {
            if (ad.contiene("ContentProtection")) throw ErrorFlujo("Este vídeo tiene protección de contenido (DRM) y no se puede guardar")
            val baseAd = baseDe(ad, basePer)
            for (rep in ad.hijos("Representation")) {
                val mime = rep.a["mimeType"] ?: ad.a["mimeType"] ?: ""
                val ct = ad.a["contentType"] ?: ""
                val tipo = if (ct == "video" || mime.startsWith("video")) "video" else if (ct == "audio" || mime.startsWith("audio")) "audio" else ""
                if (tipo.isEmpty()) continue
                val baseRep = baseDe(rep, baseAd)
                val id = rep.a["id"] ?: ""
                val bw = rep.a["bandwidth"]?.toLongOrNull() ?: 0L
                val alto = rep.a["height"]?.toIntOrNull() ?: ad.a["height"]?.toIntOrNull() ?: 0
                val ancho = rep.a["width"]?.toIntOrNull() ?: ad.a["width"]?.toIntOrNull() ?: 0
                val plantilla = rep.hijo("SegmentTemplate") ?: ad.hijo("SegmentTemplate")
                val lista = rep.hijo("SegmentList") ?: ad.hijo("SegmentList")
                var inicio: SegFlujo? = null
                val segs = ArrayList<SegFlujo>()
                if (plantilla != null) {
                    val media = plantilla.a["media"] ?: throw ErrorFlujo("La lista del vídeo no indica dónde están los trozos")
                    val ini = plantilla.a["initialization"]
                    val ts = plantilla.a["timescale"]?.toDoubleOrNull() ?: 1.0
                    val numero0 = plantilla.a["startNumber"]?.toLongOrNull() ?: 1L
                    val dur = plantilla.a["duration"]?.toDoubleOrNull() ?: 0.0
                    if (ini != null) inicio = SegFlujo(FlujoUtil.resolver(baseRep, expandir(ini, id, bw, 0L, 0L)))
                    val tl = plantilla.hijo("SegmentTimeline")
                    if (tl != null) {
                        var t = 0L
                        var num = numero0
                        for (s in tl.hijos("S")) {
                            val ts0 = s.a["t"]?.toLongOrNull()
                            if (ts0 != null) t = ts0
                            val d = s.a["d"]?.toLongOrNull() ?: throw ErrorFlujo("La lista del vídeo tiene tiempos incompletos")
                            var r = s.a["r"]?.toLongOrNull() ?: 0L
                            if (r < 0L) {
                                if (durPer <= 0.0 || d <= 0L) throw ErrorFlujo("No se puede calcular la duración del vídeo")
                                r = Math.ceil((durPer * ts - t) / d).toLong() - 1L
                            }
                            var k = 0L
                            while (k <= r) {
                                segs.add(SegFlujo(FlujoUtil.resolver(baseRep, expandir(media, id, bw, num, t))))
                                t += d
                                num++
                                k++
                                if (segs.size > FlujoUtil.MAX_SEGMENTOS) throw ErrorFlujo("La lista tiene demasiados trozos")
                            }
                        }
                    } else {
                        if (dur <= 0.0 || durPer <= 0.0) throw ErrorFlujo("No se puede calcular la duración del vídeo")
                        val n = Math.ceil(durPer * ts / dur).toLong()
                        if (n > FlujoUtil.MAX_SEGMENTOS) throw ErrorFlujo("La lista tiene demasiados trozos")
                        var k = 0L
                        while (k < n) {
                            segs.add(SegFlujo(FlujoUtil.resolver(baseRep, expandir(media, id, bw, numero0 + k, (k * dur).toLong()))))
                            k++
                        }
                    }
                } else if (lista != null) {
                    val ini = lista.hijo("Initialization")
                    if (ini != null) {
                        val u = ini.a["sourceURL"]
                        val r = FlujoUtil.rango(ini.a["range"])
                        if (u != null) inicio = SegFlujo(FlujoUtil.resolver(baseRep, u), r?.first ?: -1L, r?.second ?: -1L)
                        else if (r != null) inicio = SegFlujo(baseRep, r.first, r.second)
                    }
                    for (su in lista.hijos("SegmentURL")) {
                        val m = su.a["media"]
                        val r = FlujoUtil.rango(su.a["mediaRange"])
                        segs.add(SegFlujo(if (m != null) FlujoUtil.resolver(baseRep, m) else baseRep, r?.first ?: -1L, r?.second ?: -1L))
                    }
                } else {
                    // Un único archivo (SegmentBase o solo BaseURL): se baja entero.
                    if (baseRep == baseMpd && rep.hijo("BaseURL") == null && ad.hijo("BaseURL") == null) continue
                    segs.add(SegFlujo(baseRep))
                }
                if (segs.isEmpty()) continue
                val ext = if (mime.contains("webm")) "webm" else if (tipo == "audio" && mime.contains("mp4")) "mp4" else "mp4"
                val p = PistaFlujo(tipo, alto, ancho, bw, ad.a["lang"] ?: "", null, inicio, segs, ext, durPer)
                if (tipo == "video") videos.add(p) else audios.add(p)
            }
        }
        if (videos.isEmpty() && audios.isEmpty()) throw ErrorFlujo("No se encontró ninguna pista que guardar en la lista del vídeo")
        return PlanFlujo(videos, audios, durPer, false)
    }
}
