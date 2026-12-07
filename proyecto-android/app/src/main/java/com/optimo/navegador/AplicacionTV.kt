package com.optimo.navegador

import android.app.Application
import android.os.Build
import android.widget.Toast
import com.norman.webviewup.lib.UpgradeCallback
import com.norman.webviewup.lib.WebViewUpgrade
import com.norman.webviewup.lib.source.UpgradePackageSource

/**
 * Optimo TV: carga el «Android System WebView» de Google en lugar del WebView del sistema, solo dentro de esta app.
 * Tiene que hacerse aquí, antes de que cualquier pantalla cree un WebView. Si falla, se sigue con el del sistema.
 * Con este método el proceso que dibuja las páginas no está aislado como con el WebView normal.
 */
class AplicacionTV : Application() {

    override fun onCreate() {
        super.onCreate()
        // La librería crea procesos auxiliares (:sandboxed_processN): en ellos no hay que cambiar nada.
        if (Build.VERSION.SDK_INT < 28 || getProcessName() != packageName) return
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

    private fun avisar() {
        Toast.makeText(this, "No se pudo cargar el WebView de Google: se usa el del sistema", Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val PAQUETE = "com.google.android.webview"

        /** True si esta sesión está usando el motor de Google. */
        var motorDeGoogle = false
            private set
    }
}
