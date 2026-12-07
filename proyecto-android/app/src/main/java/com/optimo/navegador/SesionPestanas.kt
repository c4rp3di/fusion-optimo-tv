package com.optimo.navegador

import android.content.Context
import org.json.JSONArray

/**
 * Sesión de pestañas: qué pestañas normales se reabren al volver a Optimo. Guarda, cifradas, las direcciones y los identificadores de las
 * pestañas (con ellos se reencuentran sus miniaturas en disco, ver [Miniaturas]) y cuál estaba activa.
 */
object SesionPestanas {
    private const val PREFS = "optimo_sesion"
    private const val MAX = 10

    /** Una pestaña guardada: su identificador (0 si la sesión es de una versión antigua) y su dirección ("" = pantalla de inicio). */
    class Entrada(
        val id: Int, val url: String, val fijada: Boolean = false, val grupo: Int = 0, val escritorio: Boolean? = null
    ) {
        /** Devuelve a la pestaña restaurada lo que se guardó de ella: fijada, grupo y versión de escritorio elegida a mano. */
        fun aplicarA(p: Pestana) {
            p.fijada = fijada
            p.grupo = grupo
            p.escritorio = escritorio
        }
    }

    class Guardada(val entradas: List<Entrada>, val activa: Int)

    fun borrar(ctx: Context) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        Miniaturas.borrarDisco()
        GruposPestanas.lista.clear()
    }

    fun guardar(ctx: Context, ajustes: Ajustes, pestanas: List<Pestana>, actual: Pestana?) {
        if (!ajustes.guardarSesion) {
            borrar(ctx)
            return
        }
        val urls = JSONArray()
        val ids = JSONArray()
        val idsLista = ArrayList<Int>()
        val fijadas = JSONArray()
        val grupos = JSONArray()
        val escritorio = JSONArray()
        GruposPestanas.podar(pestanas)
        var activa = 0
        var n = 0
        for (p in pestanas) {
            if (p.privada || p.sinConexion || p.appWeb) continue
            if (p === actual) activa = n
            urls.put(if (p.inicio) "" else p.url)
            ids.put(p.id)
            fijadas.put(if (p.fijada) 1 else 0)
            grupos.put(p.grupo)
            escritorio.put(if (p.escritorio == null) 0 else if (p.escritorio == true) 1 else 2)
            idsLista.add(p.id)
            n++
        }
        val cifrada = AlmacenSeguro.cifrarTexto(urls.toString(), "sesion")
        val ed = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        ed.remove("urls") // formato antiguo, en texto plano
        if (cifrada != null) ed.putString("urls_c", cifrada) else ed.remove("urls_c")
        ed.putString("ids", ids.toString())
        ed.putString("fijadas", fijadas.toString())
        ed.putString("grupos", grupos.toString())
        ed.putString("escritorio", escritorio.toString())
        val gc = AlmacenSeguro.cifrarTexto(GruposPestanas.aJson(pestanas.map { it.grupo }.toSet()), "grupos")
        if (gc != null) ed.putString("grupos_c", gc) else ed.remove("grupos_c")
        ed.putInt("activa", activa)
        ed.apply()
        Miniaturas.guardar(idsLista)
    }

    /** La sesión guardada, o null si no hay (o no se guarda). Como mucho [MAX] pestañas. */
    fun leer(ctx: Context, ajustes: Ajustes): Guardada? {
        if (!ajustes.guardarSesion) return null
        return try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val cifrada = sp.getString("urls_c", null)
            val texto = (if (cifrada != null) AlmacenSeguro.descifrarTexto(cifrada, "sesion") else sp.getString("urls", null)) ?: return null
            val arr = JSONArray(texto)
            val ids = try { JSONArray(sp.getString("ids", "[]")) } catch (e: Exception) { JSONArray() }
            val lista = ArrayList<Entrada>()
            fun numeros(clave: String): JSONArray = try { JSONArray(sp.getString(clave, "[]")) } catch (e: Exception) { JSONArray() }
            val fij = numeros("fijadas")
            val grp = numeros("grupos")
            val esc = numeros("escritorio")
            val coincide = { a: JSONArray -> a.length() == arr.length() }
            val gc = sp.getString("grupos_c", null)
            GruposPestanas.cargar(if (gc != null) AlmacenSeguro.descifrarTexto(gc, "grupos") else null)
            for (i in 0 until minOf(arr.length(), MAX)) {
                val e = if (coincide(esc)) esc.optInt(i, 0) else 0
                lista.add(
                    Entrada(
                        if (ids.length() == arr.length()) ids.optInt(i, 0) else 0, arr.getString(i),
                        coincide(fij) && fij.optInt(i, 0) == 1, if (coincide(grp)) grp.optInt(i, 0) else 0,
                        if (e == 1) true else if (e == 2) false else null
                    )
                )
            }
            if (lista.isEmpty()) null else Guardada(lista, sp.getInt("activa", 0))
        } catch (e: Exception) {
            null
        }
    }
}
