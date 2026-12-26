package com.optimo.navegador

import android.app.Activity

/**
 * «Buscar actualización» de un script, siempre a mano: se baja la versión nueva de @downloadURL (o @updateURL), se compara con la
 * tuya y se enseña qué cambia, con aviso especial si cambian los permisos (dominios de @connect, @require, @grant). Solo se
 * sustituye si aceptas. Optimo nunca actualiza scripts por su cuenta.
 */
class ActualizarScript(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionScripts,
    private val p: Pestana
) {
    companion object {
        /** Dirección de la que bajar la versión nueva, o "" si el script no declara ninguna. */
        fun direccion(js: String): String {
            val d = Userscripts.meta(js, "downloadurl")
            if (d.isNotEmpty()) return d
            val u = Userscripts.meta(js, "updateurl")
            // Muchos scripts apuntan @updateURL a un «.meta.js» (solo cabecera): el código está en el «.user.js» de al lado.
            return if (u.endsWith(".meta.js")) u.removeSuffix(".meta.js") + ".user.js" else u
        }
    }

    fun buscar(r: ReglaJs, alTerminar: () -> Unit) {
        val url = direccion(r.js)
        if (url.isEmpty() || LibreriasScripts.normalizar(url) == null) {
            g.avisar("Este script no declara @downloadURL ni @updateURL válidos")
            return
        }
        g.avisar("Buscando actualización…")
        Thread {
            val res = CodigoScript.bajar(url, "", null)
            act.runOnUiThread {
                when (res) {
                    is CodigoScript.Resultado.Texto -> comparar(r, res.texto, alTerminar)
                    is CodigoScript.Resultado.Grande -> g.avisar("El archivo pesa demasiado")
                    is CodigoScript.Resultado.Error -> g.avisar("No se pudo bajar: " + res.motivo)
                }
            }
        }.start()
    }

    private fun comparar(r: ReglaJs, nuevo: String, alTerminar: () -> Unit) {
        val limpio = nuevo.trim()
        if (limpio.isEmpty() || limpio.length > ReglasUsuario.MAX_JS) {
            g.avisar("La versión nueva está vacía o es demasiado larga")
            return
        }
        if (!Userscripts.cabecera(limpio).hay) {
            g.avisar("El archivo bajado no parece un userscript (sin cabecera)")
            return
        }
        val d = DiffTexto.comparar(r.js, limpio)
        if (d.lineas.isEmpty()) {
            g.avisar("Ya tienes la última versión")
            return
        }
        val ca = Userscripts.cabecera(r.js)
        val cn = Userscripts.cabecera(limpio)
        val h = Hoja(act, paleta, p.privada)
        h.encabezado("Actualización disponible")
        val va = Userscripts.meta(r.js, "version")
        val vn = Userscripts.meta(limpio, "version")
        h.nota("Versión: " + (va.ifEmpty { "sin número" }) + " → " + (vn.ifEmpty { "sin número" }) + " · +" + d.anadidas + " −" + d.quitadas + " líneas")
        val avisos = ArrayList<String>()
        val redA = Userscripts.dominiosRed(ca).toSet()
        val redN = Userscripts.dominiosRed(cn).toSet()
        if (Userscripts.pideRed(cn) && !Userscripts.pideRed(ca)) avisos.add("Ahora pide red (GM_xmlhttpRequest).")
        if ((redN - redA).isNotEmpty()) avisos.add("Podrá pedir datos a dominios nuevos: " + (redN - redA).joinToString(", ") + ".")
        if ((cn.requires.toSet() - ca.requires.toSet()).isNotEmpty()) avisos.add("Carga librerías nuevas (@require): " + (cn.requires.toSet() - ca.requires.toSet()).joinToString(", ") + ".")
        val alcA = Userscripts.alcance(ca)
        val alcN = Userscripts.alcance(cn)
        if (alcN.hosts.toSet() != alcA.hosts.toSet() || alcN.global != alcA.global) avisos.add("Cambian las páginas donde se ejecuta: " + Userscripts.resumenPaginas(cn) + ".")
        if (avisos.isEmpty()) h.nota("Los permisos no cambian.") else for (a in avisos) h.nota("⚠ $a")
        h.etiqueta("Qué cambia (primeras 150 líneas)")
        val sb = StringBuilder()
        for (l in d.lineas.take(150)) sb.append(l.tipo).append(' ').append(l.texto.take(160)).append('\n')
        if (d.lineas.size > 150) sb.append("… y ").append(d.lineas.size - 150).append(" líneas más\n")
        val vista = h.campoMultilinea("", sb.toString(), 14)
        vista.keyListener = null
        vista.setTextIsSelectable(true)
        h.boton("Actualizar") {
            h.cerrar()
            val n = ReglasUsuario.reemplazarJs(r, limpio, r.titulo)
            if (n == null) g.avisar("No se pudo guardar") else {
                g.reinstalar()
                g.avisar("Script actualizado. Recarga la página para verlo en acción")
            }
            alTerminar()
        }
        h.boton("Cancelar") { h.cerrar() }
        h.mostrar()
    }
}
