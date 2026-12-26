package com.optimo.navegador

import android.content.Context
import java.io.File
import java.security.MessageDigest

/**
 * Librerías de @require: se descargan una vez (sin cookies, por ClienteSeguro), se guardan en el móvil y se ejecutan antes del script.
 * Máximo 5 por script y 1 MB cada una; si la dirección lleva «#sha256=…» (hexadecimal) se comprueba el contenido.
 * Si una librería no está guardada, el script se ejecuta igual y la consola avisa. Nunca se piden en cada carga de página.
 */
object LibreriasScripts {
    private const val MAX_BYTES = 1_000_000
    private var dir: File? = null

    fun iniciar(c: Context) {
        dir = File(c.filesDir, "requires").also { it.mkdirs() }
    }

    private fun sha(t: String): String =
        MessageDigest.getInstance("SHA-256").digest(t.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** Dirección limpia (sin #fragmento, con https si empieza por //) o null si no vale. */
    fun normalizar(u: String): String? {
        var x = u.trim().substringBefore('#')
        if (x.startsWith("//")) x = "https:$x"
        if (x.length > 500 || !(x.startsWith("https://") || x.startsWith("http://"))) return null
        return x
    }

    private fun archivo(url: String): File? = dir?.let { File(it, sha(url).take(40) + ".js") }

    fun leer(url: String): String? {
        val n = normalizar(url) ?: return null
        val f = archivo(n) ?: return null
        return try { if (f.isFile) f.readText(Charsets.UTF_8) else null } catch (e: Exception) { null }
    }

    private fun hashPedido(u: String): String? =
        Regex("""[#&]sha256=([0-9a-fA-F]{64})""").find(u.substringAfter('#', ""))?.groupValues?.get(1)?.lowercase()
            ?: Regex("""sha256=([0-9a-fA-F]{64})""").find(u)?.groupValues?.get(1)?.lowercase()

    /** Todo lo que un script necesita descargado: sus @require y sus @resource. */
    fun urlsDe(js: String): List<String> = Userscripts.cabecera(js).requires + Userscripts.recursos(js).map { it.second }

    /** Direcciones (@require y @resource) de [scripts] que aún no están guardadas. */
    fun faltantes(scripts: List<ReglaJs>): List<String> =
        scripts.filter { it.activa }.flatMap { urlsDe(it.js) }.distinct().filter { leer(it) == null && normalizar(it) != null }

    /**
     * Descarga lo que falte, en un hilo aparte. Al terminar llama a [alTerminar] (en ese hilo) con cuántas bajó y los fallos
     * («dirección: motivo»). No hace nada si no falta ninguna.
     */
    fun completar(scripts: List<ReglaJs>, alTerminar: (Int, List<String>) -> Unit) {
        val pendientes = faltantes(scripts)
        if (pendientes.isEmpty()) return
        Thread {
            var bajadas = 0
            val fallos = ArrayList<String>()
            for (u in pendientes) {
                val n = normalizar(u) ?: continue
                val r = CodigoScript.bajar(n, "", null)
                when (r) {
                    is CodigoScript.Resultado.Texto -> {
                        val bytes = r.texto.toByteArray(Charsets.UTF_8)
                        val h = hashPedido(u)
                        if (bytes.size > MAX_BYTES) fallos.add(n + ": pesa más de 1 MB")
                        else if (h != null && h != MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }) fallos.add(n + ": no coincide con el sha256 declarado")
                        else {
                            val f = archivo(n)
                            if (f != null) {
                                try {
                                    val tmp = File(f.parentFile, f.name + ".tmp")
                                    tmp.writeBytes(bytes)
                                    if (tmp.renameTo(f)) bajadas++ else fallos.add(n + ": no se pudo guardar")
                                } catch (e: Exception) { fallos.add(n + ": no se pudo guardar") }
                            }
                        }
                    }
                    is CodigoScript.Resultado.Grande -> fallos.add(n + ": pesa demasiado")
                    is CodigoScript.Resultado.Error -> fallos.add(n + ": " + r.motivo)
                }
            }
            alTerminar(bajadas, fallos)
        }.start()
    }

    /** Borra las librerías que ya no usa ningún script. */
    fun limpiar(scripts: List<ReglaJs>) {
        val d = dir ?: return
        val vivas = scripts.flatMap { urlsDe(it.js) }.mapNotNull { normalizar(it) }.map { sha(it).take(40) + ".js" }.toSet()
        d.listFiles()?.forEach { if (it.name !in vivas) try { it.delete() } catch (e: Exception) { } }
    }
}
