package com.optimo.navegador

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Lo que hace falta para seguir un rastreo donde se quedó: la cola de páginas, las direcciones ya vistas y los enlaces encontrados.
 * Se guarda cifrado en el dispositivo (nunca de pestañas privadas) y se puede continuar con topes nuevos.
 */
class EstadoRastreo(
    val inicio: String,
    val cola: List<Pair<String, Int>>,
    val vistas: List<String>,
    val enlaces: List<EnlaceEncontrado>,
    val porTipo: IntArray,
    val repetidos: Int,
    val delSitemap: Int,
    val titulo: String,
    val variantes: Map<String, Int>,
    /** Páginas leídas en total (solo para mostrar). */
    val paginasLeidas: Int
)

/** Resumen pequeño del rastreo pendiente, para enseñarlo sin descifrar todo el estado. */
class RastreoPendiente(val inicio: String, val paginas: Int, val enCola: Int, val enlaces: Int, val guardadoMs: Long)

object AlmacenRastreo {
    private const val ARCHIVO = "rastreo_estado.dat"
    private const val MAX_VISTAS = 80000

    private fun archivo(ctx: Context) = File(ctx.filesDir, ARCHIVO)

    private fun enlaceAJson(e: EnlaceEncontrado): JSONArray =
        JSONArray().put(e.url).put(e.tipo.name).put(e.nombre).put(e.origenNombre).put(e.tamano).put(e.host).put(if (e.externo) 1 else 0).put(e.origen)

    private fun enlaceDeJson(a: JSONArray): EnlaceEncontrado? {
        val tipo = try { TipoEnlace.valueOf(a.getString(1)) } catch (e: Exception) { return null }
        return EnlaceEncontrado(a.getString(0), tipo, a.getString(2), a.getString(3), a.getLong(4), a.getString(5), a.getInt(6) == 1, a.optString(7, ""))
    }

    /** Guarda el estado y el resumen. Se llama desde el hilo del rastreo. */
    fun guardar(ctx: Context, ajustes: Ajustes, e: EstadoRastreo, valores: JSONObject) {
        try {
            val o = JSONObject()
            o.put("v", valores)
            o.put("i", e.inicio)
            o.put("t", e.titulo)
            o.put("r", e.repetidos)
            o.put("s", e.delSitemap)
            o.put("p", e.paginasLeidas)
            o.put("k", JSONArray(e.porTipo.toList()))
            val cola = JSONArray()
            for (c in e.cola) cola.put(JSONArray().put(c.first).put(c.second))
            o.put("c", cola)
            val vistas = JSONArray()
            var n = 0
            for (u in e.vistas) {
                if (n++ >= MAX_VISTAS) break
                vistas.put(u)
            }
            o.put("vi", vistas)
            val enl = JSONArray()
            for (x in e.enlaces) enl.put(enlaceAJson(x))
            o.put("e", enl)
            val va = JSONObject()
            for ((k, v) in e.variantes) va.put(k, v)
            o.put("va", va)
            if (!AlmacenSeguro.escribirTexto(archivo(ctx), o.toString(), "rastreo_estado")) return
            val meta = JSONObject().put("i", e.inicio).put("p", e.paginasLeidas).put("c", e.cola.size).put("e", e.enlaces.size).put("t", System.currentTimeMillis())
            ajustes.rastroPendienteCifrado = AlmacenSeguro.cifrarTexto(meta.toString(), "rastreo_pendiente")
        } catch (x: Exception) {
            // Sin espacio o sin memoria: el rastreo sigue, solo que sin poder reanudarse.
        }
    }

    fun borrar(ctx: Context, ajustes: Ajustes) {
        try {
            archivo(ctx).delete()
            File(archivo(ctx).path + ".tmp").delete()
        } catch (x: Exception) {
            // Nada.
        }
        ajustes.rastroPendienteCifrado = null
    }

    /** Resumen del rastreo pendiente (rápido), o null si no hay. */
    fun pendiente(ajustes: Ajustes): RastreoPendiente? {
        val c = ajustes.rastroPendienteCifrado ?: return null
        return try {
            val o = JSONObject(AlmacenSeguro.descifrarTexto(c, "rastreo_pendiente") ?: return null)
            RastreoPendiente(o.getString("i"), o.optInt("p"), o.optInt("c"), o.optInt("e"), o.optLong("t"))
        } catch (x: Exception) {
            null
        }
    }

    /** Lee el estado completo (puede tardar: llamar fuera del hilo principal). Devuelve el estado y los ajustes con que se lanzó. */
    fun leer(ctx: Context): Pair<EstadoRastreo, JSONObject>? {
        return try {
            val texto = AlmacenSeguro.leerTexto(archivo(ctx), "rastreo_estado") ?: return null
            val o = JSONObject(texto)
            val k = o.getJSONArray("k")
            val porTipo = IntArray(TipoEnlace.values().size) { if (it < k.length()) k.optInt(it) else 0 }
            val cola = ArrayList<Pair<String, Int>>()
            val c = o.getJSONArray("c")
            for (i in 0 until c.length()) {
                val p = c.getJSONArray(i)
                cola.add(Pair(p.getString(0), p.getInt(1)))
            }
            val vistas = ArrayList<String>()
            val vi = o.getJSONArray("vi")
            for (i in 0 until vi.length()) vistas.add(vi.getString(i))
            val enlaces = ArrayList<EnlaceEncontrado>()
            val e = o.getJSONArray("e")
            for (i in 0 until e.length()) enlaceDeJson(e.getJSONArray(i))?.let { enlaces.add(it) }
            val variantes = HashMap<String, Int>()
            val va = o.optJSONObject("va")
            if (va != null) for (key in va.keys()) variantes[key] = va.optInt(key)
            Pair(
                EstadoRastreo(o.getString("i"), cola, vistas, enlaces, porTipo, o.optInt("r"), o.optInt("s"), o.optString("t"), variantes, o.optInt("p")),
                o.getJSONObject("v")
            )
        } catch (x: Exception) {
            null
        }
    }
}
