package com.optimo.navegador

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Averigua el tamaño real de los archivos encontrados con una petición HEAD (o un GET de un solo byte si el servidor no la admite),
 * sin descargarlos. Dos peticiones a la vez, con una pausa corta; respeta el bloqueador y nunca envía cookies. Los avisos llegan al
 * hilo principal.
 */
class MedidorTamanos(private val ua: String, private val bloquear: Boolean, private val hostOrigen: String = "") {
    companion object {
        private val TIPOS = setOf(
            TipoEnlace.VIDEO, TipoEnlace.AUDIO, TipoEnlace.COMPRIMIDO, TipoEnlace.DOCUMENTO, TipoEnlace.IMAGEN,
            TipoEnlace.TORRENT, TipoEnlace.LISTA, TipoEnlace.OTRO, TipoEnlace.PROPIO
        )

        /** ¿Tiene sentido preguntar el tamaño de este enlace? */
        fun medible(e: EnlaceEncontrado): Boolean = e.tamano < 0 && TIPOS.contains(e.tipo)
    }

    private val principal = Handler(Looper.getMainLooper())
    private var ejecutor: ExecutorService? = null

    @Volatile
    private var cancelado = false

    val enMarcha: Boolean get() = ejecutor != null && !cancelado

    /**
     * Mide [lista]. [alUno] recibe cada tamaño hallado (en bytes) y [alProgreso] los hechos sobre el total; [alTerminar] llega al final
     * o al cancelar.
     */
    fun medir(
        lista: List<EnlaceEncontrado>,
        alUno: (String, Long) -> Unit,
        alProgreso: (Int, Int) -> Unit,
        alTerminar: () -> Unit
    ) {
        cancelar()
        cancelado = false
        val pendientes = lista.filter { medible(it) }.map { it.url }
        if (pendientes.isEmpty()) {
            alTerminar()
            return
        }
        val ex = Executors.newFixedThreadPool(2) { r ->
            val t = Thread(r)
            t.isDaemon = true
            t
        }
        ejecutor = ex
        val hechos = AtomicInteger(0)
        val total = pendientes.size
        for (u in pendientes) {
            try {
                ex.execute {
                    if (cancelado) return@execute
                    val t = consultar(u)
                    val n = hechos.incrementAndGet()
                    principal.post {
                        if (cancelado) return@post
                        if (t >= 0) alUno(u, t)
                        alProgreso(n, total)
                        if (n >= total) {
                            ejecutor = null
                            alTerminar()
                        }
                    }
                    try {
                        Thread.sleep(120)
                    } catch (e: InterruptedException) {
                        // Cancelado.
                    }
                }
            } catch (e: Exception) {
                // Ejecutor cerrado.
            }
        }
    }

    fun cancelar() {
        cancelado = true
        ejecutor?.shutdownNow()
        ejecutor = null
    }

    private fun hostDe(url: String): String = try { (URI(url).host ?: "").lowercase() } catch (e: Exception) { "" }

    /** Tamaño en bytes, o -1 si no se pudo saber. */
    private fun consultar(inicio: String): Long {
        val directo = pedir(inicio, "HEAD")
        if (directo >= 0) return directo
        if (directo == -2L) return -1L
        return pedir(inicio, "GET")
    }

    /** -1: sin dato (probar otro método); -2: no merece la pena seguir (bloqueado, no es un archivo, error de red). */
    private fun pedir(inicio: String, metodo: String): Long {
        var url = inicio
        for (salto in 0..3) {
            val host = hostDe(url)
            if (host.isEmpty() || (bloquear && AdBlock.bloquea(host)) || !RedSegura.permitido(host, hostOrigen)) return -2L
            val c = try { URL(url).openConnection() as HttpURLConnection } catch (e: Exception) { return -2L }
            try {
                c.connectTimeout = 6000
                c.readTimeout = 8000
                c.instanceFollowRedirects = false
                c.requestMethod = metodo
                c.setRequestProperty("User-Agent", ua)
                c.setRequestProperty("Accept", "*/*")
                c.setRequestProperty("Accept-Encoding", "identity")
                if (metodo == "GET") c.setRequestProperty("Range", "bytes=0-0")
                val codigo = c.responseCode
                if (codigo in 301..308 && codigo != 304) {
                    val destino = c.getHeaderField("Location") ?: return -2L
                    url = try { URI(url).resolve(destino.trim()).toString() } catch (e: Exception) { return -2L }
                    continue
                }
                val tipo = (c.contentType ?: "").lowercase()
                if (codigo == 206) {
                    val total = (c.getHeaderField("Content-Range") ?: "").substringAfterLast('/').trim().toLongOrNull()
                    return if (total != null && total >= 0 && !tipo.startsWith("text/html")) total else -2L
                }
                if (codigo == 200) {
                    if (tipo.startsWith("text/html")) return -2L
                    val largo = c.contentLengthLong
                    return if (largo >= 0) largo else -1L
                }
                return -1L
            } catch (e: Exception) {
                return -2L
            } finally {
                c.disconnect()
            }
        }
        return -2L
    }
}
