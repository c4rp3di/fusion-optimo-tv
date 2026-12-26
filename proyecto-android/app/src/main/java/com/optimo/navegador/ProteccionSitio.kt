package com.optimo.navegador

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper

/** Lo que la protección por sitio necesita de la actividad: volver a instalar los scripts, recargar pestañas, avisar y mostrar listas. */
interface AnfitrionProteccionSitio : ConAviso, ConAnuncios {
    /** Recarga las pestañas con página cuya dirección cumpla [condicion]. */
    fun recargarPestanas(condicion: (String) -> Boolean)
    fun opciones(titulo: String, items: List<Pair<String, () -> Unit>>)
    fun abrirCentro()
}

/**
 * Protección de cada sitio: «Ver sin protección» = pausar en un dominio (y sus subdominios) todo el bloqueo (anuncios, técnicas, reglas propias,
 * emergentes y redirecciones, cookies de terceros) hasta que se reanude o durante un tiempo,
 * y activar o quitar técnicas de bloqueo solo en un sitio. El almacenamiento está en [Ajustes]; aquí vive la lógica, el temporizador
 * que reanuda solo y los diálogos.
 */
class ProteccionSitio(private val ajustes: Ajustes, private val g: AnfitrionProteccionSitio) {

    companion object {
        /** Opciones al pausar: texto y duración en ms (0 = hasta que se reanude a mano). */
        val DURACIONES = listOf(
            "15 minutos" to 15L * 60_000L,
            "1 hora" to 60L * 60_000L,
            "24 horas" to 24L * 60L * 60_000L,
            "Hasta que lo reanude" to 0L
        )

        @Volatile
        private var instancia: ProteccionSitio? = null

        fun textoRestante(ms: Long): String {
            val min = (ms + 59_999L) / 60_000L
            return if (min < 60) "quedan $min min" else if (min < 60 * 24) "quedan " + (min / 60) + " h " + (min % 60) + " min" else "quedan " + (min / (60 * 24)) + " d"
        }

        /** Para las pantallas que cambian la pausa por su cuenta: pregunta cuánto tiempo y la aplica; [alTerminar] al elegir. */
        fun elegirDuracion(act: Activity, paleta: Paleta, ajustes: Ajustes, host: String, alTerminar: () -> Unit) {
            Dialogos.elegir(act, paleta, false, "Ver $host sin protección", DURACIONES.map { it.first }, -1) { i ->
                val ms = DURACIONES[i].second
                if (ms == 0L) ajustes.pausarBloqueoEn(host, true) else ajustes.pausarBloqueoHasta(host, System.currentTimeMillis() + ms)
                instancia?.programar()
                alTerminar()
            }
        }
    }

    private val reloj = Handler(Looper.getMainLooper())
    private val alCaducar = Runnable { revisar() }

    init {
        instancia = this
    }

    private fun hostDeUrl(url: String): String =
        (try { Uri.parse(url).host } catch (e: Exception) { null } ?: "").lowercase().removePrefix("www.")

    /** ¿Está pausado el bloqueo en el sitio de [url] (la página, no el recurso que pide)? */
    fun pausadoEn(url: String): Boolean {
        if (url.isEmpty()) return false
        val host = try { Uri.parse(url).host } catch (e: Exception) { null } ?: return false
        return ajustes.bloqueoPausadoEn(host)
    }

    /** Programa el aviso de la próxima pausa que caduca. */
    fun programar() {
        reloj.removeCallbacks(alCaducar)
        val cuando = ajustes.proximaCaducidadPausa()
        if (cuando > 0L) reloj.postDelayed(alCaducar, (cuando - System.currentTimeMillis()).coerceAtLeast(500L) + 300L)
    }

    /** Reanuda el bloqueo en los sitios cuya pausa caducó (recargándolos) y programa la siguiente. Llamar también al volver a la app. */
    fun revisar() {
        val caducados = ajustes.purgarPausasCaducadas()
        if (caducados.isNotEmpty()) {
            g.reinstalarAnuncios()
            g.recargarPestanas { u -> val h = hostDeUrl(u); h.isNotEmpty() && caducados.any { h == it || h.endsWith(".$it") } }
            g.avisar("Protección reanudada en " + caducados.joinToString(", "))
        }
        programar()
    }

    private fun aplicar(host: String, texto: String, alTerminar: () -> Unit) {
        g.reinstalarAnuncios()
        g.recargarPestanas { u -> u.isNotEmpty() && hostDeUrl(u).let { it == host || it.endsWith(".$host") } }
        programar()
        g.avisar(texto)
        alTerminar()
    }

    /**
     * Menú ⋮ › «Bloqueo de anuncios en este sitio»: si está activo, pregunta cuánto tiempo pausarlo; si está pausado, lo reanuda.
     * Recarga las pestañas del sitio. [alTerminar] se llama cuando se aplicó el cambio (no si se cancela la pregunta).
     */
    fun alternar(urlPagina: String, alTerminar: () -> Unit = {}) {
        val host = hostDeUrl(urlPagina)
        if (host.isEmpty()) return
        if (ajustes.bloqueoPausadoEn(host)) {
            ajustes.pausarBloqueoEn(host, false)
            aplicar(host, "Protección reanudada en $host. Recargando…", alTerminar)
            return
        }
        g.opciones(
            "Ver $host sin protección",
            DURACIONES.map { d ->
                Pair<String, () -> Unit>(d.first, {
                    if (d.second == 0L) ajustes.pausarBloqueoEn(host, true) else ajustes.pausarBloqueoHasta(host, System.currentTimeMillis() + d.second)
                    aplicar(host, "Sin protección en $host (" + d.first.replaceFirstChar { c -> c.lowercase() } + "). Recargando…", alTerminar)
                })
            }
        )
    }

    /** Lista de sitios con el bloqueo pausado, para reanudar uno a uno. */
    fun mostrarPausados() {
        val sitios = ajustes.sitiosPausados()
        if (sitios.isEmpty()) {
            g.avisar("No hay sitios con el bloqueo pausado")
            g.abrirCentro()
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (sitio in sitios) {
            val resto = ajustes.restantePausa(sitio)
            items.add(Pair<String, () -> Unit>("Reanudar la protección en $sitio" + (if (resto > 0L) " (" + textoRestante(resto) + ")" else ""), {
                ajustes.pausarBloqueoEn(sitio, false)
                programar()
                g.reinstalarAnuncios()
                g.avisar("Protección reanudada en $sitio. Recarga sus pestañas")
                mostrarPausados()
            }))
        }
        g.opciones("Sitios vistos sin protección", items)
    }
}
