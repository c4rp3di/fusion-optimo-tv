package com.optimo.navegador

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.os.PowerManager

/**
 * «Mantener activa»: mantiene vivo el proceso mientras Optimo está fuera de pantalla (o con la pantalla bloqueada) y hay pestañas
 * de sitios marcados con esa opción. Es un servicio en primer plano de «uso especial» con CPU y Wi-Fi despiertos.
 *
 * No hace nada con las páginas: los WebView de esas pestañas ya no se ocultan (ver WebViewFondo.mantener). MainActivity lo arranca
 * al salir de la app y lo cierra al volver. El botón «Parar» de la notificación quita la opción en esos sitios ([alParar]).
 * El tiempo máximo se elige en Aspecto (de 5 min a indefinido). No evita que el sitio (p. ej. Colab) desconecte por inactividad en sus servidores, ni que Android cierre la app si se queda sin memoria.
 */
class ServicioPestanasActivas : Service() {

    private var cpu: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val principal = Handler(Looper.getMainLooper())
    private val vencer = Runnable {
        // Se acabó el tiempo elegido: las pestañas vuelven a ocultarse con normalidad.
        alVencer?.invoke()
        parar()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        corriendo = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android exige llamar a startForeground enseguida, también si la orden es parar.
        ponerEnPrimerPlano()
        if (intent?.action == ACCION_PARAR) {
            alParar?.invoke()
            parar()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Optimo se cerró desde recientes: no queda nada que mantener.
        parar()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        principal.removeCallbacks(vencer)
        liberarBloqueos()
        corriendo = false
        super.onDestroy()
    }

    private fun parar() {
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
        }
        stopSelf()
    }

    private fun ponerEnPrimerPlano() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CANAL) == null) {
            val c = NotificationChannel(CANAL, "Pestañas activas en segundo plano", NotificationManager.IMPORTANCE_LOW)
            c.setShowBadge(false)
            nm.createNotificationChannel(c)
        }
        val n = construirNotificacion()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID_NOTIF, n)
        }
        if (cpu == null) {
            tomarBloqueos()
            principal.removeCallbacks(vencer)
            if (limiteMs > 0L) principal.postDelayed(vencer, limiteMs)
        }
    }

    private fun construirNotificacion(): Notification {
        val abrir = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pararPi = PendingIntent.getService(
            this, 1, Intent(this, ServicioPestanasActivas::class.java).setAction(ACCION_PARAR),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val icono = Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel)
        val b = Notification.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(if (cuantas == 1) "1 pestaña activa en segundo plano" else cuantas.toString() + " pestañas activas en segundo plano")
            .setContentText(sitios.joinToString(", ").ifEmpty { "Optimo" })
            .setContentIntent(abrir)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(Notification.Action.Builder(icono, "Parar", pararPi).build())
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return b.build()
    }

    private fun tomarBloqueos() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            val l = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Optimo:pestañasActivas")
            l.setReferenceCounted(false)
            if (limiteMs > 0L) l.acquire(limiteMs + 60_000L) else l.acquire()
            cpu = l
        } catch (e: Exception) {
        }
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            val l = wm.createWifiLock(WifiManager.WIFI_MODE_FULL, "Optimo:pestañasActivas")
            l.setReferenceCounted(false)
            l.acquire()
            wifi = l
        } catch (e: Exception) {
        }
    }

    private fun liberarBloqueos() {
        try {
            if (cpu?.isHeld == true) cpu?.release()
        } catch (e: Exception) {
        }
        try {
            if (wifi?.isHeld == true) wifi?.release()
        } catch (e: Exception) {
        }
        cpu = null
        wifi = null
    }

    companion object {
        const val ACCION_PARAR = "com.optimo.navegador.PARAR_ACTIVAS"
        private const val CANAL = "optimo_pestanas_activas"
        private const val ID_NOTIF = 4403

        /** MainActivity lo rellena: quita «Mantener activa» en los sitios de las pestañas activas. Hilo principal. */
        @Volatile
        var alParar: (() -> Unit)? = null

        /** MainActivity lo rellena: se llama al agotarse el tiempo elegido. Hilo principal. */
        @Volatile
        var alVencer: (() -> Unit)? = null

        @Volatile
        var corriendo: Boolean = false

        /** Tiempo máximo (ms) desde que arranca; 0 = sin límite. */
        @Volatile
        private var limiteMs: Long = 0L

        @Volatile
        private var cuantas: Int = 0

        @Volatile
        private var sitios: List<String> = emptyList()

        /** Arranca el servicio en primer plano. Devuelve false si el sistema no lo permite. */
        fun iniciar(c: Context, hosts: List<String>, pestanas: Int, limite: Long): Boolean {
            limiteMs = limite
            sitios = hosts
            cuantas = pestanas
            return try {
                c.startForegroundService(Intent(c, ServicioPestanasActivas::class.java))
                true
            } catch (e: Exception) {
                false
            }
        }

        fun detener(c: Context) {
            try {
                c.stopService(Intent(c, ServicioPestanasActivas::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
