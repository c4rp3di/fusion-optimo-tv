package com.optimo.navegador

import android.app.Activity
import android.widget.Toast

/**
 * Accesos de la pantalla de inicio: de dónde salen y cómo se editan. La lista que se muestra sale de los marcadores recientes, de la
 * lista propia del usuario o de los de siempre. Editar un acceso (nombre, dirección, orden, quitarlo) SIEMPRE se hace sobre la lista
 * propia: si los accesos venían de los marcadores se copian antes a la lista propia, y los marcadores no se tocan nunca.
 */
object AccesosInicio {

    fun valido(url: String): Boolean = url.startsWith("http://") || url.startsWith("https://") || url.startsWith("optimo://local/")

    private fun clave(u: String): String = u.trim().trimEnd('/')

    /** Los accesos que usa la pantalla de inicio según el origen elegido (Aspecto › Pantalla de inicio › Origen de los accesos). */
    fun efectivos(ajustes: Ajustes, marcadores: Marcadores): List<Pair<String, String>> {
        val max = ajustes.inicioMaxAccesos
        val atajos = ArrayList<Pair<String, String>>()
        when (ajustes.inicioOrigen) {
            1 -> atajos.addAll(ajustes.accesosPropios())
            2 -> atajos.addAll(Paginas.ATAJOS_POR_DEFECTO)
            else -> {
                for (e in marcadores.todos()) {
                    atajos.add(Pair(e.titulo, e.url))
                    if (atajos.size >= max) break
                }
                if (atajos.isEmpty()) atajos.addAll(Paginas.ATAJOS_POR_DEFECTO)
            }
        }
        return atajos
    }

    /**
     * Pulsación larga sobre un acceso de la pantalla de inicio. Devuelve true si [url] es uno de los accesos mostrados (y se ha
     * abierto su editor); false si no, para que MainActivity siga con el menú de enlaces de siempre.
     */
    fun desdeInicio(
        act: Activity, paleta: Paleta, privada: Boolean, ajustes: Ajustes, marcadores: Marcadores, url: String,
        refrescar: () -> Unit, normalizar: (String) -> String?, abrirNueva: (String) -> Unit
    ): Boolean {
        val k = clave(url)
        val mostrados = efectivos(ajustes, marcadores).filter { valido(it.second) }.take(ajustes.inicioMaxAccesos)
        if (mostrados.none { clave(it.second) == k }) return false
        val editor = EditorAccesos(act, paleta, privada, ajustes, refrescar, normalizar, abrirNueva) {}
        if (ajustes.inicioOrigen == 1) {
            editor.menuDe(k)
        } else {
            val origen = if (ajustes.inicioOrigen == 2) "los accesos de siempre" else "tus marcadores recientes"
            Dialogos.confirmar(
                act, paleta, privada, "Editar los accesos",
                "Ahora los accesos salen de " + origen + ". Para editarlos o moverlos se copian a una lista propia; tus marcadores no cambian.",
                "Copiar y editar", false
            ) {
                ajustes.guardarAccesosPropios(mostrados)
                ajustes.inicioOrigen = 1
                refrescar()
                editor.menuDe(k)
            }
        }
        return true
    }
}

/** Menú de un acceso de la lista propia: editar nombre y dirección, mover y quitar. Tras cada cambio se vuelve a mostrar. */
class EditorAccesos(
    private val act: Activity,
    private val paleta: Paleta,
    private val privada: Boolean,
    private val ajustes: Ajustes,
    private val refrescar: () -> Unit,
    private val normalizar: (String) -> String?,
    private val abrirNueva: ((String) -> Unit)?,
    private val alCambiar: () -> Unit
) {
    private fun acc(nombre: String, destructiva: Boolean, f: () -> Unit): Triple<String, Boolean, () -> Unit> = Triple(nombre, destructiva, f)

    private fun clave(u: String): String = u.trim().trimEnd('/')

    private fun guardar(nueva: List<Pair<String, String>>) {
        ajustes.guardarAccesosPropios(nueva)
        refrescar()
        alCambiar()
    }

    /** Abre el menú del acceso cuya dirección es [k] (sin barra final). */
    fun menuDe(k: String) {
        val i = ajustes.accesosPropios().indexOfFirst { clave(it.second) == k }
        if (i >= 0) menu(i)
    }

    fun menu(indice: Int) {
        val lista = ajustes.accesosPropios()
        if (indice !in lista.indices) return
        val nombre = lista[indice].first
        val url = lista[indice].second
        val ultimo = lista.size - 1
        fun mover(destino: Int) {
            val n = ArrayList(lista)
            val x = n.removeAt(indice)
            n.add(destino, x)
            guardar(n)
            menu(destino)
        }
        val abrir = abrirNueva
        val items = listOfNotNull(
            acc("Editar el nombre", false) {
                Dialogos.texto(act, paleta, privada, "Nombre del acceso", nombre) { t ->
                    val n = ArrayList(lista)
                    n[indice] = Pair(t.trim().ifEmpty { Omnibox.hostDe(url).removePrefix("www.") }, url)
                    guardar(n)
                    menu(indice)
                }
            },
            acc("Editar la dirección", false) {
                Dialogos.texto(act, paleta, privada, "Dirección del sitio", url) { t ->
                    val u = normalizar(t)
                    if (u == null) {
                        Toast.makeText(act, "Dirección no válida", Toast.LENGTH_SHORT).show()
                    } else {
                        val n = ArrayList(lista)
                        n[indice] = Pair(nombre, u)
                        guardar(n)
                    }
                    menu(indice)
                }
            },
            if (indice > 0) acc("Mover al principio", false) { mover(0) } else null,
            if (indice > 0) acc("Subir una posición", false) { mover(indice - 1) } else null,
            if (indice < ultimo) acc("Bajar una posición", false) { mover(indice + 1) } else null,
            if (indice < ultimo) acc("Mover al final", false) { mover(ultimo) } else null,
            if (abrir != null) acc("Abrir en pestaña nueva", false) { abrir(url) } else null,
            acc("Quitar de la pantalla de inicio", true) {
                val n = ArrayList(lista)
                n.removeAt(indice)
                guardar(n)
            }
        )
        Dialogos.acciones(act, paleta, privada, nombre + " · " + (indice + 1) + " de " + lista.size, items)
    }
}
