package com.optimo.navegador

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * El motor web de Optimo es el «Android System WebView» (Chromium) del sistema: sus fallos de seguridad se arreglan actualizándolo,
 * no actualizando Optimo. Aquí se muestra su estado y se ofrece actualizarlo, y se quita la cabecera que delata la app.
 */
object MotorWeb {
    private const val DIA_MS = 24L * 3600L * 1000L
    private const val VIEJO_DIAS = 60L

    /** Quita la cabecera X-Requested-With (por defecto el WebView manda el nombre del paquete, com.optimo.navegador, a todas las webs). */
    fun sinCabeceraApp(s: WebSettings) {
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
                WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, emptySet())
            }
        } catch (e: Throwable) {
            // WebView antiguo: se queda como está.
        }
    }

    class Estado(val paquete: String, val version: String, val dias: Long) {
        val viejo: Boolean get() = dias > VIEJO_DIAS
        fun detalle(): String = "Versión " + version + " · " + cuando() +
            (if (AplicacionTV.motorDeGoogle) " · motor de Google" else " · motor del sistema")
        private fun cuando(): String = when {
            dias <= 0L -> "actualizado hoy"
            dias == 1L -> "actualizado ayer"
            dias < 60L -> "actualizado hace " + dias + " días"
            else -> "sin actualizar desde hace " + (dias / 30L) + " meses"
        }
    }

    /** null si no se puede saber (sin WebView o sin información). */
    fun estado(): Estado? {
        return try {
            val p = WebView.getCurrentWebViewPackage() ?: return null
            val dias = (System.currentTimeMillis() - p.lastUpdateTime) / DIA_MS
            Estado(p.packageName, p.versionName ?: "?", dias)
        } catch (e: Throwable) {
            null
        }
    }

    /** Menú de la fila de Ajustes: buscar actualización en la tienda o abrir la ficha de la app en el sistema. */
    fun menu(act: Activity, paleta: Paleta, privada: Boolean) {
        val e = estado()
        if (e == null) {
            Toast.makeText(act, "No se pudo consultar el motor web de este dispositivo", Toast.LENGTH_LONG).show()
            return
        }
        val items = listOf(
            Triple("Buscar actualización en la tienda", false, { tienda(act, e.paquete) }),
            Triple("Abrir la ficha de la app en el sistema", false, { ficha(act, e.paquete) })
        )
        Dialogos.acciones(act, paleta, privada, "Motor web · " + e.detalle(), items)
    }

    private fun tienda(act: Activity, paquete: String) {
        try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + paquete)))
        } catch (e: Exception) {
            try {
                act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + paquete)))
            } catch (x: Exception) {
                Toast.makeText(act, "No hay tienda de aplicaciones para abrir la ficha", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun ficha(act: Activity, paquete: String) {
        try {
            act.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + paquete)))
        } catch (e: Exception) {
            Toast.makeText(act, "No se pudo abrir la ficha de la app", Toast.LENGTH_LONG).show()
        }
    }
}
