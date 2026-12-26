package com.optimo.navegador

/**
 * Atajos de apariencia para un elemento (los de «Cambiar su apariencia» de Personalizar este sitio, ahora dentro del Estilo rápido
 * de las herramientas de desarrollo). El § se sustituye por el selector del elemento; así los que afectan a los hijos
 * («fondo oscuro, texto claro») también se ven en vivo y se guardan junto con el resto de cambios.
 */
object AtajosEstilo {
    val LISTA: List<Pair<String, String>> = listOf(
        Pair("Ampliar un 25 %", "§{zoom:1.25!important}"),
        Pair("Reducir al 80 %", "§{zoom:.8!important}"),
        Pair("Texto más grande", "§{font-size:130%!important}"),
        Pair("Fondo oscuro, texto claro", "§,§ *{background:#121212!important;color:#e8e8e8!important;border-color:#444!important}"),
        Pair("Fondo claro, texto oscuro", "§,§ *{background:#ffffff!important;color:#202124!important}"),
        Pair("Quitar fondos e imágenes de fondo", "§,§ *{background:none!important}"),
        Pair("Ancho completo", "§{width:100%!important;max-width:100%!important;margin-left:0!important;margin-right:0!important}"),
        Pair("Semitransparente (30 %)", "§{opacity:.3!important}"),
        Pair("Soltarlo de la pantalla (barras fijas)", "§{position:static!important}"),
        Pair("Quitar sombras y bordes", "§{box-shadow:none!important;border:none!important;text-shadow:none!important}")
    )
}
