package com.optimo.navegador

import android.app.Activity

/**
 * «Todos mis scripts»: los scripts de todos los sitios en una sola lista, agrupados por sitio, con buscador, interruptor para
 * pausar y un toque para editarlos. Es solo una vista; guardar y borrar lo hace el editor de ScriptsSitio.
 */
class TodosScripts(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionScripts,
    private val p: Pestana
) {
    private var filtro = ""

    fun mostrar() {
        val h = Hoja(act, paleta, p.privada)
        val total = ReglasUsuario.listaJs().size
        h.teclado(true)
        h.encabezado("Todos mis scripts ($total)")
        val globales = ReglasUsuario.scriptsDe(ReglasUsuario.GLOBAL)
        if (ReglasUsuario.hayGlobalesActivos()) {
            h.nota("⚠ Hay scripts globales activos: se ejecutan en todas las páginas, menos en los sitios excluidos.")
        }
        h.fila(
            "Scripts globales", "Se ejecutan en todos los sitios", if (globales.isEmpty()) "ninguno" else globales.size.toString(), false, "🌍"
        ) {
            h.cerrar()
            ScriptsSitio(act, paleta, g, p, ReglasUsuario.GLOBAL).mostrar()
        }
        val excl = ReglasUsuario.sitiosSinGlobales().size
        h.fila(
            "Sitios sin scripts globales", "Banco, pagos, correo…", if (excl == 0) "ninguno" else excl.toString(), false, "🚫"
        ) {
            h.cerrar()
            ScriptsGlobales(act, paleta, g, p).mostrar()
        }
        if (total == 0) {
            h.nota("Aún no hay ningún script. Se crean desde el panel de desarrollo › Script, o con el asistente de recetas.")
        } else {
            var zonaRef: android.widget.LinearLayout? = null
            h.etiqueta("Buscar (nombre o sitio)")
            h.campo("ej. songsterr", "") { t ->
                filtro = t.trim().lowercase()
                zonaRef?.let { pintar(h, it) }
            }
            val zona = h.zona()
            zonaRef = zona
            pintar(h, zona)
        }
        h.boton("Cerrar") { h.cerrar() }
        h.mostrar()
    }

    private fun pintar(h: Hoja, zona: android.widget.LinearLayout) {
        h.llenar(zona) {
            val todos = ReglasUsuario.listaJs()
                .filter { filtro.isEmpty() || it.host.contains(filtro) || it.titulo.lowercase().contains(filtro) || (it.host == ReglasUsuario.GLOBAL && "global".contains(filtro)) }
                .sortedWith(compareBy({ it.host }, { it.titulo.lowercase() }))
            if (todos.isEmpty()) {
                h.nota("Nada coincide con la búsqueda.")
                return@llenar
            }
            var sitioActual = ""
            for (r in todos) {
                if (r.host != sitioActual) {
                    sitioActual = r.host
                    h.rotulo((if (sitioActual == ReglasUsuario.GLOBAL) "🌍 Todos los sitios" else sitioActual) + " (" + todos.count { it.host == sitioActual } + ")")
                }
                val cab = Userscripts.cabecera(r.js)
                h.interruptor(r.titulo, Userscripts.resumenPaginas(cab) + " · " + r.js.length + " caracteres", r.activa) { v ->
                    ReglasUsuario.activarJs(r, v)
                    g.reinstalar()
                    g.avisar(if (v) "Script activado" else "Script pausado")
                    pintar(h, zona)
                }
                h.fila("Editar «" + r.titulo + "»", null, null, false, "🧩") {
                    h.cerrar()
                    ScriptsSitio(act, paleta, g, p, r.host).editar(r)
                }
            }
        }
    }
}
