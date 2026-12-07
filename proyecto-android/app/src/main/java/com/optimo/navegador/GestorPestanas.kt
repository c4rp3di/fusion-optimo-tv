package com.optimo.navegador

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout

/** Lo que el gestor de pestañas necesita de MainActivity. */
interface AnfitrionPestanas {
    fun pestanas(): List<Pestana>
    fun actual(): Pestana?
    fun titulo(p: Pestana): String
    fun sonando(): Pestana?
    fun activar(p: Pestana)
    fun cerrar(p: Pestana)
    fun silenciar(p: Pestana)

    /** Duerme la pestaña (libera su memoria); [alTerminar] recibe false si no se pudo (suena, formulario sin enviar…). */
    fun dormir(p: Pestana, alTerminar: (Boolean) -> Unit)
    fun nueva(privada: Boolean)
    fun cerradas(): Int
    fun reabrir()
    fun cerrarTodas()

    /** Coloca la pestaña en la posición [indice] de la lista real (las fijadas siempre delante). */
    fun mover(p: Pestana, indice: Int)

    /** Fija o suelta la pestaña (ver [GruposPestanas.fijar]). */
    fun fijar(p: Pestana, fija: Boolean)
    fun marcar(p: Pestana): Boolean

    /** Miniatura guardada de la pestaña (nunca de las privadas), o null. */
    fun miniatura(p: Pestana): android.graphics.Bitmap?

    /** Toma la miniatura de la pestaña activa (para que aparezca al abrir el gestor). */
    fun capturarActual()

    /** Pregunta a las páginas si suenan y llama a [alCambiar] si algo cambió. */
    fun comprobarSonido(alCambiar: () -> Unit)

    /** Milisegundos desde que se usó la pestaña. */
    fun usoHace(p: Pestana): Long
    fun compartir(url: String)
    fun copiar(url: String)
    fun avisar(texto: String)
}

/**
 * Gestor de pestañas: lista agrupada por sitio o plana, o cuadrícula; filtros (sonando, dormidas, privadas, duplicadas),
 * búsqueda, selección múltiple (mantén pulsado) y acciones por pestaña. Pensado para decenas de pestañas.
 */
class GestorPestanas(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionPestanas,
    private val privada: Boolean
) {
    companion object {
        private val FILTROS = listOf("Todas", "Sonando", "Dormidas", "Privadas", "Duplicadas")
        private val ORDENES = listOf("Apertura", "Último uso", "Nombre", "Sitio")
        private const val ORDEN_USO = 1
    }

    private val hoja = Hoja(act, paleta, privada, true)
    private val prefs = act.getSharedPreferences("optimo_pestanas", android.content.Context.MODE_PRIVATE)
    private val ui = Handler(Looper.getMainLooper())
    private var filtro = 0
    private var consulta = ""
    private val seleccion = LinkedHashSet<Int>()
    private val plegados = HashSet<String>()
    private lateinit var zonaLista: LinearLayout
    private lateinit var zonaSel: LinearLayout

    /** Cómo se agrupa la lista: 0 por sitio, 1 por grupo, 2 sin agrupar (y entonces se puede arrastrar). */
    private var vista: Int
        get() = prefs.getInt("vista", if (prefs.getBoolean("agrupar", true)) 0 else 2).coerceIn(0, 2)
        set(v) {
            prefs.edit().putInt("vista", v).apply()
        }
    private var cuadricula: Boolean
        get() = prefs.getBoolean("cuadricula", false)
        set(v) {
            prefs.edit().putBoolean("cuadricula", v).apply()
        }

    /** Orden de la lista: 0 apertura, 1 último uso, 2 nombre, 3 sitio. Se recuerda entre sesiones. */
    private var orden: Int
        get() = prefs.getInt("orden", 0).coerceIn(0, ORDENES.size - 1)
        set(v) {
            prefs.edit().putInt("orden", v).apply()
        }

    /** Sentido invertido: por defecto de menor a mayor (más antigua primero, A→Z) y, en «Último uso», la más reciente primero. */
    private var ordenInverso: Boolean
        get() = prefs.getBoolean("orden_inverso", false)
        set(v) {
            prefs.edit().putBoolean("orden_inverso", v).apply()
        }

    fun mostrar() {
        g.capturarActual()
        pintarTodo()
        hoja.interceptarAtras {
            if (seleccion.isNotEmpty()) {
                seleccion.clear()
                pintarLista()
            } else {
                hoja.cerrar()
            }
            true
        }
        hoja.mostrar()
        // Qué pestañas suenan: se pregunta a las páginas y se refresca la lista si algo cambió.
        g.comprobarSonido { ui.post { pintarLista() } }
    }

    private fun repintarTodo() {
        ui.post { pintarTodo() }
    }

    private fun confirmar(titulo: String, mensaje: String, boton: String, aviso: Boolean = true, accion: () -> Unit) {
        Dialogos.confirmar(act, paleta, privada, titulo, mensaje, boton, aviso, accion)
    }

    // ---------------------------------------------------------------- datos

    private fun host(p: Pestana): String = when {
        p.inicio -> "Optimo"
        p.url.startsWith("http") -> ReglasUsuario.clave(Omnibox.hostDe(p.url))
        else -> ""
    }

    private fun claveDuplicada(p: Pestana): String? {
        if (!p.url.startsWith("http")) return null
        return p.url.substringBefore('#').trimEnd('/')
    }

    /** Pestañas repetidas (misma dirección sin «#» ni barra final) que sobran: se conserva la activa o, si no, la primera. */
    private fun sobrantes(): List<Pestana> {
        val grupos = LinkedHashMap<String, MutableList<Pestana>>()
        for (p in g.pestanas()) {
            val k = claveDuplicada(p) ?: continue
            grupos.getOrPut(k + "|" + p.privada) { ArrayList() }.add(p)
        }
        val r = ArrayList<Pestana>()
        for (l in grupos.values) {
            if (l.size < 2) continue
            val quedarse = l.firstOrNull { it === g.actual() } ?: l.firstOrNull { it.fijada } ?: l[0]
            for (p in l) if (p !== quedarse && !p.fijada) r.add(p)
        }
        return r
    }

    private fun esDuplicada(p: Pestana): Boolean {
        val k = claveDuplicada(p) ?: return false
        return g.pestanas().count { claveDuplicada(it) == k && it.privada == p.privada } > 1
    }

    private fun cumpleFiltro(p: Pestana): Boolean = when (filtro) {
        1 -> p === g.sonando() || p.suena
        2 -> p.suspendida
        3 -> p.privada
        4 -> esDuplicada(p)
        else -> true
    }

    private fun filtradas(): List<Pestana> {
        val q = consulta.trim().lowercase()
        val r = g.pestanas().filter { p ->
            cumpleFiltro(p) && (q.isEmpty() || g.titulo(p).lowercase().contains(q) || p.url.lowercase().contains(q))
        }
        return ordenar(r)
    }

    /** Ordena según el criterio elegido. La lista de pestañas viene en orden de apertura. */
    private fun ordenar(l: List<Pestana>): List<Pestana> {
        val letras = java.text.Collator.getInstance(java.util.Locale("es"))
        val porDefecto: Comparator<Pestana> = when (orden) {
            1 -> compareByDescending<Pestana> { it.ultimoUsoMs }
            2 -> Comparator { a, b -> letras.compare(g.titulo(a), g.titulo(b)) }
            3 -> Comparator { a, b ->
                val c = letras.compare(host(a), host(b))
                if (c != 0) c else letras.compare(g.titulo(a), g.titulo(b))
            }
            else -> return (if (ordenInverso) l.reversed() else l).sortedBy { if (it.fijada) 0 else 1 }
        }
        val c = if (ordenInverso) porDefecto.reversed() else porDefecto
        // Las fijadas van siempre delante (la ordenación es estable).
        return l.sortedWith(c).sortedBy { if (it.fijada) 0 else 1 }
    }

    private fun etiquetasOrden(): List<String> = ORDENES.mapIndexed { i, e ->
        if (i != orden) e else e + (if (i == ORDEN_USO) (if (ordenInverso) " ↑" else " ↓") else (if (ordenInverso) " ↓" else " ↑"))
    }

    private fun hace(ms: Long): String {
        val min = ms / 60000L
        return when {
            min < 1 -> "ahora"
            min < 60 -> "hace " + min + " min"
            min < 1440 -> "hace " + (min / 60) + " h"
            else -> "hace " + (min / 1440) + " d"
        }
    }

    private fun detalle(p: Pestana): String {
        val partes = ArrayList<String>()
        val h = host(p)
        // El altavoz va primero: la línea se recorta por el final y con «fijada» o el grupo delante se perdía.
        if (p.silenciada) partes.add("🔇 silenciada") else if (p === g.sonando() || p.suena) partes.add("🔊 suena")
        partes.add(if (p.privada) "privada" + (if (h.isNotEmpty()) " · " + h else "") else if (h.isNotEmpty()) h else "sin dirección")
        partes.add(if (p === g.actual()) "activa" else hace(g.usoHace(p)))
        if (p.fijada) partes.add("📌 fijada")
        GruposPestanas.porId(p.grupo)?.let { partes.add(GruposPestanas.marca(it)) }
        if (p.suspendida) partes.add("💤 dormida")
        return partes.joinToString(" · ")
    }

    // ---------------------------------------------------------------- estructura

    private fun pintarTodo() {
        hoja.limpiar()
        val todas = g.pestanas()
        GruposPestanas.podar(todas)
        val privadas = todas.count { it.privada }
        val cabecera = LinearLayout(act)
        cabecera.orientation = LinearLayout.HORIZONTAL
        cabecera.gravity = android.view.Gravity.CENTER_VERTICAL
        cabecera.setPadding(0, 0, 0, 0)
        val titulo = android.widget.TextView(act)
        titulo.text = "Pestañas · " + todas.count { !esNueva(it) } + (if (privadas > 0) " (" + privadas + " privadas)" else "")
        titulo.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 19f)
        titulo.setTextColor(paleta.texto)
        titulo.typeface = android.graphics.Typeface.DEFAULT_BOLD
        titulo.setPadding(dpi(4), 0, 0, 0)
        cabecera.addView(titulo, LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        cabecera.addView(hoja.botonIcono(if (cuadricula) "☰" else "▦") {
            cuadricula = !cuadricula
            pintarLista()
            repintarTodo()
        }, LinearLayout.LayoutParams(dpi(44), dpi(44)))
        cabecera.addView(hoja.botonIcono("✕") { hoja.cerrar() }, LinearLayout.LayoutParams(dpi(44), dpi(44)))
        hoja.agregar(cabecera)

        val acciones = arrayListOf(
            Triple("＋ Nueva", false, { cerrarYHacer { g.nueva(false) } }),
            Triple("🕶 Privada", false, { cerrarYHacer { g.nueva(true) } }),
            Triple("↩ Cerradas " + g.cerradas(), false, { cerrarYHacer { g.reabrir() } }),
            Triple("✕ Cerrar todas", true, { cerrarTodas() })
        )
        // Todas las acciones caben a la vista, repartidas a partes iguales; «⋯» solo aparece si hay más (repetidas, dormidas).
        val hayMas = sobrantes().isNotEmpty() || todas.any { it.suspendida }
        if (hayMas) acciones.add(Triple("⋯", false, { menuGeneral() }))
        hoja.barraAcciones("", acciones, true)
        hoja.campo("Buscar por título o dirección", consulta) { t ->
            consulta = t
            pintarLista()
        }
        val etiquetas = ArrayList<String>()
        for ((i, f) in FILTROS.withIndex()) {
            val n = when (i) {
                1 -> todas.count { it === g.sonando() || it.suena }
                2 -> todas.count { it.suspendida }
                3 -> privadas
                4 -> sobrantes().size
                else -> todas.size
            }
            etiquetas.add(if (i == 0 || n > 0) f + " " + n else f)
        }
        hoja.chips(etiquetas, filtro) { i ->
            filtro = i
            seleccion.clear()
            pintarTodo()
        }
        hoja.chips(listOf("Por sitio", "Por grupo", "Sin agrupar", if (seleccion.isNotEmpty()) "✓ Elegir" else "Elegir"), vista) { i ->
            when (i) {
                0, 1, 2 -> vista = i
                else -> {
                    if (seleccion.isEmpty()) {
                        val a = g.actual()
                        if (a != null) seleccion.add(a.id)
                    } else {
                        seleccion.clear()
                    }
                }
            }
            pintarTodo()
        }
        hoja.chips(etiquetasOrden(), orden) { i ->
            if (i == orden) {
                ordenInverso = !ordenInverso
            } else {
                orden = i
                ordenInverso = false
            }
            pintarTodo()
        }
        zonaSel = hoja.zona()
        zonaLista = hoja.zona()
        pintarLista()
    }

    private fun cerrarTodas() {
        val fijadas = g.pestanas().count { it.fijada }
        val resto = g.pestanas().size - fijadas
        if (resto == 0) {
            g.avisar("Todas las pestañas están fijadas")
            return
        }
        val msg = if (fijadas > 0) "Se cerrarán $resto pestañas; las $fijadas fijadas se conservan." else "Se cerrarán las " + resto + " pestañas y se abrirá una nueva."
        confirmar("Cerrar todas", msg, "Cerrar todas") {
            hoja.cerrar()
            g.cerrarTodas()
        }
    }

    private fun dpi(v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    private fun cerrarYHacer(accion: () -> Unit) {
        hoja.cerrar()
        accion()
    }

    private fun alternarSeleccion(p: Pestana) {
        if (!seleccion.remove(p.id)) seleccion.add(p.id)
        pintarLista()
    }

    private fun pintarLista() {
        hoja.llenar(zonaSel) { pintarSeleccion() }
        hoja.llenar(zonaLista) {
            val lista = filtradas().filter { !esNueva(it) }
            // «Nueva pestaña» no depende de filtros ni de la búsqueda: está siempre, la última.
            val nueva = g.pestanas().firstOrNull { esNueva(it) }
            val conNueva = seleccion.isEmpty()
            if (lista.isEmpty()) {
                hoja.nota(if (consulta.isEmpty() && filtro == 0) "No hay más pestañas." else "Ninguna pestaña coincide.")
                if (conNueva) {
                    if (cuadricula) hoja.cuadricula(listOf(if (nueva != null) ficha(nueva) else fichaNueva())) else if (nueva != null) fila(nueva) else filaNueva()
                }
                return@llenar
            }
            if (cuadricula) {
                val extra = if (!conNueva) emptyList() else listOf(if (nueva != null) ficha(nueva) else fichaNueva())
                hoja.cuadricula(lista.map { ficha(it) } + extra)
            } else if (vista == 0) {
                val grupos = LinkedHashMap<String, MutableList<Pestana>>()
                for (p in lista) {
                    val h = if (p.privada) "Privadas" else if (host(p).isNotEmpty()) host(p) else "Sin dirección"
                    grupos.getOrPut(h) { ArrayList() }.add(p)
                }
                for ((h, ps) in grupos) cabeceraGrupo("s" + h, h, ps, null)
            } else if (vista == 1) {
                pintarPorGrupo(lista)
            } else {
                // Arrastrar solo cuando la lista es la real: sin filtro, sin búsqueda, en orden de apertura y sin elegir.
                val arrastrable = orden == 0 && !ordenInverso && filtro == 0 && consulta.isBlank() && seleccion.isEmpty()
                for (p in lista) fila(p, arrastrable)
            }
            if (!cuadricula && conNueva) {
                if (nueva != null) fila(nueva) else filaNueva()
            }
        }
    }

    // ---------------------------------------------------------------- filas

    private fun letra(p: Pestana): String {
        val h = host(p)
        val t = if (h.isNotEmpty()) h else g.titulo(p)
        return if (t.isEmpty()) "•" else t.substring(0, 1).uppercase()
    }

    private fun tono(p: Pestana): Int {
        val gr = GruposPestanas.porId(p.grupo)
        return if (gr != null) GruposPestanas.colorDe(gr) else tonoDe(host(p).ifEmpty { g.titulo(p) })
    }

    private fun fila(p: Pestana, arrastrable: Boolean = false) {
        hoja.filaLista(
            letra(p), tono(p), nombre(p), detalle(p),
            if (seleccion.isEmpty()) null else seleccion.contains(p.id),
            {
                if (seleccion.isNotEmpty()) {
                    alternarSeleccion(p)
                } else {
                    hoja.cerrar()
                    g.activar(p)
                }
            },
            { alternarSeleccion(p) },
            { menuPestana(p) },
            if (seleccion.isEmpty() && !p.fijada && !esNueva(p)) {
                {
                    g.cerrar(p)
                    repintarTodo()
                }
            } else {
                null
            },
            if (arrastrable) {
                { destino ->
                    g.mover(p, destino)
                    pintarLista()
                }
            } else {
                null
            }
        )
    }

    private fun ficha(p: Pestana): Hoja.Ficha = Hoja.Ficha(
        letra(p), tono(p), nombre(p), detalle(p),
        if (seleccion.isEmpty()) null else seleccion.contains(p.id), p === g.actual(),
        {
            if (seleccion.isNotEmpty()) {
                alternarSeleccion(p)
            } else {
                hoja.cerrar()
                g.activar(p)
            }
        },
        { alternarSeleccion(p) },
        if (seleccion.isEmpty() && !p.fijada && !esNueva(p)) {
            {
                g.cerrar(p)
                repintarTodo()
            }
        } else {
            null
        },
        g.miniatura(p),
        p.inicio
    )

    /** Una pestaña que muestra la pantalla de inicio es la entrada «Nueva pestaña»: no se cierra y va siempre al final. */
    private fun nombre(p: Pestana): String = if (p.inicio) "Nueva pestaña" else g.titulo(p)

    /** La entrada fija «Nueva pestaña»: la pantalla de inicio normal, siempre presente y siempre la última. */
    private fun esNueva(p: Pestana): Boolean = p.inicio && !p.privada

    private fun fichaNueva(): Hoja.Ficha = Hoja.Ficha(
        "＋", paleta.tenue, "Nueva pestaña", "", null, false, { cerrarYHacer { g.nueva(false) } }, null, null, null, true
    )

    private fun filaNueva() {
        hoja.fila("Nueva pestaña", null, null, false, "＋") { cerrarYHacer { g.nueva(false) } }
    }

    /**
     * Cabecera de un grupo (de sitio o con nombre) con sus pestañas debajo (plegable); «Cerrar grupo» cierra las que no están fijadas.
     * [editar] añade el botón «Editar» (grupos con nombre).
     */
    private fun cabeceraGrupo(clave: String, rotulo: String, ps: List<Pestana>, editar: (() -> Unit)?) {
        val plegado = plegados.contains(clave)
        val acciones = ArrayList<Triple<String, Boolean, () -> Unit>>()
        acciones.add(Triple(if (plegado) "Ver" else "Plegar", false, {
            if (!plegados.remove(clave)) plegados.add(clave)
            pintarLista()
        }))
        if (editar != null) acciones.add(Triple("Editar", false, editar))
        acciones.add(Triple("Cerrar grupo", true, { cerrarGrupo(rotulo, ps) }))
        hoja.barraAcciones((if (plegado) "▸ " else "▾ ") + rotulo + " · " + ps.size, acciones)
        if (!plegado) for (p in ps) fila(p)
    }

    /** Vista «Por grupo»: cada grupo con nombre y, al final, las pestañas sin grupo. */
    private fun pintarPorGrupo(lista: List<Pestana>) {
        val sin = ArrayList<Pestana>()
        val por = LinkedHashMap<Int, MutableList<Pestana>>()
        for (p in lista) {
            if (GruposPestanas.porId(p.grupo) != null) por.getOrPut(p.grupo) { ArrayList() }.add(p) else sin.add(p)
        }
        for (gr in GruposPestanas.lista) {
            val ps = por[gr.id] ?: continue
            cabeceraGrupo("g" + gr.id, GruposPestanas.marca(gr), ps, { menuGrupo(gr) })
        }
        if (sin.isNotEmpty()) cabeceraGrupo("sin", if (por.isEmpty()) "Sin grupo (elige pestañas y «Agrupar»)" else "Sin grupo", sin, null)
    }

    private fun cerrarGrupo(h: String, ps: List<Pestana>) {
        val cerrables = ps.filter { !it.fijada }
        val fijadas = ps.size - cerrables.size
        val hacer = {
            for (p in cerrables.toList()) g.cerrar(p)
            g.avisar(
                cerrables.size.toString() + (if (cerrables.size == 1) " pestaña cerrada" else " pestañas cerradas") +
                    (if (fijadas > 0) " ($fijadas fijadas se conservan)" else "")
            )
            repintarTodo()
        }
        if (cerrables.isEmpty()) {
            g.avisar("Todas las pestañas del grupo están fijadas")
        } else if (cerrables.size > 1) {
            confirmar("Cerrar " + h, "Se cerrarán " + cerrables.size + " pestañas" + (if (fijadas > 0) " (las $fijadas fijadas se conservan)." else "."), "Cerrar") { hacer() }
        } else {
            hacer()
        }
    }

    // ---------------------------------------------------------------- fijar y grupos

    private fun fijarElegidas() {
        val l = elegidas()
        if (l.isEmpty()) return
        val fija = l.any { !it.fijada }
        for (p in l) g.fijar(p, fija)
        g.avisar(if (fija) l.size.toString() + " fijadas" else l.size.toString() + " soltadas")
        seleccion.clear()
        repintarTodo()
    }

    /** Elegir a qué grupo van [ps]: uno existente o uno nuevo (nombre y color). Las privadas no se agrupan. */
    private fun elegirGrupo(ps: List<Pestana>) {
        val validas = ps.filter { !it.privada }
        if (validas.isEmpty()) {
            g.avisar("Las pestañas privadas no se pueden agrupar")
            return
        }
        val l = ArrayList<Triple<String, Boolean, () -> Unit>>()
        for (gr in GruposPestanas.lista) {
            l.add(Triple(GruposPestanas.marca(gr), false, { asignarGrupo(validas, gr) }))
        }
        l.add(Triple("＋ Nuevo grupo…", false, { nuevoGrupo(validas) }))
        Dialogos.acciones(act, paleta, privada, "Agrupar " + validas.size + (if (validas.size == 1) " pestaña" else " pestañas"), l)
    }

    private fun nuevoGrupo(ps: List<Pestana>) {
        Dialogos.texto(act, paleta, privada, "Nombre del grupo", "") { nombre ->
            elegirColor("Color de «" + nombre + "»") { c -> asignarGrupo(ps, GruposPestanas.nuevo(nombre, c)) }
        }
    }

    private fun elegirColor(titulo: String, alElegir: (Int) -> Unit) {
        val l = GruposPestanas.COLORES.mapIndexed { i, c -> Triple(c.first + " " + c.second, false, { alElegir(i) }) }
        Dialogos.acciones(act, paleta, privada, titulo, l)
    }

    private fun asignarGrupo(ps: List<Pestana>, gr: GruposPestanas.Grupo) {
        for (p in ps) p.grupo = gr.id
        g.avisar(ps.size.toString() + (if (ps.size == 1) " pestaña en " else " pestañas en ") + gr.nombre)
        seleccion.clear()
        vista = 1
        repintarTodo()
    }

    private fun quitarDeGrupo(ps: List<Pestana>) {
        for (p in ps) p.grupo = 0
        seleccion.clear()
        repintarTodo()
    }

    private fun menuGrupo(gr: GruposPestanas.Grupo) {
        val l = ArrayList<Triple<String, Boolean, () -> Unit>>()
        l.add(Triple("Renombrar…", false, {
            Dialogos.texto(act, paleta, privada, "Nombre del grupo", gr.nombre) { n ->
                gr.nombre = n
                repintarTodo()
            }
        }))
        l.add(Triple("Cambiar el color…", false, {
            elegirColor("Color de «" + gr.nombre + "»") { c ->
                gr.color = c
                repintarTodo()
            }
        }))
        l.add(Triple("Deshacer el grupo (las pestañas se conservan)", false, {
            GruposPestanas.disolver(gr, g.pestanas())
            repintarTodo()
        }))
        Dialogos.acciones(act, paleta, privada, GruposPestanas.marca(gr), l)
    }

    // ---------------------------------------------------------------- selección y menús

    private fun elegidas(): List<Pestana> = g.pestanas().filter { seleccion.contains(it.id) }

    private fun pintarSeleccion() {
        if (seleccion.isEmpty()) {
            val sob = sobrantes().size
            if (sob > 0) {
                hoja.barraAcciones(
                    sob.toString() + (if (sob == 1) " pestaña repetida" else " pestañas repetidas"),
                    listOf(Triple("Cerrar repetidas", true, { cerrarRepetidas() }))
                )
            }
            return
        }
        hoja.barraAcciones(
            seleccion.size.toString() + (if (seleccion.size == 1) " elegida" else " elegidas"),
            listOf(
                Triple("Todas", false, {
                    for (p in filtradas()) seleccion.add(p.id)
                    pintarLista()
                }),
                Triple("＋ Marcadores", false, { marcarElegidas() }),
                Triple("Dormir", false, { dormirElegidas() }),
                Triple("Cerrar", true, { cerrarElegidas() }),
                Triple("✕", false, {
                    seleccion.clear()
                    repintarTodo()
                })
            )
        )
        val l = elegidas()
        hoja.barraAcciones(
            "",
            listOf(
                Triple(if (l.isNotEmpty() && l.all { it.fijada }) "📌 Soltar" else "📌 Fijar", false, { fijarElegidas() }),
                Triple("📁 Agrupar…", false, { elegirGrupo(l) }),
                Triple("Sin grupo", false, { quitarDeGrupo(l) })
            ),
            true
        )
    }

    private fun cerrarElegidas() {
        val l = elegidas()
        confirmar("Cerrar " + l.size, "Se cerrarán " + l.size + (if (l.size == 1) " pestaña." else " pestañas."), "Cerrar") {
            for (p in l) g.cerrar(p)
            seleccion.clear()
            g.avisar(l.size.toString() + (if (l.size == 1) " pestaña cerrada" else " pestañas cerradas"))
            repintarTodo()
        }
    }

    private fun marcarElegidas() {
        var n = 0
        for (p in elegidas()) if (g.marcar(p)) n++
        g.avisar(if (n == 0) "No se añadió ninguna (ya estaban o no son webs)" else n.toString() + " añadidas a marcadores")
        seleccion.clear()
        repintarTodo()
    }

    private fun dormirElegidas() {
        val l = elegidas()
        var pendientes = l.size
        var hechas = 0
        if (pendientes == 0) return
        for (p in l) {
            g.dormir(p) { ok ->
                if (ok) hechas++
                pendientes--
                if (pendientes == 0) {
                    g.avisar(if (hechas == 0) "No se pudo dormir ninguna (activa, suena o tiene texto sin enviar)" else hechas.toString() + " dormidas")
                    seleccion.clear()
                    repintarTodo()
                }
            }
        }
    }

    private fun cerrarRepetidas() {
        val l = sobrantes()
        confirmar("Cerrar repetidas", "Se cerrarán " + l.size + " pestañas con la misma dirección que otra. Se conserva una de cada.", "Cerrar") {
            for (p in l) g.cerrar(p)
            g.avisar(l.size.toString() + " cerradas")
            repintarTodo()
        }
    }

    private fun menuGeneral() {
        val l = ArrayList<Triple<String, Boolean, () -> Unit>>()
        val sob = sobrantes().size
        if (sob > 0) l.add(Triple("Cerrar repetidas ($sob)", false, { cerrarRepetidas() }))
        val dormidas = g.pestanas().filter { it.suspendida && !it.fijada }
        if (dormidas.isNotEmpty()) {
            l.add(Triple("Cerrar las dormidas (" + dormidas.size + ")", true, {
                confirmar("Cerrar dormidas", "Se cerrarán " + dormidas.size + " pestañas dormidas.", "Cerrar") {
                    for (p in dormidas) g.cerrar(p)
                    repintarTodo()
                }
            }))
        }
        Dialogos.acciones(act, paleta, privada, "Pestañas", l)
    }

    private fun menuPestana(p: Pestana) {
        val l = ArrayList<Triple<String, Boolean, () -> Unit>>()
        l.add(Triple("Abrir", false, { cerrarYHacer { g.activar(p) } }))
        if (p === g.sonando() || p.suena) {
            l.add(Triple(if (p.silenciada) "Activar el sonido" else "Silenciar", false, {
                g.silenciar(p)
                pintarLista()
            }))
        }
        if (p.url.startsWith("http")) {
            l.add(Triple("＋ Añadir a marcadores", false, {
                g.avisar(if (g.marcar(p)) "Marcador guardado" else "Ya estaba en marcadores")
            }))
            l.add(Triple("Copiar dirección", false, { g.copiar(p.url) }))
            l.add(Triple("Compartir…", false, { g.compartir(p.url) }))
        }
        l.add(Triple(if (p.fijada) "📌 Soltar" else "📌 Fijar (al principio, sin cierres en bloque)", false, {
            g.fijar(p, !p.fijada)
            repintarTodo()
        }))
        if (!p.privada) {
            l.add(Triple(if (p.grupo != 0) "📁 Cambiar de grupo…" else "📁 Agrupar…", false, { elegirGrupo(listOf(p)) }))
            if (p.grupo != 0) l.add(Triple("Quitar del grupo", false, { quitarDeGrupo(listOf(p)) }))
        }
        l.add(Triple("↑ Mover al principio", false, {
            g.mover(p, 0)
            repintarTodo()
        }))
        l.add(Triple("↓ Mover al final", false, {
            g.mover(p, g.pestanas().size - 1)
            repintarTodo()
        }))
        if (!p.suspendida && p !== g.actual()) {
            l.add(Triple("Dormir (liberar memoria)", false, {
                g.dormir(p) { ok ->
                    g.avisar(if (ok) "Pestaña dormida" else "No se puede dormir ahora (suena o tiene texto sin enviar)")
                    repintarTodo()
                }
            }))
        }
        val h = host(p)
        if (h.isNotEmpty() && !p.privada && !p.inicio) {
            val mismas = g.pestanas().filter { it !== p && !it.privada && !it.fijada && host(it) == h }
            if (mismas.isNotEmpty()) {
                l.add(Triple("Cerrar las demás de " + h + " (" + mismas.size + ")", true, {
                    confirmar("Cerrar las demás de " + h, "Se cerrarán " + mismas.size + " pestañas.", "Cerrar") {
                        for (q in mismas) g.cerrar(q)
                        repintarTodo()
                    }
                }))
            }
        }
        l.add(Triple("Cerrar esta pestaña", true, {
            val cerrar = {
                g.cerrar(p)
                repintarTodo()
            }
            if (p.fijada) confirmar("Cerrar pestaña fijada", "«" + g.titulo(p) + "» está fijada.", "Cerrar") { cerrar() } else cerrar()
        }))
        Dialogos.acciones(act, paleta, privada, g.titulo(p), l)
    }
}
