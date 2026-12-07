package com.optimo.navegador

/*
 * Capacidades que casi todos los «anfitriones» (las interfaces con las que cada pantalla o control pide cosas a MainActivity)
 * necesitan igual. MainActivity las implementa una sola vez (objeto `comun`) y cada anfitrión las recibe por delegación
 * (`object : AnfitrionX, ConAviso by comun`), en vez de repetir el mismo método en cada uno.
 */

/** Muestra un aviso breve (toast). */
interface ConAviso {
    fun avisar(texto: String)
}

/** Copia un texto al portapapeles. */
interface ConCopia {
    fun copiar(texto: String)
}

/** Vuelve a abrir el menú lateral. */
interface ConMenu {
    fun volverAlMenu()
}

/** Vuelve a instalar las reglas de anuncios en las páginas abiertas. */
interface ConAnuncios {
    fun reinstalarAnuncios()
}

/** Abre el selector de compartir del sistema con una dirección. */
interface ConCompartir {
    fun compartir(url: String)
}
