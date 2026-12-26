package com.optimo.navegador

import java.net.HttpURLConnection
import java.net.URL

/** Motivos propios de fallo o espera, además de los códigos del gestor de descargas de Android. */
object RazonDescarga {
    /** En pausa porque el usuario lo pidió. */
    const val USUARIO = 100
    const val SIN_CIFRAR = 200
    const val RED_LOCAL = 201
    const val NO_COMPATIBLE = 202
}

/** Un fallo de descarga con su motivo (los códigos de [android.app.DownloadManager] y los de [RazonDescarga]). */
class ErrorDescarga(val razon: Int, mensaje: String) : Exception(mensaje)

/**
 * Peticiones de una descarga normal: mismo agente y Referer que la página, las cookies de cada sitio por el que pasa (no las del
 * primero a todos), redirecciones comprobadas una a una (sin saltar a la red local ni bajar de https a http) y reanudación por rango
 * comprobando que el archivo no cambió.
 */
class RedDescarga(
    private val ua: String?,
    private val referer: String?,
    private val urlOrigen: String,
    private val cookiesDe: (String) -> String?,
    private val httpPermitido: (String) -> Boolean
) {
    private val hostOrigen = RedSegura.hostDe(urlOrigen)

    /** Abre [url] y devuelve la conexión ya con respuesta; las redirecciones se siguen aquí, una a una. */
    fun abrir(url: String, rango: String?, validador: String?): HttpURLConnection {
        var actual = url
        var huboHttps = urlOrigen.startsWith("https://")
        for (salto in 0..8) {
            val u = URL(actual)
            val host = u.host.lowercase()
            val cifrada = u.protocol == "https"
            if (cifrada) huboHttps = true
            if (!cifrada) {
                if (u.protocol != "http") throw ErrorDescarga(RazonDescarga.NO_COMPATIBLE, "Este tipo de descarga no es compatible")
                if (huboHttps) throw ErrorDescarga(RazonDescarga.SIN_CIFRAR, "La descarga pasó a una dirección sin cifrar")
                if (!httpPermitido(host) && !Omnibox.esLocal(host)) throw ErrorDescarga(RazonDescarga.SIN_CIFRAR, "Descarga sin cifrar bloqueada")
            }
            if (!RedSegura.permitido(host, hostOrigen)) throw ErrorDescarga(RazonDescarga.RED_LOCAL, "Dirección de la red local bloqueada")
            val c = ClienteSeguro.abrir(actual, hostOrigen)
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            if (!ua.isNullOrEmpty()) c.setRequestProperty("User-Agent", ua)
            // El Referer de una página https no se manda a una dirección http.
            if (!referer.isNullOrEmpty() && !(referer.startsWith("https://") && !cifrada)) c.setRequestProperty("Referer", referer)
            val cookie = try { cookiesDe(actual) } catch (e: Exception) { null }
            if (!cookie.isNullOrEmpty()) c.setRequestProperty("Cookie", cookie)
            c.setRequestProperty("Accept", "*/*")
            c.setRequestProperty("Accept-Encoding", "identity")
            if (rango != null) {
                c.setRequestProperty("Range", rango)
                if (!validador.isNullOrEmpty()) c.setRequestProperty("If-Range", validador)
            }
            val codigo = c.responseCode
            if (codigo in 300..399 && codigo != 304) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrEmpty()) throw ErrorHttp(codigo)
                actual = URL(URL(actual), loc).toString()
                continue
            }
            return c
        }
        throw ErrorDescarga(android.app.DownloadManager.ERROR_TOO_MANY_REDIRECTS, "Demasiadas redirecciones")
    }
}
