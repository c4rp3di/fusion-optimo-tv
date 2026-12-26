package com.optimo.navegador

import android.app.DownloadManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

/**
 * Mantiene vivo el descargador de Optimo mientras hay descargas en marcha o esperando red: una notificación por descarga (con
 * progreso, Pausar/Reanudar y Cancelar) agrupadas bajo un resumen, que es la notificación obligatoria del servicio en primer plano.
 * Se para solo cuando no queda nada que hacer.
 */
class ServicioDescargas : Service() {
    private val principal = Handler(Looper.getMainLooper())
    private var vivo = false
    private var bloqueo: PowerManager.WakeLock? = null
    private val muestras = HashMap<Long, Pair<Long, Long>>()
    private val velocidad = HashMap<Long, Long>()
    private val publicadas = HashSet<Int>()

    private val pulso = object : Runnable {
        override fun run() {
            if (!vivo) return
            actualizar()
            if (vivo) principal.postDelayed(this, 800L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotifDescargas.canales(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Si Android lo arrancó sin la app abierta (p. ej. desde una notificación), el descargador se prepara aquí.
        MotorDescargas.iniciar(applicationContext, Ajustes(applicationContext))
        val id = intent?.getLongExtra(EXTRA_ID, 0L) ?: 0L
        when (intent?.action) {
            ACCION_PAUSAR -> MotorDescargas.pausar(id)
            ACCION_REANUDAR -> MotorDescargas.reanudar(id)
            ACCION_CANCELAR -> MotorDescargas.cancelar(id, true)
        }
        val n = resumen(MotorDescargas.activas().size)
        if (Build.VERSION.SDK_INT >= 29) startForeground(NotifDescargas.ID_RESUMEN, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(NotifDescargas.ID_RESUMEN, n)
        if (!vivo) {
            vivo = true
            principal.post(pulso)
        }
        return START_NOT_STICKY
    }

    private fun actualizar() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val lista = MotorDescargas.activas()
        val ahora = SystemClock.elapsedRealtime()
        val vigentes = HashSet<Int>()
        var enCurso = 0
        for (d in lista) {
            if (d.estado == DownloadManager.STATUS_RUNNING) {
                enCurso++
                val previo = muestras[d.id]
                if (previo != null && ahora > previo.second) {
                    val v = (d.actual - previo.first) * 1000L / (ahora - previo.second)
                    if (v >= 0L) velocidad[d.id] = v
                }
                muestras[d.id] = Pair(d.actual, ahora)
            } else {
                velocidad.remove(d.id)
                muestras.remove(d.id)
            }
            val nid = NotifDescargas.idCurso(d.id)
            vigentes.add(nid)
            try { nm.notify(nid, construir(d)) } catch (e: Exception) { }
        }
        for (n in publicadas) if (n !in vigentes) nm.cancel(n)
        publicadas.clear()
        publicadas.addAll(vigentes)
        val trabajo = MotorDescargas.hayTrabajo()
        try { nm.notify(NotifDescargas.ID_RESUMEN, resumen(if (trabajo) enCurso.coerceAtLeast(1) else lista.size)) } catch (e: Exception) { }
        if (trabajo) {
            try {
                val b = bloqueo ?: (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "optimo:descargas").also { it.setReferenceCounted(false); bloqueo = it }
                b.acquire(120000L)
            } catch (e: Exception) { }
        } else {
            // Nada en marcha: lo pausado por el usuario conserva su notificación (con «Reanudar») y el servicio se va.
            vivo = false
            try { bloqueo?.release() } catch (e: Exception) { }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun accion(codigo: Int, accion: String, id: Long): PendingIntent =
        PendingIntent.getService(
            this, codigo, Intent(this, ServicioDescargas::class.java).setAction(accion).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun construir(d: DescargaPropia): Notification {
        val nid = NotifDescargas.idCurso(d.id)
        val pausada = d.estado == DownloadManager.STATUS_PAUSED && d.razon == RazonDescarga.USUARIO
        val corriendo = d.estado == DownloadManager.STATUS_RUNNING
        val avance = if (d.total > 0L) formatoTamano(d.actual) + " de " + formatoTamano(d.total) else formatoTamano(d.actual)
        val v = velocidad[d.id] ?: 0L
        val texto = if (corriendo) avance + (if (v > 0L) " · " + formatoTamano(v) + "/s" else "") else MotivosDescarga.de(d.estado, d.razon) + " · " + avance
        val b = Notification.Builder(this, NotifDescargas.CANAL_CURSO)
            .setSmallIcon(if (pausada) android.R.drawable.ic_media_pause else android.R.drawable.stat_sys_download)
            .setContentTitle(if (d.privada) "Descarga privada" else d.nombre)
            .setContentText(texto)
            .setOngoing(!pausada)
            .setOnlyAlertOnce(true)
            .setGroup(NotifDescargas.GRUPO)
            .addAction(
                if (pausada) android.R.drawable.ic_media_play else android.R.drawable.ic_media_pause,
                if (pausada) "Reanudar" else "Pausar",
                accion(nid * 4 + 1, if (pausada) ACCION_REANUDAR else ACCION_PAUSAR, d.id)
            )
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancelar", accion(nid * 4 + 2, ACCION_CANCELAR, d.id))
        if (d.privada) b.setVisibility(Notification.VISIBILITY_PRIVATE)
        if (corriendo || d.estado == DownloadManager.STATUS_PENDING) {
            if (d.total > 0L) b.setProgress(1000, (d.actual * 1000L / d.total).toInt().coerceIn(0, 1000), false) else b.setProgress(0, 0, true)
        }
        NotifDescargas.abrirOptimo(this)?.let { b.setContentIntent(it) }
        return b.build()
    }

    private fun resumen(n: Int): Notification {
        val b = Notification.Builder(this, NotifDescargas.CANAL_CURSO)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (n <= 1) "Descargando" else "Descargando $n archivos")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setGroup(NotifDescargas.GRUPO)
            .setGroupSummary(true)
        NotifDescargas.abrirOptimo(this)?.let { b.setContentIntent(it) }
        return b.build()
    }

    override fun onDestroy() {
        vivo = false
        principal.removeCallbacks(pulso)
        try { bloqueo?.release() } catch (e: Exception) { }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_ID = "id"
        const val ACCION_PAUSAR = "com.optimo.navegador.DESCARGA_PAUSAR"
        const val ACCION_REANUDAR = "com.optimo.navegador.DESCARGA_REANUDAR"
        const val ACCION_CANCELAR = "com.optimo.navegador.DESCARGA_CANCELAR"

        /** Arranca el servicio (desde la app abierta); si Android no lo permite, las descargas siguen mientras Optimo esté en marcha. */
        fun asegurar(c: Context) {
            try {
                c.startForegroundService(Intent(c, ServicioDescargas::class.java))
            } catch (e: Exception) {
                // Sin servicio: no hay notificación de progreso, pero la descarga sigue.
            }
        }
    }
}
