package com.optimo.navegador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** Notificaciones del descargador de Optimo: canales, las de «terminada» (con «Abrir») y las de fallo. */
object NotifDescargas {
    const val CANAL_CURSO = "optimo_descargas"
    const val CANAL_FIN = "optimo_descargas_fin"
    const val GRUPO = "optimo_descargas_grupo"
    const val ID_RESUMEN = 7400

    /** Identificador de la notificación de progreso de una descarga. */
    fun idCurso(id: Long): Int = 100000 + (id % 800000L).toInt()

    /** Identificador de la notificación de «terminada» o «falló» (distinto, para que el progreso no la borre). */
    fun idFin(id: Long): Int = 1000000 + (id % 800000L).toInt()

    fun canales(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CANAL_CURSO) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL_CURSO, "Descargas en curso", NotificationManager.IMPORTANCE_LOW))
        }
        if (nm.getNotificationChannel(CANAL_FIN) == null) {
            nm.createNotificationChannel(NotificationChannel(CANAL_FIN, "Descargas terminadas", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    /** Lleva a Optimo (sin tocar nada más). */
    fun abrirOptimo(c: Context): PendingIntent? {
        val i = c.packageManager.getLaunchIntentForPackage(c.packageName) ?: return null
        return PendingIntent.getActivity(c, 0, i, PendingIntent.FLAG_IMMUTABLE)
    }

    /** Abre el archivo (con la lógica de [AbrirArchivo]) al tocar la notificación. */
    fun abrirArchivo(c: Context, codigo: Int, uri: String, nombre: String, mime: String): PendingIntent? {
        if (uri.isEmpty()) return abrirOptimo(c)
        val i = Intent(c, AbrirDescargaActivity::class.java)
            .putExtra(AbrirDescargaActivity.EXTRA_URI, uri)
            .putExtra(AbrirDescargaActivity.EXTRA_NOMBRE, nombre)
            .putExtra(AbrirDescargaActivity.EXTRA_MIME, mime)
        return PendingIntent.getActivity(c, codigo, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** «Descargado X · toca para abrir». En una descarga privada no se muestra el nombre. */
    fun exito(c: Context, d: DescargaPropia) {
        terminada(c, idFin(d.id), d.privada, d.nombre, d.uriAbrir, d.mime)
    }

    /** Aviso de un archivo guardado por otro camino (p. ej. el vídeo por trozos). */
    fun terminada(c: Context, idNotif: Int, privada: Boolean, nombre: String, uri: String, mime: String) {
        try {
            canales(c)
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val b = Notification.Builder(c, CANAL_FIN)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(if (privada) "Descarga privada terminada" else "Descargado")
                .setContentText(if (privada) "Toca para abrirla" else nombre)
                .setAutoCancel(true)
            if (privada) b.setVisibility(Notification.VISIBILITY_PRIVATE)
            val abrir = abrirArchivo(c, idNotif, uri, nombre, mime)
            if (abrir != null) b.setContentIntent(abrir)
            nm.notify(idNotif, b.build())
        } catch (e: Exception) {
            // Sin permiso de notificaciones: la descarga está igualmente en la lista de Descargas.
        }
    }

    fun fallo(c: Context, d: DescargaPropia, motivo: String) {
        try {
            canales(c)
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val b = Notification.Builder(c, CANAL_FIN)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(if (d.privada) "Falló una descarga privada" else "Falló la descarga")
                .setContentText((if (d.privada) "" else d.nombre + " · ") + motivo)
                .setAutoCancel(true)
            if (d.privada) b.setVisibility(Notification.VISIBILITY_PRIVATE)
            val abrir = abrirOptimo(c)
            if (abrir != null) b.setContentIntent(abrir)
            nm.notify(idFin(d.id), b.build())
        } catch (e: Exception) {
            // Sin permiso de notificaciones.
        }
    }

    /** Quita las notificaciones (de progreso y de fin) de una descarga que se cancela. */
    fun quitar(c: Context, id: Long) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(idCurso(id))
            nm.cancel(idFin(id))
        } catch (e: Exception) {
            // Nada que quitar.
        }
    }
}
