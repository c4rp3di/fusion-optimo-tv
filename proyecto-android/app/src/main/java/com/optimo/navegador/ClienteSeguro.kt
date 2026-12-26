package com.optimo.navegador

import java.io.IOException
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Abre conexiones sin dejar hueco al DNS rebinding: que un nombre apunte a una IP pública al comprobarlo y a una privada (router,
 * NAS, el propio móvil) al conectar. [RedSegura.permitido] sigue siendo la primera comprobación (por nombre); esto cierra lo demás.
 *
 *  - https: el nombre se resuelve al conectar, y antes de enviar nada se mira la IP del socket ya conectado; si es privada y el sitio
 *    de partida no lo es, se cierra (la petición no llega a salir; solo el saludo TLS).
 *  - http: el nombre se resuelve una vez, se valida y se conecta a esa IP con la cabecera Host del sitio.
 *
 * Llamar solo desde hilos de fondo (resuelve nombres). Las redirecciones las sigue cada llamador, y cada salto vuelve a pasar por aquí.
 */
object ClienteSeguro {
    fun abrir(url: String, hostOrigen: String): HttpURLConnection {
        val u = URL(url)
        if (Anonimato.configurado) {
            // Con proxy no hay conexión directa: si el proxy no vale, se falla (nunca se sale con la IP real). El proxy resuelve el nombre.
            val proxy = Anonimato.proxyJava ?: throw IOException("proxy no válido")
            if (RedSegura.esPrivada(u.host)) throw IOException("red local no disponible con proxy")
            return u.openConnection(proxy) as HttpURLConnection
        }
        val permitirPrivada = RedSegura.esPrivada(hostOrigen)
        if (u.protocol.equals("https", ignoreCase = true)) {
            val c = u.openConnection() as HttpURLConnection
            if (c is HttpsURLConnection) c.sslSocketFactory = Vigilada(HttpsURLConnection.getDefaultSSLSocketFactory(), permitirPrivada)
            return c
        }
        val nombre = u.host.removePrefix("[").removeSuffix("]")
        val direcciones = try { InetAddress.getAllByName(nombre) } catch (e: Exception) { throw IOException("no se resuelve") }
        if (direcciones.isEmpty()) throw IOException("no se resuelve")
        if (!permitirPrivada && direcciones.any { RedSegura.ipPrivada(it) }) throw IOException("direccion privada")
        val elegida = direcciones.firstOrNull { it is Inet4Address } ?: direcciones[0]
        val ip = (elegida.hostAddress ?: throw IOException("no se resuelve")).substringBefore('%')
        val literal = if (elegida is Inet4Address) ip else "[$ip]"
        val c = URL(u.protocol, literal, u.port, u.file).openConnection() as HttpURLConnection
        c.setRequestProperty("Host", u.host + (if (u.port > 0 && u.port != 80) ":" + u.port else ""))
        return c
    }

    /** Fábrica TLS que delega en la del sistema y, antes del saludo TLS, rechaza un socket conectado a una IP privada. */
    private class Vigilada(private val base: SSLSocketFactory, private val permitirPrivada: Boolean) : SSLSocketFactory() {
        private fun vigilar(s: Socket): Socket {
            val a = s.inetAddress
            if (!permitirPrivada && a != null && RedSegura.ipPrivada(a)) {
                try { s.close() } catch (e: Exception) { }
                throw IOException("direccion privada")
            }
            return s
        }

        override fun getDefaultCipherSuites(): Array<String> = base.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = base.supportedCipherSuites
        override fun createSocket(s: Socket, host: String?, port: Int, autoClose: Boolean): Socket {
            vigilar(s)
            return base.createSocket(s, host, port, autoClose)
        }
        override fun createSocket(host: String?, port: Int): Socket = vigilar(base.createSocket(host, port))
        override fun createSocket(host: String?, port: Int, local: InetAddress?, localPort: Int): Socket =
            vigilar(base.createSocket(host, port, local, localPort))
        override fun createSocket(host: InetAddress?, port: Int): Socket = vigilar(base.createSocket(host, port))
        override fun createSocket(host: InetAddress?, port: Int, local: InetAddress?, localPort: Int): Socket =
            vigilar(base.createSocket(host, port, local, localPort))
    }
}
