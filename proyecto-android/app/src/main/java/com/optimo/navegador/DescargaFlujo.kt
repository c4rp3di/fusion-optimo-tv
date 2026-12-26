package com.optimo.navegador

import android.app.Activity

/**
 * «Guardar el vídeo» cuando lo detectado es una lista (.m3u8 o .mpd) y no un archivo: lee la lista, deja elegir la calidad
 * y lanza [ServicioDescargaFlujo], que baja los trozos, los une y guarda el resultado en Descargas.
 */
class DescargaFlujo(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val g: AnfitrionControlDescargas
) {
    fun iniciar(url: String, ua: String?, referer: String?, privada: Boolean, titulo: String) {
        // «Solo con Wi-Fi» vale también aquí (antes solo valía para las descargas normales).
        if (ajustes.descargaSoloWifi && MotorDescargas.estadoRed(act) == 2) {
            g.avisar("«Descargar solo con Wi-Fi» está activado: conéctate a una red Wi-Fi o desactívalo en Descargas › Ajustes")
            return
        }
        if (!g.permisoAlmacenamiento { iniciar(url, ua, referer, privada, titulo) }) return
        g.avisar("Leyendo la lista del vídeo…")
        val cookie = g.cookiesDe(url, privada)
        Thread({
            try {
                val red = RedFlujo(ua, referer, cookie, url)
                val texto = red.texto(url)
                val plan = if (texto.trimStart().startsWith("#EXTM3U")) ParseHls.analizar(texto, url) else ParseDash.analizar(texto, url)
                act.runOnUiThread { elegir(plan, url, ua, referer, cookie, privada, titulo) }
            } catch (e: ErrorFlujo) {
                act.runOnUiThread { g.avisar(e.message ?: "No se pudo leer la lista del vídeo") }
            } catch (e: ErrorHttp) {
                act.runOnUiThread { g.avisar("El servidor rechazó la lista del vídeo (HTTP " + e.codigo + "): puede haber caducado") }
            } catch (e: Exception) {
                act.runOnUiThread { g.avisar("No se pudo leer la lista del vídeo") }
            }
        }, "optimo-flujo-lista").start()
    }

    private fun tamanoTexto(bytes: Long): String =
        if (bytes >= 1073741824L) String.format(java.util.Locale.US, "%.1f GB", bytes / 1073741824.0) else (bytes / 1048576L).toString() + " MB"

    private fun elegir(plan: PlanFlujo, url: String, ua: String?, referer: String?, cookie: String?, privada: Boolean, titulo: String) {
        // Sin vídeos (solo audio) se ofrecen los audios; sin repetir la misma calidad.
        val origen = if (plan.videos.isNotEmpty()) plan.videos else plan.audios
        val lista = origen.sortedWith(compareByDescending<PistaFlujo> { it.alto }.thenByDescending { it.bandwidth })
            .distinctBy { it.alto.toString() + "_" + (it.bandwidth / 50000L) }
        if (lista.isEmpty()) {
            g.avisar("No hay nada que guardar en esta lista")
            return
        }
        val etiquetas = lista.map { p ->
            val a = if (p.tipo == "video") plan.audioPara(p) else null
            val bw = p.bandwidth + (a?.bandwidth ?: 0L)
            val nombre = if (p.alto > 0) p.alto.toString() + "p" else if (p.tipo == "audio") "Solo audio" else "Calidad única"
            val mb = if (bw > 0L && plan.duracionS > 0.0) " · ~" + tamanoTexto((bw.toDouble() * plan.duracionS / 8.0).toLong()) else ""
            nombre + mb
        }
        val nombreArchivo = titulo.ifBlank { "video" }
        val lanzar = { p: PistaFlujo ->
            val v = if (p.tipo == "video") p else null
            val a = if (p.tipo == "video") plan.audioPara(p) else p
            val t = TrabajoFlujo(url, ua, referer, cookie, nombreArchivo, !privada && ajustes.descargaRecordar, plan, v, a)
            val enCola = ServicioDescargaFlujo.ocupado()
            if (ServicioDescargaFlujo.iniciar(act, t)) {
                g.avisar(if (enCola) "Vídeo en cola: empezará cuando termine el que se está descargando" else "Descargando el vídeo; el avance está en la notificación")
            } else {
                g.avisar("No se pudo iniciar la descarga del vídeo")
            }
        }
        if (lista.size == 1) lanzar(lista[0]) else Dialogos.elegir(act, paleta, privada, "Calidad del vídeo", etiquetas, 0) { i -> lanzar(lista[i]) }
    }
}
