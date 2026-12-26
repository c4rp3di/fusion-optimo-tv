package com.optimo.navegador

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Elemento de marcadores o historial. */
class Entrada(val titulo: String, val url: String, val tiempo: Long)

/**
 * Lista persistente en un archivo JSON (marcadores e historial). Lo mas reciente va primero,
 * sin duplicados por URL y con un maximo. Las escrituras frecuentes se agrupan (guardarPronto).
 */
class ListaPersistente(private val archivo: File, private val maximo: Int) {

    private val datos = ArrayList<Entrada>()
    private val handler = Handler(Looper.getMainLooper())
    private var pendiente = false
    private val tarea = Runnable {
        pendiente = false
        guardar()
    }

    init {
        cargar()
    }

    fun todos(): List<Entrada> = datos

    fun contiene(url: String): Boolean {
        for (e in datos) {
            if (e.url == url) return true
        }
        return false
    }

    fun agregar(e: Entrada) {
        quitarSinGuardar(e.url)
        datos.add(0, e)
        while (datos.size > maximo) {
            datos.removeAt(datos.size - 1)
        }
        guardarPronto()
    }

    fun quitar(url: String) {
        if (quitarSinGuardar(url)) guardarPronto()
    }

    fun vaciar() {
        datos.clear()
        guardarAhora()
    }

    /** Entradas con fecha anterior a [limite] (ms). Las que no tienen fecha (tiempo <= 0) no cuentan: se conservan. */
    fun contarAnterioresA(limite: Long): Int {
        var n = 0
        for (e in datos) {
            if (e.tiempo > 0L && e.tiempo < limite) n++
        }
        return n
    }

    /** Quita las entradas anteriores a [limite] (retención del historial). Devuelve cuántas quitó. */
    fun quitarAnterioresA(limite: Long): Int {
        var n = 0
        val it = datos.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.tiempo > 0L && e.tiempo < limite) {
                it.remove()
                n++
            }
        }
        if (n > 0) guardarAhora()
        return n
    }

    /** Entradas visitadas desde [desde] (ms) hasta ahora; con 0 son todas. */
    fun contarDesde(desde: Long): Int {
        var n = 0
        for (e in datos) {
            if (e.tiempo >= desde) n++
        }
        return n
    }

    /** Quita las entradas visitadas desde [desde] (ms) hasta ahora (borrar por rango); con 0 quita todas. Devuelve cuántas quitó. */
    fun quitarDesde(desde: Long): Int {
        var n = 0
        val it = datos.iterator()
        while (it.hasNext()) {
            if (it.next().tiempo >= desde) {
                it.remove()
                n++
            }
        }
        if (n > 0) guardarAhora()
        return n
    }

    fun guardarPronto() {
        if (!pendiente) {
            pendiente = true
            handler.postDelayed(tarea, 3000L)
        }
    }

    fun guardarAhora() {
        handler.removeCallbacks(tarea)
        pendiente = false
        guardar()
    }

    private fun quitarSinGuardar(url: String): Boolean {
        var quitado = false
        val it = datos.iterator()
        while (it.hasNext()) {
            if (it.next().url == url) {
                it.remove()
                quitado = true
            }
        }
        return quitado
    }

    private fun cargar() {
        try {
            val texto = AlmacenSeguro.leerTexto(archivo) ?: return
            val arr = JSONArray(texto)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                datos.add(Entrada(o.optString("t"), o.getString("u"), o.optLong("h")))
            }
        } catch (e: Exception) {
            datos.clear()
        }
    }

    private fun guardar() {
        try {
            val arr = JSONArray()
            for (e in datos) {
                val o = JSONObject()
                o.put("t", e.titulo)
                o.put("u", e.url)
                o.put("h", e.tiempo)
                arr.put(o)
            }
            AlmacenSeguro.escribirTexto(archivo, arr.toString())
        } catch (e: Exception) {
            // Sin espacio o sin permiso: se pierde solo esta escritura.
        }
    }
}

/** Ajustes del usuario en SharedPreferences. */
class Ajustes(contexto: Context) {

    companion object {
        /** Límites (ms) del intervalo del toque automático. */
        const val TOQUE_MIN_MS = 100

        /** Duraciones (min) de «Mantener activa» tras salir de Optimo; 0 = indefinido. */
        val MANTENER_MIN = intArrayOf(5, 10, 15, 30, 60, 120, 240, 480, 720, 0)

        fun textoMantener(min: Int): String = when {
            min <= 0 -> "Indefinido"
            min < 60 -> min.toString() + " min"
            else -> (min / 60).toString() + " h"
        }
        const val TOQUE_MAX_MS = 2000
    }

    private val sp = contexto.getSharedPreferences("optimo_ajustes", Context.MODE_PRIVATE)

    var motor: String
        get() = sp.getString("motor", "ddg") ?: "ddg"
        set(v) {
            sp.edit().putString("motor", v).apply()
        }

    var bloquearAnuncios: Boolean
        get() = sp.getBoolean("anuncios", true)
        set(v) {
            sp.edit().putBoolean("anuncios", v).apply()
        }

    /** Herramientas de desarrollo: inyectar el agente al inicio de cada página (captura completa de consola y red). */
    var devCaptura: Boolean
        get() = sp.getBoolean("dev_captura", false)
        set(v) {
            sp.edit().putBoolean("dev_captura", v).apply()
        }

    var httpsPrimero: Boolean
        get() = sp.getBoolean("https", true)
        set(v) {
            sp.edit().putBoolean("https", v).apply()
        }

    var oscurecerPaginas: Boolean
        get() = sp.getBoolean("oscuro", false)
        set(v) {
            sp.edit().putBoolean("oscuro", v).apply()
        }

    /** Modo claro para todas las webs (experimental, ver [modoPaginas]). */
    private var paginasClaro: Boolean
        get() = sp.getBoolean("paginas_claro", false)
        set(v) {
            sp.edit().putBoolean("paginas_claro", v).apply()
        }

    /** Cómo se muestran las páginas web en general: 0 normal, 1 oscurecer las que no tienen tema oscuro, 2 claro (aunque el sistema esté en oscuro). */
    var modoPaginas: Int
        get() = if (paginasClaro) 2 else if (oscurecerPaginas) 1 else 0
        set(v) {
            paginasClaro = v == 2
            oscurecerPaginas = v == 1
        }

    /** Tamaño del texto de las páginas (%), para todos los sitios salvo los que tengan el suyo. */
    var textoZoom: Int
        get() = sp.getInt("texto_zoom", 100).coerceIn(50, 200)
        set(v) {
            sp.edit().putInt("texto_zoom", v.coerceIn(50, 200)).apply()
        }

    /** Permitir el zoom con los dedos aunque la página lo prohíba. */
    var forzarZoom: Boolean
        get() = sp.getBoolean("forzar_zoom", false)
        set(v) {
            sp.edit().putBoolean("forzar_zoom", v).apply()
        }

    /** Alto contraste en las páginas web. */
    var altoContraste: Boolean
        get() = sp.getBoolean("alto_contraste", false)
        set(v) {
            sp.edit().putBoolean("alto_contraste", v).apply()
        }

    /** Quitar animaciones y transiciones de las páginas. */
    var reducirAnimaciones: Boolean
        get() = sp.getBoolean("reducir_anim", false)
        set(v) {
            sp.edit().putBoolean("reducir_anim", v).apply()
        }

    /** Antes de descargar, mostrar el nombre y el sitio y dejar cambiar el nombre. */
    var descargaConfirmar: Boolean
        get() = sp.getBoolean("descarga_confirmar", false)
        set(v) {
            sp.edit().putBoolean("descarga_confirmar", v).apply()
        }

    /** Descargar solo con Wi-Fi (si no hay, la descarga espera). */
    /** Descargar con el descargador de Optimo (cola, pausar y reanudar, red segura) en vez del gestor de descargas de Android. */
    var descargasPropias: Boolean
        get() = sp.getBoolean("descargas_propias", true)
        set(v) {
            sp.edit().putBoolean("descargas_propias", v).apply()
        }

    var descargaSoloWifi: Boolean
        get() = sp.getBoolean("descarga_wifi", false)
        set(v) {
            sp.edit().putBoolean("descarga_wifi", v).apply()
        }

    /** Anotar las descargas (de pestañas normales) en la lista de Descargas. */
    var descargaRecordar: Boolean
        get() = sp.getBoolean("descarga_recordar", true)
        set(v) {
            sp.edit().putBoolean("descarga_recordar", v).apply()
        }

    /** Accesos rápidos del menú: acciones separadas por comas, en orden. Vacío = los de por defecto. */
    var accesosMenu: String
        get() = sp.getString("menu_rapidos", "") ?: ""
        set(v) {
            sp.edit().putString("menu_rapidos", v).apply()
        }

    /** Qué sale al pulsar el candado: ids separados por comas y en orden (ver [OpcionesCandado]). Vacío = los de por defecto; «-» = ninguno. */
    var candadoOpciones: String
        get() = sp.getString("candado_opciones", "") ?: ""
        set(v) {
            sp.edit().putString("candado_opciones", v.take(400)).apply()
        }

    /** Al abrir o cambiar de pestaña con audio sonando: 0 preguntar, 1 seguir sonando, 2 pausar. */
    var audioPestanas: Int
        get() = sp.getInt("audio_pestanas", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("audio_pestanas", v).apply()
        }

    /** Minutos sin usar una pestaña antes de suspenderla (0 = nunca). Desactivado por defecto. */
    var suspenderMin: Int
        get() = sp.getInt("suspender_min", 0).coerceIn(0, 240)
        set(v) {
            sp.edit().putInt("suspender_min", v).apply()
        }

    /** Ahorro de datos: 0 no, 1 siempre, 2 solo con conexión de datos limitados (móvil). Bloquea las imágenes que vienen de la red. */
    var ahorroDatos: Int
        get() = sp.getInt("ahorro_datos", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("ahorro_datos", v).apply()
        }

    /** Rastreador de enlaces: filtro propio del usuario (extensiones, trozos de dirección o /regex/). */
    var enlacesPropio: String
        get() = (sp.getString("enlaces_propio", "") ?: "").take(300)
        set(v) {
            sp.edit().putString("enlaces_propio", v.take(300)).apply()
        }

    /** Rastreo: saltos desde la página de partida (0 = sin límite; frenan solo los topes). */
    var rastroProf: Int
        get() = sp.getInt("rastro_prof", 2).coerceIn(0, 50)
        set(v) {
            sp.edit().putInt("rastro_prof", v.coerceIn(0, 50)).apply()
        }

    var rastroPaginas: Int
        get() = sp.getInt("rastro_paginas", 200).coerceIn(1, 2000)
        set(v) {
            sp.edit().putInt("rastro_paginas", v.coerceIn(1, 2000)).apply()
        }

    var rastroMin: Int
        get() = sp.getInt("rastro_min", 10).coerceIn(1, 120)
        set(v) {
            sp.edit().putInt("rastro_min", v.coerceIn(1, 120)).apply()
        }

    var rastroPausa: Int
        get() = sp.getInt("rastro_pausa", 600).coerceIn(0, 10000)
        set(v) {
            sp.edit().putInt("rastro_pausa", v.coerceIn(0, 10000)).apply()
        }

    var rastroOtros: Boolean
        get() = sp.getBoolean("rastro_otros", false)
        set(v) {
            sp.edit().putBoolean("rastro_otros", v).apply()
        }

    var rastroCookies: Boolean
        get() = sp.getBoolean("rastro_cookies", false)
        set(v) {
            sp.edit().putBoolean("rastro_cookies", v).apply()
        }

    var rastroRobots: Boolean
        get() = sp.getBoolean("rastro_robots", true)
        set(v) {
            sp.edit().putBoolean("rastro_robots", v).apply()
        }

    /** Rastreo: leer los sitemaps del sitio para encontrar páginas que no se enlazan entre sí. */
    var rastroSitemap: Boolean
        get() = sp.getBoolean("rastro_sitemap", true)
        set(v) {
            sp.edit().putBoolean("rastro_sitemap", v).apply()
        }

    /** Rastreo: buscar también en imágenes (srcset), vídeo, audio, source, feeds y metadatos. */
    var rastroMedios: Boolean
        get() = sp.getBoolean("rastro_medios", true)
        set(v) {
            sp.edit().putBoolean("rastro_medios", v).apply()
        }

    /** Rastreo: rutas que hay que seguir (vacío = todas) y rutas que se evitan; ver [ReglasRuta]. */
    var rastroIncluir: String
        get() = (sp.getString("rastro_incluir", "") ?: "").take(300)
        set(v) {
            sp.edit().putString("rastro_incluir", v.take(300)).apply()
        }

    var rastroExcluir: String
        get() = (sp.getString("rastro_excluir", "") ?: "").take(300)
        set(v) {
            sp.edit().putString("rastro_excluir", v.take(300)).apply()
        }

    /** Rastreo: tamaño mínimo y máximo de los archivos con tamaño conocido, en KB (0 = sin límite). */
    var rastroMinKb: Int
        get() = sp.getInt("rastro_min_kb", 0).coerceIn(0, 4194304)
        set(v) {
            sp.edit().putInt("rastro_min_kb", v.coerceIn(0, 4194304)).apply()
        }

    var rastroMaxKb: Int
        get() = sp.getInt("rastro_max_kb", 0).coerceIn(0, 4194304)
        set(v) {
            sp.edit().putInt("rastro_max_kb", v.coerceIn(0, 4194304)).apply()
        }

    /** Resumen cifrado del rastreo que se puede continuar (ver AlmacenRastreo). */
    var rastroPendienteCifrado: String?
        get() = sp.getString("rastro_pendiente_c", null)
        set(v) {
            if (v == null) sp.edit().remove("rastro_pendiente_c").apply() else sp.edit().putString("rastro_pendiente_c", v).apply()
        }

    /** Perfiles de filtro del rastreador, cifrados (ver PerfilesRastreo). */
    var rastroPerfilesCifrados: String?
        get() = sp.getString("rastro_perfiles_c", null)
        set(v) {
            if (v == null) sp.edit().remove("rastro_perfiles_c").apply() else sp.edit().putString("rastro_perfiles_c", v).apply()
        }

    /** Rastreo: mostrar miniaturas de las imágenes en los resultados (descarga cada una al abrir el grupo). */
    var rastroMiniaturas: Boolean
        get() = sp.getBoolean("rastro_miniaturas", false)
        set(v) {
            sp.edit().putBoolean("rastro_miniaturas", v).apply()
        }

    /** Hasta dónde llega el rastreo: 0 = solo esta página, 1 = esta sección (la carpeta de la dirección), 2 = todo el sitio. */
    var rastroAlcance: Int
        get() = sp.getInt("rastro_alcance", 1).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("rastro_alcance", v.coerceIn(0, 2)).apply()
        }

    /** Rastreador de enlaces: tipos que se buscan, un bit por [TipoEnlace.ordinal]. Por defecto todos menos imágenes, otros archivos y páginas. */
    var enlacesTipos: Int
        get() = sp.getInt("enlaces_tipos", 511)
        set(v) {
            sp.edit().putInt("enlaces_tipos", v and 8191).apply()
        }

    /** Rastreador de enlaces: incluir también archivos que están en otros sitios (magnets, Mega y nubes se muestran siempre). */
    var enlacesOtros: Boolean
        get() = sp.getBoolean("enlaces_otros", false)
        set(v) {
            sp.edit().putBoolean("enlaces_otros", v).apply()
        }

    private fun conjunto(k: String): Set<String> = HashSet(sp.getStringSet(k, emptySet()) ?: emptySet())

    /** ¿Está [host] (o un dominio superior suyo) en el conjunto? Una regla de example.com vale también para m.example.com. */
    private fun enConjunto(k: String, host: String): Boolean {
        val s = conjunto(k)
        if (s.isEmpty()) return false
        var h = claveSitio(host)
        while (h.isNotEmpty()) {
            if (s.contains(h)) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
        }
        return false
    }

    private fun quitarDeConjunto(k: String, host: String) {
        val s = HashSet(conjunto(k))
        var h = claveSitio(host)
        while (h.isNotEmpty()) {
            s.remove(h)
            val i = h.indexOf('.')
            if (i < 0) break
            h = h.substring(i + 1)
        }
        sp.edit().putStringSet(k, s).apply()
    }

    private fun ponerEnConjunto(k: String, host: String) {
        val h = claveSitio(host)
        if (h.isEmpty()) return
        val s = HashSet(conjunto(k))
        if (s.size >= 500) return
        s.add(h)
        sp.edit().putStringSet(k, s).apply()
    }

    /** Sitios que siempre se abren con la versión de escritorio. */
    fun escritorioEn(host: String): Boolean = enConjunto("escritorio_sitios", host)

    fun fijarEscritorioEn(host: String, v: Boolean) {
        quitarDeConjunto("escritorio_sitios", host)
        if (v) ponerEnConjunto("escritorio_sitios", host)
    }

    /**
     * Modo oscuro de páginas en un sitio: 0 según el ajuste general, 1 siempre, 2 nunca, 3 claro (experimental: la web recibe «claro»
     * aunque el sistema esté en oscuro; el WebView de la pestaña se crea con un tema claro).
     */
    fun modoOscuroEn(host: String): Int =
        if (enConjunto("oscuro_claro", host)) 3 else if (enConjunto("oscuro_si", host)) 1 else if (enConjunto("oscuro_no", host)) 2 else 0

    fun fijarModoOscuroEn(host: String, modo: Int) {
        quitarDeConjunto("oscuro_si", host)
        quitarDeConjunto("oscuro_no", host)
        quitarDeConjunto("oscuro_claro", host)
        if (modo == 1) ponerEnConjunto("oscuro_si", host)
        if (modo == 2) ponerEnConjunto("oscuro_no", host)
        if (modo == 3) ponerEnConjunto("oscuro_claro", host)
    }

    // ---------------------------------------------------------------- más ajustes por sitio (por defecto: «según ajustes»)

    /** Largo de la clave más específica del conjunto [k] que cubre [host] (él o un dominio superior); -1 si ninguna. */
    private fun coincidencia(k: String, host: String): Int {
        val s = conjunto(k)
        if (s.isEmpty()) return -1
        var h = claveSitio(host)
        while (h.isNotEmpty()) {
            if (s.contains(h)) return h.length
            val i = h.indexOf('.')
            if (i < 0) return -1
            h = h.substring(i + 1)
        }
        return -1
    }

    /** Ajuste de tres estados guardado en dos conjuntos: 0 según ajustes, 1 el conjunto [si], 2 el conjunto [no]. Manda la regla más específica. */
    private fun triEstadoEn(si: String, no: String, host: String): Int {
        val a = coincidencia(si, host)
        val b = coincidencia(no, host)
        if (a < 0 && b < 0) return 0
        return if (a >= b) 1 else 2
    }

    private fun fijarTriEstadoEn(si: String, no: String, host: String, modo: Int) {
        quitarDeConjunto(si, host)
        quitarDeConjunto(no, host)
        if (modo == 1) ponerEnConjunto(si, host)
        if (modo == 2) ponerEnConjunto(no, host)
    }

    /**
     * Pestañas emergentes y redirecciones en un sitio: -1 según el ajuste general, 0 recomendado, 1 estricto, 2 permitir todas.
     * Si hay reglas de un dominio y de un subdominio suyo, manda la más específica.
     */
    fun emergentesEn(host: String): Int {
        val ok = coincidencia("emergentes_ok", host)
        val est = coincidencia("emergentes_est", host)
        val rec = coincidencia("emergentes_rec", host)
        val mejor = maxOf(ok, maxOf(est, rec))
        if (mejor < 0) return -1
        return if (ok == mejor) 2 else if (est == mejor) 1 else 0
    }

    fun fijarEmergentesEn(host: String, modo: Int) {
        quitarDeConjunto("emergentes_ok", host)
        quitarDeConjunto("emergentes_est", host)
        quitarDeConjunto("emergentes_rec", host)
        when (modo) {
            0 -> ponerEnConjunto("emergentes_rec", host)
            1 -> ponerEnConjunto("emergentes_est", host)
            2 -> ponerEnConjunto("emergentes_ok", host)
        }
    }

    /** Modo de emergentes que vale en [host]: el del sitio o, si no tiene, el general. */
    fun emergentesEfectivo(host: String): Int {
        val m = emergentesEn(host)
        return if (m >= 0) m else emergentes
    }

    /** Cookies de terceros en un sitio: 0 según ajustes, 1 permitir, 2 bloquear. */
    fun cookiesTercerosModoEn(host: String): Int = triEstadoEn("cookies3_si", "cookies3_no", host)

    fun fijarCookiesTercerosEn(host: String, modo: Int) = fijarTriEstadoEn("cookies3_si", "cookies3_no", host, modo)

    /** ¿Se aceptan cookies de terceros en [host]? La regla del sitio manda sobre el ajuste general. */
    fun cookiesTercerosEn(host: String): Boolean = when (cookiesTercerosModoEn(host)) {
        1 -> true
        2 -> false
        else -> cookiesTerceros
    }

    /** Imágenes en un sitio: 0 según el ahorro de datos general, 1 cargar siempre, 2 sin imágenes. */
    fun imagenesEn(host: String): Int = triEstadoEn("imagenes_si", "imagenes_no", host)

    fun fijarImagenesEn(host: String, modo: Int) = fijarTriEstadoEn("imagenes_si", "imagenes_no", host, modo)

    /** Sitios cuyas pestañas no se suspenden por inactividad. */
    fun noSuspenderEn(host: String): Boolean = enConjunto("no_suspender", host)

    fun fijarNoSuspenderEn(host: String, v: Boolean) {
        quitarDeConjunto("no_suspender", host)
        if (v) ponerEnConjunto("no_suspender", host)
    }

    /** Sitios cuyas pestañas siguen activas con la pantalla bloqueada o al cambiar de pestaña (ver ServicioPestanasActivas). */
    fun mantenerActivoEn(host: String): Boolean = enConjunto("mantener_activo", host)

    fun fijarMantenerActivoEn(host: String, v: Boolean) {
        quitarDeConjunto("mantener_activo", host)
        if (v) ponerEnConjunto("mantener_activo", host)
    }

    /** Tamaño del texto propio de un sitio (%), o 0 si usa el general. Vale también para sus subdominios. */
    fun textoZoomEn(host: String): Int {
        val s = conjunto("texto_zoom_sitios")
        if (s.isEmpty()) return 0
        var h = claveSitio(host)
        while (h.isNotEmpty()) {
            for (e in s) {
                if (e.startsWith(h + "|")) return (e.substringAfter('|').toIntOrNull() ?: 0).coerceIn(0, 200)
            }
            val i = h.indexOf('.')
            if (i < 0) break
            h = h.substring(i + 1)
        }
        return 0
    }

    /** Tamaño del texto que se aplica en [host]: el del sitio o, si no tiene, el general. */
    fun textoZoomEfectivo(host: String): Int {
        val z = textoZoomEn(host)
        return if (z > 0) z else textoZoom
    }

    /** Fija el tamaño del texto de un sitio ([v] = 0 lo quita y vuelve al general). */
    fun fijarTextoZoomEn(host: String, v: Int) {
        val h = claveSitio(host)
        if (h.isEmpty()) return
        val s = HashSet(conjunto("texto_zoom_sitios"))
        s.removeAll { it.startsWith(h + "|") }
        if (v > 0 && s.size < 500) s.add(h + "|" + v.coerceIn(50, 200))
        sp.edit().putStringSet("texto_zoom_sitios", s).apply()
    }

    private fun sitiosConTextoZoom(): List<String> = conjunto("texto_zoom_sitios").map { it.substringBefore('|') }

    private val CLAVES_SITIO = listOf(
        "escritorio_sitios", "oscuro_si", "oscuro_no", "oscuro_claro", "emergentes_ok", "emergentes_est", "emergentes_rec",
        "cookies3_si", "cookies3_no", "imagenes_si", "imagenes_no", "no_suspender"
    )

    /** Sitios con algún ajuste propio (clave exacta guardada), ordenados. */
    fun sitiosConAjustes(): List<String> {
        val r = HashSet<String>()
        for (k in CLAVES_SITIO) r.addAll(conjunto(k))
        r.addAll(pausados().keys)
        r.addAll(sitiosConTecnicas())
        r.addAll(sitiosConTextoZoom())
        return r.sorted()
    }

    /** Qué tiene personalizado el sitio [h] (clave exacta). */
    fun resumenSitio(h: String): List<String> {
        val l = ArrayList<String>()
        fun en(k: String): Boolean = conjunto(k).contains(h)
        if (en("escritorio_sitios")) l.add("Versión de escritorio")
        if (en("oscuro_si")) l.add("Modo oscuro: siempre")
        if (en("oscuro_no")) l.add("Modo oscuro: nunca")
        if (en("oscuro_claro")) l.add("Modo oscuro: claro")
        if (en("emergentes_rec")) l.add("Emergentes: recomendado")
        if (en("emergentes_est")) l.add("Emergentes: estricto")
        if (en("emergentes_ok")) l.add("Emergentes: permitir todas")
        if (en("cookies3_si")) l.add("Cookies de terceros: permitir")
        if (en("cookies3_no")) l.add("Cookies de terceros: bloquear")
        if (en("imagenes_si")) l.add("Imágenes: cargar siempre")
        if (en("imagenes_no")) l.add("Imágenes: sin imágenes")
        if (en("no_suspender")) l.add("No se suspende por inactividad")
        if (pausados()[h].let { it != null && (it == 0L || it > System.currentTimeMillis()) }) l.add("Bloqueo de anuncios pausado")
        if (tecnicasPersonalizadas(h) > 0) l.add("Técnicas de bloqueo propias: " + tecnicasPersonalizadas(h))
        if (sitiosConTextoZoom().contains(h)) l.add("Tamaño del texto: " + textoZoomEn(h) + " %")
        return l
    }

    /** Quita todos los ajustes propios del sitio [h] (clave exacta). No toca permisos, reglas ni CSS. */
    fun restablecerSitio(h: String) {
        val ed = sp.edit()
        for (k in CLAVES_SITIO) {
            val s = HashSet(conjunto(k))
            if (s.remove(h)) ed.putStringSet(k, s)
        }
        ed.apply()
        fijarTextoZoomEn(h, 0)
        pausarBloqueoEn(h, false)
        quitarTecnicasDe(h)
    }

    // ---------------------------------------------------------------- compartir los ajustes de un solo sitio

    /** Grupos de claves que se excluyen entre sí en un sitio (solo una de cada grupo puede estar puesta). */
    private val GRUPOS_SITIO = listOf(
        listOf("escritorio_sitios"), listOf("oscuro_si", "oscuro_no", "oscuro_claro"), listOf("emergentes_ok", "emergentes_est", "emergentes_rec"),
        listOf("cookies3_si", "cookies3_no"), listOf("imagenes_si", "imagenes_no"), listOf("no_suspender")
    )

    /**
     * Ajustes propios del sitio [host] (clave exacta) para compartirlos: escritorio, oscuro, emergentes, cookies de terceros, imágenes,
     * suspensión, tamaño del texto y técnicas de bloqueo. La pausa del bloqueo no entra (caduca).
     */
    fun exportarSitioJson(host: String): org.json.JSONObject {
        val h = claveSitio(host)
        val o = org.json.JSONObject()
        val claves = org.json.JSONArray()
        for (k in CLAVES_SITIO) if (conjunto(k).contains(h)) claves.put(k)
        o.put("claves", claves)
        val z = conjunto("texto_zoom_sitios").firstOrNull { it.startsWith("$h|") }?.substringAfter('|')?.toIntOrNull()
        if (z != null) o.put("texto_zoom", z.coerceIn(50, 200))
        val t = org.json.JSONArray()
        for (e in entradasTecnicas()) {
            val p = e.split('|')
            if (p.size == 3 && p[0] == h) t.put(org.json.JSONArray().put(p[1]).put(if (p[2] == "1") 1 else 0))
        }
        o.put("tecnicas", t)
        return o
    }

    /** Cuántos ajustes trae [j] (el objeto «ajustes» de un archivo de sitio), sin aplicarlos. */
    fun contarSitioJson(j: org.json.JSONObject): Int {
        var n = 0
        val pedidas = clavesSitioDe(j)
        for (g in GRUPOS_SITIO) if (g.any { pedidas.contains(it) }) n++
        if (j.has("texto_zoom")) n++
        n += tecnicasSitioDe(j).size
        return n
    }

    private fun clavesSitioDe(j: org.json.JSONObject): Set<String> {
        val r = HashSet<String>()
        val a = j.optJSONArray("claves") ?: return r
        for (i in 0 until minOf(a.length(), 30)) {
            val k = a.optString(i)
            if (CLAVES_SITIO.contains(k)) r.add(k)
        }
        return r
    }

    private fun tecnicasSitioDe(j: org.json.JSONObject): List<Pair<String, Int>> {
        val r = ArrayList<Pair<String, Int>>()
        val a = j.optJSONArray("tecnicas") ?: return r
        val validas = MotorAnuncios.TECNICAS.map { it.id }
        for (i in 0 until minOf(a.length(), 50)) {
            val x = a.optJSONArray(i) ?: continue
            val id = x.optString(0)
            val v = x.optInt(1, -1)
            if (validas.contains(id) && (v == 0 || v == 1)) r.add(Pair(id, v))
        }
        return r
    }

    /**
     * Aplica al sitio [host] los ajustes de [j]. No pisa lo que el sitio ya tenga propio: de cada grupo (oscuro, emergentes…), del tamaño
     * del texto y de cada técnica solo se pone lo que aún no está decidido en este móvil. Devuelve cuántos se aplicaron.
     */
    fun importarSitioJson(host: String, j: org.json.JSONObject): Int {
        val h = claveSitio(host)
        if (h.isEmpty()) return 0
        var n = 0
        val pedidas = clavesSitioDe(j)
        for (g in GRUPOS_SITIO) {
            val nueva = g.firstOrNull { pedidas.contains(it) } ?: continue
            if (g.any { conjunto(it).contains(h) }) continue
            ponerEnConjunto(nueva, h)
            if (conjunto(nueva).contains(h)) n++
        }
        if (j.has("texto_zoom") && !sitiosConTextoZoom().contains(h)) {
            fijarTextoZoomEn(h, j.optInt("texto_zoom").coerceIn(50, 200))
            n++
        }
        for ((id, v) in tecnicasSitioDe(j)) {
            if (tecnicaSitio(id, h) == -1) {
                fijarTecnicaSitio(id, h, v)
                n++
            }
        }
        return n
    }

    /** Qué borrar al cerrar Optimo (suma de bits): 1 cookies y datos de sitios, 2 historial, 4 caché. */
    var borrarAlSalir: Int
        get() = sp.getInt("borrar_al_salir", 0).coerceIn(0, 7)
        set(v) {
            sp.edit().putInt("borrar_al_salir", v).apply()
        }

    /** Marca: Optimo dejó de estar en pantalla y aún no se ha hecho la limpieza. Si el proceso muere, se hace al volver a abrir. */
    var salidaPendiente: Boolean
        get() = sp.getBoolean("salida_pendiente", false)
        set(v) {
            sp.edit().putBoolean("salida_pendiente", v).apply()
        }

    /**
     * Ajustes que entran en la copia de seguridad, con su tipo (b booleano, i entero, s texto, ss lista de textos). Lista cerrada a propósito:
     * una copia manipulada no puede escribir otras claves ni de otro tipo. Quedan fuera los permisos de sitios, las apps elegidas
     * para multimedia/magnets (dependen del móvil) y «borrar al salir» (se decide en cada dispositivo).
     */
    private val tiposCopia: Map<String, String> = mapOf(
        "anuncios" to "b", "paginas_claro" to "b", "cookies3" to "b", "dev_captura" to "b", "guardar_historial" to "b", "guardar_sesion" to "b",
        "enlaces_otros" to "b", "enlaces_tipos" to "i", "rastro_otros" to "b", "rastro_cookies" to "b", "rastro_robots" to "b",
        "rastro_prof" to "i", "rastro_alcance" to "i", "rastro_sitemap" to "b", "rastro_medios" to "b", "rastro_miniaturas" to "b", "rastro_incluir" to "s", "rastro_excluir" to "s", "rastro_min_kb" to "i", "rastro_max_kb" to "i", "rastro_paginas" to "i", "rastro_min" to "i", "rastro_pausa" to "i", "https" to "b", "inicio_accesos" to "b", "inicio_buscador" to "b", "inicio_cuadrados" to "b", "inicio_enlace" to "b",
        "listas_wifi" to "b", "oscuro" to "b", "pip" to "b", "redirecciones" to "b", "segundo_plano" to "b",
        "ahorro_datos" to "i", "audio_pestanas" to "i", "emergentes" to "i", "inicio_max" to "i", "historial_dias" to "i", "arranque" to "i", "inicio_origen" to "i", "lectura_inter" to "i",
        "lectura_tam" to "i", "magnet_modo" to "i", "medio_modo" to "i", "suspender_min" to "i", "voz_tono" to "i", "voz_velocidad" to "i",
        "inicio_c_acento" to "s", "inicio_c_fondo" to "s", "inicio_c_sup" to "s", "inicio_c_texto" to "s", "inicio_propios" to "s",
        "inicio_subtitulo" to "s", "inicio_tema" to "s", "inicio_titulo" to "s", "lectura_fuente" to "s", "lectura_tema" to "s",
        "enlaces_propio" to "s", "listas_propias" to "s", "motor" to "s",
        "bloqueo_pausado" to "ss", "tecnicas_sitio" to "ss", "emergentes_ok" to "ss", "listas_activas" to "ss",
        "escritorio_sitios" to "ss", "oscuro_si" to "ss", "oscuro_no" to "ss", "oscuro_claro" to "ss",
        "emergentes_est" to "ss", "emergentes_rec" to "ss", "cookies3_si" to "ss", "cookies3_no" to "ss",
        "imagenes_si" to "ss", "imagenes_no" to "ss", "no_suspender" to "ss", "mantener_activo" to "ss",
        "conservar_sitios" to "ss", "html_local_modo" to "i", "html_descargas" to "b", "texto_zoom" to "i", "forzar_zoom" to "b", "alto_contraste" to "b", "reducir_anim" to "b", "menu_rapidos" to "s", "descarga_confirmar" to "b", "descarga_wifi" to "b", "descarga_recordar" to "b", "texto_zoom_sitios" to "ss",
        "pwa_aviso" to "i", "pwa_rechazados" to "ss", "inicio_apps" to "i", "pwa_borrar_todo" to "b", "visor_archivos" to "b", "exportar_sin_scripts" to "b", "menu_buscador" to "b", "red_local_bloq" to "b", "rechazar_rutas_propias" to "b", "anon_huella" to "i", "anon_limpiar" to "b", "anon_region" to "s", "anon_tor_auto" to "b"
    )

    fun exportarJson(): org.json.JSONObject {
        val arr = org.json.JSONArray()
        val todo = sp.all
        for ((k, t) in tiposCopia) {
            val v = todo[k] ?: continue
            val e = org.json.JSONObject().put("k", k).put("t", t)
            if (t == "b" && v is Boolean) e.put("v", v)
            else if (t == "i" && v is Int) e.put("v", v)
            else if (t == "s" && v is String) e.put("v", v)
            else if (t == "ss" && v is Set<*>) {
                val a = org.json.JSONArray()
                for (x in v) if (x is String) a.put(x)
                e.put("v", a)
            } else continue
            arr.put(e)
        }
        return org.json.JSONObject().put("valores", arr)
    }

    /** Aplica los ajustes de una copia (solo claves y tipos de [tiposCopia]). Devuelve cuántos se aplicaron. */
    fun importarJson(j: org.json.JSONObject): Int {
        val arr = j.optJSONArray("valores") ?: return 0
        val ed = sp.edit()
        var n = 0
        for (i in 0 until minOf(arr.length(), 200)) {
            val e = arr.optJSONObject(i) ?: continue
            val k = e.optString("k")
            val t = tiposCopia[k] ?: continue
            if (e.optString("t") != t || !e.has("v")) continue
            if (t == "b") {
                ed.putBoolean(k, e.optBoolean("v"))
                n++
            } else if (t == "i") {
                ed.putInt(k, e.optInt("v"))
                n++
            } else if (t == "s") {
                val s = e.optString("v")
                if (s.length <= 50000) {
                    ed.putString(k, s)
                    n++
                }
            } else if (t == "ss") {
                val a = e.optJSONArray("v") ?: continue
                val s = HashSet<String>()
                for (x in 0 until minOf(a.length(), 1000)) {
                    val c = a.optString(x)
                    if (c.length <= 2000) s.add(c)
                }
                ed.putStringSet(k, s)
                n++
            }
        }
        ed.apply()
        return n
    }

    /** Seguir reproduciendo con la pantalla bloqueada o en segundo plano (servicio + script de visibilidad). */
    var segundoPlano: Boolean
        get() = sp.getBoolean("segundo_plano", true)
        set(v) {
            sp.edit().putBoolean("segundo_plano", v).apply()
        }

    /** Imagen en imagen al salir de la app con un vídeo a pantalla completa. */
    var pip: Boolean
        get() = sp.getBoolean("pip", true)
        set(v) {
            sp.edit().putBoolean("pip", v).apply()
        }

    /** Ya se pidió una vez el permiso de notificaciones (Android 13+) para los controles de segundo plano. */
    var notifPedido: Boolean
        get() = sp.getBoolean("notif_pedido", false)
        set(v) {
            sp.edit().putBoolean("notif_pedido", v).apply()
        }

    /** Técnicas contra anuncios (ver MotorAnuncios.TECNICAS): todas activas por defecto. */
    fun tecnica(id: String): Boolean = sp.getBoolean("ads_$id", true)

    fun ponerTecnica(id: String, valor: Boolean) {
        sp.edit().putBoolean("ads_$id", valor).apply()
    }

    // ---- listas de bloqueo (ver Listas.kt)
    var soloWifi: Boolean
        get() = sp.getBoolean("listas_wifi", true)
        set(v) {
            sp.edit().putBoolean("listas_wifi", v).apply()
        }

    var ultimaActualizacion: Long
        get() = sp.getLong("listas_ultima", 0L)
        set(v) {
            sp.edit().putLong("listas_ultima", v).apply()
        }

    fun listasActivas(): Set<String> {
        val g = sp.getStringSet("listas_activas", null) ?: return ListasManager.POR_DEFECTO
        return HashSet(g)
    }

    fun ponerListasActivas(v: Set<String>) {
        sp.edit().putStringSet("listas_activas", HashSet(v)).apply()
    }

    fun propias(): List<ListaDef> {
        val texto = sp.getString("listas_propias", "") ?: ""
        val res = ArrayList<ListaDef>()
        for (linea in texto.split('\n')) {
            val partes = linea.split('\t')
            if (partes.size == 3) res.add(ListaDef(partes[0], partes[1], "propia", partes[2], true))
        }
        return res
    }

    /** Añade una lista propia (solo https) y la activa. Devuelve null si la URL no es válida. */
    fun agregarPropia(urlCruda: String): ListaDef? {
        val url = urlCruda.trim()
        if (!url.startsWith("https://") || url.length < 12 || url.contains('\t') || url.contains('\n')) return null
        val host = try { android.net.Uri.parse(url).host } catch (e: Exception) { null } ?: return null
        val id = "p" + Integer.toHexString(url.hashCode())
        val lista = ListaDef(id, host, "propia", url, true)
        guardarPropias(propias().filter { it.id != id } + lista)
        val activas = HashSet(listasActivas())
        activas.add(id)
        ponerListasActivas(activas)
        return lista
    }

    fun quitarPropia(id: String) {
        guardarPropias(propias().filter { it.id != id })
        val activas = HashSet(listasActivas())
        activas.remove(id)
        ponerListasActivas(activas)
    }

    private fun guardarPropias(lista: List<ListaDef>) {
        sp.edit().putString("listas_propias", lista.joinToString("\n") { it.id + "\t" + it.nombre + "\t" + it.url }).apply()
    }

    fun etag(id: String): String? = sp.getString("etag_$id", null)

    fun modificado(id: String): String? = sp.getString("mod_$id", null)

    fun setCabecerasCache(id: String, etag: String?, modificado: String?) {
        sp.edit().putString("etag_$id", etag).putString("mod_$id", modificado).apply()
    }

    var cookiesTerceros: Boolean
        get() = sp.getBoolean("cookies3", false)
        set(v) {
            sp.edit().putBoolean("cookies3", v).apply()
        }

    // ---------------------------------------------------------------- pantalla de inicio editable (Paginas.inicio)

    /** Tema de colores: id de Paginas.TEMAS_INICIO ("auto" sigue al sistema; "personalizado" usa los cuatro colores de abajo). */
    var inicioTema: String
        get() = sp.getString("inicio_tema", "auto") ?: "auto"
        set(v) {
            sp.edit().putString("inicio_tema", v).apply()
        }

    var inicioColorFondo: String
        get() = Paginas.normalizarHex(sp.getString("inicio_c_fondo", "") ?: "") ?: "#121418"
        set(v) {
            sp.edit().putString("inicio_c_fondo", v).apply()
        }

    var inicioColorTexto: String
        get() = Paginas.normalizarHex(sp.getString("inicio_c_texto", "") ?: "") ?: "#E8EAED"
        set(v) {
            sp.edit().putString("inicio_c_texto", v).apply()
        }

    var inicioColorAcento: String
        get() = Paginas.normalizarHex(sp.getString("inicio_c_acento", "") ?: "") ?: "#00BFA5"
        set(v) {
            sp.edit().putString("inicio_c_acento", v).apply()
        }

    var inicioColorSuperficie: String
        get() = Paginas.normalizarHex(sp.getString("inicio_c_sup", "") ?: "") ?: "#1E2229"
        set(v) {
            sp.edit().putString("inicio_c_sup", v).apply()
        }

    var inicioTitulo: String
        get() = sp.getString("inicio_titulo", "Optimo") ?: "Optimo"
        set(v) {
            sp.edit().putString("inicio_titulo", v).apply()
        }

    var inicioSubtitulo: String
        get() = sp.getString("inicio_subtitulo", "Navega rápido y con control.") ?: ""
        set(v) {
            sp.edit().putString("inicio_subtitulo", v).apply()
        }

    var inicioBuscador: Boolean
        get() = sp.getBoolean("inicio_buscador", true)
        set(v) {
            sp.edit().putBoolean("inicio_buscador", v).apply()
        }

    /** Mostrar la rejilla de accesos directos (con false desaparecen los marcadores de la pantalla de inicio). */
    var inicioAccesos: Boolean
        get() = sp.getBoolean("inicio_accesos", true)
        set(v) {
            sp.edit().putBoolean("inicio_accesos", v).apply()
        }

    /** De dónde salen los accesos: 0 marcadores recientes, 1 lista propia, 2 los predeterminados. */
    var inicioOrigen: Int
        get() = sp.getInt("inicio_origen", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("inicio_origen", v).apply()
        }

    /** Aplicaciones instaladas en la pantalla de inicio: 0 aparte (sección propia), 1 junto a los marcadores, 2 no mostrarlas. */
    var inicioApps: Int
        get() = sp.getInt("inicio_apps", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("inicio_apps", v.coerceIn(0, 2)).apply()
        }

    /** Aviso de que una web se puede instalar como aplicación: 0 solo si es PWA (cartel + icono), 1 solo el icono, 2 no avisar nunca. */
    var pwaAviso: Int
        get() = sp.getInt("pwa_aviso", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("pwa_aviso", v.coerceIn(0, 2)).apply()
        }

    /** PDFs y textos de la web se abren en una pestaña con el visor nativo (VisorArchivos) en vez de descargarse. */
    var visorArchivos: Boolean
        get() = sp.getBoolean("visor_archivos", true)
        set(v) {
            sp.edit().putBoolean("visor_archivos", v).apply()
        }

    /** «Guardar página como…»: la copia no lleva los scripts de la web. */
    var exportarSinScripts: Boolean
        get() = sp.getBoolean("exportar_sin_scripts", true)
        set(v) {
            sp.edit().putBoolean("exportar_sin_scripts", v).apply()
        }

    /** «Borrar todo» (Privacidad) también vacía los datos de las aplicaciones instaladas (cada una tiene su perfil de WebView). */
    /** Buscador global arriba del menú (Aspecto › Menú). */
    var menuBuscador: Boolean
        get() = sp.getBoolean("menu_buscador", true)
        set(v) {
            sp.edit().putBoolean("menu_buscador", v).apply()
        }

    /** Mostrar el aviso «Toque automático» cada vez que Optimo toca un elemento por una regla. */
    var toqueAviso: Boolean
        get() = sp.getBoolean("toque_aviso", true)
        set(v) {
            sp.edit().putBoolean("toque_aviso", v).apply()
        }

    /** Cómo se entera el toque automático de que apareció su elemento: 0 = aviso de la página, 1 = consulta periódica, 2 = ambos (por defecto). */
    var toqueMetodo: Int
        get() = sp.getInt("toque_metodo", 2).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("toque_metodo", v.coerceIn(0, 2)).apply()
        }

    /** Posición en [Ajustes.MANTENER_MIN]: cuánto tiempo se mantienen activas las pestañas tras salir de Optimo (por defecto 2 h). */
    var mantenerIdx: Int
        get() = sp.getInt("mantener_idx", 5).coerceIn(0, Ajustes.MANTENER_MIN.size - 1)
        set(v) {
            sp.edit().putInt("mantener_idx", v.coerceIn(0, Ajustes.MANTENER_MIN.size - 1)).apply()
        }

    /** Límite en milisegundos de «Mantener activa» tras salir de la app; 0 = sin límite. */
    fun mantenerLimiteMs(): Long = Ajustes.MANTENER_MIN[mantenerIdx] * 60_000L

    /** Cada cuántos milisegundos mira el toque automático si ha aparecido su elemento (menos = antes, algo más de batería en sitios con reglas). */
    var toquePeriodoMs: Int
        get() = sp.getInt("toque_periodo_ms", 250).coerceIn(Ajustes.TOQUE_MIN_MS, Ajustes.TOQUE_MAX_MS)
        set(v) {
            sp.edit().putInt("toque_periodo_ms", v.coerceIn(Ajustes.TOQUE_MIN_MS, Ajustes.TOQUE_MAX_MS)).apply()
        }

    /** Las webs de internet no pueden pedir nada a tu red local (router, NAS, localhost) desde dentro de la página. */
    var bloquearRedLocal: Boolean
        get() = sp.getBoolean("red_local_bloq", true)
        set(v) {
            sp.edit().putBoolean("red_local_bloq", v).apply()
        }

    /** Anonimato: huella digital del navegador. 0 = desactivado, 1 = estándar, 2 = estricto (ver [Anonimato]). */
    var anonHuella: Int
        get() = sp.getInt("anon_huella", 1).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("anon_huella", v.coerceIn(0, 2)).apply()
        }

    /** Quitar de los enlaces los parámetros de seguimiento (utm_*, fbclid, gclid…). */
    var anonLimpiarUrl: Boolean
        get() = sp.getBoolean("anon_limpiar", true)
        set(v) {
            sp.edit().putBoolean("anon_limpiar", v).apply()
        }

    /** Proxy por el que sale todo el tráfico (WebView y red propia); vacío = conexión directa. No entra en la copia de seguridad. */
    var anonProxy: String
        get() = sp.getString("anon_proxy", "") ?: ""
        set(v) {
            sp.edit().putString("anon_proxy", v.trim()).apply()
        }

    /** Zona horaria e idioma anunciados, «zona|idioma» (p. ej. «Europe/Berlin|de-DE»); vacío = los reales. */
    var anonRegion: String
        get() = sp.getString("anon_region", "") ?: ""
        set(v) {
            sp.edit().putString("anon_region", v.trim().take(80)).apply()
        }

    /** Con Tor elegido, Optimo conecta OptimoTor al empezar y la desconecta al dejar de usar Tor o al cerrarse. */
    var anonTorAuto: Boolean
        get() = sp.getBoolean("anon_tor_auto", true)
        set(v) {
            sp.edit().putBoolean("anon_tor_auto", v).apply()
        }

    /** Con proxy, permitir pestañas privadas aunque no se confirme que su perfil aislado también use el proxy. No entra en la copia. */
    var anonPrivadasProxy: Boolean
        get() = sp.getBoolean("anon_privadas_proxy", false)
        set(v) {
            sp.edit().putBoolean("anon_privadas_proxy", v).apply()
        }

    /** Rechazar los .html que otra app abra con una ruta file:// a los datos privados de Optimo. Desactivado: se abre como siempre. */
    var rechazarRutasPropias: Boolean
        get() = sp.getBoolean("rechazar_rutas_propias", false)
        set(v) {
            sp.edit().putBoolean("rechazar_rutas_propias", v).apply()
        }

    var pwaBorrarConTodo: Boolean
        get() = sp.getBoolean("pwa_borrar_todo", true)
        set(v) {
            sp.edit().putBoolean("pwa_borrar_todo", v).apply()
        }

    /** Sitios a los que se dijo «No volver a preguntar» (se revierte desde Menú › Página o General › Aplicaciones instaladas). */
    fun pwaRechazado(host: String): Boolean = conjunto("pwa_rechazados").contains(claveSitio(host))

    fun fijarPwaRechazado(host: String, rechazado: Boolean) {
        val h = claveSitio(host)
        if (h.isEmpty()) return
        val s = HashSet(conjunto("pwa_rechazados"))
        if (rechazado) { if (s.size < 300) s.add(h) } else s.remove(h)
        sp.edit().putStringSet("pwa_rechazados", s).apply()
    }

    fun pwaRechazados(): List<String> = conjunto("pwa_rechazados").sorted()

    var inicioMaxAccesos: Int
        get() = sp.getInt("inicio_max", 8).coerceIn(4, 12)
        set(v) {
            sp.edit().putInt("inicio_max", v).apply()
        }

    /** Forma de los iconos: false círculo, true cuadrado redondeado. */
    var inicioCuadrados: Boolean
        get() = sp.getBoolean("inicio_cuadrados", false)
        set(v) {
            sp.edit().putBoolean("inicio_cuadrados", v).apply()
        }

    /** Enlace «⚙ Personalizar esta pantalla» al pie de la página de inicio. */
    var inicioEnlacePersonalizar: Boolean
        get() = sp.getBoolean("inicio_enlace", true)
        set(v) {
            sp.edit().putBoolean("inicio_enlace", v).apply()
        }

    /** Icono de escudo al pie de la pantalla de inicio (abre el centro de protección). */
    var inicioEscudo: Boolean
        get() = sp.getBoolean("inicio_escudo", true)
        set(v) {
            sp.edit().putBoolean("inicio_escudo", v).apply()
        }

    /** Accesos propios: (nombre, url). Se guardan en una cadena con tabuladores y saltos de línea. */
    fun accesosPropios(): List<Pair<String, String>> {
        val texto = sp.getString("inicio_propios", "") ?: ""
        val res = ArrayList<Pair<String, String>>()
        for (linea in texto.split('\n')) {
            val partes = linea.split('\t')
            if (partes.size == 2 && partes[1].isNotEmpty()) res.add(Pair(partes[0], partes[1]))
        }
        return res
    }

    fun guardarAccesosPropios(lista: List<Pair<String, String>>) {
        val limpio = lista.filter { !it.second.contains('\t') && !it.second.contains('\n') }
        sp.edit().putString(
            "inicio_propios",
            limpio.joinToString("\n") { it.first.replace('\t', ' ').replace('\n', ' ') + "\t" + it.second }
        ).apply()
    }

    /** Vuelve la pantalla de inicio a su aspecto original (no toca los accesos propios). */
    fun restablecerInicio() {
        sp.edit()
            .remove("inicio_tema").remove("inicio_c_fondo").remove("inicio_c_texto").remove("inicio_c_acento")
            .remove("inicio_c_sup").remove("inicio_titulo").remove("inicio_subtitulo").remove("inicio_buscador")
            .remove("inicio_accesos").remove("inicio_origen").remove("inicio_max").remove("inicio_cuadrados")
            .remove("inicio_enlace").remove("inicio_escudo").remove("inicio_apps")
            .apply()
    }

    // ---------------------------------------------------------------- ventanas emergentes y redirecciones

    /**
     * Pestañas que abre una página por su cuenta: 0 bloquear las de anuncios (cierra las de dominios de las listas y limita a una
     * por toque y cada pocos segundos), 1 estricto (solo si tocas un enlace y la pestaña va a ese mismo sitio), 2 permitir todas.
     */
    var emergentes: Int
        get() = sp.getInt("emergentes", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("emergentes", v).apply()
        }

    /** Bloquear que la página te lleve sola a otro sitio (sin tocar nada) o a un dominio de anuncios. */
    var bloquearRedirecciones: Boolean
        get() = sp.getBoolean("redirecciones", true)
        set(v) {
            sp.edit().putBoolean("redirecciones", v).apply()
        }

    fun emergentesPermitidos(): Set<String> = HashSet(sp.getStringSet("emergentes_ok", emptySet()) ?: emptySet())

    /** ¿Este sitio (o un dominio padre suyo) tiene permiso para abrir emergentes y redirigir? */
    fun emergentesPermitidosEn(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        if (h.isEmpty()) return false
        return emergentesPermitidos().any { h == it || h.endsWith("." + it) }
    }

    fun permitirEmergentes(host: String, permitir: Boolean) {
        val h = host.lowercase().removePrefix("www.")
        if (h.isEmpty()) return
        val s = HashSet(emergentesPermitidos())
        if (permitir) s.add(h) else s.removeAll { h == it || h.endsWith("." + it) }
        sp.edit().putStringSet("emergentes_ok", s).apply()
    }

    // ---------------------------------------------------------------- enlaces multimedia y magnets

    /**
     * Qué hacer con un enlace o descarga de vídeo, audio o torrent:
     * 0 preguntar cada vez, 1 en el navegador (como antes: se abre o descarga en Optimo), 2 siempre en otra app ([appMedio]).
     */
    var modoMedio: Int
        get() = sp.getInt("medio_modo", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("medio_modo", v).apply()
        }

    /** Paquete de la app elegida para el modo 2 (por defecto Optimo Play). */
    var appMedio: String
        get() = sp.getString("medio_app", ReproductorExterno.PAQUETE) ?: ReproductorExterno.PAQUETE
        set(v) {
            sp.edit().putString("medio_app", v).apply()
        }

    /** Lo mismo para enlaces magnet: 0 preguntar, 1 automático (Optimo Play si está instalada; si no, el selector del sistema), 2 siempre en [appMagnet]. */
    var modoMagnet: Int
        get() = sp.getInt("magnet_modo", 0).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("magnet_modo", v).apply()
        }

    var appMagnet: String
        get() = sp.getString("magnet_app", ReproductorExterno.PAQUETE) ?: ReproductorExterno.PAQUETE
        set(v) {
            sp.edit().putString("magnet_app", v).apply()
        }

    /** DevTools en modo sencillo (Resumen, Errores y Red) o profesional (todas las pestañas). */
    var devSencillo: Boolean
        get() = sp.getBoolean("dev_sencillo", false)
        set(v) {
            sp.edit().putBoolean("dev_sencillo", v).apply()
        }

    /** Alto del panel de desarrollo como fracción (0–1) del espacio que comparte con la página; uno por modo (sencillo y profesional). */
    var devAlto: Float
        get() = sp.getFloat(if (devSencillo) "dev_alto_sencillo" else "dev_alto", 0.5f)
        set(v) {
            sp.edit().putFloat(if (devSencillo) "dev_alto_sencillo" else "dev_alto", v).apply()
        }

    // ---------------------------------------------------------------- bloqueo de anuncios pausado por sitio

    /** Sitio → cuándo caduca la pausa (ms; 0 = hasta que se reanude a mano). */
    @Volatile
    private var pausadosCache: Map<String, Long>? = null

    private fun normalizarSitio(host: String): String = host.trim().lowercase().removePrefix("www.")

    private fun pausados(): Map<String, Long> {
        var c = pausadosCache
        if (c == null) {
            val m = HashMap<String, Long>()
            for (e in sp.getStringSet("bloqueo_pausado", emptySet()) ?: emptySet()) {
                val h = e.substringBefore('|')
                if (h.isEmpty()) continue
                val cad = if (e.contains('|')) (e.substringAfter('|').toLongOrNull() ?: 0L) else 0L
                val previo = m[h]
                if (previo == null || cad == 0L) m[h] = cad else if (previo != 0L) m[h] = maxOf(previo, cad)
            }
            c = m
            pausadosCache = m
        }
        return c
    }

    private fun guardarPausados(m: Map<String, Long>) {
        val s = HashSet<String>()
        for ((h, cad) in m) s.add(if (cad == 0L) h else h + "|" + cad)
        sp.edit().putStringSet("bloqueo_pausado", s).apply()
        pausadosCache = HashMap(m)
    }

    /** ¿Está pausado el bloqueo de anuncios en [host]? Vale también para sus subdominios; las pausas caducadas no cuentan. */
    fun bloqueoPausadoEn(host: String): Boolean {
        val h = normalizarSitio(host)
        if (h.isEmpty()) return false
        val p = pausados()
        if (p.isEmpty()) return false
        val ahora = System.currentTimeMillis()
        for ((k, cad) in p) {
            if ((cad == 0L || cad > ahora) && (h == k || h.endsWith("." + k))) return true
        }
        return false
    }

    /** Pausa el bloqueo hasta que se reanude a mano ([pausar] = true) o lo reanuda. */
    fun pausarBloqueoEn(host: String, pausar: Boolean) {
        val h = normalizarSitio(host)
        if (h.isEmpty()) return
        val m = HashMap(pausados())
        if (pausar) m[h] = 0L else m.remove(h)
        guardarPausados(m)
    }

    /** Pausa el bloqueo en [host] hasta la hora [caducaMs] (ms desde 1970). */
    fun pausarBloqueoHasta(host: String, caducaMs: Long) {
        val h = normalizarSitio(host)
        if (h.isEmpty()) return
        val m = HashMap(pausados())
        m[h] = caducaMs
        guardarPausados(m)
    }

    /** Sitios con el bloqueo pausado ahora (sin las pausas caducadas). */
    fun sitiosPausados(): List<String> {
        val ahora = System.currentTimeMillis()
        return pausados().filter { it.value == 0L || it.value > ahora }.keys.sorted()
    }

    /** Milisegundos que le quedan a la pausa de [host]; 0 si es hasta reanudar a mano o no hay pausa. */
    fun restantePausa(host: String): Long {
        val h = normalizarSitio(host)
        val ahora = System.currentTimeMillis()
        for ((k, cad) in pausados()) {
            if (cad > ahora && (h == k || h.endsWith("." + k))) return cad - ahora
        }
        return 0L
    }

    /** Quita las pausas caducadas y devuelve los sitios afectados. */
    fun purgarPausasCaducadas(): List<String> {
        val ahora = System.currentTimeMillis()
        val m = HashMap(pausados())
        val caducados = m.filter { it.value != 0L && it.value <= ahora }.keys.sorted()
        if (caducados.isEmpty()) return caducados
        for (h in caducados) m.remove(h)
        guardarPausados(m)
        return caducados
    }

    /** Hora (ms desde 1970) de la próxima pausa que caduca; 0 si no hay ninguna con caducidad. */
    fun proximaCaducidadPausa(): Long {
        val ahora = System.currentTimeMillis()
        var min = 0L
        for (cad in pausados().values) {
            if (cad > ahora && (min == 0L || cad < min)) min = cad
        }
        return min
    }

    fun reanudarTodosLosSitios() {
        sp.edit().remove("bloqueo_pausado").apply()
        pausadosCache = emptyMap()
    }

    // ---------------------------------------------------------------- técnicas de bloqueo por sitio

    /** Entradas «sitio|técnica|1 o 0»: 1 = activada en ese sitio, 0 = desactivada (aunque esté al revés en Ajustes). */
    @Volatile
    private var tecnicasSitioCache: Map<String, List<Pair<String, Boolean>>>? = null

    private fun tecnicasSitio(): Map<String, List<Pair<String, Boolean>>> {
        var c = tecnicasSitioCache
        if (c == null) {
            val m = HashMap<String, ArrayList<Pair<String, Boolean>>>()
            for (e in sp.getStringSet("tecnicas_sitio", emptySet()) ?: emptySet()) {
                val p = e.split('|')
                if (p.size != 3 || p[0].isEmpty() || p[1].isEmpty()) continue
                m.getOrPut(p[1]) { ArrayList() }.add(Pair(p[0], p[2] == "1"))
            }
            c = m
            tecnicasSitioCache = m
        }
        return c
    }

    private fun guardarTecnicasSitio(entradas: Set<String>) {
        sp.edit().putStringSet("tecnicas_sitio", entradas).apply()
        tecnicasSitioCache = null
    }

    private fun entradasTecnicas(): MutableSet<String> = HashSet(sp.getStringSet("tecnicas_sitio", emptySet()) ?: emptySet())

    /** ¿Está activa la técnica [id] en las páginas de [host]? Manda el ajuste del sitio (el más específico) y, si no hay, el general. */
    fun tecnicaEn(id: String, host: String): Boolean {
        val l = tecnicasSitio()[id] ?: return tecnica(id)
        val h = normalizarSitio(host)
        var mejor: Pair<String, Boolean>? = null
        for (p in l) {
            if ((h == p.first || h.endsWith("." + p.first)) && (mejor == null || p.first.length > mejor.first.length)) mejor = p
        }
        return mejor?.second ?: tecnica(id)
    }

    /** ¿Puede aplicarse la técnica en algún sitio? Sí si está activa en general o hay algún sitio que la activa. */
    fun tecnicaPuedeAplicar(id: String): Boolean = tecnica(id) || (tecnicasSitio()[id]?.any { it.second } == true)

    /** Ajuste propio de este sitio exacto para la técnica: -1 = el general, 0 = desactivada, 1 = activada. */
    fun tecnicaSitio(id: String, host: String): Int {
        val h = normalizarSitio(host)
        val p = tecnicasSitio()[id]?.firstOrNull { it.first == h } ?: return -1
        return if (p.second) 1 else 0
    }

    fun fijarTecnicaSitio(id: String, host: String, valor: Int) {
        val h = normalizarSitio(host)
        if (h.isEmpty()) return
        val s = entradasTecnicas()
        s.removeAll { it.startsWith("$h|$id|") }
        if (valor == 0 || valor == 1) s.add("$h|$id|$valor")
        guardarTecnicasSitio(s)
    }

    /** Cuántas técnicas tiene este sitio con ajuste propio. */
    fun tecnicasPersonalizadas(host: String): Int {
        val h = normalizarSitio(host)
        return tecnicasSitio().values.sumOf { l -> l.count { it.first == h } }
    }

    fun quitarTecnicasDe(host: String) {
        val h = normalizarSitio(host)
        val s = entradasTecnicas()
        if (s.removeAll { it.startsWith("$h|") }) guardarTecnicasSitio(s)
    }

    fun sitiosConTecnicas(): List<String> = tecnicasSitio().values.flatMap { l -> l.map { it.first } }.distinct().sorted()

    /** Los ajustes por sitio de la técnica [id] como [[sitio, 1|0], …], para los scripts de página. */
    fun tecnicasSitioJson(): org.json.JSONObject {
        val o = org.json.JSONObject()
        for ((id, l) in tecnicasSitio()) {
            val a = org.json.JSONArray()
            for (p in l) a.put(org.json.JSONArray().put(p.first).put(if (p.second) 1 else 0))
            o.put(id, a)
        }
        return o
    }

    // ---------------------------------------------------------------- modo lectura

    var lecturaTam: Int
        get() = sp.getInt("lectura_tam", 19).coerceIn(14, 32)
        set(v) {
            sp.edit().putInt("lectura_tam", v.coerceIn(14, 32)).apply()
        }

    /** claro, sepia, oscuro o negro; vacío = según el modo del sistema. */
    var lecturaTema: String
        get() = sp.getString("lectura_tema", "") ?: ""
        set(v) {
            if (v == "" || v == "claro" || v == "sepia" || v == "oscuro" || v == "negro") sp.edit().putString("lectura_tema", v).apply()
        }

    var lecturaFuente: String
        get() = if (sp.getString("lectura_fuente", "serif") == "sans") "sans" else "serif"
        set(v) {
            sp.edit().putString("lectura_fuente", if (v == "sans") "sans" else "serif").apply()
        }

    /** Interlineado: 0 compacto, 1 normal, 2 amplio. */
    var lecturaInter: Int
        get() = sp.getInt("lectura_inter", 1).coerceIn(0, 2)
        set(v) {
            sp.edit().putInt("lectura_inter", v.coerceIn(0, 2)).apply()
        }

    /** Velocidad de la voz en %, de 50 a 250 (100 = normal). */
    var vozVelocidad: Int
        get() = sp.getInt("voz_velocidad", 100).coerceIn(50, 250)
        set(v) {
            sp.edit().putInt("voz_velocidad", v.coerceIn(50, 250)).apply()
        }

    /** Tono de la voz en %, de 50 a 200 (100 = normal). */
    var vozTono: Int
        get() = sp.getInt("voz_tono", 100).coerceIn(50, 200)
        set(v) {
            sp.edit().putInt("voz_tono", v.coerceIn(50, 200)).apply()
        }

    // ---------------------------------------------------------------- privacidad y datos guardados

    /**
     * Qué hacer con un .html del dispositivo que contiene JavaScript: 0 preguntar siempre, 1 sin JavaScript, 2 con JavaScript sin red
     * ni almacenamiento, 3 aplicación web (solo directo si el archivo es del dispositivo; si viene de Descargas u otra app, pregunta).
     */
    var htmlLocalModo: Int
        get() = sp.getInt("html_local_modo", 0).coerceIn(0, 3)
        set(v) {
            sp.edit().putInt("html_local_modo", v.coerceIn(0, 3)).apply()
        }

    /** Los .html abiertos desde Descargas cuentan como del dispositivo (no piden confirmación en el modo «Aplicación web»). */
    var htmlDescargasConfianza: Boolean
        get() = sp.getBoolean("html_descargas", true)
        set(v) {
            sp.edit().putBoolean("html_descargas", v).apply()
        }

    /** Días que se conserva el historial (0 = sin límite). Lo anterior se borra al abrir y al volver a Optimo. */
    var retencionHistorial: Int
        get() = sp.getInt("historial_dias", 0).coerceIn(0, 3650)
        set(v) {
            sp.edit().putInt("historial_dias", v).apply()
        }

    /** Guardar el historial de las pestañas normales (las privadas nunca lo guardan). */
    var guardarHistorial: Boolean
        get() = sp.getBoolean("guardar_historial", true)
        set(v) {
            sp.edit().putBoolean("guardar_historial", v).apply()
        }

    /** Recordar las pestañas abiertas para restaurarlas al reabrir Optimo. */
    var guardarSesion: Boolean
        get() = sp.getBoolean("guardar_sesion", true)
        set(v) {
            sp.edit().putBoolean("guardar_sesion", v).apply()
        }

    /**
     * Qué se muestra al abrir Optimo: 0 la última pestaña (con las demás guardadas), 1 la pantalla de inicio (las guardadas quedan detrás).
     * Sin «guardar pestañas abiertas al cerrar» siempre se abre la pantalla de inicio.
     */
    var arranque: Int
        get() = sp.getInt("arranque", 0).coerceIn(0, 1)
        set(v) {
            sp.edit().putInt("arranque", v.coerceIn(0, 1)).apply()
        }

    private fun claveSitio(host: String): String = host.lowercase().removePrefix("www.")

    /**
     * Clave de un origen web para recordar permisos. Distingue puerto y protocolo: `https://ejemplo.com` → «ejemplo.com» (igual que antes,
     * así los permisos ya guardados siguen valiendo), `https://ejemplo.com:8443` → «ejemplo.com:8443», `http://localhost:3000` →
     * «http://localhost:3000». Vacío si no es http/https.
     */
    fun claveOrigen(origen: String): String {
        return try {
            val u = java.net.URI(origen.trim())
            val esquema = (u.scheme ?: return "").lowercase()
            if (esquema != "http" && esquema != "https") return ""
            val host = (u.host ?: "").lowercase().removePrefix("www.")
            if (host.isEmpty()) return ""
            val sufijo = if (u.port > 0 && u.port != (if (esquema == "http") 80 else 443)) ":" + u.port else ""
            if (esquema == "https") host + sufijo else "http://" + host + sufijo
        } catch (e: Exception) {
            ""
        }
    }

    /** El host de una clave de origen (sin «http://» ni puerto). */
    private fun hostDeClave(k: String): String {
        val s = k.removePrefix("http://")
        if (s.startsWith("[")) return s.substringBefore(']') + "]"
        return s.substringBefore(':')
    }

    /** Permisos web que se dejaron concedidos «siempre» a un sitio: entradas «sitio|tipo» (tipo: camara, microfono, ubicacion). */
    private fun permisosGuardados(): Set<String> = HashSet(sp.getStringSet("permisos_sitio", emptySet()) ?: emptySet())

    /** Permisos con caducidad: entradas «sitio|tipo|caducaEnMs». Las caducadas se descartan al leer. */
    private fun permisosTemporales(): Set<String> {
        val todos = sp.getStringSet("permisos_temp", emptySet()) ?: emptySet()
        val ahora = System.currentTimeMillis()
        val vigentes = HashSet<String>()
        for (e in todos) {
            val caduca = e.substringAfterLast('|').toLongOrNull() ?: continue
            if (caduca > ahora) vigentes.add(e)
        }
        if (vigentes.size != todos.size) sp.edit().putStringSet("permisos_temp", vigentes).apply()
        return vigentes
    }

    fun permisoRecordado(host: String, tipo: String): Boolean {
        val h = claveSitio(host)
        if (h.isEmpty()) return false
        if (permisosGuardados().contains(h + "|" + tipo)) return true
        val prefijo = h + "|" + tipo + "|"
        for (e in permisosTemporales()) {
            if (e.startsWith(prefijo)) return true
        }
        return false
    }

    /** Concede el permiso solo durante [duracionMs] (p. ej. 1 h). Sustituye a otro temporal anterior del mismo tipo. */
    fun recordarPermisoTemporal(host: String, tipo: String, duracionMs: Long) {
        val h = claveSitio(host)
        if (h.isEmpty()) return
        val prefijo = h + "|" + tipo + "|"
        val s = HashSet<String>()
        for (e in permisosTemporales()) {
            if (!e.startsWith(prefijo)) s.add(e)
        }
        s.add(prefijo + (System.currentTimeMillis() + duracionMs))
        sp.edit().putStringSet("permisos_temp", s).apply()
    }

    /** Milisegundos que le quedan a un permiso temporal; 0 si no es temporal (o no existe). */
    fun restantePermiso(host: String, tipo: String): Long {
        val h = claveSitio(host)
        val ahora = System.currentTimeMillis()
        // Un permiso «siempre» en cualquier origen del sitio manda sobre uno temporal.
        for (e in permisosGuardados()) {
            if (hostDeClave(e.substringBefore('|')) == h && e.substringAfter('|') == tipo) return 0L
        }
        for (e in permisosTemporales()) {
            val p = e.split('|')
            if (p.size >= 3 && hostDeClave(p[0]) == h && p[1] == tipo) return (p[2].toLongOrNull() ?: 0L) - ahora
        }
        return 0L
    }

    fun recordarPermiso(host: String, tipo: String) {
        val h = claveSitio(host)
        if (h.isEmpty()) return
        val s = HashSet(permisosGuardados())
        s.add(h + "|" + tipo)
        sp.edit().putStringSet("permisos_sitio", s).apply()
    }

    /** Revoca el permiso en todos los orígenes del sitio (con otro puerto o protocolo también). */
    fun quitarPermiso(host: String, tipo: String) {
        val h = claveSitio(host)
        val s = HashSet<String>()
        for (e in permisosGuardados()) {
            if (!(hostDeClave(e.substringBefore('|')) == h && e.substringAfter('|') == tipo)) s.add(e)
        }
        sp.edit().putStringSet("permisos_sitio", s).apply()
        val t = HashSet<String>()
        for (e in permisosTemporales()) {
            val p = e.split('|')
            if (!(p.size >= 3 && hostDeClave(p[0]) == h && p[1] == tipo)) t.add(e)
        }
        sp.edit().putStringSet("permisos_temp", t).apply()
    }

    /** Tipos de permiso que tiene guardados un sitio. */
    fun permisosDe(host: String): List<String> {
        val h = claveSitio(host)
        val res = java.util.TreeSet<String>()
        for (e in permisosGuardados()) {
            if (hostDeClave(e.substringBefore('|')) == h) res.add(e.substringAfter('|'))
        }
        for (e in permisosTemporales()) {
            if (hostDeClave(e.substringBefore('|')) == h) res.add(e.substringAfter('|').substringBefore('|'))
        }
        return ArrayList(res)
    }

    fun sitiosConPermisos(): List<String> =
        (permisosGuardados() + permisosTemporales()).map { hostDeClave(it.substringBefore('|')) }.distinct().sorted()

    fun totalPermisos(): Int = permisosGuardados().size + permisosTemporales().size

    fun quitarTodosPermisos() {
        if (!hayConservados(Conservar.AJUSTES)) {
            sp.edit().remove("permisos_sitio").remove("permisos_temp").apply()
            return
        }
        val g = permisosGuardados().filter { conservaHost(it.substringBefore('|'), Conservar.AJUSTES) }.toSet()
        val t = permisosTemporales().filter { conservaHost(it.substringBefore('|'), Conservar.AJUSTES) }.toSet()
        sp.edit().putStringSet("permisos_sitio", g).putStringSet("permisos_temp", t).apply()
    }

    // ---------------------------------------------------------------- sitios conservados (a salvo de los borrados globales)

    /** Qué conserva [host] (clave exacta; suma de bits de [Conservar]); 0 = nada. */
    fun conservadoDe(host: String): Int {
        val h = claveSitio(host)
        for (e in conjunto("conservar_sitios")) {
            if (e.substringBefore('|') == h) return (e.substringAfter('|').toIntOrNull() ?: 0) and Conservar.TODO
        }
        return 0
    }

    fun fijarConservadoDe(host: String, bits: Int) {
        val h = claveSitio(host)
        if (h.isEmpty()) return
        val s = HashSet(conjunto("conservar_sitios"))
        s.removeAll { it.substringBefore('|') == h }
        val b = bits and Conservar.TODO
        if (b != 0 && s.size < 300) s.add(h + "|" + b)
        sp.edit().putStringSet("conservar_sitios", s).apply()
    }

    /** Sitios con algo conservado, ordenados. */
    fun sitiosConservados(): List<String> = conjunto("conservar_sitios").map { it.substringBefore('|') }.sorted()

    /** ¿Algún sitio conserva alguno de los [bits]? */
    fun hayConservados(bits: Int): Boolean =
        conjunto("conservar_sitios").any { ((it.substringAfter('|').toIntOrNull() ?: 0) and bits) != 0 }

    /**
     * ¿Queda [host] a salvo de los borrados globales en lo que indica [bit]? Vale para el sitio y sus subdominios. Con cookies y datos
     * locales, también para su dominio base entero (los subdominios comparten cookies), salvo en las aplicaciones web locales, que van cada una por su lado.
     */
    fun conservaHost(host: String, bit: Int): Boolean {
        val h = claveSitio(host)
        if (h.isEmpty()) return false
        val compartido = bit == Conservar.COOKIES || bit == Conservar.DATOS
        val base = if (compartido) baseConservar(h) else ""
        for (e in conjunto("conservar_sitios")) {
            val bits = e.substringAfter('|').toIntOrNull() ?: continue
            if ((bits and bit) == 0) continue
            val p = e.substringBefore('|')
            if (h == p || h.endsWith("." + p)) return true
            if (base.isNotEmpty() && baseConservar(p) == base) return true
        }
        return false
    }

    private fun baseConservar(h: String): String = if (AppLocal.esHostApp(h)) h else dominioBase(h)
}

