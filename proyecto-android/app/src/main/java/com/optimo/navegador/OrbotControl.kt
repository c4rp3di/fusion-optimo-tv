package com.optimo.navegador

import android.content.Context
import android.content.Intent
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Orbot desde Optimo (1.90.4): estado (comprobando los puertos locales de Tor, que es lo único fiable) y abrirlo.
 * Iniciar y detener desde fuera se probó con Orbot 17.9.9 y no obedece (pide elegir cómo conectar en su pantalla): se quitó.
 */
object OrbotControl {
    const val PAQUETE = "org.torproject.android"

    /** Puertos habituales de Orbot: HTTP, SOCKS y SOCKS de Tor Browser. */
    private val PUERTOS = intArrayOf(8118, 9050, 9150)

    fun instalado(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PAQUETE, 0)
        true
    } catch (e: Exception) {
        false
    }

    private fun abierto(puerto: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", puerto), 300) }
        true
    } catch (e: Exception) {
        false
    }

    /** El puerto del proxy configurado si es del propio equipo (para probarlo además de los habituales). */
    private fun puertoLocal(dir: String): Int? {
        val a = Anonimato.parsearProxy(dir)?.address() as? InetSocketAddress ?: return null
        val h = a.hostString ?: return null
        return if (h == "127.0.0.1" || h == "localhost") a.port else null
    }

    /** Puertos de Tor que responden ahora. Bloquea unos ms: usar en un hilo de fondo. */
    fun puertosAbiertos(proxy: String): List<Int> {
        val l = LinkedHashSet<Int>()
        puertoLocal(proxy)?.let { l.add(it) }
        for (p in PUERTOS) l.add(p)
        return l.filter { abierto(it) }
    }

    /** Texto corto del estado para las pantallas. Hilo de fondo. */
    fun textoEstado(ctx: Context, proxy: String): String {
        if (!instalado(ctx)) return "no instalado"
        val p = puertosAbiertos(proxy)
        return if (p.isEmpty()) "parado" else "en marcha (" + p.joinToString(", ") + ")"
    }

    fun abrir(ctx: Context): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(PAQUETE) ?: return false
        return try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }
}
