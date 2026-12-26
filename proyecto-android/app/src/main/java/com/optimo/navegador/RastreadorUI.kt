package com.optimo.navegador

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.TextView
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.widget.LinearLayout
import kotlin.math.abs

/** Lo que la interfaz del rastreador necesita de MainActivity. */
interface AnfitrionRastreador : ConAviso, ConCopia, ConCompartir {
    fun avisarConAccion(texto: String, boton: String, accion: () -> Unit)
    fun nuevaPestana(url: String, privada: Boolean)
    fun opciones(titulo: String, items: List<Pair<String, () -> Unit>>)
    fun pedirTexto(titulo: String, inicial: String, alAceptar: (String) -> Unit)
    fun exportar(contenido: String, ext: String, mime: String, titulo: String)
    fun hayAppPara(e: EnlaceEncontrado): Boolean
    fun abrirConApp(e: EnlaceEncontrado, privada: Boolean)
    fun enPantalla(): Boolean
}

/**
 * Interfaz del rastreador de enlaces con las piezas de siempre de Optimo ([Hoja]):
 * configurar (panel lateral), progreso (hoja inferior que se pliega a una tira y deja usar la página), resultados (panel lateral)
 * y acciones sobre lo marcado (hoja inferior). El motor está en [Rastreador]; esto solo lo maneja y lo muestra.
 */
class RastreadorUI(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val g: AnfitrionRastreador
) {
    private companion object {
        val PAGINAS = intArrayOf(10, 25, 50, 100, 200, 300, 500, 1000, 2000)
        val MINUTOS = intArrayOf(1, 2, 5, 10, 20, 30, 60, 120)
        val PAUSAS = intArrayOf(0, 100, 300, 600, 1000, 2000, 5000, 10000)
        val ETIQUETAS_ORDEN = listOf("orden de hallazgo", "tamaño (mayor primero)", "tamaño (menor primero)", "nombre A-Z", "tipo")
        val TAMANOS_KB = intArrayOf(0, 50, 100, 500, 1024, 5120, 10240, 51200, 102400, 512000, 1048576, 4194304)
        const val LOTE = 150
        const val LOTE_IMAGENES = 30
    }

    private var rastreador: Rastreador? = null
    private var cfgActual: ConfigRastreo? = null
    private var privadaRastreo = false
    private var previosRastreo: Set<String>? = null
    private var ultimoProgreso: ProgresoRastreo? = null
    private var hojaProgreso: Hoja? = null
    private var zonaProgreso: LinearLayout? = null
    private var tituloProgreso: TextView? = null
    private val reloj = Handler(Looper.getMainLooper())
    private val tic = object : Runnable {
        override fun run() {
            val r = rastreador
            if (r == null || hojaProgreso == null) return
            tituloProgreso?.text = textoTitulo(r)
            reloj.postDelayed(this, 1000)
        }
    }

    private fun textoTitulo(r: Rastreador): String {
        val base = (if (r.enPausa) "Rastreo en pausa" else "Rastreando") + " · " + mmss(r.transcurrido())
        return base
    }

    /** Último rastreo terminado (para «Ver el último rastreo» del menú). */
    var ultimo: ResultadoRastreo? = null
        private set

    val enMarcha: Boolean get() = rastreador != null

    /** Enlaces del rastreo en curso o del último terminado; -1 si no hay ninguno. */
    fun enlacesAhora(): Int = if (rastreador != null) (ultimoProgreso?.enlaces ?: 0) else (ultimo?.enlaces?.size ?: -1)

    fun parar(motivo: String) {
        rastreador?.parar(motivo)
    }

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    // ---------------------------------------------------------------- configurar

    private fun prefijoRuta(url: String): String {
        val ruta = try { Uri.parse(url).path ?: "/" } catch (e: Exception) { "/" }
        val i = ruta.lastIndexOf('/')
        return if (i <= 0) "/" else ruta.substring(0, i + 1)
    }

    private fun mas(a: IntArray, v: Int, d: Int): Int {
        var m = 0
        for (i in a.indices) if (abs(a[i] - v) < abs(a[m] - v)) m = i
        return a[(m + d).coerceIn(0, a.size - 1)]
    }

    private fun textoPausa(v: Int): String = if (v >= 1000) (v / 1000).toString() + " s" else v.toString() + " ms"

    /**
     * Panel de ajustes del rastreo desde [inicio]. [previos]: enlaces que ya se conocían (al rastrear de nuevo una lista), para marcar
     * los nuevos en los resultados.
     */
    fun configurar(inicio: String, privada: Boolean, previos: Set<String>? = null) {
        if (!inicio.startsWith("http")) {
            g.avisar("Abre una página web para rastrearla")
            return
        }
        val h = Hoja(act, paleta, privada, true)
        var avanzado = false
        var filtros = false
        val tipos = TipoEnlace.values().filter { it != TipoEnlace.PROPIO }
        val pref = prefijoRuta(inicio)
        val sitio = inicio.removePrefix("https://").removePrefix("http://").take(60)

        fun pintar() {
            h.limpiar()
            if (filtros) {
                pintarFiltrosRastreo(h, { pintar() }) { filtros = false; pintar() }
                return
            }
            if (avanzado) {
                h.barraTitulo("Ajustes avanzados", { avanzado = false; pintar() }) { h.cerrar() }
                h.nota("Topes del rastreo. Frena en cuanto se alcanza el primero.")
                h.paso(
                    "Profundidad (saltos)", if (ajustes.rastroProf == 0) "∞" else ajustes.rastroProf.toString(),
                    ajustes.rastroProf > 0, ajustes.rastroProf < 50,
                    { ajustes.rastroProf = ajustes.rastroProf - 1; pintar() }, { ajustes.rastroProf = ajustes.rastroProf + 1; pintar() }
                )
                h.paso(
                    "Máximo de páginas", ajustes.rastroPaginas.toString(),
                    ajustes.rastroPaginas > PAGINAS[0], ajustes.rastroPaginas < PAGINAS[PAGINAS.size - 1],
                    { ajustes.rastroPaginas = mas(PAGINAS, ajustes.rastroPaginas, -1); pintar() },
                    { ajustes.rastroPaginas = mas(PAGINAS, ajustes.rastroPaginas, 1); pintar() }
                )
                h.paso(
                    "Tiempo máximo", ajustes.rastroMin.toString() + " min",
                    ajustes.rastroMin > MINUTOS[0], ajustes.rastroMin < MINUTOS[MINUTOS.size - 1],
                    { ajustes.rastroMin = mas(MINUTOS, ajustes.rastroMin, -1); pintar() },
                    { ajustes.rastroMin = mas(MINUTOS, ajustes.rastroMin, 1); pintar() }
                )
                h.paso(
                    "Pausa entre páginas", textoPausa(ajustes.rastroPausa),
                    ajustes.rastroPausa > PAUSAS[0], ajustes.rastroPausa < PAUSAS[PAUSAS.size - 1],
                    { ajustes.rastroPausa = mas(PAUSAS, ajustes.rastroPausa, -1); pintar() },
                    { ajustes.rastroPausa = mas(PAUSAS, ajustes.rastroPausa, 1); pintar() }
                )
                h.nota("Profundidad ∞ = sin límite: solo frenan los demás topes. Una pausa mayor es más amable con el sitio.")
                return
            }
            h.barraTitulo("Rastrear este sitio", null) { h.cerrar() }
            h.nota(sitio)
            val pendiente = if (privada) null else AlmacenRastreo.pendiente(ajustes)
            if (pendiente != null) {
                h.rotulo("Rastreo sin terminar")
                h.fila(
                    Omnibox.hostDe(pendiente.inicio).ifEmpty { pendiente.inicio.take(40) },
                    pendiente.paginas.toString() + " páginas · " + pendiente.enCola + " en cola · " + pendiente.enlaces + " enlaces · " + hace(pendiente.guardadoMs),
                    "Continuar"
                ) {
                    h.cerrar()
                    continuarPendiente()
                }
                h.fila("Descartar el rastreo sin terminar", "Empezar uno nuevo también lo sustituye", null) {
                    AlmacenRastreo.borrar(act, ajustes)
                    pintar()
                }
            }
            h.rotulo("Hasta dónde llegar")
            h.segmentos(listOf("Esta página", "Esta sección", "Todo el sitio"), ajustes.rastroAlcance) { ajustes.rastroAlcance = it; pintar() }
            h.nota(
                when {
                    ajustes.rastroAlcance == 0 -> "Solo lee esta página y lista sus enlaces; no sigue ninguno."
                    ajustes.rastroAlcance == 1 && pref != "/" -> "Sigue las páginas de «" + pref + "…»: esta carpeta y sus subcarpetas."
                    else -> "Sigue las páginas de todo el sitio."
                }
            )
            h.rotulo("Qué buscar")
            val todosMascara = tipos.fold(0) { a, t -> a or (1 shl t.ordinal) }
            val etiquetas = ArrayList<String>()
            etiquetas.add("Todos")
            for (t in tipos) etiquetas.add(t.etiqueta)
            val marcados = BooleanArray(tipos.size + 1) { i ->
                if (i == 0) (ajustes.enlacesTipos and todosMascara) == todosMascara
                else (ajustes.enlacesTipos shr tipos[i - 1].ordinal) and 1 != 0
            }
            h.chipsMultiples(etiquetas, marcados) { i, v ->
                val bit = if (i == 0) todosMascara else 1 shl tipos[i - 1].ordinal
                ajustes.enlacesTipos = if (v) ajustes.enlacesTipos or bit else ajustes.enlacesTipos and bit.inv()
                pintar()
            }
            h.nota("«Otros archivos»: cualquier archivo con extensión que no encaje en los demás tipos (sin CSS, JS ni fuentes). «Página»: las páginas enlazadas. Con «Todos» salen muchos enlaces: se agrupan por tipo.")
            h.fila("Filtro propio", "Extensiones, texto o /regex/, separados por comas", ajustes.enlacesPropio.ifBlank { "ninguno" }.take(18)) {
                g.pedirTexto("Filtro propio (extensiones, texto o /regex/, separados por comas)", ajustes.enlacesPropio) { t ->
                    ajustes.enlacesPropio = t
                    pintar()
                }
            }
            val paginas = if (ajustes.rastroAlcance == 0) 1 else ajustes.rastroPaginas
            val minutos = maxOf(1L, minOf(ajustes.rastroMin.toLong(), (paginas * (ajustes.rastroPausa + 700L) + 59999L) / 60000L))
            h.cifras(
                listOf(
                    (if (paginas == 1) "1" else "≤ " + paginas) to "páginas",
                    "≤ " + minutos + " min" to "tiempo"
                )
            )
            h.nota("Son topes, no una predicción: termina antes si el sitio tiene menos páginas.")
            h.interruptor("Respetar robots.txt", "No lee lo que el sitio pide que no se lea", ajustes.rastroRobots) { ajustes.rastroRobots = it }
            if (ajustes.rastroAlcance != 0) {
                h.interruptor("Leer el sitemap del sitio", "Encuentra páginas que nadie enlaza", ajustes.rastroSitemap) { ajustes.rastroSitemap = it }
            }
            h.interruptor(
                "Buscar en imágenes, vídeo y feeds", "img y srcset, video, audio, source, RSS, og:video", ajustes.rastroMedios
            ) { ajustes.rastroMedios = it }
            if (ajustes.rastroAlcance != 0) {
                h.interruptor("Seguir a otros sitios", "Además del sitio de partida", ajustes.rastroOtros) { ajustes.rastroOtros = it }
            }
            h.interruptor(
                "Usar mi sesión (cookies)", if (privada) "No en pestañas privadas" else "Para sitios donde has iniciado sesión",
                ajustes.rastroCookies && !privada
            ) {
                if (privada) {
                    pintar()
                } else {
                    ajustes.rastroCookies = it
                }
            }
            h.fila("Filtros y perfiles", "Rutas a seguir o evitar, tamaño, perfiles guardados", resumenFiltros()) { filtros = true; pintar() }
            h.fila("Ajustes avanzados", "Profundidad, páginas, minutos y pausa") { avanzado = true; pintar() }
            h.boton("▶ Empezar a rastrear") {
                val sinTipos = tipos.none { (ajustes.enlacesTipos shr it.ordinal) and 1 != 0 }
                if (sinTipos && ajustes.enlacesPropio.isBlank()) {
                    g.avisar("Elige al menos un tipo de enlace")
                } else {
                    h.cerrar()
                    iniciar(inicio, privada, previos)
                }
            }
            h.nota("Lee el HTML de las páginas (sin JavaScript). Solo con la app abierta. No visita dominios bloqueados por el bloqueador.")
        }
        h.interceptarAtras {
            if (filtros) {
                filtros = false
                pintar()
                true
            } else if (avanzado) {
                avanzado = false
                pintar()
                true
            } else {
                false
            }
        }
        pintar()
        h.mostrar()
    }

    // ---------------------------------------------------------------- continuar un rastreo

    private fun hace(ms: Long): String {
        val m = ((System.currentTimeMillis() - ms) / 60000L).coerceAtLeast(0L)
        return when {
            m < 1 -> "ahora mismo"
            m < 60 -> "hace " + m + " min"
            m < 60 * 24 -> "hace " + (m / 60) + " h"
            else -> "hace " + (m / (60 * 24)) + " d"
        }
    }

    /** Recupera el estado guardado (en un hilo aparte: puede ser grande) y sigue el rastreo con los mismos ajustes. */
    private fun continuarPendiente() {
        if (rastreador != null) {
            g.avisar("Ya hay un rastreo en marcha")
            return
        }
        g.avisar("Recuperando el rastreo…")
        val t = Thread {
            val leido = AlmacenRastreo.leer(act)
            act.runOnUiThread {
                if (act.isDestroyed) return@runOnUiThread
                if (leido == null) {
                    AlmacenRastreo.borrar(act, ajustes)
                    g.avisar("No se pudo recuperar el rastreo")
                } else {
                    iniciar(leido.first.inicio, false, null, leido.first, leido.second)
                }
            }
        }
        t.isDaemon = true
        t.start()
    }

    // ---------------------------------------------------------------- filtros y perfiles

    private fun resumenFiltros(): String {
        var n = 0
        if (ajustes.rastroIncluir.isNotBlank()) n++
        if (ajustes.rastroExcluir.isNotBlank()) n++
        if (ajustes.rastroMinKb > 0 || ajustes.rastroMaxKb > 0) n++
        return if (n == 0) "ninguno" else n.toString() + " activos"
    }

    private fun textoKb(kb: Int): String = if (kb <= 0) "sin límite" else formatoTamano(kb * 1024L)

    private fun pintarFiltrosRastreo(h: Hoja, repintar: () -> Unit, volver: () -> Unit) {
        h.barraTitulo("Filtros y perfiles", volver) { h.cerrar() }
        h.nota("Texto que debe aparecer en la dirección (/blog/, cdn.) o /regex/, separados por comas.")
        h.fila("Seguir solo estas rutas", "Páginas que se recorren; la de partida siempre se lee", ajustes.rastroIncluir.ifBlank { "todas" }.take(18)) {
            g.pedirTexto("Seguir solo las páginas cuya dirección contenga (coma entre varias)", ajustes.rastroIncluir) { t ->
                ajustes.rastroIncluir = t.trim()
                repintar()
            }
        }
        h.fila("Evitar estas rutas", "No se siguen ni se listan", ajustes.rastroExcluir.ifBlank { "ninguna" }.take(18)) {
            g.pedirTexto("Evitar las direcciones que contengan (coma entre varias)", ajustes.rastroExcluir) { t ->
                ajustes.rastroExcluir = t.trim()
                repintar()
            }
        }
        h.paso(
            "Tamaño mínimo", textoKb(ajustes.rastroMinKb),
            ajustes.rastroMinKb > TAMANOS_KB[0], ajustes.rastroMinKb < TAMANOS_KB[TAMANOS_KB.size - 1],
            { ajustes.rastroMinKb = mas(TAMANOS_KB, ajustes.rastroMinKb, -1); repintar() },
            { ajustes.rastroMinKb = mas(TAMANOS_KB, ajustes.rastroMinKb, 1); repintar() }
        )
        h.paso(
            "Tamaño máximo", textoKb(ajustes.rastroMaxKb),
            ajustes.rastroMaxKb > TAMANOS_KB[0], ajustes.rastroMaxKb < TAMANOS_KB[TAMANOS_KB.size - 1],
            { ajustes.rastroMaxKb = mas(TAMANOS_KB, ajustes.rastroMaxKb, -1); repintar() },
            { ajustes.rastroMaxKb = mas(TAMANOS_KB, ajustes.rastroMaxKb, 1); repintar() }
        )
        h.nota("El tamaño solo filtra los enlaces cuyo tamaño se conoce (magnets y poco más); el resto se conserva. En los resultados, «Más › Consultar el tamaño…» lo averigua sin descargar y entonces se aplica.")
        h.fila("Quitar todos los filtros", null, null) {
            ajustes.rastroIncluir = ""
            ajustes.rastroExcluir = ""
            ajustes.rastroMinKb = 0
            ajustes.rastroMaxKb = 0
            repintar()
        }
        h.rotulo("Perfiles")
        h.fila("Guardar los filtros actuales como perfil…", "Con tipos, filtro propio, rutas y tamaño", null) {
            g.pedirTexto("Nombre del perfil", "") { t ->
                val n = t.trim().take(40)
                if (n.isNotEmpty()) {
                    PerfilesRastreo.guardar(ajustes, PerfilesRastreo.actual(ajustes, n))
                    g.avisar("Perfil «" + n + "» guardado")
                    repintar()
                }
            }
        }
        val perfiles = PerfilesRastreo.leer(ajustes)
        if (perfiles.isEmpty()) {
            h.nota("Aún no hay perfiles. Toca uno para aplicarlo; ⋮ para borrarlo.")
        }
        for (p in perfiles) {
            h.filaLista(
                p.nombre.take(1).uppercase(), tonoDe(p.nombre), p.nombre, p.resumen(), null,
                {
                    PerfilesRastreo.aplicar(ajustes, p)
                    g.avisar("Perfil «" + p.nombre + "» aplicado")
                    repintar()
                },
                null,
                {
                    g.opciones(
                        p.nombre.take(80),
                        listOf(
                            Pair<String, () -> Unit>("Aplicar", { PerfilesRastreo.aplicar(ajustes, p); repintar() }),
                            Pair<String, () -> Unit>("Sustituir por los filtros actuales", {
                                PerfilesRastreo.guardar(ajustes, PerfilesRastreo.actual(ajustes, p.nombre))
                                repintar()
                            }),
                            Pair<String, () -> Unit>("Borrar", { PerfilesRastreo.borrar(ajustes, p.nombre); repintar() })
                        )
                    )
                }
            )
        }
    }

    // ---------------------------------------------------------------- en marcha

    /** Los ajustes de rastreo de ahora, para guardarlos junto al estado y poder continuar con los mismos. */
    private fun valoresActuales(): org.json.JSONObject = org.json.JSONObject()
        .put("alcance", ajustes.rastroAlcance).put("prof", ajustes.rastroProf).put("pag", ajustes.rastroPaginas)
        .put("min", ajustes.rastroMin).put("pausa", ajustes.rastroPausa).put("otros", ajustes.rastroOtros)
        .put("robots", ajustes.rastroRobots).put("sitemap", ajustes.rastroSitemap).put("medios", ajustes.rastroMedios)
        .put("tipos", ajustes.enlacesTipos).put("propio", ajustes.enlacesPropio).put("incluir", ajustes.rastroIncluir)
        .put("excluir", ajustes.rastroExcluir).put("minKb", ajustes.rastroMinKb).put("maxKb", ajustes.rastroMaxKb)

    private fun cfgDe(inicio: String, privada: Boolean, v: org.json.JSONObject): ConfigRastreo {
        val alcance = v.optInt("alcance", 1)
        val propio = v.optString("propio").let { if (it.isBlank()) null else FiltroPropio(it) }
        return ConfigRastreo(
            inicio, v.optInt("prof", 2), if (alcance == 0) 1 else v.optInt("pag", 100), v.optInt("min", 10) * 60000L,
            v.optInt("pausa", 300).toLong(), v.optBoolean("otros") && alcance != 0, ajustes.rastroCookies && !privada, v.optBoolean("robots", true),
            WebSettings.getDefaultUserAgent(act), ajustes.bloquearAnuncios, v.optInt("tipos", 511), propio,
            if (alcance == 1) prefijoRuta(inicio).let { if (it == "/") "" else it } else "",
            alcance == 0, v.optBoolean("sitemap"), v.optBoolean("medios", true),
            ReglasRuta.deTexto(v.optString("incluir")), ReglasRuta.deTexto(v.optString("excluir")),
            v.optInt("minKb") * 1024L, v.optInt("maxKb") * 1024L
        )
    }

    private fun iniciar(
        inicio: String, privada: Boolean, previos: Set<String>?,
        estado: EstadoRastreo? = null, valores: org.json.JSONObject? = null
    ) {
        if (rastreador != null) {
            g.avisar("Ya hay un rastreo en marcha")
            return
        }
        val v = valores ?: valoresActuales()
        val cfg = cfgDe(inicio, privada, v)
        cfgActual = cfg
        privadaRastreo = privada
        previosRastreo = previos
        ultimoProgreso = null
        val guardarFun: (EstadoRastreo?) -> Unit = { e: EstadoRastreo? ->
            if (e == null) AlmacenRastreo.borrar(act, ajustes) else AlmacenRastreo.guardar(act, ajustes, e, v)
        }
        val guardar: ((EstadoRastreo?) -> Unit)? = if (privada) null else guardarFun
        val r = Rastreador(cfg, { pr -> alProgreso(pr) }, { res -> terminar(res) }, estado, guardar)
        rastreador = r
        verProgreso()
        r.iniciar()
    }

    /** Abre (o vuelve a abrir) la hoja de progreso del rastreo en curso. */
    fun verProgreso() {
        if (rastreador == null) return
        val previa = hojaProgreso
        if (previa != null) {
            previa.cerrar()
            hojaProgreso = null
        }
        val h = Hoja(act, paleta, privadaRastreo, false)
        h.atenuar(0f)
        h.sinBloquearDetras()
        h.fijarCancelable(false)
        zonaProgreso = h.zona()
        hojaProgreso = h
        h.interceptarAtras {
            if (!h.plegarAhora()) {
                // Ya plegada: «atrás» la quita, pero el rastreo sigue y se puede volver a verlo desde el menú.
                h.cerrar()
                g.avisarConAccion("El rastreo sigue en marcha", "Ver") { verProgreso() }
            }
            true
        }
        h.alCerrar { if (hojaProgreso === h) hojaProgreso = null }
        h.mostrar()
        pintarProgreso()
        reloj.removeCallbacks(tic)
        reloj.postDelayed(tic, 1000)
    }

    /** Muestra lo encontrado hasta ahora sin parar el rastreo (llega en cuanto acaba la página en curso). */
    private fun verEncontrado(r: Rastreador) {
        val lista = r.instantanea()
        if (lista.isEmpty()) {
            g.avisar("Aún no hay enlaces de los tipos elegidos")
        } else {
            val inicio = cfgActual?.inicio ?: ""
            mostrarEnlaces(
                privadaRastreo, Omnibox.hostDe(inicio) + " (en curso)", inicio, lista,
                nueva = false, deRastreo = true, previos = previosRastreo
            )
        }
    }

    private fun alProgreso(pr: ProgresoRastreo) {
        ultimoProgreso = pr
        pintarProgreso()
    }

    private fun mmss(ms: Long): String {
        val s = ms / 1000
        return String.format("%02d:%02d", s / 60, s % 60)
    }

    private fun barra(frac: Float): View {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        val p = frac.coerceIn(0f, 1f)
        val a = View(act)
        a.setBackgroundColor(paleta.acento)
        val b = View(act)
        b.setBackgroundColor(paleta.campo)
        fila.addView(a, LinearLayout.LayoutParams(0, dp(6), p))
        fila.addView(b, LinearLayout.LayoutParams(0, dp(6), 1f - p))
        return fila
    }

    private fun pintarProgreso() {
        val h = hojaProgreso ?: return
        val z = zonaProgreso ?: return
        val r = rastreador ?: return
        val pr = ultimoProgreso
        val pausado = r.enPausa
        h.llenar(z) {
            h.encabezado(textoTitulo(r))
            tituloProgreso = z.getChildAt(0) as? TextView
            if (pr == null) {
                h.nota(if (r.haciendo.isNotEmpty()) r.haciendo else "Empezando…")
                h.agregar(barra(0f), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            } else {
                val queHace = if (r.haciendo.isNotEmpty() && pr.actual.isEmpty()) r.haciendo else pr.actual.removePrefix("https://").removePrefix("http://").take(70)
                h.nota(queHace)
                val cfg = cfgActual
                val total = if (cfg == null) pr.paginas + pr.enCola else minOf(cfg.maxPaginas, pr.paginas + pr.enCola)
                val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(4)
                lp.bottomMargin = dp(4)
                val porPaginas = pr.paginas.toFloat() / total.coerceAtLeast(1)
                val porTiempo = if (cfg == null) 0f else r.transcurrido().toFloat() / cfg.maxMs.coerceAtLeast(1L)
                h.agregar(barra(maxOf(porPaginas, porTiempo)), lp)
                h.cifras(listOf(pr.enlaces.toString() to "Enlaces", pr.paginas.toString() to "Páginas", pr.enCola.toString() to "En cola"))
                val porTipo = TipoEnlace.values()
                    .filter { pr.porTipo.getOrElse(it.ordinal) { 0 } > 0 }
                    .sortedByDescending { pr.porTipo[it.ordinal] }
                    .take(5)
                    .map { it.etiqueta + " " + pr.porTipo[it.ordinal] }
                h.insignias(porTipo)
                if (pr.delSitemap > 0) h.nota(pr.delSitemap.toString() + " páginas añadidas desde el sitemap")
                if (pr.repetidos > 0) h.nota(pr.repetidos.toString() + " repetidos no se cuentan dos veces")
                for (e in pr.recientes.reversed()) {
                    h.filaLista(e.tipo.etiqueta.take(1), tonoDe(e.tipo.etiqueta), e.nombre, lineaEnlace(e), null, {}, null, null)
                }
            }
            h.barraAcciones(
                "",
                listOf(
                    Triple(if (pausado) "Reanudar" else "Pausar", false, {
                        if (pausado) r.reanudar() else r.pausar()
                        pintarProgreso()
                    }),
                    Triple("Descartar", true, { pararConSalida(r, "descartado") }),
                    Triple("Ver ahora", false, { verEncontrado(r) }),
                    Triple("Terminar", false, { pararConSalida(r, "detenido") })
                ),
                true
            )
        }
    }

    /**
     * Pide parar y, si el hilo no responde en 1,5 s (está en una descarga o una fase larga), sale por la interfaz: lo suelta,
     * cierra la hoja y muestra lo encontrado (o lo descarta), para que el rastreo nunca deje al usuario sin salida.
     */
    private fun pararConSalida(r: Rastreador, motivo: String) {
        g.avisar(if (motivo == "descartado") "Descartando…" else "Terminando…")
        r.parar(motivo)
        reloj.postDelayed({
            if (rastreador === r) {
                r.abandonar()
                val descartar = motivo == "descartado"
                if (descartar) AlmacenRastreo.borrar(act, ajustes)
                terminar(ResultadoRastreo(
                    if (descartar) emptyList() else r.instantanea(), ultimoProgreso?.paginas ?: 0, motivo, cfgActual?.inicio ?: "", "", false
                ))
            }
        }, 1500)
    }

    private fun terminar(res: ResultadoRastreo) {
        if (act.isDestroyed) return
        rastreador = null
        ultimoProgreso = null
        val h = hojaProgreso
        val interrumpe = h != null && !h.estaPlegada
        hojaProgreso = null
        if (h != null) {
            try {
                h.cerrar()
            } catch (e: Exception) {
                // Ya cerrada.
            }
        }
        if (res.motivo == "descartado") {
            g.avisar("Rastreo descartado")
            return
        }
        ultimo = res
        if (!g.enPantalla()) return
        if (interrumpe) {
            mostrarResultado(res)
        } else {
            g.avisarConAccion("Rastreo terminado: " + res.enlaces.size + " enlaces", "Ver") { mostrarResultado(res) }
        }
    }

    /** Vuelve a mostrar los resultados del último rastreo. */
    fun verUltimo() {
        val r = ultimo
        if (r != null) mostrarResultado(r)
    }

    private fun mostrarResultado(res: ResultadoRastreo) {
        val resumen = res.paginas.toString() + " páginas leídas (" + res.motivo + ")" + (if (res.continuable) " · se puede continuar desde el menú de rastreo" else "")
        if (res.enlaces.isEmpty()) {
            g.avisar("Sin enlaces de los tipos elegidos. " + resumen)
            return
        }
        g.avisar(resumen)
        mostrarEnlaces(
            privadaRastreo, res.titulo.ifBlank { Omnibox.hostDe(res.inicio) }, res.inicio, res.enlaces,
            nueva = true, deRastreo = true, previos = previosRastreo
        )
    }

    // ---------------------------------------------------------------- resultados

    /** ¿Se muestra este enlace con los ajustes actuales? Magnets, Mega y nubes se ven siempre; los archivos de otros sitios solo si se activó. */
    private fun enlaceVisible(e: EnlaceEncontrado): Boolean {
        if (!e.externo) return true
        return when (e.tipo) {
            TipoEnlace.MAGNET, TipoEnlace.MEGA, TipoEnlace.NUBE -> true
            else -> ajustes.enlacesOtros
        }
    }

    private fun lineaEnlace(e: EnlaceEncontrado): String {
        val sb = StringBuilder(e.tipo.etiqueta)
        if (e.host.isNotEmpty() && e.tipo != TipoEnlace.MAGNET) sb.append(" · ").append(e.host)
        if (e.tamano >= 0) sb.append(" · ").append(formatoTamano(e.tamano))
        if (e.origen.isNotEmpty()) {
            val u = Uri.parse(e.origen)
            sb.append(" · en ").append(((u.host ?: "") + (u.path ?: "")).trimEnd('/').take(45))
        }
        if (!Enlaces.nombreFiable(e.origenNombre) && e.origenNombre != "dirección") sb.append(" · nombre: ").append(e.origenNombre)
        return sb.toString()
    }

    private fun hostCorto(e: EnlaceEncontrado): String = if (e.host.isEmpty()) "Sin sitio" else e.host

    private fun paginaDe(e: EnlaceEncontrado): String {
        if (e.origen.isEmpty()) return "Esta página"
        val u = Uri.parse(e.origen)
        return ((u.host ?: "") + (u.path ?: "")).trimEnd('/').take(60).ifEmpty { e.origen.take(60) }
    }

    /**
     * Lista de enlaces en el panel lateral: búsqueda, filtro por tipo, agrupar (tipo, página o sitio), pulsar una fila abre su menú y
     * una pulsación larga pasa a marcar varias, con la hoja de acciones abajo. [nueva]: resultado recién obtenido (no una lista guardada).
     * [alCambiarTipos] y [alRepetirBusqueda] solo para la búsqueda en la página abierta.
     */
    fun mostrarEnlaces(
        privada: Boolean,
        fuenteTitulo: String,
        fuenteUrl: String,
        todos: List<EnlaceEncontrado>,
        nueva: Boolean,
        deRastreo: Boolean,
        previos: Set<String>? = null,
        alCambiarTipos: (() -> Unit)? = null,
        alRepetirBusqueda: (() -> Unit)? = null
    ) {
        val h = Hoja(act, paleta, privada, true)
        val quitados = HashSet<String>()
        val marcados = HashSet<String>()
        var seleccion = false
        var consulta = ""
        var tipoSel: TipoEnlace? = null
        // Con muchos enlaces se agrupa por tipo, con los grupos plegados: así no se pinta una lista enorme de golpe.
        var agrupar = if (todos.size > 60) 1 else 0
        var limite = LOTE
        var limiteImagenes = LOTE_IMAGENES
        val abiertos = HashSet<String>()
        val limitesGrupo = HashMap<String, Int>()
        var iniciado = false
        var miniaturas: MiniaturasEnlaces? = null
        var hojaAcc: Hoja? = null
        var refrescarTodo: () -> Unit = {}
        val modos = if (deRastreo) listOf(0, 1, 2, 3) else listOf(0, 1, 3)
        val nombresModo = mapOf(0 to "Sin agrupar", 1 to "Tipo", 2 to "Página", 3 to "Sitio")

        var datos: List<EnlaceEncontrado> = todos
        var minKbVista = ajustes.rastroMinKb
        var maxKbVista = ajustes.rastroMaxKb
        var medidor: MedidorTamanos? = null
        var orden = 0
        var medidos = 0
        var aMedir = 0

        fun pasaTamano(e: EnlaceEncontrado): Boolean {
            if (e.tamano < 0) return true
            if (minKbVista > 0 && e.tamano < minKbVista * 1024L) return false
            if (maxKbVista > 0 && e.tamano > maxKbVista * 1024L) return false
            return true
        }

        fun base(): List<EnlaceEncontrado> = datos.filter { enlaceVisible(it) && !quitados.contains(it.url) && pasaTamano(it) }

        fun filtrados(): List<EnlaceEncontrado> {
            val q = consulta.trim().lowercase()
            val lista = base().filter { e ->
                (tipoSel == null || e.tipo == tipoSel) &&
                    (q.isEmpty() || e.nombre.lowercase().contains(q) || e.url.lowercase().contains(q) ||
                        e.host.lowercase().contains(q) || e.tipo.etiqueta.lowercase().contains(q))
            }
            return when (orden) {
                1 -> lista.sortedWith(compareBy<EnlaceEncontrado> { it.tamano < 0 }.thenByDescending { it.tamano })
                2 -> lista.sortedWith(compareBy<EnlaceEncontrado> { it.tamano < 0 }.thenBy { it.tamano })
                3 -> lista.sortedBy { it.nombre.lowercase() }
                4 -> lista.sortedWith(compareBy<EnlaceEncontrado> { it.tipo.ordinal }.thenBy { it.nombre.lowercase() })
                else -> lista
            }
        }

        fun guardar(items: List<EnlaceEncontrado>) {
            g.pedirTexto("Nombre de la lista", fuenteTitulo.ifBlank { "Lista de enlaces" }) { nombre ->
                val l = ListasEnlaces.guardar(nombre, fuenteUrl, items)
                if (l == null) g.avisar("No se pudo guardar (máximo " + ListasEnlaces.MAX_LISTAS + " listas)")
                else g.avisar("Lista guardada (" + l.items.size + " enlaces)")
            }
        }

        fun exportarMenu(items: List<EnlaceEncontrado>) {
            g.opciones(
                "Exportar " + items.size + " enlaces",
                listOf(
                    Pair<String, () -> Unit>("Archivo de texto (.txt)…", { g.exportar(Enlaces.texto(items), "txt", "text/plain", fuenteTitulo) }),
                    Pair<String, () -> Unit>("Archivo CSV (.csv)…", { g.exportar(Enlaces.csv(items, fuenteUrl), "csv", "text/csv", fuenteTitulo) }),
                    Pair<String, () -> Unit>("Copiar con nombres", { g.copiar(Enlaces.textoConNombres(items)) })
                )
            )
        }

        // Tamaños: se consultan con HEAD (sin descargar) los enlaces que no lo traen, y se puede filtrar por tamaño.
        fun medirTamanos(sub: List<EnlaceEncontrado>? = null) {
            val objetivo = sub ?: datos
            val m = medidor ?: MedidorTamanos(WebSettings.getDefaultUserAgent(act), ajustes.bloquearAnuncios, RedSegura.hostDe(fuenteUrl)).also { medidor = it }
            val hallados = HashMap<String, Long>()
            fun aplicar() {
                if (hallados.isEmpty()) return
                datos = datos.map { e -> hallados[e.url]?.let { e.conTamano(it) } ?: e }
                hallados.clear()
            }
            medidos = 0
            aMedir = objetivo.count { MedidorTamanos.medible(it) }
            if (aMedir == 0) {
                g.avisar("No hay enlaces cuyo tamaño falte")
                return
            }
            g.avisar("Consultando el tamaño de " + aMedir + " archivos…")
            m.medir(
                objetivo,
                { url, t -> hallados[url] = t },
                { hechos, _ ->
                    medidos = hechos
                    if (hechos % 25 == 0) {
                        aplicar()
                        refrescarTodo()
                    }
                },
                {
                    aplicar()
                    g.avisar("Tamaños consultados")
                    refrescarTodo()
                }
            )
        }

        fun filtroTamano() {
            fun poner(min: Int, max: Int) {
                minKbVista = min
                maxKbVista = max
                refrescarTodo()
            }
            g.opciones(
                "Filtrar por tamaño",
                listOf(
                    Pair<String, () -> Unit>("Sin filtro", { poner(0, 0) }),
                    Pair<String, () -> Unit>("Al menos 1 MB", { poner(1024, 0) }),
                    Pair<String, () -> Unit>("Al menos 10 MB", { poner(10240, 0) }),
                    Pair<String, () -> Unit>("Al menos 100 MB", { poner(102400, 0) }),
                    Pair<String, () -> Unit>("Menos de 1 MB", { poner(0, 1024) }),
                    Pair<String, () -> Unit>("Menos de 10 MB", { poner(0, 10240) })
                )
            )
        }

        fun menuOrden() {
            g.opciones(
                "Ordenar por",
                ETIQUETAS_ORDEN.mapIndexed { i, t ->
                    Pair<String, () -> Unit>((if (i == orden) "✓ " else "") + t, {
                        orden = i
                        limite = LOTE
                        limiteImagenes = LOTE_IMAGENES
                        limitesGrupo.clear()
                        refrescarTodo()
                    })
                }
            )
        }

        fun extraMas(): List<Pair<String, () -> Unit>> {
            val l = ArrayList<Pair<String, () -> Unit>>()
            if (medidor?.enMarcha == true) {
                l.add(Pair<String, () -> Unit>("Parar la consulta de tamaños (" + medidos + "/" + aMedir + ")", {
                    medidor?.cancelar()
                    refrescarTodo()
                }))
            } else {
                val faltan = datos.count { MedidorTamanos.medible(it) }
                if (faltan > 0) l.add(Pair<String, () -> Unit>("Consultar el tamaño de " + faltan + " archivos", { medirTamanos() }))
            }
            l.add(Pair<String, () -> Unit>("Filtrar por tamaño…", { filtroTamano() }))
            l.add(Pair<String, () -> Unit>("Ordenar por: " + ETIQUETAS_ORDEN[orden] + "…", { menuOrden() }))
            return l
        }

        fun menuGrupo(nombre: String, items: List<EnlaceEncontrado>) {
            val acc = ArrayList<Pair<String, () -> Unit>>()
            acc.add(Pair<String, () -> Unit>("Marcar los " + items.size + " enlaces", {
                seleccion = true
                marcados.addAll(items.map { it.url })
                refrescarTodo()
            }))
            acc.add(Pair<String, () -> Unit>("Copiar los " + items.size + " enlaces", {
                g.copiar(Enlaces.texto(items))
                g.avisar(items.size.toString() + " enlaces copiados")
            }))
            acc.add(Pair<String, () -> Unit>("Exportar o copiar con nombres…", { exportarMenu(items) }))
            val faltanGrupo = items.count { MedidorTamanos.medible(it) }
            if (faltanGrupo > 0 && medidor?.enMarcha != true) {
                acc.add(Pair<String, () -> Unit>("Consultar el tamaño de " + faltanGrupo + " archivos de este grupo", { medirTamanos(items) }))
            }
            if (nueva && !privada) acc.add(Pair<String, () -> Unit>("Guardar este grupo como lista…", { guardar(items) }))
            if (nombre == TipoEnlace.IMAGEN.etiqueta) {
                acc.add(Pair<String, () -> Unit>("Miniaturas: " + (if (ajustes.rastroMiniaturas) "sí (quitar)" else "no (mostrar)"), {
                    ajustes.rastroMiniaturas = !ajustes.rastroMiniaturas
                    refrescarTodo()
                }))
            }
            g.opciones(nombre.take(80), acc)
        }

        fun menuEnlace(e: EnlaceEncontrado) {
            val items = ArrayList<Pair<String, () -> Unit>>()
            items.add(Pair<String, () -> Unit>("Copiar enlace", { g.copiar(e.url) }))
            items.add(Pair<String, () -> Unit>("Copiar nombre", { g.copiar(e.nombre) }))
            if (g.hayAppPara(e) &&
                (e.tipo == TipoEnlace.MAGNET || e.tipo == TipoEnlace.MEGA || e.tipo == TipoEnlace.LISTA || e.tipo == TipoEnlace.VIDEO ||
                    e.tipo == TipoEnlace.AUDIO || e.tipo == TipoEnlace.TORRENT)
            ) {
                items.add(Pair<String, () -> Unit>("Abrir con otra app…", { g.abrirConApp(e, privada) }))
            }
            if (e.url.startsWith("http")) items.add(Pair<String, () -> Unit>("Abrir en una pestaña nueva", { g.nuevaPestana(e.url, privada) }))
            items.add(Pair<String, () -> Unit>("Compartir enlace", { g.compartir(e.url) }))
            g.opciones(e.nombre.take(80), items)
        }

        val zTitulo = h.zona()
        val campo = h.campo("Buscar en la lista", "") { t ->
            consulta = t
            limite = LOTE
        }
        val zFiltros = h.zona()
        val zLista = h.zona()

        fun pintarTitulo() {
            h.llenar(zTitulo) {
                val n = filtrados().size
                h.barraTitulo(n.toString() + " enlaces", null) { h.cerrar() }
                val ocultos = datos.size - datos.count { enlaceVisible(it) }
                val nuevos = if (previos == null) 0 else base().count { !previos.contains(it.url) }
                val sb = StringBuilder(fuenteTitulo.ifBlank { "Enlaces" }.take(40))
                if (nuevos > 0) sb.append(" · +").append(nuevos).append(" nuevos")
                if (ocultos > 0) sb.append(" · ").append(ocultos).append(" de otros sitios ocultos")
                if (minKbVista > 0 || maxKbVista > 0) {
                    sb.append(" · tamaño ").append(if (minKbVista > 0) "≥ " + textoKb(minKbVista) else "").append(if (minKbVista > 0 && maxKbVista > 0) " y " else "")
                        .append(if (maxKbVista > 0) "≤ " + textoKb(maxKbVista) else "")
                }
                val visibles = filtrados()
                val sel = if (seleccion && marcados.isNotEmpty()) visibles.filter { marcados.contains(it.url) } else visibles
                val conocidos = sel.filter { it.tamano >= 0 }
                if (conocidos.isNotEmpty()) {
                    sb.append(" · ").append(formatoTamano(conocidos.sumOf { it.tamano })).append(" (").append(conocidos.size).append(" de ")
                        .append(sel.size).append(if (seleccion && marcados.isNotEmpty()) " marcados" else "").append(" con tamaño)")
                }
                if (medidor?.enMarcha == true) sb.append(" · midiendo tamaños ").append(medidos).append("/").append(aMedir)
                h.nota(sb.toString())
                if (seleccion) {
                    h.barraAcciones(
                        marcados.size.toString() + " marcados",
                        listOf(
                            Triple("Todos", false, {
                                val v = filtrados()
                                if (v.isNotEmpty() && v.all { marcados.contains(it.url) }) v.forEach { marcados.remove(it.url) }
                                else v.forEach { marcados.add(it.url) }
                                refrescarTodo()
                            }),
                            Triple("Salir", false, {
                                seleccion = false
                                marcados.clear()
                                refrescarTodo()
                            })
                        )
                    )
                } else {
                    h.barraAcciones(
                        "",
                        listOf(
                            Triple("☑ Seleccionar", false, {
                                seleccion = true
                                refrescarTodo()
                            }),
                            Triple("Más", false, { menuMas(h, base(), filtrados(), nueva, deRastreo, fuenteTitulo, fuenteUrl, alCambiarTipos, alRepetirBusqueda, ::guardar, ::exportarMenu, extraMas()) { refrescarTodo() } })
                        )
                    )
                }
            }
        }

        fun pintarFiltros() {
            h.llenar(zFiltros) {
                val lista = base()
                val tiposPresentes = TipoEnlace.values().filter { t -> lista.any { it.tipo == t } }
                if (tiposPresentes.size > 1) {
                    val etiquetas = ArrayList<String>()
                    etiquetas.add("Todo " + lista.size)
                    for (t in tiposPresentes) etiquetas.add(t.etiqueta + " " + lista.count { it.tipo == t })
                    val sel = if (tipoSel == null) 0 else tiposPresentes.indexOfFirst { it == tipoSel }.let { if (it < 0) 0 else it + 1 }
                    h.chips(etiquetas, sel) { i ->
                        tipoSel = if (i == 0) null else tiposPresentes[i - 1]
                        limite = LOTE
                        refrescarTodo()
                    }
                }
                h.segmentos(modos.map { nombresModo[it] ?: "" }, modos.indexOf(agrupar).let { if (it < 0) 0 else it }) { i ->
                    agrupar = modos[i]
                    limite = LOTE
                    refrescarTodo()
                }
            }
        }

        fun fila(e: EnlaceEncontrado) {
            val nuevo = previos != null && !previos.contains(e.url)
            val sel: Boolean? = if (seleccion) marcados.contains(e.url) else null
            h.filaLista(
                e.tipo.etiqueta.take(1), tonoDe(e.tipo.etiqueta), e.nombre, (if (nuevo) "NUEVO · " else "") + lineaEnlace(e), sel,
                {
                    if (seleccion) {
                        if (!marcados.add(e.url)) marcados.remove(e.url)
                        refrescarTodo()
                    } else {
                        menuEnlace(e)
                    }
                },
                {
                    seleccion = true
                    marcados.add(e.url)
                    refrescarTodo()
                },
                null
            )
        }

        // Rejilla de miniaturas (solo imágenes): se descargan al pintarla, de 30 en 30.
        fun rejilla(items: List<EnlaceEncontrado>, lim: Int, mas: () -> Unit) {
            val mi = miniaturas ?: MiniaturasEnlaces(act, paleta, ajustes.bloquearAnuncios, WebSettings.getDefaultUserAgent(act), RedSegura.hostDe(fuenteUrl)).also { miniaturas = it }
            val mostradas = items.take(lim)
            var i = 0
            while (i < mostradas.size) {
                val celdas = ArrayList<View>()
                for (e in mostradas.subList(i, minOf(i + MiniaturasEnlaces.COLUMNAS, mostradas.size))) {
                    celdas.add(
                        mi.celda(
                            e, if (seleccion) marcados.contains(e.url) else null, e.origen.ifEmpty { fuenteUrl },
                            {
                                if (seleccion) {
                                    if (!marcados.add(e.url)) marcados.remove(e.url)
                                    refrescarTodo()
                                } else {
                                    menuEnlace(e)
                                }
                            },
                            {
                                seleccion = true
                                marcados.add(e.url)
                                refrescarTodo()
                            }
                        )
                    )
                }
                h.agregar(mi.fila(celdas, mi.lado()))
                i += MiniaturasEnlaces.COLUMNAS
            }
            if (items.size > mostradas.size) h.fila("Mostrar más", null, (items.size - mostradas.size).toString()) { mas() }
        }

        fun pintarLista() {
            miniaturas?.reiniciar()
            h.llenar(zLista) {
                val lista = filtrados()
                if (lista.isEmpty()) {
                    h.nota(if (consulta.isBlank()) "No hay enlaces con estos filtros." else "Nada coincide con la búsqueda.")
                } else {
                    if (agrupar == 0 && tipoSel == TipoEnlace.IMAGEN && ajustes.rastroMiniaturas) {
                        rejilla(lista, limiteImagenes) {
                            limiteImagenes += LOTE_IMAGENES
                            refrescarTodo()
                        }
                    } else if (agrupar == 0) {
                        var pintados = 0
                        for (e in lista) {
                            if (pintados >= limite) break
                            fila(e)
                            pintados++
                        }
                        if (lista.size > pintados) {
                            h.fila("Mostrar más", null, (lista.size - pintados).toString()) {
                                limite += LOTE
                                refrescarTodo()
                            }
                        }
                    } else {
                        val grupos = lista.groupBy {
                            when (agrupar) {
                                1 -> it.tipo.etiqueta
                                2 -> paginaDe(it)
                                else -> hostCorto(it)
                            }
                        }.entries.sortedByDescending { it.value.size }
                        // La primera vez, abiertos solo si son pocos; al buscar, todos abiertos para ver las coincidencias.
                        if (!iniciado) {
                            iniciado = true
                            if (lista.size <= 60) for (gr in grupos) abiertos.add(gr.key)
                        }
                        val buscando = consulta.isNotBlank()
                        for (gr in grupos) {
                            val abierto = buscando || abiertos.contains(gr.key)
                            val marcadosAqui = if (seleccion) gr.value.count { marcados.contains(it.url) } else 0
                            h.filaLista(
                                if (abierto) "▾" else "▸", tonoDe(gr.key), gr.key.take(48),
                                gr.value.size.toString() + " enlaces" + (if (marcadosAqui > 0) " · " + marcadosAqui + " marcados" else ""), null,
                                {
                                    if (!abiertos.remove(gr.key)) abiertos.add(gr.key)
                                    refrescarTodo()
                                },
                                { menuGrupo(gr.key, gr.value) },
                                { menuGrupo(gr.key, gr.value) }
                            )
                            if (abierto && agrupar == 1 && gr.key == TipoEnlace.IMAGEN.etiqueta && ajustes.rastroMiniaturas) {
                                val lim = limitesGrupo[gr.key] ?: LOTE_IMAGENES
                                rejilla(gr.value, lim) {
                                    limitesGrupo[gr.key] = lim + LOTE_IMAGENES
                                    refrescarTodo()
                                }
                            } else if (abierto) {
                                val lim = limitesGrupo[gr.key] ?: LOTE
                                var n = 0
                                for (e in gr.value) {
                                    if (n >= lim) break
                                    fila(e)
                                    n++
                                }
                                if (gr.value.size > n) {
                                    h.fila("Mostrar más", null, (gr.value.size - n).toString()) {
                                        limitesGrupo[gr.key] = lim + LOTE
                                        refrescarTodo()
                                    }
                                }
                            }
                        }
                    }
                }
                if (seleccion) h.agregar(View(act), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(120)))
            }
        }

        // Hoja inferior con las acciones sobre lo marcado: no bloquea la lista y se pliega a una tira.
        fun pintarAcciones() {
            val hayMarcas = seleccion && marcados.isNotEmpty()
            if (!hayMarcas) {
                hojaAcc?.cerrar()
                hojaAcc = null
                return
            }
            val sel = base().filter { marcados.contains(it.url) }
            var s = hojaAcc
            if (s == null) {
                val nueva2 = Hoja(act, paleta, privada, false)
                nueva2.atenuar(0f)
                nueva2.sinBloquearDetras()
                nueva2.fijarCancelable(false)
                nueva2.alCerrar { if (hojaAcc === nueva2) hojaAcc = null }
                hojaAcc = nueva2
                nueva2.mostrar()
                s = nueva2
            }
            s.limpiar()
            val peso = sel.filter { it.tamano >= 0 }.sumOf { it.tamano }
            s.encabezado(sel.size.toString() + " seleccionados" + (if (peso > 0) " · " + formatoTamano(peso) else ""))
            val acc = ArrayList<Triple<String, String, () -> Unit>>()
            acc.add(Triple("⧉", "Copiar", { g.copiar(Enlaces.texto(sel)); g.avisar(sel.size.toString() + " enlaces copiados") }))
            acc.add(Triple("⤴", "Compartir", { g.compartir(Enlaces.texto(sel)) }))
            acc.add(Triple("⬇", "Exportar", { exportarMenu(sel) }))
            if (nueva && !privada) acc.add(Triple("🔖", "Guardar", { guardar(sel) }))
            acc.add(Triple("🗑", "Quitar", {
                quitados.addAll(sel.map { it.url })
                marcados.clear()
                seleccion = false
                refrescarTodo()
            }))
            s.accesos(acc, acc.size)
        }

        refrescarTodo = {
            pintarTitulo()
            pintarFiltros()
            pintarLista()
            pintarAcciones()
        }
        campo.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(t: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun afterTextChanged(e: android.text.Editable?) {
                pintarTitulo()
                pintarLista()
            }
        })
        h.alCerrar {
            hojaAcc?.cerrar()
            hojaAcc = null
            medidor?.cancelar()
            miniaturas?.cerrar()
            miniaturas = null
        }
        refrescarTodo()
        h.mostrar()
    }

    private fun menuMas(
        h: Hoja, visiblesTodos: List<EnlaceEncontrado>, visibles: List<EnlaceEncontrado>, nueva: Boolean, deRastreo: Boolean,
        ft: String, fu: String, alCambiarTipos: (() -> Unit)?, alRepetirBusqueda: (() -> Unit)?,
        guardar: (List<EnlaceEncontrado>) -> Unit, exportar: (List<EnlaceEncontrado>) -> Unit,
        extra: List<Pair<String, () -> Unit>>, alCambiar: () -> Unit
    ) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(Pair<String, () -> Unit>("Copiar los " + visibles.size + " enlaces", { g.copiar(Enlaces.texto(visibles)) }))
        items.add(Pair<String, () -> Unit>("Exportar o copiar con nombres…", { exportar(visibles) }))
        items.addAll(extra)
        if (visiblesTodos.any { it.tipo == TipoEnlace.IMAGEN }) {
            items.add(Pair<String, () -> Unit>("Miniaturas de imágenes: " + (if (ajustes.rastroMiniaturas) "sí" else "no"), {
                ajustes.rastroMiniaturas = !ajustes.rastroMiniaturas
                alCambiar()
            }))
        }
        if (nueva) {
            items.add(Pair<String, () -> Unit>("Guardar esta lista para después…", { guardar(visibles) }))
            items.add(Pair<String, () -> Unit>("Incluir archivos de otros sitios: " + (if (ajustes.enlacesOtros) "sí" else "no"), {
                ajustes.enlacesOtros = !ajustes.enlacesOtros
                alCambiar()
            }))
            if (!deRastreo && alRepetirBusqueda != null) {
                items.add(Pair<String, () -> Unit>("Filtro propio: " + ajustes.enlacesPropio.ifBlank { "ninguno" }.take(30) + "…", {
                    g.pedirTexto("Filtro propio (extensiones, texto o /regex/, separados por comas)", ajustes.enlacesPropio) { t ->
                        ajustes.enlacesPropio = t
                        h.cerrar()
                        alRepetirBusqueda()
                    }
                }))
            }
            if (!deRastreo && alCambiarTipos != null) {
                items.add(Pair<String, () -> Unit>("Cambiar tipos a buscar…", {
                    h.cerrar()
                    alCambiarTipos()
                }))
            }
        }
        g.opciones("Enlaces", items)
    }
}
