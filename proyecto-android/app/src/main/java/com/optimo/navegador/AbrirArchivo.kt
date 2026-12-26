package com.optimo.navegador

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap

/**
 * Abrir un archivo descargado con la app que corresponda. El tipo con el que se pregunta a Android sale de la extensión cuando el
 * servidor dio uno vacío o genérico (un zip servido como «octet-stream» solo ofrecería las pocas apps que aceptan cualquier cosa);
 * si ninguna app acepta ese tipo, se vuelve a probar con «cualquier tipo» en un selector.
 */
object AbrirArchivo {
    private val GENERICOS = setOf(
        "", "application/octet-stream", "binary/octet-stream", "application/force-download", "application/x-download",
        "application/download", "application/unknown", "application/x-unknown", "application/x-msdownload", "application/save", "*/*"
    )

    fun esGenerico(mime: String?): Boolean = (mime ?: "").substringBefore(';').trim().lowercase() in GENERICOS

    /** Tipo para abrir [nombre]: el declarado si sirve; si es genérico o vacío, el de la extensión; y si no hay, «cualquiera». */
    fun tipoPara(nombre: String, declarado: String?): String {
        val d = (declarado ?: "").substringBefore(';').trim().lowercase()
        val ext = nombre.substringAfterLast('.', "").lowercase()
        val porExtension = if (ext.isNotEmpty()) MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) else null
        if (d !in GENERICOS) {
            // Un servidor que dice «texto» para algo que por su extensión es otra cosa (zip, apk…) se equivoca: gana la extensión.
            if ((d == "text/plain" || d == "text/html") && porExtension != null && !porExtension.startsWith("text/")) return porExtension
            return if (d == "application/x-zip-compressed" || d == "application/x-zip") "application/zip" else d
        }
        return porExtension ?: "*/*"
    }

    private fun intentVer(uri: Uri, tipo: String): Intent =
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, tipo).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun selector(uri: Uri, tipo: String): Intent =
        Intent.createChooser(intentVer(uri, tipo), "Abrir con").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Abre [uri]; [elegir] muestra siempre el selector de apps. Devuelve false si no hay forma de abrirlo. */
    fun abrir(ctx: Context, uri: Uri, nombre: String, declarado: String?, elegir: Boolean): Boolean {
        val tipo = tipoPara(nombre, declarado)
        try {
            ctx.startActivity(if (elegir) selector(uri, tipo) else intentVer(uri, tipo))
            return true
        } catch (e: ActivityNotFoundException) {
            // Ninguna app acepta este tipo: se prueba con cualquiera.
        } catch (e: Exception) {
            return false
        }
        if (tipo == "*/*") return false
        return try {
            ctx.startActivity(selector(uri, "*/*"))
            true
        } catch (e: Exception) {
            false
        }
    }
}
