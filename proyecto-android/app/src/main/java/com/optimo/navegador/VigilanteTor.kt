package com.optimo.navegador

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Servicio mínimo sin notificación (stopWithTask=false): solo existe para enterarse de que Optimo se cierra desde «apps recientes»,
 * caso en el que la actividad no llega a destruirse con aviso, y entonces apaga OptimoTor si fue Optimo quien la encendió.
 */
class VigilanteTor : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (OptimoTorControl.gestionado && Ajustes(this).anonTorAuto) OptimoTorControl.detener(this)
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    companion object {
        fun arrancar(ctx: Context) {
            try {
                ctx.startService(Intent(ctx, VigilanteTor::class.java))
            } catch (e: Exception) { }
        }
    }
}
