package com.optimo.navegador

import android.app.Application
import android.os.Build
import android.webkit.WebView
import androidx.webkit.WebViewFeature
import android.widget.Toast
import com.norman.webviewup.lib.UpgradeCallback
import com.norman.webviewup.lib.WebViewUpgrade
import com.norman.webviewup.lib.source.UpgradePackageSource

/**
 * Optimo TV: carga el «Android System WebView» de Google en lugar del WebView del sistema, solo dentro de esta app.
 * Tiene que hacerse aquí, antes de que cualquier pantalla cree un WebView. Si falla, se sigue con el del sistema.
 * Con este método el proceso que dibuja las páginas no está aislado como con el WebView normal.
 *
 * La ventana privada vive en su propio proceso (:privada) con su propia carpeta de datos del WebView, que se borra
 * al arrancar ese proceso y al cerrar la ventana.
 */
class AplicacionTV : Application() {

    override fun onCreate() {
        super.onCreate()
        val proceso = if (Build.VERSION.SDK_INT >= 28) getProcessName() else packageName
        // La librería crea procesos auxiliares (:sandboxed_processN): en ellos no hay que cambiar nada.
        if (proceso.contains(":sandboxed_process")) return
        if (proceso.endsWith(":privada")) {
            try {
                borrarDatosPrivados()
                WebView.setDataDirectorySuffix(SUFIJO_PRIVADO)
            } catch (e: Throwable) {
                // Sin carpeta propia no se puede garantizar el aislamiento: la ventana privada no se abre.
                privadaDisponible = false
            }
        }
        try {
            WebViewUpgrade.addUpgradeCallback(object : UpgradeCallback {
                override fun onUpgradeProcess(percent: Float) {}

                override fun onUpgradeComplete() {
                    motorDeGoogle = true
                }

                override fun onUpgradeError(throwable: Throwable) {
                    avisar()
                }
            })
            WebViewUpgrade.upgrade(UpgradePackageSource(this, PAQUETE))
        } catch (e: Throwable) {
            avisar()
        }
    }

    private fun borrarDatosPrivados() {
        for (raiz in listOfNotNull(dataDir, cacheDir, codeCacheDir)) {
            raiz.listFiles()?.filter { it.name.contains(SUFIJO_PRIVADO, true) }?.forEach { it.deleteRecursively() }
        }
    }

    private fun avisar() {
        Toast.makeText(this, "No se pudo cargar el WebView de Google: se usa el del sistema", Toast.LENGTH_LONG).show()
    }

    companion object {
        /** Funciones del motor web que Optimo usa y que con el motor de Google cargado a mano podrían no estar. */
        fun funcionesMotor(): String {
            fun si(f: String) = try { if (WebViewFeature.isFeatureSupported(f)) "sí" else "NO" } catch (e: Throwable) { "?" }
            return "inicio de scripts " + si(WebViewFeature.DOCUMENT_START_SCRIPT) +
                " · mensajes de página " + si(WebViewFeature.WEB_MESSAGE_LISTENER) +
                " · proxy/Tor " + si(WebViewFeature.PROXY_OVERRIDE) +
                " · perfiles " + si(WebViewFeature.MULTI_PROFILE)
        }

        private const val PAQUETE = "com.google.android.webview"
        const val SUFIJO_PRIVADO = "privada"

        /** True si esta sesión está usando el motor de Google. */
        var motorDeGoogle = false
            private set

        /** False si en el proceso privado no se pudo separar la carpeta de datos. */
        var privadaDisponible = true
            private set
    }
}
