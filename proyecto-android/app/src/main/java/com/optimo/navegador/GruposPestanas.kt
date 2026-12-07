package com.optimo.navegador

import org.json.JSONArray
import org.json.JSONObject

/**
 * Grupos con nombre y color para las pestañas, y las reglas de orden de las fijadas. Los grupos se guardan con la sesión
 * (ver [SesionPestanas]); un grupo sin pestañas se descarta solo.
 */
object GruposPestanas {
    class Grupo(val id: Int, var nombre: String, var color: Int)

    /** Círculo de color (como emoji, para verlo en cualquier lista), nombre y color real de cada tono. */
    val COLORES = listOf(
        Triple("🔴", "Rojo", 0xFFE57373.toInt()),
        Triple("🟠", "Naranja", 0xFFFFB74D.toInt()),
        Triple("🟡", "Amarillo", 0xFFFFD54F.toInt()),
        Triple("🟢", "Verde", 0xFF81C784.toInt()),
        Triple("🔵", "Azul", 0xFF64B5F6.toInt()),
        Triple("🟣", "Morado", 0xFFBA68C8.toInt()),
        Triple("🟤", "Marrón", 0xFFA1887F.toInt())
    )

    val lista = ArrayList<Grupo>()

    fun porId(id: Int): Grupo? = if (id == 0) null else lista.firstOrNull { it.id == id }

    fun nuevo(nombre: String, color: Int): Grupo {
        val g = Grupo((lista.maxOfOrNull { it.id } ?: 0) + 1, nombre, color.coerceIn(0, COLORES.size - 1))
        lista.add(g)
        return g
    }

    /** Disuelve el grupo: sus pestañas se conservan, sin grupo. */
    fun disolver(g: Grupo, pestanas: List<Pestana>) {
        for (p in pestanas) if (p.grupo == g.id) p.grupo = 0
        lista.remove(g)
    }

    /** Quita los grupos que ya no tienen pestañas. */
    fun podar(pestanas: List<Pestana>) {
        val usados = pestanas.map { it.grupo }.toSet()
        lista.removeAll { it.id !in usados }
    }

    fun marca(g: Grupo): String = COLORES[g.color.coerceIn(0, COLORES.size - 1)].first + " " + g.nombre

    fun colorDe(g: Grupo): Int = COLORES[g.color.coerceIn(0, COLORES.size - 1)].third

    /** Mueve [p] a la posición [indice] de [pestanas] sin salir de su zona: las fijadas van delante, las demás detrás. */
    fun mover(pestanas: MutableList<Pestana>, p: Pestana, indice: Int) {
        val i = pestanas.indexOf(p)
        if (i < 0) return
        val fijadas = pestanas.count { it.fijada }
        val destino = if (p.fijada) indice.coerceIn(0, maxOf(0, fijadas - 1)) else indice.coerceIn(minOf(fijadas, pestanas.size - 1), pestanas.size - 1)
        if (destino == i) return
        pestanas.removeAt(i)
        pestanas.add(destino, p)
    }

    /** Fija o suelta [p]: al fijarla pasa al final del bloque de fijadas y al soltarla, al principio de las demás. */
    fun fijar(pestanas: MutableList<Pestana>, p: Pestana, fija: Boolean) {
        if (p.fijada == fija) return
        pestanas.remove(p)
        val fijadas = pestanas.count { it.fijada }
        p.fijada = fija
        pestanas.add(fijadas, p)
    }

    fun aJson(usados: Set<Int>): String {
        val a = JSONArray()
        for (g in lista) if (g.id in usados) a.put(JSONObject().put("id", g.id).put("n", g.nombre).put("c", g.color))
        return a.toString()
    }

    fun cargar(json: String?) {
        lista.clear()
        if (json == null) return
        try {
            val a = JSONArray(json)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                lista.add(Grupo(o.getInt("id"), o.getString("n"), o.optInt("c", 0)))
            }
        } catch (e: Exception) {
            lista.clear()
        }
    }
}
