package com.optimo.navegador

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File
import java.util.WeakHashMap

/**
 * Reglas de las técnicas (portadas de AntiAds): patrones de red y técnicas de página por sitio.
 * Se leen de assets/anuncios/reglas.json; si existe filesDir/reglas_anuncios.json y es válido, manda ese.
 */
class ReglasAnuncios(
    val vast: List<String>,
    val stubs: List<Pair<String, String>>,
    val juguete: List<String>,
    val permitir: List<String>,
    val sitios: List<Pair<String, Set<String>>>
) {
    /** Técnicas de página que aplican a un solo grupo: «*» o un sitio concreto. */
    fun tecnicasDe(host: String): Set<String> {
        val res = HashSet<String>()
        for ((h, t) in sitios) if (h == host) res.addAll(t)
        return res
    }

    /** Las de «*» más las del sitio que mejor encaje por sufijo de dominio. */
    fun tecnicasPara(host: String): Set<String> {
        val res = HashSet<String>(tecnicasDe("*"))
        val mejor = sitios.filter { it.first != "*" && (host == it.first || host.endsWith("." + it.first)) }
            .maxByOrNull { it.first.length }
        if (mejor != null) res.addAll(mejor.second)
        return res
    }

    companion object {
        fun parse(texto: String): ReglasAnuncios {
            val j = JSONObject(texto)
            fun lista(clave: String): List<String> {
                val res = ArrayList<String>()
                val a = j.optJSONArray(clave) ?: return res
                for (i in 0 until a.length()) res.add(a.getString(i).lowercase())
                return res
            }
            val stubs = ArrayList<Pair<String, String>>()
            j.optJSONArray("stubs")?.let {
                for (i in 0 until it.length()) {
                    val o = it.getJSONObject(i)
                    stubs.add(Pair(o.getString("patron").lowercase(), o.getString("stub")))
                }
            }
            val sitios = ArrayList<Pair<String, Set<String>>>()
            j.optJSONArray("sitios")?.let {
                for (i in 0 until it.length()) {
                    val o = it.getJSONObject(i)
                    val t = HashSet<String>()
                    val a = o.optJSONArray("tecnicas")
                    if (a != null) for (k in 0 until a.length()) t.add(a.getString(k))
                    sitios.add(Pair(o.getString("host").lowercase(), t))
                }
            }
            return ReglasAnuncios(lista("vast"), stubs, lista("juguete"), lista("permitir"), sitios)
        }
    }
}

class TecnicaAnuncios(val id: String, val nombre: String)

/**
 * Técnicas contra anuncios de navegación sobre el WebView, sin VPN ni certificados:
 *  - Red (shouldInterceptRequest): bloqueo con CORS, VAST/VMAP vacíos, scripts sustitutos (GPT, IMA, AdSense)
 *    y «anuncio de juguete» (MP4 válido de 0,3 s con soporte de Range).
 *  - Página (script de inicio de documento): borrar datos de anuncios de YouTube, saltador y CSS de huecos.
 * Las técnicas de página se instalan con androidx.webkit (DOCUMENT_START_SCRIPT); si el WebView del sistema
 * no lo soporta, se ejecutan en onPageStarted (más tarde, menos eficaz).
 */
class MotorAnuncios(contexto: Context, private val ajustes: Ajustes) {

    private val c = contexto.applicationContext

    init { LibreriasScripts.iniciar(c) }

    private val reglas: ReglasAnuncios by lazy {
        val f = File(c.filesDir, "reglas_anuncios.json")
        var r: ReglasAnuncios? = null
        if (f.exists()) {
            try { r = ReglasAnuncios.parse(f.readText()) } catch (e: Exception) { r = null }
        }
        r ?: ReglasAnuncios.parse(leerTexto("reglas.json"))
    }

    private val juguete: ByteArray? by lazy {
        try { c.assets.open("anuncios/vacio.mp4").use { it.readBytes() } } catch (e: Exception) { null }
    }

    private val textos = HashMap<String, String>()

    private fun leerTexto(nombre: String): String = synchronized(textos) {
        textos.getOrPut(nombre) {
            try { c.assets.open(if (nombre.contains('/')) nombre else "anuncios/$nombre").bufferedReader().use { it.readText() } } catch (e: Exception) { "" }
        }
    }

    private val manejadores = WeakHashMap<WebView, MutableList<ScriptHandler>>()
    private val soportaInicio: Boolean by lazy {
        try { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) } catch (e: Throwable) { false }
    }

    // ---------------------------------------------------------------- red

    /** Respuesta inventada o bloqueo para una petición de subrecurso; null si se deja pasar. */
    /** [motivo] (opcional) recibe la categoría de [EstadisticasBloqueo] justo antes de devolver una respuesta de bloqueo. */
    fun interceptar(request: WebResourceRequest, paginaHost: String = "", motivo: ((Int) -> Unit)? = null): WebResourceResponse? {
        if (request.isForMainFrame) return null
        val uri = request.url
        val host = (uri.host ?: return null).lowercase()
        // «Bloquear URL» del usuario: es lo más concreto que se puede pedir, así que gana a las excepciones de dominio. Respuesta vacía con CORS.
        if (ReglasUsuario.urlBloqueada(paginaHost, uri.toString())) {
            motivo?.invoke(EstadisticasBloqueo.ANUNCIO)
            return respuestaUrlBloqueada(request)
        }
        // Excepción del usuario (por sitio o para todos): pasa tal cual, sin bloquear ni sustituir.
        if (ReglasUsuario.permitido(paginaHost, host)) return null
        val ruta = (uri.encodedPath ?: "").lowercase()
        val consulta = uri.encodedQuery
        val url = host + ruta + (if (consulta != null) "?" + consulta.lowercase() else "")
        val r = reglas
        val listaNegra = AdBlock.bloquea(host)

        // 1) Anuncio de juguete: .mp4 de dominios de la lista, o URL que encaja con un patrón de «juguete».
        val patronJuguete = r.juguete.firstOrNull { url.contains(it) }
        if (ajustes.tecnicaEn("juguete", paginaHost) && ((ruta.endsWith(".mp4") && listaNegra) || patronJuguete != null)) {
            val resp = respuestaJuguete(request)
            if (resp != null) {
                motivo?.invoke(EstadisticasBloqueo.SUSTITUIDO)
                return resp
            }
        }
        // 2) Scripts sustitutos.
        if (ajustes.tecnicaEn("stubs", paginaHost)) {
            for ((patron, stub) in r.stubs) {
                if (!url.contains(patron)) continue
                val js = when (stub) {
                    "gpt" -> leerTexto("gpt.js")
                    "ima" -> leerTexto("ima.js")
                    "adsbygoogle" -> leerTexto("adsbygoogle.js")
                    else -> ""
                }
                if (js.isEmpty()) continue
                motivo?.invoke(EstadisticasBloqueo.SUSTITUIDO)
                return conCors(request, "application/javascript", js.toByteArray(Charsets.UTF_8))
            }
        }
        // 3) VAST / VMAP vacíos.
        if (ajustes.tecnicaEn("vast", paginaHost) && r.vast.any { url.contains(it) }) {
            val vmap = url.contains("vmap")
            motivo?.invoke(EstadisticasBloqueo.SUSTITUIDO)
            return conCors(request, "application/xml", (if (vmap) VMAP_VACIO else VAST_VACIO).toByteArray(Charsets.UTF_8))
        }
        // 4) Lista «permitir»: se deja pasar (p. ej. el script que detecta bloqueadores y rompería la web).
        if (r.permitir.any { url.contains(it) }) return null
        // 5) Bloqueo clásico por dominio y, opcionalmente, por rutas típicas de anuncios; respuesta vacía con CORS.
        if (listaNegra || (ajustes.tecnicaEn("rutas", paginaHost) && RUTAS.any { ruta.contains(it) })) {
            val mime = if (ruta.endsWith(".js")) "application/javascript" else "text/plain"
            motivo?.invoke(EstadisticasBloqueo.ANUNCIO)
            return conCors(request, mime, ByteArray(0))
        }
        return null
    }

    /** Respuesta vacía (con CORS) para una petición que una regla «Bloquear URL» del usuario ha parado. */
    fun respuestaUrlBloqueada(request: WebResourceRequest): WebResourceResponse {
        val vacioJs = (request.url.encodedPath ?: "").lowercase().endsWith(".js")
        return conCors(request, if (vacioJs) "application/javascript" else "text/plain", ByteArray(0))
    }

    private fun cabecera(request: WebResourceRequest, nombre: String): String? {
        val h = request.requestHeaders ?: return null
        for ((k, v) in h) if (k.equals(nombre, ignoreCase = true)) return v
        return null
    }

    private fun razon(estado: Int): String = when (estado) {
        206 -> "Partial Content"
        416 -> "Range Not Satisfiable"
        else -> "OK"
    }

    /** Respuesta con cabeceras CORS: sin ellas el emisor la toma por fallo y reintenta en bucle. */
    private fun conCors(
        request: WebResourceRequest, mime: String, datos: ByteArray,
        estado: Int = 200, extra: Map<String, String> = emptyMap()
    ): WebResourceResponse {
        val h = HashMap<String, String>()
        val origen = cabecera(request, "Origin")
        h["Access-Control-Allow-Origin"] = origen ?: "*"
        if (origen != null) {
            h["Access-Control-Allow-Credentials"] = "true"
            h["Vary"] = "Origin"
        }
        h["Access-Control-Allow-Methods"] = "GET, POST, HEAD, OPTIONS"
        h["Access-Control-Allow-Headers"] = cabecera(request, "Access-Control-Request-Headers") ?: "*"
        h["Cache-Control"] = "no-store"
        h["Content-Length"] = datos.size.toString()
        h.putAll(extra)
        val codificacion = if (mime.startsWith("text/") || mime.contains("javascript") || mime.contains("xml")) "utf-8" else null
        return WebResourceResponse(mime, codificacion, estado, razon(estado), h, ByteArrayInputStream(datos))
    }

    /** MP4 válido de 0,3 s. Un <video> pide «bytes=0-» y espera un 206, así que se atiende Range (206/416). */
    private fun respuestaJuguete(request: WebResourceRequest): WebResourceResponse? {
        val v = juguete ?: return null
        val n = v.size.toLong()
        val extra = HashMap<String, String>()
        extra["Accept-Ranges"] = "bytes"
        val rango = cabecera(request, "Range")
        val m = if (rango != null) Regex("bytes=(\\d*)-(\\d*)").find(rango) else null
        if (m == null || (m.groupValues[1].isEmpty() && m.groupValues[2].isEmpty())) {
            return conCors(request, "video/mp4", v, 200, extra)
        }
        val a = m.groupValues[1].toLongOrNull()
        val b = m.groupValues[2].toLongOrNull()
        val desde: Long
        val hasta: Long
        if (a == null) {
            val k = (b ?: 0L).coerceAtMost(n)
            desde = n - k
            hasta = n - 1L
        } else {
            desde = a
            hasta = if (b == null) n - 1L else minOf(b, n - 1L)
        }
        if (desde >= n || desde > hasta) {
            extra["Content-Range"] = "bytes */$n"
            return conCors(request, "video/mp4", ByteArray(0), 416, extra)
        }
        extra["Content-Range"] = "bytes $desde-$hasta/$n"
        return conCors(request, "video/mp4", v.copyOfRange(desde.toInt(), hasta.toInt() + 1), 206, extra)
    }

    // ---------------------------------------------------------------- página

    private fun esYoutube(h: String): Boolean =
        h == "youtube.com" || h.endsWith(".youtube.com") || h == "youtube-nocookie.com" || h.endsWith(".youtube-nocookie.com")

    /** Script combinado de las técnicas de página [tecnicas] para el sitio [sitio] («*» o un dominio); null si no hay. */
    private fun guion(tecnicas: Set<String>, sitio: String): String? {
        val sb = StringBuilder()
        if (tecnicas.contains("yt") && ajustes.tecnicaPuedeAplicar("yt")) sb.append(envolverTec("yt", leerTexto("yt_prune.js")))
        if (tecnicas.contains("skip") && ajustes.tecnicaPuedeAplicar("skip")) {
            sb.append(envolverTec("skip", leerTexto(if (esYoutube(sitio)) "skip_yt.js" else "skip_generico.js")))
        }
        if (tecnicas.contains("css") && ajustes.tecnicaPuedeAplicar("css")) {
            val css = CSS_GENERICO + (if (tecnicas.contains("yt")) "\n" + leerTexto("yt.css").trim() else "")
            sb.append(envolverTec("css", CSS_JS.replace("__CSS__", JSONObject.quote(css))))
        }
        if (sb.isEmpty()) return null
        // El indicador evita ejecutar dos veces lo mismo cuando coinciden el script de «*» y el del sitio.
        // Sitios con el bloqueo pausado por el usuario: este script no hace nada en ellos (ni en sus subdominios).
        val pausa = JSONArray()
        for (h in ajustes.sitiosPausados()) pausa.put(h)
        val guardia = if (pausa.length() == 0) "" else
            "var P=$pausa,h0=location.hostname;for(var i0=0;i0<P.length;i0++){if(h0===P[i0]||h0.endsWith('.'+P[i0]))return;}\n"
        // Técnicas activadas o quitadas solo en algunos sitios: cada trozo mira el ajuste del sitio donde se ejecuta.
        val prelude = "var __oT=" + ajustes.tecnicasSitioJson() + ",__oH=location.hostname;" +
            "function __ok(id,d){var l=__oT[id];if(!l)return d;var b=-1,r=d;for(var i=0;i<l.length;i++){var s=l[i][0];" +
            "if((__oH===s||__oH.endsWith('.'+s))&&s.length>b){b=s.length;r=!!l[i][1];}}return r;}\n"
        return "(function(){ if(window.__optimoAds) return; $guardia window.__optimoAds=1;\n$prelude$sb})();"
    }

    /** Script con las reglas del usuario para [host]: oculta lo marcado y aplica sus estilos (una hoja por regla: una inválida no estropea el resto). */
    fun guionUsuario(host: String): String? {
        val lista = JSONArray()
        for (s in ReglasUsuario.selectoresPara(host)) lista.put(s + "{display:none!important}")
        for (c in ReglasUsuario.cssPara(host)) lista.put(c)
        if (lista.length() == 0) return null
        // «Ver sin protección»: en los sitios pausados las reglas del usuario tampoco se aplican (se comprueba al ejecutar, también en subdominios).
        val js = CSS_USUARIO_JS.replace("__LISTA__", lista.toString())
        val pausa = JSONArray()
        for (h in ajustes.sitiosPausados()) pausa.put(h)
        if (pausa.length() == 0) return js
        return "(function(){var P=$pausa,h0=location.hostname;for(var i0=0;i0<P.length;i0++){if(h0===P[i0]||h0.endsWith('.'+P[i0]))return;}\n$js\n})();"
    }

    /** «Ver sin protección»: en los sitios pausados el script no hace nada (se comprueba al ejecutar, también en subdominios). */
    private fun conPausa(js: String): String {
        val pausa = JSONArray()
        for (h in ajustes.sitiosPausados()) pausa.put(h)
        if (pausa.length() == 0) return js
        return "(function(){var P=$pausa,h0=location.hostname;for(var i0=0;i0<P.length;i0++){if(h0===P[i0]||h0.endsWith('.'+P[i0]))return;}\n$js\n})();"
    }

    /**
     * Un guion por cada script propio de [scripts], cada uno en su plantilla (`script_propio.js`) con lo que dice su cabecera:
     * @match/@include/@exclude (en qué páginas), @run-at (cuándo) y @name. Van separados para que un error de sintaxis en uno no
     * impida a los demás. Con [instalado] (visitas) llevan una marca contra duplicados y respetan la pausa del bloqueo; sin él
     * (botón «Probar») se ejecutan siempre y sin mirar las páginas.
     */
    /** Código de las librerías de @require ya guardadas (cada una en su try), o un aviso en consola si falta alguna. */
    private fun librerias(cab: CabeceraUserscript): String {
        if (cab.requires.isEmpty()) return ""
        val sb = StringBuilder()
        for (u in cab.requires) {
            val t = LibreriasScripts.leer(u)
            if (t != null) sb.append(";try{\n").append(t).append("\n}catch(e){try{console.error(ETQ,'@require falló',e)}catch(x){}}\n")
            else sb.append("try{console.warn(ETQ,'@require sin descargar: '+").append(JSONObject.quote(u)).append(")}catch(e){}\n")
        }
        return sb.toString()
    }

    /** Recursos de @resource ya guardados, como objeto JS {nombre: {t: texto, m: tipo}} (solo texto). */
    private fun recursos(js: String): String {
        val rec = Userscripts.recursos(js)
        if (rec.isEmpty()) return "{}"
        val o = JSONObject()
        for ((n, u) in rec) {
            val t = LibreriasScripts.leer(u) ?: continue
            val ext = u.substringBefore('#').substringBefore('?').substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "css" -> "text/css"; "json" -> "application/json"; "svg" -> "image/svg+xml"; "js" -> "text/javascript"
                "html", "htm" -> "text/html"; "xml" -> "text/xml"; else -> "text/plain"
            }
            o.put(n, JSONObject().put("t", t).put("m", mime))
        }
        // Que ninguna marca de la plantilla (__CODIGO__, etc.) pueda colarse desde el contenido de un recurso.
        return o.toString().replace("__", "\\u005f\\u005f")
    }

    /** Nombre apto para una URL de fuente: solo letras y cifras, el resto guiones. */
    fun nombreFuente(t: String): String = t.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifEmpty { "script" }

    /** @exclude del script; en un script global se suman los sitios donde el usuario no quiere scripts globales. */
    private fun excluidos(r: ReglaJs, cab: CabeceraUserscript): List<String> =
        if (r.host == ReglasUsuario.GLOBAL) cab.excludes + ReglasUsuario.sitiosSinGlobales().map { excluirSitio(it) } else cab.excludes

    /** Patrón (expresión regular, formato «/…/i» de la plantilla) del sitio y sus subdominios; los sitios solo llevan letras, cifras, puntos y guiones. */
    private fun excluirSitio(sitio: String): String = "/^https?:\\/\\/(?:[^\\/]+\\.)?" + sitio.replace(".", "\\.") + "(?::\\d+)?\\//i"

    fun guionJs(scripts: List<ReglaJs>, instalado: Boolean): List<String> {
        if (scripts.isEmpty()) return emptyList()
        val plantilla = leerTexto("script_propio.js")
        if (plantilla.isBlank()) return emptyList()
        val salida = ArrayList<String>()
        for (r in scripts) {
            val c = r.js
            val cab = Userscripts.cabecera(c)
            val fuente = "optimo-script/" + nombreFuente(r.titulo) + (if (instalado) "" else "-prueba") + ".user.js"
            val clave = if (instalado) JSONObject.quote("__optimoJs_" + c.hashCode()) else "''"
            val js = plantilla
                .replace("__CLAVE__", clave)
                .replace("__NOMBRE__", JSONObject.quote(r.titulo))
                .replace("__MATCH__", JSONArray(cab.matches).toString())
                .replace("__INCLUDE__", JSONArray(cab.includes).toString())
                .replace("__EXCLUDE__", JSONArray(excluidos(r, cab)).toString())
                .replace("__ARRANQUE__", JSONObject.quote(Userscripts.arranque(cab)))
                .replace("__FORZAR__", (!instalado).toString())
                .replace("__FUENTE__", JSONObject.quote(fuente))
                .replace("__TOKEN__", JSONObject.quote(RedScripts.token(c)))
                .replace("__RECURSOS__", recursos(c))
                .replace("__CODIGO__", librerias(cab) + c)
            // La línea sourceURL hace que los errores y la pestaña Fuentes muestren «optimo-script/nombre.user.js».
            salida.add((if (instalado) conPausa(js) else js) + "\n//# sourceURL=" + fuente)
        }
        return salida
    }

    /**
     * Prueba [js] en la página abierta sin guardarlo. Primero comprueba la sintaxis (un error de sintaxis no se puede capturar al
     * ejecutar); [alTerminar] recibe el mensaje de error, o null si se ejecutó. Un fallo en tiempo de ejecución va a la consola de
     * las herramientas de desarrollo.
     */
    fun probarJs(web: WebView, js: String, alTerminar: (String?) -> Unit) {
        // Si la página prohíbe eval (CSP), la comprobación no puede hacerse y se ejecuta igualmente.
        val comprobar = "(function(){try{new Function(" + JSONObject.quote(js) + ");return 'ok';}catch(e){return (e instanceof EvalError)?'ok':String(e&&e.message||e);}})()"
        web.evaluateJavascript(comprobar) { crudo ->
            val r = try { JSONTokener(crudo ?: "null").nextValue() as? String } catch (e: Exception) { null }
            if (r != null && r != "ok") {
                alTerminar(r)
            } else {
                for (g in guionJs(listOf(ReglaJs("", js)), false)) web.evaluateJavascript(g, null)
                alTerminar(null)
            }
        }
    }

    /** Aplica ya en la página abierta lo guardado para [host] (las visitas futuras lo hacen los scripts de inicio). */
    fun aplicarAhora(web: WebView, host: String) {
        if (ajustes.bloqueoPausadoEn(host)) return
        val js = guionUsuario(host) ?: return
        web.evaluateJavascript(js, null)
    }

    /** Aplica ya en la página abierta una sola hoja CSS recién creada. */
    fun aplicarCssAhora(web: WebView, css: String) {
        web.evaluateJavascript(CSS_USUARIO_JS.replace("__LISTA__", JSONArray().put(css).toString()), null)
    }

    /** Script que busca capas que tapan la página (muros «desactiva tu bloqueador», ventanas modales); devuelve JSON o null. */
    fun scriptMuros(): String = "(" + leerTexto("muros.js").trim() + ")()"

    /** Script que elige el elemento en (x, y), subiendo [nivel] contenedores, y lo resalta; devuelve JSON o null. */
    fun scriptElemento(x: Float, y: Float, nivel: Int): String =
        "(" + leerTexto("elegir_elemento.js").trim() + ")(" + x + "," + y + "," + nivel + ",(" + leerTexto("comun/selector_estable.js").trim() + "))"

    /** Script que identifica el anuncio en el punto (x, y) en píxeles CSS; devuelve JSON o null. */
    fun scriptElegir(x: Float, y: Float): String =
        "(" + leerTexto("elegir.js").trim() + ")(" + x + "," + y + ")"

    private fun envolver(js: String): String = if (js.isBlank()) "" else "try{\n$js\n}catch(e){}\n"

    /** Como [envolver], pero solo se ejecuta donde la técnica [id] esté activa (ajuste general o del sitio). */
    private fun envolverTec(id: String, js: String): String =
        if (js.isBlank()) "" else "if(__ok('$id',${ajustes.tecnica(id)})){\n" + envolver(js) + "}\n"

    private fun reglasDeOrigen(sitio: String): Set<String> =
        if (sitio == "*") setOf("*")
        else setOf("https://$sitio", "https://*.$sitio", "http://$sitio", "http://*.$sitio")

    /** Lo rellena MainActivity: la página de [web] avisó de que algo cambió (ver ToqueAuto.senal). Hilo principal. */
    @Volatile
    var alSenalToque: ((WebView) -> Unit)? = null

    /**
     * Canal de la página hacia la app para el toque automático. Solo en los sitios con reglas de toque, solo la ventana principal
     * y con un único mensaje sin contenido: la app no se fía de él (vuelve a buscar el elemento antes de tocar).
     */
    /** Orígenes con los que se registró el canal del aviso en cada pestaña (con webkit 1.11 no se puede quitar ni ampliar). */
    private val canalToque = java.util.WeakHashMap<WebView, Set<String>>()

    /** ¿Están todos los sitios con toque automático cubiertos por el canal de [web]? Si no, ToqueAuto consulta aunque el método sea «Aviso». */
    fun canalToqueCompleto(web: WebView): Boolean {
        val hoy = ReglasUsuario.hostsConToques().flatMap { reglasDeOrigen(it) }.toSet()
        val reg = canalToque[web] ?: return hoy.isEmpty()
        return reg.containsAll(hoy)
    }

    private fun instalarSenalToque(web: WebView, lista: MutableList<ScriptHandler>) {
        val hosts = ReglasUsuario.hostsConToques()
        if (hosts.isEmpty() || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val js = leerTexto("toque_senal.js")
        if (js.isBlank()) return
        // El canal solo existe en las páginas de los sitios con reglas de toque (nunca «*»: así el resto de webs no ve ningún objeto de
        // Optimo ni puede detectarlo). Se registra una vez por pestaña (con webkit 1.11 no se puede quitar ni ampliar): si luego se añade
        // otro sitio, ToqueAuto consulta en esa pestaña (canalToqueCompleto) y las pestañas nuevas ya lo incluyen.
        if (web !in canalToque) {
            val origenes = hosts.flatMap { reglasDeOrigen(it) }.toSet()
            try {
                WebViewCompat.addWebMessageListener(web, NOMBRE_TOQUE, origenes) { vista, _, _, esPrincipal, _ ->
                    if (esPrincipal) alSenalToque?.invoke(vista)
                }
                canalToque[web] = origenes
            } catch (e: Exception) {
                return
            }
        }
        val cubiertos = canalToque[web] ?: emptySet()
        for (h in hosts) {
            if (!cubiertos.containsAll(reglasDeOrigen(h))) continue
            try {
                lista.add(WebViewCompat.addDocumentStartJavaScript(web, js, reglasDeOrigen(h)))
            } catch (e: Exception) { }
        }
    }

    /** Orígenes con los que se registró el canal de red de los scripts en cada pestaña (no se puede ampliar: webkit 1.11). */
    private val canalRed = java.util.WeakHashMap<WebView, Set<String>>()

    /**
     * Canal de la página hacia la app para GM_xmlhttpRequest: solo en los sitios con un script que pida red y declare @connect; «*» solo si
     * el usuario instaló a propósito un script global que lo pide (cada mensaje lleva el testigo del script y la app lo vuelve a comprobar).
     * La app valida cada mensaje (testigo del script, @connect, sin red local); ver RedScripts. Si el sitio se añade luego a una pestaña
     * que ya tenía el canal, hace falta una pestaña nueva.
     */
    private fun instalarCanalRed(web: WebView) {
        if (web in canalRed || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        val hosts = RedScripts.hostsConRed()
        if (hosts.isEmpty()) return
        val origenes = hosts.flatMap { reglasDeOrigen(it) }.toSet()
        try {
            WebViewCompat.addWebMessageListener(web, "__optimoXhr", origenes) { vista, mensaje, origen, esPrincipal, respuesta ->
                RedScripts.alMensaje(vista, mensaje.data, origen.host ?: "", esPrincipal, vista.settings.userAgentString) { r ->
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        try { respuesta.postMessage(r) } catch (e: Exception) { }
                    }
                }
            }
            canalRed[web] = origenes
        } catch (e: Exception) { }
    }

    /** (Re)instala los scripts de inicio en [web]; llamar al crear la pestaña y al cambiar ajustes. */
    fun instalar(web: WebView) {
        manejadores.remove(web)?.forEach { try { it.remove() } catch (e: Exception) { } }
        if (!soportaInicio) return
        val lista = ArrayList<ScriptHandler>()
        if (ajustes.bloquearAnuncios) {
        // Primero los sitios concretos (llevan la unión de «*» y lo suyo) y al final «*»: el indicador evita duplicados.
        val sitios = reglas.sitios.map { it.first }.filter { it != "*" }.distinct()
        for (s in sitios) {
            val js = guion(reglas.tecnicasPara(s), s) ?: continue
            try {
                lista.add(WebViewCompat.addDocumentStartJavaScript(web, js, reglasDeOrigen(s)))
            } catch (e: Exception) { }
        }
        val global = guion(reglas.tecnicasDe("*"), "*")
        if (global != null) {
            try {
                lista.add(WebViewCompat.addDocumentStartJavaScript(web, global, reglasDeOrigen("*")))
            } catch (e: Exception) { }
        }
        }
        // Reglas del usuario por sitio (ocultar elementos y estilos): valen aunque el bloqueo de anuncios esté desactivado.
        for (h in ReglasUsuario.hostsConReglas()) {
            val js = guionUsuario(h) ?: continue
            try {
                lista.add(WebViewCompat.addDocumentStartJavaScript(web, js, reglasDeOrigen(h)))
            } catch (e: Exception) { }
        }
        // Scripts propios por sitio (el origen de cada sitio cubre también sus subdominios) y los globales («*»: todas las páginas).
        for (h in ReglasUsuario.hostsConScripts()) {
            for (js in guionJs(ReglasUsuario.jsDe(h), true)) {
                try {
                    lista.add(WebViewCompat.addDocumentStartJavaScript(web, js, reglasDeOrigen(h)))
                } catch (e: Exception) { }
            }
        }
        // Toque automático: aviso de la página (una señal sin datos) solo en los sitios con reglas de toque.
        instalarSenalToque(web, lista)
        instalarCanalRed(web)
        // Reproducción en segundo plano: la página no se entera de que se oculta (solo en YouTube).
        val fondo = guionFondo()
        if (fondo != null) {
            for (h in FONDO_HOSTS) {
                try {
                    lista.add(WebViewCompat.addDocumentStartJavaScript(web, fondo, reglasDeOrigen(h)))
                } catch (e: Exception) { }
            }
        }
        // Visibilidad (alto contraste, sin animaciones, zoom forzado): vale en todas las páginas.
        if (ajustes.altoContraste || ajustes.reducirAnimaciones || ajustes.forzarZoom) {
            try {
                lista.add(WebViewCompat.addDocumentStartJavaScript(web, guionAccesibilidad(), reglasDeOrigen("*")))
            } catch (e: Exception) { }
        }
        manejadores[web] = lista
    }

    /**
     * Script de visibilidad según los ajustes: pone o quita una hoja de estilo (alto contraste, sin animaciones) y, con el zoom
     * forzado, reescribe la etiqueta viewport para permitir el zoom. Sirve al cargar la página y también para aplicarlo o quitarlo
     * en la página ya abierta.
     */
    fun guionAccesibilidad(): String {
        val css = StringBuilder()
        if (ajustes.altoContraste) css.append("html{filter:contrast(1.25) saturate(1.15)!important}")
        if (ajustes.reducirAnimaciones) css.append("*,*::before,*::after{animation:none!important;transition:none!important;scroll-behavior:auto!important}")
        return """(function(){try{
var id='__optimo_acc',e=document.getElementById(id),c=__CSS__;
if(c){if(!e){e=document.createElement('style');e.id=id;(document.head||document.documentElement).appendChild(e);}e.textContent=c;}else if(e){e.remove();}
if(__ZOOM__&&!window.__optimoZoom){window.__optimoZoom=1;
var fix=function(){var m=document.querySelectorAll('meta[name=viewport]');
for(var i=0;i<m.length;i++){var v=m[i].getAttribute('content')||'';
var n=v.replace(/(user-scalable|maximum-scale|minimum-scale)\s*=\s*[^,;]*[,;]?\s*/gi,'').replace(/[,;\s]+$/,'');
n=(n?n+',':'')+'user-scalable=yes';
if(n!==v)m[i].setAttribute('content',n);}};
fix();
new MutationObserver(fix).observe(document.documentElement,{childList:true,subtree:true,attributes:true,attributeFilter:['content']});}
}catch(x){}})();"""
            .replace("__CSS__", org.json.JSONObject.quote(css.toString()))
            .replace("__ZOOM__", if (ajustes.forzarZoom) "true" else "false")
    }

    /** Script que mantiene la página «visible» aunque se bloquee la pantalla; null si la opción está desactivada. */
    private fun guionFondo(): String? {
        if (!ajustes.segundoPlano) return null
        val js = leerTexto("segundo_plano.js")
        return if (js.isBlank()) null else js
    }

    /** Respaldo si el WebView no soporta scripts de inicio: se ejecuta al empezar la página. */
    fun alEmpezar(web: WebView, url: String?) {
        if (soportaInicio || url == null) return
        val host = try { android.net.Uri.parse(url).host?.lowercase() } catch (e: Exception) { null } ?: return
        if (ajustes.bloquearAnuncios) {
            guion(reglas.tecnicasPara(host), host)?.let { web.evaluateJavascript(it, null) }
        }
        guionUsuario(host)?.let { web.evaluateJavascript(it, null) }
        for (g in guionJs(ReglasUsuario.jsPara(host), true)) web.evaluateJavascript(g, null)
        if (FONDO_HOSTS.any { host == it || host.endsWith(".$it") }) {
            guionFondo()?.let { web.evaluateJavascript(it, null) }
        }
    }

    companion object {
        /** Sitios donde se aplica el script de segundo plano (también sus subdominios, p. ej. music.youtube.com). */
        val FONDO_HOSTS = listOf("youtube.com", "youtube-nocookie.com")

        val TECNICAS = listOf(
            TecnicaAnuncios("rutas", "Bloqueo por rutas de anuncios (/pagead/, /adserver/…)"),
            TecnicaAnuncios("vast", "Anuncios de vídeo vacíos (VAST)"),
            TecnicaAnuncios("juguete", "Anuncio de juguete (vídeo válido de 0,3 s)"),
            TecnicaAnuncios("stubs", "Scripts sustitutos (GPT, IMA, AdSense)"),
            TecnicaAnuncios("yt", "YouTube: quitar datos de anuncios"),
            TecnicaAnuncios("skip", "Saltar anuncios (YouTube y webs configuradas)"),
            TecnicaAnuncios("css", "Ocultar huecos de anuncios (CSS)")
        )

        /** Nombre del objeto que ve la página para avisar al toque automático. */
        private const val NOMBRE_TOQUE = "__optimoToque"

        const val VAST_VACIO = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><VAST version=\"3.0\"></VAST>"
        const val VMAP_VACIO = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><vmap:VMAP xmlns:vmap=\"http://www.iab.net/videosuite/vmap\" version=\"1.0\"></vmap:VMAP>"

        /** Rutas típicas de anuncios en dominios que mezclan contenido y publicidad. Conservadora a propósito. */
        private val RUTAS = listOf("/pagead/", "/adserver/", "/ads/banner", "/doubleclick/", "/adsbygoogle.js", "/prebid")

        private val SELECTORES = listOf(
            "ins.adsbygoogle", "[id^=\"google_ads_\"]", "[id^=\"div-gpt-ad\"]", "[class*=\"adsbygoogle\"]",
            "iframe[src*=\"doubleclick.net\"]", "iframe[src*=\"googlesyndication.com\"]", "iframe[src*=\"adservice.\"]",
            "[data-ad-slot]", "[data-ad-unit]", "[aria-label=\"Advertisement\"]", "[aria-label=\"Publicidad\"]",
            ".ad-slot", ".ad-container", ".ad-banner", ".advert", ".advertisement", ".publicidad", ".sponsored-ad",
            "#ad-banner", "#ads", "#adContainer"
        )

        val CSS_GENERICO: String = SELECTORES.joinToString(",") +
            "{display:none!important;height:0!important;min-height:0!important;margin:0!important;padding:0!important}"

        /**
         * Una hoja CSS por regla del usuario. Se usan hojas construibles (adoptedStyleSheets), que no bloquea la política CSP de las
         * páginas; si el WebView no las soporta se recurre a elementos <style>, insertados en cuanto exista <head> o <html>.
         */
        private const val CSS_USUARIO_JS = """
(function(){
  var L=__LISTA__;
  try{
    var hs=[];
    L.forEach(function(c){ var h=new CSSStyleSheet(); h.replaceSync(c); hs.push(h); });
    document.adoptedStyleSheets=Array.prototype.concat.call(document.adoptedStyleSheets||[],hs);
    return;
  }catch(e){}
  function ins(s){ var r=document.head||document.documentElement; if(r){ r.appendChild(s); return true; } return false; }
  L.forEach(function(css){
    var s=document.createElement('style'); s.textContent=css;
    if(!ins(s)){ var o=new MutationObserver(function(){ if(ins(s)) o.disconnect(); }); o.observe(document,{childList:true,subtree:true}); }
  });
})();
"""

        /** Inserta una hoja de estilo en cuanto exista <head> o <html> (al inicio del documento aún pueden no existir). */
        private const val CSS_JS = """
(function(){
  var s=document.createElement('style'); s.textContent=__CSS__;
  function ins(){ var r=document.head||document.documentElement; if(r){ r.appendChild(s); return true; } return false; }
  if(!ins()){ var o=new MutationObserver(function(){ if(ins()) o.disconnect(); }); o.observe(document,{childList:true,subtree:true}); }
})();
"""
    }
}

