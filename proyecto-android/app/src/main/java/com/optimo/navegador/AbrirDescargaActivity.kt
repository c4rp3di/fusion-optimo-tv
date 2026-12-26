package com.optimo.navegador

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/**
 * Sin pantalla: la abre la notificación «Descargado X» y abre el archivo con la app que corresponda (ver [AbrirArchivo]).
 * Si no hay ninguna que sirva, avisa y lleva a Optimo, donde Descargas tiene «Abrir con…» y «Compartir».
 */
class AbrirDescargaActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.getStringExtra(EXTRA_URI).orEmpty()
        val nombre = intent.getStringExtra(EXTRA_NOMBRE).orEmpty()
        val mime = intent.getStringExtra(EXTRA_MIME)
        val abierto = uri.isNotEmpty() && AbrirArchivo.abrir(this, Uri.parse(uri), nombre, mime, false)
        if (!abierto) {
            try { Toast.makeText(this, "No hay ninguna app que lo abra (o el archivo ya no está). Mira Descargas en Optimo.", Toast.LENGTH_LONG).show() } catch (e: Exception) { }
            try {
                val i = packageManager.getLaunchIntentForPackage(packageName)
                if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) { }
        }
        finish()
    }

    companion object {
        const val EXTRA_URI = "uri"
        const val EXTRA_NOMBRE = "nombre"
        const val EXTRA_MIME = "mime"
    }
}
