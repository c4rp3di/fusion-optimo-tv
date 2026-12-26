package com.optimo.navegador

/**
 * Cabecera de un userscript (el bloque `// ==UserScript== … // ==/UserScript==`).
 * Optimo entiende @name, @description, @match, @include, @exclude y @run-at. Lo demás se lee solo para avisar de lo que no admite
 * (@require, permisos @grant que dan acceso a la red o al sistema).
 */
class CabeceraUserscript(
    val hay: Boolean,
    val nombre: String,
    val descripcion: String,
    val matches: List<String>,
    val includes: List<String>,
    val excludes: List<String>,
    val runAt: String,
    val grants: List<String>,
    val requires: List<String>,
    val connects: List<String> = emptyList()
)

/** En qué sitios quiere ejecutarse un script, según su cabecera. */
class AlcanceUserscript(val hosts: List<String>, val global: Boolean, val indeterminado: Boolean)

object Userscripts {

    private val RX_BLOQUE = Regex("""//\s*==UserScript==([\s\S]*?)//\s*==/UserScript==""")
    private val RX_LINEA = Regex("""^\s*//\s*@([\w:.-]+)(?:\s+(.*?))?\s*$""")
    private val RX_PATRON = Regex("""^(\*|https?)://([^/]+)(/.*)?$""", RegexOption.IGNORE_CASE)

    /** Permisos @grant que Optimo ofrece (o ignora sin problema). El resto se avisa al importar. */
    private val GRANTS_OK = setOf(
        "none", "unsafewindow", "gm_addstyle", "gm_getvalue", "gm_setvalue", "gm_deletevalue", "gm_listvalues", "gm_log", "gm_info",
        "gm.getvalue", "gm.setvalue", "gm.deletevalue", "gm.listvalues", "gm.addstyle", "gm.log", "gm.info",
        "gm_registermenucommand", "gm.registermenucommand", "gm_unregistermenucommand", "window.focus",
        "gm_xmlhttprequest", "gm.xmlhttprequest", "gm_openintab", "gm.openintab", "gm_notification", "gm.notification",
        "gm_setclipboard", "gm.setclipboard", "gm_download", "gm.download",
        "gm_getresourcetext", "gm.getresourcetext", "gm_getresourceurl", "gm.getresourceurl"
    )

    /** Lee la cabecera de [js]. Sin cabecera, [CabeceraUserscript.hay] es false y todo viene vacío. */
    fun cabecera(js: String): CabeceraUserscript {
        val m = RX_BLOQUE.find(js.take(30000)) ?: return CabeceraUserscript(false, "", "", emptyList(), emptyList(), emptyList(), "", emptyList(), emptyList())
        var nombre = ""
        var desc = ""
        var runAt = ""
        val mt = ArrayList<String>()
        val inc = ArrayList<String>()
        val exc = ArrayList<String>()
        val gr = ArrayList<String>()
        val rq = ArrayList<String>()
        val cn = ArrayList<String>()
        for (linea in m.groupValues[1].lines()) {
            val l = RX_LINEA.find(linea) ?: continue
            val clave = l.groupValues[1].lowercase()
            val valor = l.groupValues[2].trim()
            if (valor.isEmpty() && clave != "noframes") continue
            when {
                clave == "name" -> if (nombre.isEmpty()) nombre = valor
                clave.startsWith("name:") -> {}
                clave == "description" -> if (desc.isEmpty()) desc = valor
                clave == "match" -> mt.add(valor)
                clave == "include" -> inc.add(valor)
                clave == "exclude" -> exc.add(valor)
                clave == "run-at" -> if (runAt.isEmpty()) runAt = valor.lowercase()
                clave == "grant" -> gr.add(valor)
                clave == "require" -> rq.add(valor)
                clave == "connect" -> cn.add(valor.lowercase())
            }
        }
        return CabeceraUserscript(true, nombre.take(80), desc.take(200), mt.take(50), inc.take(50), exc.take(50), runAt, gr, rq.take(MAX_REQUIRES), cn.take(30))
    }

    /** Momento de arranque que usa la plantilla: start, body o end (por defecto). */
    fun arranque(c: CabeceraUserscript): String = when (c.runAt) {
        "document-start" -> "start"
        "document-body" -> "body"
        else -> "end"
    }

    /** Avisos para el usuario antes de instalar: lo que el script pide y Optimo no ofrece. */
    fun avisos(c: CabeceraUserscript, cabeceraTexto: String = ""): List<String> {
        val r = ArrayList<String>()
        if (c.requires.isNotEmpty()) {
            r.add("Carga " + c.requires.size + " librería(s) con @require: Optimo las descarga una vez, las guarda y las ejecuta antes del script. Mira de dónde vienen.")
        }
        if (pideRed(c)) {
            val d = dominiosRed(c)
            if (d.isEmpty()) r.add("Pide red (GM_xmlhttpRequest) pero no declara @connect: Optimo no le dejará hacer peticiones.")
            else r.add("Podrá pedir datos (sin tus cookies, nunca a la red local) a: " + d.joinToString(", ") + ".")
        }
        val rec = recursos(cabeceraTexto)
        if (rec.isNotEmpty()) r.add("Usa " + rec.size + " recurso(s) con @resource: Optimo los descarga una vez y los guarda (solo texto: CSS, JSON, SVG, JS; las imágenes binarias no).")
        if (tieneGrant(c, "gm_openintab", "gm.openintab", "gm_notification", "gm.notification", "gm_setclipboard", "gm.setclipboard")) {
            r.add("Podrá abrir pestañas, mostrar avisos o copiar al portapapeles, con límites (abrir y copiar solo tras un toque tuyo) y siempre con un aviso visible.")
        }
        if (tieneGrant(c, "gm_download", "gm.download")) {
            if (dominiosRed(c).isEmpty()) r.add("Pide descargar archivos (GM_download) pero no declara @connect: solo podrá guardar enlaces blob: o data:, siempre con tu confirmación.")
            else r.add("Podrá descargar archivos de: " + dominiosRed(c).joinToString(", ") + " (con tu confirmación si tienes activada «Confirmar antes de descargar»). Con enlaces blob: o data: siempre pregunta, con nombre y tamaño.")
        }
        if (c.connects.any { it.trim() == "*" }) r.add("@connect * (cualquier dominio) no se admite: solo valen los dominios que se nombren uno a uno.")
        val raros = c.grants.map { it.trim() }.filter { it.isNotEmpty() && !GRANTS_OK.contains(it.lowercase()) }.distinct()
        if (raros.isNotEmpty()) {
            r.add("Usa funciones que Optimo no ofrece: " + raros.joinToString(", ") + ". Esa parte fallará con un mensaje en la consola.")
        }
        return r
    }

    /** Sitios que el script nombra en sus @match / @include: hosts normalizados, o «global» si pide todas las páginas. */
    fun alcance(c: CabeceraUserscript): AlcanceUserscript {
        val hosts = LinkedHashSet<String>()
        var global = false
        var raro = false
        for (p in c.matches + c.includes) {
            val t = p.trim()
            if (t == "<all_urls>" || t == "*") {
                global = true
                continue
            }
            val m = RX_PATRON.find(t)
            if (m == null) {
                raro = true
                continue
            }
            var h = m.groupValues[2].lowercase().substringBefore(':')
            if (h == "*") {
                global = true
                continue
            }
            if (h.startsWith("*.")) h = h.substring(2)
            if (h.contains('*') || h.isEmpty()) {
                raro = true
                continue
            }
            hosts.add(ReglasUsuario.clave(h))
        }
        return AlcanceUserscript(hosts.toList(), global, raro)
    }

    /** Frase corta con las páginas del script, para listas y diálogos. */
    fun resumenPaginas(c: CabeceraUserscript): String {
        val todas = c.matches + c.includes
        if (todas.isEmpty()) return "Todo el sitio"
        val s = todas.take(2).joinToString(" · ")
        return if (todas.size > 2) s + " (+" + (todas.size - 2) + ")" else s
    }

    fun resumenArranque(c: CabeceraUserscript): String = when (arranque(c)) {
        "start" -> "al empezar a cargar"
        "body" -> "en cuanto existe el cuerpo de la página"
        else -> "al terminar de leer la página"
    }

    /** Texto listo para guardar como .user.js: si el código no lleva cabecera, se le añade una con el nombre y las páginas del sitio. */
    fun paraExportar(titulo: String, host: String, js: String): String {
        if (cabecera(js).hay) return js
        val n = titulo.replace(Regex("[\\r\\n]+"), " ").trim().ifEmpty { "Script de Optimo" }
        return "// ==UserScript==\n// @name        $n\n// @match       ${if (host == ReglasUsuario.GLOBAL) "*://*/*" else "*://*.$host/*"}\n// @run-at      document-end\n// ==/UserScript==\n\n" + js
    }

    /** Nombre de archivo seguro para exportar: letras, cifras y guiones, terminado en .user.js. */
    fun nombreArchivo(titulo: String): String =
        titulo.replace(Regex("[^\\p{L}\\p{N}]+"), "-").trim('-').take(40).ifEmpty { "script" } + ".user.js"

    const val MAX_REQUIRES = 5

    /** ¿Pide el permiso de red (GM_xmlhttpRequest / GM.xmlHttpRequest)? */
    fun pideRed(c: CabeceraUserscript): Boolean =
        c.grants.any { val g = it.trim().lowercase(); g == "gm_xmlhttprequest" || g == "gm.xmlhttprequest" }

    /** Dominios de @connect que Optimo respeta (sin «*», sin direcciones IP ni nombres sin punto; «self» se resuelve en la página). */
    fun dominiosRed(c: CabeceraUserscript): List<String> = c.connects.map { it.trim().lowercase().removePrefix("*.") }
        .filter { it == "self" || (it.contains('.') && !it.contains('*') && !it.contains('/') && !it.contains(':') && !Regex("^[0-9.]+$").matches(it)) }
        .distinct()

    /** Primer valor de la clave de metadatos [clave] (por ejemplo «version», «updateurl», «downloadurl») o "". */
    fun meta(js: String, clave: String): String {
        val m = RX_BLOQUE.find(js.take(30000)) ?: return ""
        for (linea in m.groupValues[1].lines()) {
            val l = RX_LINEA.find(linea) ?: continue
            if (l.groupValues[1].lowercase() == clave) return l.groupValues[2].trim()
        }
        return ""
    }

    const val MAX_RECURSOS = 10

    fun tieneGrant(c: CabeceraUserscript, vararg nombres: String): Boolean =
        c.grants.any { g -> nombres.any { it == g.trim().lowercase() } }

    /** ¿Necesita el canal de la página hacia la app (red, pestañas, avisos, portapapeles o descargas)? */
    fun pideCanal(c: CabeceraUserscript): Boolean =
        (pideRed(c) && dominiosRed(c).isNotEmpty()) ||
            tieneGrant(c, "gm_openintab", "gm.openintab", "gm_notification", "gm.notification", "gm_setclipboard", "gm.setclipboard") ||
            (tieneGrant(c, "gm_download", "gm.download") && dominiosRed(c).isNotEmpty())

    /** Todos los valores de la clave [clave] de la cabecera. */
    fun metaTodos(js: String, clave: String): List<String> {
        val m = RX_BLOQUE.find(js.take(30000)) ?: return emptyList()
        val r = ArrayList<String>()
        for (linea in m.groupValues[1].lines()) {
            val l = RX_LINEA.find(linea) ?: continue
            if (l.groupValues[1].lowercase() == clave && l.groupValues[2].isNotBlank()) r.add(l.groupValues[2].trim())
        }
        return r
    }

    /** Recursos de «@resource nombre dirección»: pares (nombre, dirección), como mucho [MAX_RECURSOS]. */
    fun recursos(js: String): List<Pair<String, String>> = metaTodos(js, "resource").mapNotNull {
        val p = it.split(Regex("\\s+"), 2)
        if (p.size == 2 && p[0].length <= 60 && p[1].isNotBlank()) Pair(p[0], p[1].trim()) else null
    }.take(MAX_RECURSOS)
}
