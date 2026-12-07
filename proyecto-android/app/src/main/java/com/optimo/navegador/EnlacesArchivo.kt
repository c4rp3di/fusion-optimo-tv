package com.optimo.navegador

/**
 * «Guardar enlace en el dispositivo»: descargar lo que hay detrás de un enlace sin abrirlo (como ya se hace con las imágenes).
 * Los enlaces de archivos de GitHub (`github.com/usuario/repo/blob/rama/ruta`) apuntan a una página que muestra el archivo; para
 * guardar el archivo en sí se usa su dirección «raw».
 */
object EnlacesArchivo {
    private val BLOB = Regex("^https?://(?:www\\.)?github\\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+?)(?:[?#].*)?$")

    fun esDescargable(url: String): Boolean = url.startsWith("http://") || url.startsWith("https://")

    /** La dirección de la que realmente se descarga: el archivo «raw» en GitHub, el propio enlace en el resto. */
    fun destino(url: String): String {
        val m = BLOB.find(url) ?: return url
        val (usuario, repo, rama, ruta) = m.destructured
        return "https://raw.githubusercontent.com/" + usuario + "/" + repo + "/" + rama + "/" + ruta
    }
}
