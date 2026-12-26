package com.optimo.navegador

import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI

/**
 * Evita que una página haga que Optimo pida direcciones de la red local o del propio móvil (router, impresoras, servicios locales).
 * Se usa en el rastreador, las miniaturas y la consulta de tamaños. Una dirección privada solo se permite si el sitio de partida es
 * también privado (por ejemplo, rastrear un servidor de tu casa).
 *
 * Esta comprobación mira el nombre antes de conectar; el DNS rebinding (cambiar la respuesta entre las dos cosas) lo cierra
 * [ClienteSeguro], que es por donde se abren las conexiones.
 */
object RedSegura {
    fun hostDe(url: String): String = try { (URI(url).host ?: "").lowercase() } catch (e: Exception) { "" }

    private fun privada(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
        val b = a.address
        if (a is Inet4Address) {
            val b0 = b[0].toInt() and 0xFF
            val b1 = b[1].toInt() and 0xFF
            if (b0 == 0) return true
            if (b0 == 100 && (b1 and 0xC0) == 0x40) return true // 100.64.0.0/10 (CGNAT)
            return false
        }
        return b.size == 16 && (b[0].toInt() and 0xFE) == 0xFC // fc00::/7
    }

    /** ¿Es [a] una dirección local o privada? (para comprobar la IP a la que se conecta de verdad). */
    fun ipPrivada(a: InetAddress): Boolean = privada(a)

    /** ¿[host] apunta a una dirección local o privada? Si no se puede resolver, no (la conexión fallará sola). */
    fun esPrivada(host: String): Boolean {
        val h = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (h.isEmpty()) return false
        if (h == "localhost" || h.endsWith(".localhost")) return true
        if (Anonimato.configurado) {
            // Con proxy el nombre lo resuelve el proxy: resolverlo aquí sería una fuga de DNS. Solo se miran direcciones literales y nombres locales.
            if (Anonimato.esOnion(h)) return false
            if (Omnibox.esLocal(h)) return true
            val literal = h.contains(':') || h.all { it.isDigit() || it == '.' }
            return try { literal && privada(InetAddress.getByName(h)) } catch (e: Exception) { false }
        }
        return try {
            InetAddress.getAllByName(h).any { privada(it) }
        } catch (e: Exception) {
            false
        }
    }

    /** ¿Se puede pedir [host] desde un rastreo cuyo sitio de partida es [hostOrigen]? Llamar solo desde hilos de fondo (resuelve nombres). */
    fun permitido(host: String, hostOrigen: String): Boolean = !esPrivada(host) || esPrivada(hostOrigen)
}
