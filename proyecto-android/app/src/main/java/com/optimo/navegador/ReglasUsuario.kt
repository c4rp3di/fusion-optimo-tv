package com.optimo.navegador

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Regla «ocultar elemento»: en el sitio [host] (y subdominios) se oculta lo que encaje con [sel]. */
class ReglaOcultar(val host: String, val sel: String)

/** Regla de estilo: en el sitio [host] (y subdominios) se aplica la hoja CSS [css]. [nombre] es la etiqueta que ve el usuario. */
class ReglaCss(val host: String, val nombre: String, val css: String)

/**
 * Script propio: en el sitio [host] (y subdominios) se ejecuta el JavaScript [js] al cargar cada página (solo en la ventana principal).
 * Un sitio puede tener varios. [nombre] es la etiqueta del usuario (vacía: la de @name de su cabecera) y [activa] lo pausa sin borrarlo.
 */
class ReglaJs(val host: String, val js: String, val nombre: String = "", val activa: Boolean = true) {
    val titulo: String get() = nombre.ifBlank { Userscripts.cabecera(js).nombre }.ifBlank { "Script" }
}

/** Bloqueo por URL: en las páginas de [sitio] (y subdominios) no se carga ninguna petición cuya URL contenga [patron] (en minúsculas). */
class ReglaUrl(val sitio: String, val patron: String, val activa: Boolean = true)

/**
 * Toque automático: en el sitio [host] (y subdominios), cuando aparece un elemento visible con [texto] (si no está vacío) que además
 * encaje con [selector] (si no está vacío), Optimo lo toca como un dedo de verdad (ver ToqueAuto).
 */
class ReglaToque(val host: String, val texto: String, val selector: String, val activa: Boolean = true)

/** Excepción de bloqueo: en las páginas de [sitio] («*» = todas) se deja pasar [dominio] (y sus subdominios). */
class ReglaPermiso(val sitio: String, val dominio: String)

/**
 * Reglas que añade el usuario (al mantener pulsado un anuncio o desde «Personalizar este sitio»). Se guardan en un JSON pequeño.
 *  - Ocultar elemento: selector CSS por sitio.
 *  - Estilo: CSS por sitio (apariencia de un elemento elegido o CSS propio del sitio).
 *  - Bloquear URL: trozo de URL por sitio (p. ej. el archivo de un aviso), con interruptor.
 *  - Toque automático: elemento (por texto o selector) que Optimo toca solo cuando aparece, por sitio.
 *  - Bloquear dominio: vale para todas las webs y gana a las excepciones de las listas.
 *  - Permitir dominio: excepción por sitio (o para todos) que gana a todo lo demás en la red: ni se bloquea ni se sustituye.
 * Las lecturas (desde hilos de red) usan instantáneas inmutables; las escrituras van en el hilo principal.
 */
object ReglasUsuario {

    @Volatile
    private var ocultar: List<ReglaOcultar> = emptyList()

    @Volatile
    private var estilos: List<ReglaCss> = emptyList()

    @Volatile
    private var scripts: List<ReglaJs> = emptyList()

    /** Sitios donde NO se ejecutan los scripts globales (el sitio y sus subdominios). */
    private var sinGlobales: List<String> = emptyList()

    @Volatile
    private var urls: List<ReglaUrl> = emptyList()

    @Volatile
    private var toques: List<ReglaToque> = emptyList()

    @Volatile
    private var dominios: Set<String> = emptySet()

    @Volatile
    private var permisos: List<ReglaPermiso> = emptyList()

    private var archivo: File? = null

    fun iniciar(c: Context) {
        archivo = File(c.applicationContext.filesDir, "reglas_usuario.json")
        cargar()
    }

    val total: Int get() = ocultar.size + estilos.size + scripts.size + urls.size + toques.size + dominios.size + permisos.size

    fun listaOcultar(): List<ReglaOcultar> = ocultar

    fun listaDominios(): List<String> = dominios.sorted()

    fun listaCss(): List<ReglaCss> = estilos

    /** Reglas (ocultar + estilo) guardadas exactamente para el sitio [host] (ya normalizado con [clave]). */
    fun totalDe(host: String): Int = ocultar.count { it.host == host } + estilos.count { it.host == host } + scripts.count { it.host == host } + urls.count { it.sitio == host } + toques.count { it.host == host } + permisos.count { it.sitio == host }

    /** «Sitio» de las excepciones que valen para todas las páginas. */
    const val TODOS = "*"

    fun listaPermisos(): List<ReglaPermiso> = permisos

    /** Permite [dominio] en las páginas de [sitio] (o en todas con [TODOS]). Devuelve false si no es válido o ya estaba. */
    fun agregarPermiso(sitio: String, dominio: String): Boolean {
        val s = if (sitio == TODOS) TODOS else clave(sitio)
        val d = UtilDominio.normalizar(dominio.removePrefix("www.")) ?: return false
        if (s.isEmpty()) return false
        if (permisos.any { it.sitio == s && it.dominio == d }) return false
        permisos = permisos + ReglaPermiso(s, d)
        guardar()
        return true
    }

    fun quitarPermiso(r: ReglaPermiso) {
        permisos = permisos.filter { it !== r }
        guardar()
    }

    /** ¿Está permitido cargar [host] estando en la página [paginaHost]? Se llama por cada petición, desde hilos de red. */
    fun permitido(paginaHost: String, host: String): Boolean {
        val ps = permisos
        if (ps.isEmpty()) return false
        val pg = paginaHost.lowercase()
        val h = host.lowercase()
        for (r in ps) {
            if (h != r.dominio && !h.endsWith("." + r.dominio)) continue
            if (r.sitio == TODOS || pg == r.sitio || pg.endsWith("." + r.sitio)) return true
        }
        return false
    }

    /** Nombre de la hoja CSS propia de un sitio (la que se edita a mano desde «Personalizar este sitio»). */
    const val NOMBRE_CSS_PROPIO = "CSS propio"

    private const val MAX_CSS = 20000

    fun agregarCss(host: String, nombre: String, css: String): Boolean {
        val h = clave(host)
        val c = css.trim()
        if (h.isEmpty() || c.isEmpty() || c.length > MAX_CSS) return false
        if (estilos.any { it.host == h && it.css == c }) return false
        estilos = estilos + ReglaCss(h, nombre.take(120), c)
        guardar()
        return true
    }

    fun cssPropio(host: String): String {
        val h = clave(host)
        return estilos.firstOrNull { it.host == h && it.nombre == NOMBRE_CSS_PROPIO }?.css ?: ""
    }

    /** Fija (o, si [css] está vacío, borra) el CSS propio del sitio. Devuelve false si es demasiado largo. */
    fun fijarCssPropio(host: String, css: String): Boolean {
        val h = clave(host)
        val c = css.trim()
        if (h.isEmpty() || c.length > MAX_CSS) return false
        estilos = estilos.filter { !(it.host == h && it.nombre == NOMBRE_CSS_PROPIO) }
        if (c.isNotEmpty()) estilos = estilos + ReglaCss(h, NOMBRE_CSS_PROPIO, c)
        guardar()
        return true
    }

    fun quitarCss(r: ReglaCss) {
        estilos = estilos.filter { it !== r }
        guardar()
    }

    /** Hojas CSS del usuario que aplican a la página en [host]. */
    fun cssPara(host: String): List<String> {
        val h = host.lowercase()
        return estilos.filter { h == it.host || h.endsWith("." + it.host) }.map { it.css }
    }

    /** Máximo de reglas de URL y de toque, y largo máximo de un patrón o de un texto. */
    const val MAX_REGLAS = 200
    const val MAX_PATRON = 200

    fun listaUrls(): List<ReglaUrl> = urls

    /** Añade «bloquear lo que contenga [patron]» en [sitio]. False si es inválida, demasiado corta (menos de 3 caracteres), repetida o hay demasiadas. */
    fun agregarUrl(sitio: String, patron: String): Boolean {
        val s = clave(sitio)
        val p = patron.trim().lowercase()
        if (s.isEmpty() || p.length < 3 || p.length > MAX_PATRON || urls.size >= MAX_REGLAS) return false
        if (urls.any { it.sitio == s && it.patron == p }) return false
        urls = urls + ReglaUrl(s, p, true)
        guardar()
        return true
    }

    fun activarUrl(r: ReglaUrl, activa: Boolean) {
        urls = urls.map { if (it === r) ReglaUrl(r.sitio, r.patron, activa) else it }
        guardar()
    }

    fun quitarUrl(r: ReglaUrl) {
        urls = urls.filter { it !== r }
        guardar()
    }

    /** ¿Se bloquea [url] estando en la página [paginaHost]? Se llama por cada petición, desde hilos de red. */
    fun urlBloqueada(paginaHost: String, url: String): Boolean {
        val us = urls
        if (us.isEmpty()) return false
        val pg = paginaHost.lowercase()
        var bajo: String? = null
        for (r in us) {
            if (!r.activa) continue
            if (pg != r.sitio && !pg.endsWith("." + r.sitio)) continue
            if (bajo == null) bajo = url.lowercase()
            if (bajo.contains(r.patron)) return true
        }
        return false
    }

    /** Primera regla «Bloquear URL» activa, de cualquier sitio, cuyo texto aparece en [url]; solo para explicarlo en las herramientas de desarrollo. */
    fun urlQueEncaja(url: String): ReglaUrl? {
        val bajo = url.lowercase()
        return urls.firstOrNull { it.activa && bajo.contains(it.patron) }
    }

    fun listaToques(): List<ReglaToque> = toques

    fun hayToques(): Boolean = toques.any { it.activa }

    /** Sitios con alguna regla de toque activa: solo ahí se instala el aviso de la página (MotorAnuncios.instalar). */
    fun hostsConToques(): List<String> = toques.filter { it.activa }.map { it.host }.distinct()

    /** Reglas de toque que aplican a la página en [host] (las suyas y las de sus dominios padre). */
    fun toquesPara(host: String): List<ReglaToque> {
        val h = host.lowercase()
        return toques.filter { it.activa && (h == it.host || h.endsWith("." + it.host)) }
    }

    /** Añade un toque automático en [host]: al menos uno de [texto] y [selector] ha de tener contenido. */
    fun agregarToque(host: String, texto: String, selector: String): Boolean {
        val h = clave(host)
        val t = texto.trim().replace(Regex("\\s+"), " ")
        val s = selector.trim()
        if (h.isEmpty() || (t.isEmpty() && s.isEmpty()) || t.length > MAX_PATRON || s.length > MAX_PATRON || toques.size >= MAX_REGLAS) return false
        if (toques.any { it.host == h && it.texto == t && it.selector == s }) return false
        toques = toques + ReglaToque(h, t, s)
        guardar()
        return true
    }

    fun activarToque(r: ReglaToque, activa: Boolean) {
        toques = toques.map { if (it === r) ReglaToque(r.host, r.texto, r.selector, activa) else it }
        guardar()
    }

    fun quitarToque(r: ReglaToque) {
        toques = toques.filter { it !== r }
        guardar()
    }

    /** Máximo de caracteres de un script propio. */
    const val MAX_JS = 200000

    /** Máximo de scripts por sitio y en total. */
    const val MAX_SCRIPTS_SITIO = 20

    /** «Sitio» de los scripts globales: se ejecutan en todas las páginas http/https salvo en [sitiosSinGlobales]. */
    const val GLOBAL = "*"
    const val MAX_GLOBALES = 10
    private const val MAX_SIN_GLOBALES = 200
    private const val MAX_SCRIPTS = 200

    /** Nombre del script donde la consola de desarrollo (💾) va añadiendo código. */
    const val NOMBRE_CONSOLA = "Consola"

    fun listaJs(): List<ReglaJs> = scripts

    /** Todos los scripts guardados exactamente para [host] (activos o no). */
    fun scriptsDe(host: String): List<ReglaJs> = scripts.filter { it.host == clave(host) }

    /** Añade un script al sitio. Devuelve null si está vacío, es demasiado largo o ya hay demasiados. */
    fun agregarJs(host: String, js: String, nombre: String = ""): ReglaJs? {
        val h = clave(host)
        val c = js.trim()
        if (h.isEmpty() || c.isEmpty() || c.length > MAX_JS) return null
        if (scripts.count { it.host == h } >= (if (h == GLOBAL) MAX_GLOBALES else MAX_SCRIPTS_SITIO) || scripts.size >= MAX_SCRIPTS) return null
        val r = ReglaJs(h, c, nombre.trim().take(80))
        scripts = scripts + r
        guardar()
        return r
    }

    /** Cambia el texto y el nombre de [r] conservando su estado. Devuelve el script nuevo, o null si no cabe. */
    fun reemplazarJs(r: ReglaJs, js: String, nombre: String): ReglaJs? {
        val c = js.trim()
        if (c.isEmpty() || c.length > MAX_JS) return null
        val n = ReglaJs(r.host, c, nombre.trim().take(80), r.activa)
        scripts = scripts.map { if (it === r) n else it }
        guardar()
        return n
    }

    fun activarJs(r: ReglaJs, activa: Boolean) {
        scripts = scripts.map { if (it === r) ReglaJs(r.host, r.js, r.nombre, activa) else it }
        guardar()
    }

    fun quitarJs(r: ReglaJs) {
        scripts = scripts.filter { it !== r }
        guardar()
    }

    /**
     * Desde la consola de desarrollo: añade [codigo] al final del script «Consola» del sitio (lo crea si no existe).
     * 0 = hecho, 1 = ya estaba, 2 = no cabe.
     */
    fun anexarJsConsola(host: String, codigo: String): Int {
        val h = clave(host)
        val nuevo = codigo.trim()
        if (h.isEmpty() || nuevo.isEmpty()) return 2
        val previo = scripts.firstOrNull { it.host == h && it.nombre == NOMBRE_CONSOLA }
        if (previo == null) return if (agregarJs(h, nuevo, NOMBRE_CONSOLA) != null) 0 else 2
        if (previo.js.contains(nuevo)) return 1
        val unido = previo.js + "\n\n" + (if (nuevo[0] in "([`+-/") ";" else "") + nuevo
        return if (reemplazarJs(previo, unido, previo.nombre) != null) 0 else 2
    }

    /** Scripts activos guardados exactamente para [host] (los de sus dominios padre los instala el origen de ese padre). */
    fun jsDe(host: String): List<ReglaJs> = scripts.filter { it.activa && it.host == clave(host) }

    /** Scripts activos del usuario que aplican a la página en [host] (el suyo y los de sus dominios padre). */
    fun jsPara(host: String): List<ReglaJs> {
        val h = host.lowercase()
        val globales = !sitioSinGlobales(h)
        return scripts.filter { it.activa && (h == it.host || h.endsWith("." + it.host) || (it.host == GLOBAL && globales)) }
    }

    /** Scripts (activos o no) que afectan a [host]: los suyos y, si no está excluido, los globales. Para mostrarlos en las listas. */
    fun scriptsQueAfectan(host: String): List<ReglaJs> {
        val h = clave(host)
        return scripts.filter { it.host == h } + (if (h.isEmpty() || sitioSinGlobales(h)) emptyList() else scripts.filter { it.host == GLOBAL })
    }

    /** Sitios con algún script guardado (incluido [GLOBAL]); ahí se instalan los scripts y, si piden red, se abre el canal. */
    fun hostsConScripts(): List<String> = scripts.map { it.host }.distinct()

    fun hayGlobalesActivos(): Boolean = scripts.any { it.host == GLOBAL && it.activa }

    // ---- sitios donde no se ejecutan los scripts globales

    fun sitiosSinGlobales(): List<String> = sinGlobales

    fun sitioSinGlobales(host: String): Boolean {
        if (sinGlobales.isEmpty()) return false
        val h = host.lowercase()
        return sinGlobales.any { h == it || h.endsWith(".$it") }
    }

    /** Añade [host] a la lista de exclusión. False si no es un sitio válido, ya estaba o la lista está llena. */
    fun agregarSinGlobal(host: String): Boolean {
        val h = clave(host.trim())
        if (h.isEmpty() || h == GLOBAL || !Regex("^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$").matches(h) || h.length > 253) return false
        if (sinGlobales.contains(h) || sinGlobales.size >= MAX_SIN_GLOBALES) return false
        sinGlobales = sinGlobales + h
        guardar()
        return true
    }

    /** Quita las exclusiones que dejan fuera a [host] (la suya y las de sus dominios padre). */
    fun quitarSinGlobalQueAfecta(host: String) {
        val h = clave(host)
        sinGlobales = sinGlobales.filter { !(h == it || h.endsWith(".$it")) }
        guardar()
    }

    fun quitarSinGlobal(host: String) {
        sinGlobales = sinGlobales.filter { it != clave(host) }
        guardar()
    }

    /** Sitio normalizado: minúsculas y sin «www.» (la regla vale también para sus subdominios). */
    fun clave(host: String): String = host.lowercase().removePrefix("www.")

    fun agregarOcultar(host: String, sel: String): Boolean {
        val h = clave(host)
        if (h.isEmpty() || sel.isBlank()) return false
        if (ocultar.any { it.host == h && it.sel == sel }) return false
        ocultar = ocultar + ReglaOcultar(h, sel)
        guardar()
        return true
    }

    fun agregarDominio(dominio: String): Boolean {
        val d = UtilDominio.normalizar(dominio.removePrefix("www.")) ?: return false
        if (dominios.contains(d)) return false
        dominios = dominios + d
        guardar()
        return true
    }

    /** Quita la regla de ocultar [sel] en [host] (para «Deshacer» justo después de crearla). */
    fun quitarOcultar(host: String, sel: String) {
        val h = clave(host)
        ocultar = ocultar.filter { !(it.host == h && it.sel == sel) }
        guardar()
    }

    fun quitarOcultar(r: ReglaOcultar) {
        ocultar = ocultar.filter { it !== r }
        guardar()
    }

    fun quitarDominio(d: String) {
        dominios = dominios - d
        guardar()
    }

    /** Selectores de ocultación que aplican a la página en [host]. */
    fun selectoresPara(host: String): List<String> {
        val h = host.lowercase()
        return ocultar.filter { h == it.host || h.endsWith("." + it.host) }.map { it.sel }
    }

    fun hostsConReglas(): List<String> = (ocultar.map { it.host } + estilos.map { it.host } + scripts.map { it.host } + urls.map { it.sitio } + toques.map { it.host }).distinct().filter { it != GLOBAL }

    /** True si [host] o alguno de sus dominios padre está en los dominios bloqueados por el usuario. */
    fun bloqueaDominio(host: String): Boolean {
        val set = dominios
        if (set.isEmpty()) return false
        var h = host.lowercase()
        while (true) {
            if (set.contains(h)) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (h.indexOf('.') < 0) return false
        }
    }

    private fun cargar() {
        try {
            val f = archivo ?: return
            val texto = AlmacenSeguro.leerTexto(f) ?: return
            val j = JSONObject(texto)
            val o = ArrayList<ReglaOcultar>()
            j.optJSONArray("ocultar")?.let {
                for (i in 0 until it.length()) {
                    val x = it.getJSONObject(i)
                    o.add(ReglaOcultar(x.getString("host"), x.getString("sel")))
                }
            }
            val e = ArrayList<ReglaCss>()
            j.optJSONArray("estilos")?.let {
                for (i in 0 until it.length()) {
                    val x = it.getJSONObject(i)
                    e.add(ReglaCss(x.getString("host"), x.optString("nombre"), x.getString("css")))
                }
            }
            val sj = ArrayList<ReglaJs>()
            j.optJSONArray("scripts")?.let {
                for (i in 0 until it.length()) {
                    val x = it.getJSONObject(i)
                    sj.add(ReglaJs(x.getString("host"), x.getString("js"), x.optString("nombre"), x.optBoolean("activa", true)))
                }
            }
            val uj = ArrayList<ReglaUrl>()
            j.optJSONArray("urls")?.let {
                for (i in 0 until it.length()) {
                    val x = it.getJSONObject(i)
                    uj.add(ReglaUrl(x.getString("sitio"), x.getString("patron"), x.optBoolean("activa", true)))
                }
            }
            val tj = ArrayList<ReglaToque>()
            j.optJSONArray("toques")?.let {
                for (i in 0 until it.length()) {
                    val x = it.getJSONObject(i)
                    tj.add(ReglaToque(x.getString("host"), x.optString("texto"), x.optString("sel"), x.optBoolean("activa", true)))
                }
            }
            val d = HashSet<String>()
            j.optJSONArray("dominios")?.let { for (i in 0 until it.length()) d.add(it.getString(i)) }
            val sg = ArrayList<String>()
            j.optJSONArray("sinGlobales")?.let { for (i in 0 until minOf(it.length(), MAX_SIN_GLOBALES)) { val x = clave(it.optString(i)); if (x.isNotEmpty() && x !in sg) sg.add(x) } }
            val pm = ArrayList<ReglaPermiso>()
            j.optJSONArray("permisos")?.let {
                for (i in 0 until it.length()) {
                    val x = it.getJSONObject(i)
                    pm.add(ReglaPermiso(x.getString("sitio"), x.getString("dominio")))
                }
            }
            ocultar = o
            estilos = e
            scripts = sj
            urls = uj
            toques = tj
            dominios = d
            sinGlobales = sg
            permisos = pm
        } catch (e: Exception) {
            // Archivo dañado: se empieza sin reglas.
        }
    }

    /** Reglas para la copia de seguridad (mismo formato que el archivo de reglas). */
    fun exportarJson(): JSONObject {
        val j = JSONObject()
        val o = JSONArray()
        for (r in ocultar) o.put(JSONObject().put("host", r.host).put("sel", r.sel))
        j.put("ocultar", o)
        val e = JSONArray()
        for (r in estilos) e.put(JSONObject().put("host", r.host).put("nombre", r.nombre).put("css", r.css))
        j.put("estilos", e)
        val sj = JSONArray()
        for (r in scripts) sj.put(JSONObject().put("host", r.host).put("js", r.js).put("nombre", r.nombre).put("activa", r.activa))
        j.put("scripts", sj)
        val uj = JSONArray()
        for (r in urls) uj.put(JSONObject().put("sitio", r.sitio).put("patron", r.patron).put("activa", r.activa))
        j.put("urls", uj)
        val tj = JSONArray()
        for (r in toques) tj.put(JSONObject().put("host", r.host).put("texto", r.texto).put("sel", r.selector).put("activa", r.activa))
        j.put("toques", tj)
        val d = JSONArray()
        for (x in dominios.sorted()) d.put(x)
        j.put("dominios", d)
        val sg = JSONArray()
        for (x in sinGlobales) sg.put(x)
        j.put("sinGlobales", sg)
        val pm = JSONArray()
        for (r in permisos) pm.put(JSONObject().put("sitio", r.sitio).put("dominio", r.dominio))
        j.put("permisos", pm)
        return j
    }

    /** Añade las reglas de una copia a las que ya hay (las repetidas se saltan). Devuelve cuántas se añadieron. */
    fun importarJson(j: JSONObject): Int {
        var n = 0
        val o = j.optJSONArray("ocultar")
        if (o != null) {
            for (i in 0 until minOf(o.length(), 300)) {
                val x = o.optJSONObject(i) ?: continue
                val sel = x.optString("sel")
                if (sel.length <= 1000 && agregarOcultar(x.optString("host"), sel)) n++
            }
        }
        val e = j.optJSONArray("estilos")
        if (e != null) {
            for (i in 0 until minOf(e.length(), 300)) {
                val x = e.optJSONObject(i) ?: continue
                if (agregarCss(x.optString("host"), x.optString("nombre"), x.optString("css"))) n++
            }
        }
        val sj = j.optJSONArray("scripts")
        if (sj != null) {
            for (i in 0 until minOf(sj.length(), 300)) {
                val x = sj.optJSONObject(i) ?: continue
                val h = clave(x.optString("host"))
                val js = x.optString("js")
                // Un script que ya está (mismo sitio y mismo texto) no se duplica; los demás se añaden.
                if (h.isNotEmpty() && js.isNotBlank() && scripts.none { it.host == h && it.js == js.trim() }) {
                    val nuevo = agregarJs(h, js, x.optString("nombre"))
                    if (nuevo != null) {
                        n++
                        // Un script global que llega de una copia entra en pausa: hay que activarlo a propósito (ve todas las páginas).
                        if (!x.optBoolean("activa", true) || h == GLOBAL) activarJs(nuevo, false)
                    }
                }
            }
        }
        val sgj = j.optJSONArray("sinGlobales")
        if (sgj != null) {
            for (i in 0 until minOf(sgj.length(), 300)) if (agregarSinGlobal(sgj.optString(i))) n++
        }
        val uj = j.optJSONArray("urls")
        if (uj != null) {
            for (i in 0 until minOf(uj.length(), 300)) {
                val x = uj.optJSONObject(i) ?: continue
                val antes = urls.size
                if (agregarUrl(x.optString("sitio"), x.optString("patron"))) {
                    n++
                    if (!x.optBoolean("activa", true)) urls.getOrNull(antes)?.let { activarUrl(it, false) }
                }
            }
        }
        val tj = j.optJSONArray("toques")
        if (tj != null) {
            for (i in 0 until minOf(tj.length(), 300)) {
                val x = tj.optJSONObject(i) ?: continue
                val antesT = toques.size
                if (agregarToque(x.optString("host"), x.optString("texto"), x.optString("sel"))) {
                    n++
                    if (!x.optBoolean("activa", true)) toques.getOrNull(antesT)?.let { activarToque(it, false) }
                }
            }
        }
        val d = j.optJSONArray("dominios")
        if (d != null) {
            for (i in 0 until minOf(d.length(), 300)) {
                if (agregarDominio(d.optString(i))) n++
            }
        }
        val pm = j.optJSONArray("permisos")
        if (pm != null) {
            for (i in 0 until minOf(pm.length(), 300)) {
                val x = pm.optJSONObject(i) ?: continue
                if (agregarPermiso(x.optString("sitio"), x.optString("dominio"))) n++
            }
        }
        return n
    }

    /**
     * Solo las reglas del sitio [sitio] (clave exacta) en el mismo formato que [exportarJson], para compartirlas. No lleva los dominios
     * bloqueados (valen para todas las webs) ni las excepciones «para todos los sitios».
     */
    fun exportarSitioJson(sitio: String): JSONObject {
        val h = clave(sitio)
        val j = JSONObject()
        val o = JSONArray()
        for (r in ocultar) if (r.host == h) o.put(JSONObject().put("host", r.host).put("sel", r.sel))
        j.put("ocultar", o)
        val e = JSONArray()
        for (r in estilos) if (r.host == h) e.put(JSONObject().put("host", r.host).put("nombre", r.nombre).put("css", r.css))
        j.put("estilos", e)
        val sj = JSONArray()
        for (r in scripts) if (r.host == h) sj.put(JSONObject().put("host", r.host).put("js", r.js).put("nombre", r.nombre).put("activa", r.activa))
        j.put("scripts", sj)
        val uj = JSONArray()
        for (r in urls) if (r.sitio == h) uj.put(JSONObject().put("sitio", r.sitio).put("patron", r.patron).put("activa", r.activa))
        j.put("urls", uj)
        val tj = JSONArray()
        for (r in toques) if (r.host == h) tj.put(JSONObject().put("host", r.host).put("texto", r.texto).put("sel", r.selector).put("activa", r.activa))
        j.put("toques", tj)
        val pm = JSONArray()
        for (r in permisos) if (r.sitio == h) pm.put(JSONObject().put("sitio", r.sitio).put("dominio", r.dominio))
        j.put("permisos", pm)
        return j
    }

    /**
     * Deja de [j] (reglas de un archivo de sitio) solo lo que es de [sitio]: lo que declare otro sitio, los dominios bloqueados y
     * las excepciones generales se descartan, así un archivo manipulado no puede poner reglas en otras webs. El CSS propio no se
     * trae si el sitio ya tiene uno (no se pisa lo que escribiste tú).
     */
    fun filtrarSitio(sitio: String, j: JSONObject): JSONObject {
        val h = clave(sitio)
        val r = JSONObject()
        fun filtrar(nombre: String, campo: String, extra: (JSONObject) -> Boolean = { true }) {
            val a = j.optJSONArray(nombre)
            val s = JSONArray()
            if (a != null) {
                for (i in 0 until minOf(a.length(), 300)) {
                    val x = a.optJSONObject(i) ?: continue
                    if (clave(x.optString(campo)) == h && extra(x)) s.put(x)
                }
            }
            r.put(nombre, s)
        }
        filtrar("ocultar", "host")
        filtrar("estilos", "host") { x -> x.optString("nombre") != NOMBRE_CSS_PROPIO || cssPropio(h).isEmpty() }
        filtrar("scripts", "host")
        filtrar("urls", "sitio")
        filtrar("toques", "host")
        filtrar("permisos", "sitio")
        return r
    }

    /** Cuántas reglas trae [j] (ya filtrado con [filtrarSitio]). */
    fun contarSitio(j: JSONObject): Int =
        (j.optJSONArray("ocultar")?.length() ?: 0) + (j.optJSONArray("estilos")?.length() ?: 0) + (j.optJSONArray("scripts")?.length() ?: 0) +
            (j.optJSONArray("urls")?.length() ?: 0) + (j.optJSONArray("toques")?.length() ?: 0) + (j.optJSONArray("permisos")?.length() ?: 0)

    private fun guardar() {
        try {
            val f = archivo ?: return
            AlmacenSeguro.escribirTexto(f, exportarJson().toString())
        } catch (e: Exception) {
            // Sin espacio o sin permiso: se pierde solo esta escritura.
        }
    }
}

/** Textos que comparten «Personalizar este sitio» y las herramientas de desarrollo al crear una regla sobre un elemento. */
object TextosRegla {
    /** Aviso según cuántos elementos de la página coincide el selector; null si coincide con uno solo (lo normal). */
    fun coincidencias(n: Int): String? = when {
        n == 0 -> "⚠ El selector no coincide con nada en esta página."
        n > 1 -> "⚠ Coincide con " + n + " elementos de la página: todos se ocultarían o cambiarían."
        else -> null
    }
}
