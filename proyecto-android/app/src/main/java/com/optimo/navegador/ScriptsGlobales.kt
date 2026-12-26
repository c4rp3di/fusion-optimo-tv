package com.optimo.navegador

import android.app.Activity

/**
 * Sitios donde NO se ejecutan los scripts globales (banco, pagos, correo…). Un sitio excluido también deja fuera a sus subdominios.
 * El cambio se aplica al recargar: los scripts de inicio se reinstalan y la página se excluye ella misma (ver MotorAnuncios.guionJs).
 */
class ScriptsGlobales(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionScripts,
    private val p: Pestana
) {
    fun mostrar() {
        val h = Hoja(act, paleta, p.privada)
        h.teclado(true)
        h.encabezado("Sitios sin scripts globales")
        h.nota(
            "En estos sitios (y en sus subdominios) no se ejecuta ningún script global. Pon aquí tu banco, tus pagos, tu correo… " +
                "lo que no quieras que un script global vea."
        )
        val zona = h.zona()
        pintar(h, zona)
        h.etiqueta("Añadir un sitio (ej. mibanco.com)")
        val campo = h.campo("sitio.com", "")
        h.boton("Añadir") {
            val bruto = campo.text.toString().trim()
            val sitio = ReglasUsuario.clave(Omnibox.hostDe(if (bruto.contains("://")) bruto else "https://$bruto"))
            if (sitio.isEmpty() || !sitio.contains('.') || !ReglasUsuario.agregarSinGlobal(sitio)) {
                g.avisar("Escribe un sitio válido que no esté ya en la lista")
                return@boton
            }
            campo.setText("")
            g.reinstalar()
            g.avisar("$sitio excluido. Recarga sus páginas")
            pintar(h, zona)
        }
        val actual = ReglasUsuario.clave(Omnibox.hostDe(p.url))
        if (actual.isNotEmpty() && actual.contains('.') && !ReglasUsuario.sitioSinGlobales(actual)) {
            h.boton("Excluir el sitio actual ($actual)") {
                if (ReglasUsuario.agregarSinGlobal(actual)) {
                    g.reinstalar()
                    g.avisar("$actual excluido. Recarga la página")
                    pintar(h, zona)
                }
            }
        }
        h.boton("Cerrar") { h.cerrar() }
        h.mostrar()
    }

    private fun pintar(h: Hoja, zona: android.widget.LinearLayout) {
        h.llenar(zona) {
            val lista = ReglasUsuario.sitiosSinGlobales()
            if (lista.isEmpty()) {
                h.nota("Aún no hay ninguno: los scripts globales se ejecutan en todas las páginas.")
                return@llenar
            }
            for (s in lista) {
                h.fila(s, "Toca para volver a permitir los scripts globales", "✕", true, "🚫") {
                    ReglasUsuario.quitarSinGlobal(s)
                    g.reinstalar()
                    g.avisar("$s ya no está excluido. Recarga sus páginas")
                    pintar(h, zona)
                }
            }
        }
    }
}
