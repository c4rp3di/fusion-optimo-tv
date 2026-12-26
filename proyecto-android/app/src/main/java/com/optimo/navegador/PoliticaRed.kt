package com.optimo.navegador

import java.net.URL

/** Reglas comunes sobre qué información puede salir hacia otra dirección. */
object PoliticaRed {
    fun mismoOrigen(a: String, b: String): Boolean = try {
        val x = URL(a)
        val y = URL(b)
        x.protocol.equals(y.protocol, true) && x.host.equals(y.host, true) &&
            (if (x.port < 0) x.defaultPort else x.port) == (if (y.port < 0) y.defaultPort else y.port)
    } catch (e: Exception) { false }

    /** Referer para [destino]: nada si baja de https; solo el origen si cambia de sitio. */
    fun referer(referencia: String, destino: String): String? = try {
        val r = URL(referencia)
        val base = r.protocol + "://" + r.host + (if (r.port > 0 && r.port != r.defaultPort) ":" + r.port else "")
        when {
            r.protocol == "https" && !destino.startsWith("https://", true) -> null
            mismoOrigen(referencia, destino) -> sinDatos(referencia, true)
            else -> "$base/"
        }
    } catch (e: Exception) { null }

    /** Quita usuario, contraseña y fragmento; también los parámetros salvo que [conParametros]. */
    fun sinDatos(url: String, conParametros: Boolean = false): String? = try {
        val u = URL(url)
        URL(u.protocol, u.host, u.port, if (conParametros) u.file else u.path).toString()
    } catch (e: Exception) { null }
}
