package com.optimo.navegador

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper

/**
 * OptimoTor (la app de Tor hecha para Optimo, com.optimo.tor) desde Optimo: arrancarla, pararla, pedir una identidad nueva y conocer su estado.
 *
 * Seguridad: todo va protegido con el permiso [PERMISO], de tipo «firma»: solo funciona si ambas apps están firmadas con la misma clave.
 *  · Iniciar: actividad invisible de OptimoTor ([iniciar]); Android deja abrirla desde una app visible, y ella arranca su servicio.
 *  · Parar / identidad / estado: broadcast explícito a su paquete, que aún funciona cuando Optimo se está cerrando.
 *  · Estado: OptimoTor avisa por broadcast a Optimo ([receptor]); con eso Optimo sabe cuándo Tor está listo y por qué puertos.
 */
object OptimoTorControl {
    const val PAQUETE = "com.optimo.tor"
    const val PERMISO = "com.optimo.tor.permission.CONTROL"
    private const val ACCION_INICIAR = "com.optimo.tor.INICIAR"
    private const val ACCION_DETENER = "com.optimo.tor.DETENER"
    private const val ACCION_IDENTIDAD = "com.optimo.tor.IDENTIDAD"
    private const val ACCION_ESTADO = "com.optimo.tor.ESTADO"
    private const val ACCION_EVENTO = "com.optimo.tor.EVENTO"

    const val DESCONOCIDO = "DESCONOCIDO"
    const val APAGADO = "APAGADO"
    const val INICIANDO = "INICIANDO"
    const val CONECTADO = "CONECTADO"
    const val DETENIENDO = "DETENIENDO"
    const val ERROR = "ERROR"

    /** Último estado conocido de OptimoTor (DESCONOCIDO hasta que avise o se le pregunte). */
    @Volatile var estado: String = DESCONOCIDO
    @Volatile var socks: Int = 0
    @Volatile var http: Int = 0
    @Volatile var ip: String = ""
    @Volatile var pais: String = ""

    /** Optimo ha encendido OptimoTor en esta sesión: es quien lo apaga al dejar de usar Tor o al cerrarse. */
    @Volatile var gestionado: Boolean = false

    /** Aviso para MainActivity (hilo principal) cuando cambia el estado; recibe el estado anterior. */
    @Volatile var alCambiar: ((String) -> Unit)? = null

    /** Aviso para el panel de Anonimato, que se repinta mientras está abierto. */
    @Volatile var alCambiarPanel: (() -> Unit)? = null

    private val principal = Handler(Looper.getMainLooper())
    private var registrado = false

    /** Si OptimoTor no avisa en este tiempo tras pedirle arrancar, se deja de esperar (las páginas fallarán cerradas, no por la IP real). */
    private const val ESPERA_MAXIMA_MS = 90000L

    private val tiempoAgotado = Runnable {
        if (Anonimato.torEnArranque) {
            Anonimato.fijarTorEnArranque(false)
            val anterior = estado
            estado = ERROR
            alCambiar?.invoke(anterior)
            alCambiarPanel?.invoke()
        }
    }

    fun instalado(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PAQUETE, 0)
        true
    } catch (e: Exception) {
        false
    }

    /** ¿Tiene Optimo el permiso de control? Solo lo concede Android si ambas apps comparten firma (y OptimoTor estaba instalada). */
    fun permitido(ctx: Context): Boolean = ctx.checkSelfPermission(PERMISO) == PackageManager.PERMISSION_GRANTED

    /** Pide a OptimoTor que arranque Tor. Devuelve false si no se pudo ni intentar. */
    fun iniciar(act: Activity): Boolean {
        if (!instalado(act) || !permitido(act)) return false
        try {
            val i = Intent(ACCION_INICIAR)
                .setComponent(ComponentName(PAQUETE, "$PAQUETE.ControlActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            act.startActivity(i)
        } catch (e: Exception) {
            return false
        }
        gestionado = true
        if (estado != CONECTADO) {
            Anonimato.fijarTorEnArranque(true)
            principal.removeCallbacks(tiempoAgotado)
            principal.postDelayed(tiempoAgotado, ESPERA_MAXIMA_MS)
        }
        VigilanteTor.arrancar(act)
        return true
    }

    /** Pide a OptimoTor que pare Tor (no hace nada si ya está parada). */
    fun detener(ctx: Context) {
        gestionado = false
        Anonimato.fijarTorEnArranque(false)
        principal.removeCallbacks(tiempoAgotado)
        enviar(ctx, ACCION_DETENER)
    }

    fun nuevaIdentidad(ctx: Context) = enviar(ctx, ACCION_IDENTIDAD)

    /** Pregunta el estado; la respuesta llega a [receptor]. */
    fun pedirEstado(ctx: Context) = enviar(ctx, ACCION_ESTADO)

    fun abrir(ctx: Context): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(PAQUETE) ?: return false
        return try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun enviar(ctx: Context, accion: String) {
        try {
            // El permiso en sendBroadcast obliga a que el receptor lo tenga: solo OptimoTor (misma firma) puede recibirlo.
            ctx.sendBroadcast(Intent(accion).setPackage(PAQUETE), PERMISO)
        } catch (e: Exception) { }
    }

    /** Texto corto para las pantallas. */
    fun textoEstado(ctx: Context): String {
        if (!instalado(ctx)) return "no instalado"
        if (!permitido(ctx)) return "sin permiso (reinstala Optimo)"
        return when (estado) {
            CONECTADO -> "conectado" + (if (ip.isNotEmpty()) " · " + ip + (if (pais.isNotEmpty()) " · $pais" else "") else "")
            INICIANDO -> "conectando…"
            DETENIENDO -> "deteniendo…"
            ERROR -> "error: ábrelo para ver el motivo"
            APAGADO -> "apagado"
            else -> "sin datos (toca para consultar)"
        }
    }

    private val receptor = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val nuevo = i.getStringExtra("estado") ?: return
            val anterior = estado
            estado = nuevo
            socks = i.getIntExtra("socks", 0)
            http = i.getIntExtra("http", 0)
            ip = i.getStringExtra("ip") ?: ""
            pais = i.getStringExtra("pais") ?: ""
            if (nuevo != INICIANDO) principal.removeCallbacks(tiempoAgotado)
            // Primero se ajustan los puertos (alCambiar puede reaplicar el proxy) y solo después se sueltan las páginas retenidas.
            alCambiar?.invoke(anterior)
            Anonimato.fijarTorEnArranque(gestionado && nuevo == INICIANDO)
            alCambiarPanel?.invoke()
        }
    }

    fun registrar(ctx: Context) {
        if (registrado) return
        val f = IntentFilter(ACCION_EVENTO)
        try {
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receptor, f, PERMISO, null, Context.RECEIVER_EXPORTED)
            else ctx.registerReceiver(receptor, f, PERMISO, null)
            registrado = true
        } catch (e: Exception) { }
    }

    fun quitar(ctx: Context) {
        if (!registrado) return
        try {
            ctx.unregisterReceiver(receptor)
        } catch (e: Exception) { }
        registrado = false
    }
}
