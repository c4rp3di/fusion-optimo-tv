package com.optimo.navegador

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Abre una dirección siguiendo las redirecciones a mano, validando CADA salto: solo http(s), sin bajar de https a http, http solo si
 * [httpPermitido], sin ir a la red local ([RedSegura]) y por [ClienteSeguro] (DNS rebinding, proxy). Como máximo 5 saltos.
 *
 * [preparar] pone cabeceras y tiempos en cada salto y recibe la dirección de ESE salto: así las cookies (u otra credencial) se piden para el
 * sitio al que se va y nunca viajan de un sitio a otro. Devuelve la conexión ya con respuesta que no es una redirección; quien llama la cierra.
 * Llamar solo desde hilos de fondo (resuelve nombres y conecta).
 */
object DescargaSegura {
    private const val MAX_SALTOS = 5

    fun abrir(
        url: String, hostOrigen: String, soloHttps: Boolean, httpPermitido: (String) -> Boolean,
        preparar: (HttpURLConnection, String) -> Unit
    ): HttpURLConnection {
        var actual = url
        var huboHttps = false
        for (salto in 0..MAX_SALTOS) {
            val u = URL(actual)
            val esquema = u.protocol.lowercase()
            val host = u.host.lowercase()
            if (esquema != "https") {
                if (esquema != "http") throw IOException("esquema no admitido")
                if (soloHttps || huboHttps || !httpPermitido(host)) throw IOException("descarga sin cifrar bloqueada")
            }
            if (!RedSegura.permitido(host, hostOrigen)) throw IOException("dirección de la red local bloqueada")
            val c = ClienteSeguro.abrir(actual, hostOrigen)
            c.instanceFollowRedirects = false
            preparar(c, actual)
            val codigo = c.responseCode
            if (codigo in 300..399 && codigo != 304) {
                val destino = c.getHeaderField("Location")
                c.disconnect()
                if (destino.isNullOrEmpty()) throw IOException("redirección sin destino")
                actual = URL(URL(actual), destino).toString()
                if (esquema == "https") huboHttps = true
                continue
            }
            return c
        }
        throw IOException("demasiadas redirecciones")
    }
}
