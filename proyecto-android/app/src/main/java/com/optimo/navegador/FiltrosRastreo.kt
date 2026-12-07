package com.optimo.navegador

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reglas sobre la dirección de una página o enlace: lista separada por comas o saltos de línea; cada trozo es un texto que debe
 * aparecer en la dirección (`/blog/`, `cdn.`) o una expresión regular entre barras (`/\/\d{4}\//`). Sin mayúsculas ni minúsculas.
 */
class ReglasRuta(texto: String) {
    private val trozos = ArrayList<String>()
    private val expresiones = ArrayList<Regex>()

    val vacia: Boolean get() = trozos.isEmpty() && expresiones.isEmpty()

    init {
        for (parte in texto.split(',', '\n')) {
            val p = parte.trim()
            if (p.isEmpty()) continue
            if (p.length > 2 && p.startsWith("/") && p.endsWith("/") && p.drop(1).dropLast(1).any { "\\[](){}+*?|^$".indexOf(it) >= 0 }) {
                try {
                    expresiones.add(Regex(p.substring(1, p.length - 1), RegexOption.IGNORE_CASE))
                } catch (e: Exception) {
                    // Expresión inválida: se ignora.
                }
            } else {
                trozos.add(p.lowercase())
            }
        }
    }

    fun coincide(url: String): Boolean {
        if (trozos.isNotEmpty()) {
            val minus = url.lowercase()
            if (trozos.any { minus.contains(it) }) return true
        }
        return expresiones.any { it.containsMatchIn(url) }
    }

    companion object {
        /** Null si el texto no tiene ninguna regla. */
        fun deTexto(texto: String): ReglasRuta? = ReglasRuta(texto).let { if (it.vacia) null else it }
    }
}

/** Un conjunto de filtros guardado con nombre: qué tipos, filtro propio, rutas a seguir o evitar y tamaño. */
class PerfilRastreo(
    val nombre: String,
    val tipos: Int,
    val propio: String,
    val incluir: String,
    val excluir: String,
    val minKb: Int,
    val maxKb: Int
) {
    fun resumen(): String {
        val p = ArrayList<String>()
        if (incluir.isNotBlank()) p.add("sigue " + incluir.take(24))
        if (excluir.isNotBlank()) p.add("evita " + excluir.take(24))
        if (minKb > 0) p.add("≥ " + formatoTamano(minKb * 1024L))
        if (maxKb > 0) p.add("≤ " + formatoTamano(maxKb * 1024L))
        return if (p.isEmpty()) "sin filtros de ruta ni tamaño" else p.joinToString(" · ")
    }
}

/** Perfiles de filtro guardados (cifrados en el dispositivo). */
object PerfilesRastreo {
    private const val MAX = 30

    fun leer(ajustes: Ajustes): List<PerfilRastreo> {
        val c = ajustes.rastroPerfilesCifrados ?: return emptyList()
        return try {
            val texto = AlmacenSeguro.descifrarTexto(c, "rastro_perfiles") ?: return emptyList()
            val a = JSONArray(texto)
            val l = ArrayList<PerfilRastreo>()
            for (i in 0 until minOf(a.length(), MAX)) {
                val o = a.getJSONObject(i)
                l.add(PerfilRastreo(o.optString("n"), o.optInt("t", 511), o.optString("p"), o.optString("i"), o.optString("x"), o.optInt("a"), o.optInt("b")))
            }
            l
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun escribir(ajustes: Ajustes, l: List<PerfilRastreo>) {
        val a = JSONArray()
        for (p in l.take(MAX)) {
            a.put(JSONObject().put("n", p.nombre).put("t", p.tipos).put("p", p.propio).put("i", p.incluir).put("x", p.excluir).put("a", p.minKb).put("b", p.maxKb))
        }
        ajustes.rastroPerfilesCifrados = if (l.isEmpty()) null else AlmacenSeguro.cifrarTexto(a.toString(), "rastro_perfiles")
    }

    /** Guarda el perfil; si ya hay uno con ese nombre, lo sustituye. */
    fun guardar(ajustes: Ajustes, p: PerfilRastreo) {
        val l = leer(ajustes).filter { !it.nombre.equals(p.nombre, ignoreCase = true) }.toMutableList()
        l.add(0, p)
        escribir(ajustes, l)
    }

    fun borrar(ajustes: Ajustes, nombre: String) {
        escribir(ajustes, leer(ajustes).filter { it.nombre != nombre })
    }

    /** Vuelca el perfil en los ajustes actuales del rastreador. */
    fun aplicar(ajustes: Ajustes, p: PerfilRastreo) {
        ajustes.enlacesTipos = p.tipos
        ajustes.enlacesPropio = p.propio
        ajustes.rastroIncluir = p.incluir
        ajustes.rastroExcluir = p.excluir
        ajustes.rastroMinKb = p.minKb
        ajustes.rastroMaxKb = p.maxKb
    }

    fun actual(ajustes: Ajustes, nombre: String) =
        PerfilRastreo(nombre, ajustes.enlacesTipos, ajustes.enlacesPropio, ajustes.rastroIncluir, ajustes.rastroExcluir, ajustes.rastroMinKb, ajustes.rastroMaxKb)
}
