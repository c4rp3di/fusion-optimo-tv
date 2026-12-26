package com.optimo.navegador

import android.app.Activity
import android.widget.LinearLayout

/** Lo que el buscador universal necesita de MainActivity: datos abiertos y acciones sobre ellos. */
interface AnfitrionBuscador : ConCopia, ConCompartir {
    fun pestanas(): List<Pestana>
    fun activa(): Pestana?
    fun activar(p: Pestana)
    fun cerrar(p: Pestana)

    /** Pestañas cerradas recientes: (dirección, título). */
    fun cerradas(): List<Pair<String, String>>
    fun reabrirCerrada(url: String)
    fun marcadores(): Marcadores
    fun historial(): List<Entrada>
    fun descargas(): List<RegistroDescarga>

    /** [donde]: 0 en esta pestaña, 1 en una pestaña nueva, 2 en una pestaña privada nueva. */
    fun abrirUrl(url: String, donde: Int)
    fun editarMarcador(m: Marcador)
    fun abrirDescarga(r: RegistroDescarga)
    fun compartirDescarga(r: RegistroDescarga)
    fun abrirGuardada(pg: PaginaGuardada)
    fun verLista(l: ListaEnlaces)

    /** Abre el editor de reglas del sitio ([host] vacío: todas las reglas). */
    fun editarRegla(host: String)
    fun ejecutar(a: AccionMenu)
    fun abrirMenu(pagina: String)
}

enum class TipoBusqueda(val etiqueta: String, val icono: String, val alias: List<String>) {
    PESTANA("Pestañas abiertas", "▢", listOf("pestanas", "pestana", "tabs", "abiertas")),
    CERRADA("Pestañas cerradas", "↺", listOf("cerradas", "cerrada")),
    MARCADOR("Marcadores", "🔖", listOf("marcadores", "marcador", "favoritos", "carpetas")),
    HISTORIAL("Historial", "🕘", listOf("historial", "visitadas")),
    DESCARGA("Descargas", "⬇", listOf("descargas", "descarga", "archivos")),
    GUARDADA("Páginas guardadas", "📥", listOf("guardadas", "paginas", "offline")),
    LISTA("Listas de enlaces", "🔗", listOf("listas", "enlaces", "rastreos")),
    REGLA("Reglas", "🧩", listOf("reglas", "regla", "css", "ocultar", "permisos")),
    AJUSTE("Ajustes", "⚙", listOf("ajustes", "opciones", "menu", "configuracion"))
}

/** Un resultado: título, detalle y las acciones que admite (la primera es la que hace tocar la fila). */
class ResultadoBusqueda(
    val tipo: TipoBusqueda,
    val titulo: String,
    val detalle: String,
    val acciones: List<Triple<String, Boolean, () -> Unit>>
)

/**
 * Buscador universal de Optimo: una sola caja para pestañas (abiertas y cerradas), marcadores y carpetas, historial, descargas,
 * páginas guardadas, listas de enlaces, reglas y ajustes. Filtros rápidos con «@»: @pestañas, @marcadores, @descargas, @ajustes…
 * Los resultados salen agrupados y cada uno ofrece sus acciones (abrir, abrir en privada, copiar, compartir, editar regla…).
 * Todo el código vive aquí; MainActivity solo implementa [AnfitrionBuscador] y abre el panel.
 */
class BuscadorUniversal(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionBuscador,
    private val privada: Boolean,
    inicial: String = ""
) {
    private val hoja = Hoja(act, paleta, privada, true)
    private var consulta = inicial
    private var chip: TipoBusqueda? = null
    private lateinit var zChips: LinearLayout
    private lateinit var zRes: LinearLayout

    fun mostrar() {
        hoja.barraTitulo("Buscar en todo Optimo", null) { hoja.cerrar() }
        hoja.campo("Pestañas, marcadores, historial, ajustes…  (@ para filtrar)", consulta) { q ->
            consulta = q
            pintarChips()
            pintarResultados()
        }
        zChips = hoja.zona()
        zRes = hoja.zona()
        pintarChips()
        pintarResultados()
        hoja.teclado(true)
        hoja.mostrar()
    }

    // ---------------------------------------------------------------- filtros

    private fun filtroDe(q: String): Pair<TipoBusqueda?, String> {
        val t = q.trimStart()
        if (t.startsWith("@")) {
            val corte = t.indexOf(' ').let { if (it < 0) t.length else it }
            val ficha = BuscadorMenu.normalizar(t.substring(1, corte))
            if (ficha.isNotEmpty()) {
                val tipo = TipoBusqueda.values().firstOrNull { x -> x.alias.any { it.startsWith(ficha) } }
                if (tipo != null) return Pair(tipo, t.substring(corte).trim())
            }
        }
        return Pair(chip, q.trim())
    }

    private fun pintarChips() {
        val activo = filtroDe(consulta).first
        val tipos = TipoBusqueda.values().toList()
        val etiquetas = listOf("Todo") + tipos.map { it.etiqueta.replace("Pestañas abiertas", "Pestañas").replace("Pestañas cerradas", "Cerradas") }
        hoja.llenar(zChips) {
            hoja.chips(etiquetas, if (activo == null) 0 else tipos.indexOf(activo) + 1) { i ->
                chip = if (i == 0) null else tipos[i - 1]
                if (consulta.trimStart().startsWith("@")) consulta = filtroDe(consulta).second
                pintarChips()
                pintarResultados()
            }
        }
    }

    // ---------------------------------------------------------------- resultados

    private fun pintarResultados() {
        val (filtro, texto) = filtroDe(consulta)
        val palabras = BuscadorMenu.normalizar(texto).split(Regex("\\s+")).filter { it.isNotEmpty() }
        val porGrupo = if (filtro == null) 5 else 60
        hoja.llenar(zRes) {
            var total = 0
            for (tipo in TipoBusqueda.values()) {
                if (filtro != null && filtro != tipo) continue
                val todos = recoger(tipo, palabras)
                if (todos.isEmpty()) continue
                total += todos.size
                hoja.seccion(tipo.etiqueta + " (" + todos.size + ")")
                for (r in todos.take(porGrupo)) fila(r)
                if (todos.size > porGrupo) {
                    hoja.fila("Ver los " + todos.size + " de «" + tipo.etiqueta.lowercase() + "»", null, null, false, "…") {
                        chip = tipo
                        pintarChips()
                        pintarResultados()
                    }
                }
            }
            if (total == 0) {
                hoja.nota(
                    if (palabras.isEmpty()) "No hay nada que mostrar todavía." else "Nada coincide con «" + texto + "»."
                )
            }
            if (filtro == null && palabras.isEmpty()) {
                hoja.nota("Escribe para buscar. Filtros rápidos: @pestañas, @cerradas, @marcadores, @historial, @descargas, @guardadas, @listas, @reglas, @ajustes.")
            }
        }
    }

    private fun fila(r: ResultadoBusqueda) {
        val menu = {
            Dialogos.acciones(act, paleta, privada, r.titulo, r.acciones.map { a ->
                Triple(a.first, a.second, { hoja.cerrar(); a.third() })
            })
        }
        hoja.filaLista(r.tipo.icono, tonoDe(r.tipo.etiqueta), r.titulo, r.detalle, null, {
            hoja.cerrar()
            r.acciones[0].third()
        }, menu, menu)
    }

    private fun coincide(palabras: List<String>, vararg campos: String): Boolean {
        if (palabras.isEmpty()) return true
        val junto = BuscadorMenu.normalizar(campos.joinToString(" "))
        return palabras.all { junto.contains(it) }
    }

    private fun recoger(tipo: TipoBusqueda, p: List<String>): List<ResultadoBusqueda> {
        val vacia = p.isEmpty()
        return when (tipo) {
            TipoBusqueda.PESTANA -> g.pestanas().filter { coincide(p, it.titulo, it.url) }.map { t ->
                val nombre = t.titulo.ifEmpty { t.url.ifEmpty { "Nueva pestaña" } }
                val host = if (t.url.startsWith("http")) Omnibox.hostDe(t.url) else t.url
                ResultadoBusqueda(tipo, nombre, (if (t.privada) "🕶 privada · " else "") + host, listOfNotNull(
                    acc("Ir a esta pestaña", false) { g.activar(t) },
                    if (t.url.startsWith("http")) acc("Copiar la dirección", false) { g.copiar(t.url) } else null,
                    if (t.url.startsWith("http")) acc("Compartir", false) { g.compartir(t.url) } else null,
                    acc("Cerrar esta pestaña", true) { g.cerrar(t) }
                ))
            }
            TipoBusqueda.CERRADA -> g.cerradas().filter { coincide(p, it.second, it.first) }.map { e ->
                ResultadoBusqueda(tipo, e.second.ifEmpty { e.first }, Omnibox.hostDe(e.first), listOf(
                    acc("Reabrir", false) { g.reabrirCerrada(e.first) },
                    acc("Copiar la dirección", false) { g.copiar(e.first) },
                    acc("Abrir en privada", false) { g.abrirUrl(e.first, 2) }
                ))
            }
            TipoBusqueda.MARCADOR -> {
                val m = g.marcadores()
                val carpetas = if (vacia) emptyList<CarpetaMarcadores>() else m.arbol().map { it.first }.filter { coincide(p, it.nombre) }
                val deCarpetas = carpetas.map { c ->
                    ResultadoBusqueda(tipo, "📁 " + c.nombre, m.elementosEn(c.id).toString() + " elementos · " + m.ruta(c.id), listOf(
                        acc("Ver carpeta en Marcadores", false) { g.ejecutar(AccionMenu.MARCADORES) }
                    ))
                }
                val deMarcadores = m.todos().filter { coincide(p, it.titulo, it.url, m.ruta(it.carpeta)) }.map { x ->
                    val ruta = m.ruta(x.carpeta)
                    ResultadoBusqueda(tipo, x.titulo.ifEmpty { x.url }, Omnibox.hostDe(x.url).ifEmpty { x.url } + (if (ruta.isNotEmpty()) " · " + ruta else ""),
                        accionesUrl(x.url) + listOf(acc("Editar marcador", false) { g.editarMarcador(x) }))
                }
                deCarpetas + deMarcadores
            }
            TipoBusqueda.HISTORIAL -> g.historial().filter { !vacia && coincide(p, it.titulo, it.url) }.map { e ->
                ResultadoBusqueda(tipo, e.titulo.ifEmpty { e.url }, Omnibox.hostDe(e.url), accionesUrl(e.url))
            }
            TipoBusqueda.DESCARGA -> g.descargas().filter { coincide(p, it.nombre, it.host, it.url) }.map { r ->
                ResultadoBusqueda(tipo, r.nombre, r.host.ifEmpty { "archivo local" }, listOfNotNull(
                    acc("Abrir el archivo", false) { g.abrirDescarga(r) },
                    acc("Compartir el archivo", false) { g.compartirDescarga(r) },
                    if (r.url.startsWith("http")) acc("Copiar la dirección de origen", false) { g.copiar(r.url) } else null,
                    if (r.url.startsWith("http")) acc("Abrir la página de origen", false) { g.abrirUrl(r.url, 1) } else null,
                    acc("Ver todas las descargas", false) { g.ejecutar(AccionMenu.DESCARGAS) }
                ))
            }
            TipoBusqueda.GUARDADA -> PaginasGuardadas.todas().filter { coincide(p, it.titulo, it.url) }.map { pg ->
                ResultadoBusqueda(tipo, pg.titulo.ifEmpty { pg.url }, Omnibox.hostDe(pg.url) + " · sin conexión", listOfNotNull(
                    acc("Abrir sin conexión", false) { g.abrirGuardada(pg) },
                    if (pg.url.startsWith("http")) acc("Abrir la original", false) { g.abrirUrl(pg.url, 1) } else null,
                    if (pg.url.startsWith("http")) acc("Copiar la dirección", false) { g.copiar(pg.url) } else null
                ))
            }
            TipoBusqueda.LISTA -> ListasEnlaces.todas().filter { coincide(p, it.nombre, it.fuente) }.map { l ->
                ResultadoBusqueda(tipo, l.nombre, l.items.size.toString() + " enlaces · " + Omnibox.hostDe(l.fuente), listOf(
                    acc("Ver la lista", false) { g.verLista(l) },
                    acc("Copiar la dirección de origen", false) { g.copiar(l.fuente) }
                ))
            }
            TipoBusqueda.REGLA -> reglas(p)
            TipoBusqueda.AJUSTE -> if (vacia) emptyList<ResultadoBusqueda>() else BuscadorMenu.buscar(p.joinToString(" ")).map { x ->
                ResultadoBusqueda(tipo, x.titulo, x.ruta, listOf(
                    acc("Abrir", false) {
                        if (x.pagina != null) g.abrirMenu(x.pagina) else if (x.accion != null) g.ejecutar(x.accion)
                    }
                ))
            }
        }
    }

    private fun acc(nombre: String, destructiva: Boolean, f: () -> Unit): Triple<String, Boolean, () -> Unit> = Triple(nombre, destructiva, f)

    private fun accionesUrl(url: String): List<Triple<String, Boolean, () -> Unit>> = listOf(
        acc("Abrir aquí", false) { g.abrirUrl(url, 0) },
        acc("Abrir en pestaña nueva", false) { g.abrirUrl(url, 1) },
        acc("Abrir en privada", false) { g.abrirUrl(url, 2) },
        acc("Copiar la dirección", false) { g.copiar(url) },
        acc("Compartir", false) { g.compartir(url) }
    )

    private fun reglas(p: List<String>): List<ResultadoBusqueda> {
        val t = TipoBusqueda.REGLA
        val salida = ArrayList<ResultadoBusqueda>()
        for (r in ReglasUsuario.listaOcultar()) {
            if (!coincide(p, r.host, r.sel, "ocultar")) continue
            salida.add(ResultadoBusqueda(t, r.host, "Oculta: " + r.sel, listOf(
                acc("Editar reglas de este sitio", false) { g.editarRegla(r.host) },
                acc("Copiar el selector", false) { g.copiar(r.sel) }
            )))
        }
        for (r in ReglasUsuario.listaCss()) {
            if (!coincide(p, r.host, r.nombre, "css estilo")) continue
            salida.add(ResultadoBusqueda(t, r.host, "CSS: " + r.nombre, listOf(
                acc("Editar reglas de este sitio", false) { g.editarRegla(r.host) },
                acc("Copiar el CSS", false) { g.copiar(r.css) }
            )))
        }
        for (r in ReglasUsuario.listaJs()) {
            if (!coincide(p, r.host + " " + r.titulo, "script js")) continue
            salida.add(ResultadoBusqueda(t, if (r.host == ReglasUsuario.GLOBAL) "Todos los sitios" else r.host, "Script: " + r.titulo + (if (r.activa) "" else " (pausado)"), listOf(
                acc("Editar reglas de este sitio", false) { g.editarRegla(r.host) },
                acc("Copiar el script", false) { g.copiar(r.js) }
            )))
        }
        for (r in ReglasUsuario.listaUrls()) {
            if (!coincide(p, r.sitio + " " + r.patron, "url bloqueada")) continue
            salida.add(ResultadoBusqueda(t, r.sitio, "Bloquear «" + r.patron + "»" + (if (r.activa) "" else " (pausada)"), listOf(
                acc("Editar reglas de este sitio", false) { g.editarRegla(r.sitio) },
                acc("Copiar el trozo de URL", false) { g.copiar(r.patron) }
            )))
        }
        for (r in ReglasUsuario.listaToques()) {
            if (!coincide(p, r.host + " " + r.texto + " " + r.selector, "toque automatico")) continue
            salida.add(ResultadoBusqueda(t, r.host, "Toque automático: " + (if (r.texto.isNotEmpty()) "«" + r.texto + "»" else r.selector), listOf(
                acc("Editar reglas de este sitio", false) { g.editarRegla(r.host) }
            )))
        }
        for (d in ReglasUsuario.listaDominios()) {
            if (!coincide(p, d, "dominio bloqueado")) continue
            salida.add(ResultadoBusqueda(t, d, "Dominio bloqueado por ti", listOf(
                acc("Editar reglas", false) { g.editarRegla("") },
                acc("Copiar el dominio", false) { g.copiar(d) }
            )))
        }
        for (r in ReglasUsuario.listaPermisos()) {
            if (!coincide(p, r.sitio, r.dominio, "permiso permitido")) continue
            salida.add(ResultadoBusqueda(t, r.sitio, "Permite: " + r.dominio, listOf(
                acc("Editar reglas de este sitio", false) { g.editarRegla(r.sitio) }
            )))
        }
        return salida
    }
}
