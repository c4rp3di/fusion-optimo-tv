package com.optimo.navegador

import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Error HTTP que no merece reintento (dirección caducada, prohibida, inexistente…). */
class ErrorHttp(val codigo: Int) : Exception("HTTP $codigo")

/**
 * Peticiones de la descarga de un vídeo por trozos: mismas cabeceras que la página (agente, Referer, Origin y, solo al sitio de la lista, cookies),
 * redirecciones comprobadas una a una (sin saltar a la red local ni bajar a http si la lista era https) y reintentos con reanudación.
 */
class RedFlujo(private val ua: String?, private val referer: String?, private val cookie: String?, urlOrigen: String) {
    private val hostOrigen = RedSegura.hostDe(urlOrigen)
    private val permitirHttp = urlOrigen.startsWith("http://")
    private val origen: String? = referer?.let {
        try {
            val u = URL(it)
            u.protocol + "://" + u.host + (if (u.port > 0 && u.port != u.defaultPort) ":" + u.port else "")
        } catch (e: Exception) {
            null
        }
    }

    /** Abre [url] y devuelve la conexión ya con respuesta (el código es 200 o 206 si se pidió un rango). */
    fun abrir(url: String, rango: String?): HttpURLConnection {
        var actual = url
        var huboHttps = false
        for (salto in 0..5) {
            val u = URL(actual)
            val host = u.host.lowercase()
            val cifrada = u.protocol == "https"
            if (!cifrada && (huboHttps || !(u.protocol == "http" && permitirHttp))) throw ErrorFlujo("Dirección sin cifrar no permitida")
            if (cifrada) huboHttps = true
            if (!RedSegura.permitido(host, hostOrigen)) throw ErrorFlujo("Dirección de la red local bloqueada")
            val c = ClienteSeguro.abrir(actual, hostOrigen)
            c.instanceFollowRedirects = false
            c.connectTimeout = 15000
            c.readTimeout = 30000
            if (!ua.isNullOrEmpty()) c.setRequestProperty("User-Agent", ua)
            val exponeHttps = !cifrada && referer?.startsWith("https://") == true
            if (!referer.isNullOrEmpty() && !exponeHttps) c.setRequestProperty("Referer", referer)
            if (origen != null && !exponeHttps) c.setRequestProperty("Origin", origen)
            if (!cookie.isNullOrEmpty() && host == hostOrigen) c.setRequestProperty("Cookie", cookie)
            c.setRequestProperty("Accept", "*/*")
            c.setRequestProperty("Accept-Encoding", "identity")
            if (rango != null) c.setRequestProperty("Range", rango)
            val codigo = c.responseCode
            if (codigo in 300..399 && codigo != 304) {
                val loc = c.getHeaderField("Location")
                c.disconnect()
                if (loc.isNullOrEmpty()) throw ErrorHttp(codigo)
                actual = FlujoUtil.resolver(actual, loc)
                continue
            }
            return c
        }
        throw ErrorFlujo("Demasiadas redirecciones")
    }

    /** Descarga un texto pequeño (la lista), hasta 8 MB. */
    fun texto(url: String): String {
        val c = abrir(url, null)
        try {
            if (c.responseCode != 200) throw ErrorHttp(c.responseCode)
            val sal = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16384)
            c.inputStream.use { ent ->
                while (true) {
                    val n = ent.read(buf)
                    if (n < 0) break
                    sal.write(buf, 0, n)
                    if (sal.size() > 8 * 1024 * 1024) throw ErrorFlujo("La lista del vídeo es demasiado grande")
                }
            }
            return String(sal.toByteArray(), Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    /** Añade el trozo [s] al final de [out]. Reintenta (reanudando por rango si el servidor lo admite) y avisa de los bytes con [alBytes]. */
    fun volcar(s: SegFlujo, out: FileOutputStream, cancelado: () -> Boolean, alBytes: (Long) -> Unit) {
        val canal = out.channel
        val pos0 = canal.position()
        var hecho = 0L
        var ultimo: Exception? = null
        for (intento in 1..4) {
            if (cancelado()) throw Cancelado()
            try {
                val desde = if (s.desde >= 0L) s.desde + hecho else hecho
                val conRango = desde > 0L || s.hasta >= 0L
                val c = abrir(s.url, if (conRango) "bytes=" + desde + "-" + (if (s.hasta >= 0L) s.hasta.toString() else "") else null)
                try {
                    val codigo = c.responseCode
                    if (codigo == 200 && conRango) {
                        // El servidor no hace caso del rango: con rango pedido por la lista no hay forma; si era una reanudación, se empieza de nuevo.
                        if (s.desde >= 0L || s.hasta >= 0L) throw ErrorFlujo("El servidor no permite descargar el vídeo por partes")
                        canal.truncate(pos0)
                        canal.position(pos0)
                        hecho = 0L
                    } else if (codigo != 200 && codigo != 206) {
                        throw ErrorHttp(codigo)
                    }
                    val buf = ByteArray(65536)
                    c.inputStream.use { ent ->
                        while (true) {
                            if (cancelado()) throw Cancelado()
                            val n = ent.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            hecho += n
                            alBytes(n.toLong())
                        }
                    }
                } finally {
                    c.disconnect()
                }
                return
            } catch (e: ErrorHttp) {
                if (e.codigo == 403 || e.codigo == 404 || e.codigo == 410 || e.codigo == 401) {
                    throw ErrorFlujo("El servidor rechazó la descarga (HTTP " + e.codigo + "): la dirección puede haber caducado. Vuelve a abrir el vídeo e inténtalo de nuevo")
                }
                ultimo = e
            } catch (e: IOException) {
                ultimo = e
            }
            try { Thread.sleep(800L * intento) } catch (e: InterruptedException) { throw Cancelado() }
        }
        throw ErrorFlujo("Error de red al bajar el vídeo" + (ultimo?.message?.let { " ($it)" } ?: ""))
    }
}
