package com.optimo.navegador

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/**
 * «Toque automático»: reglas por sitio del tipo «cuando aparezca un elemento con este texto (o este selector), tócalo».
 *
 * Es un toque de verdad. Algunas webs solo aceptan clics de un dedo (isTrusted) y descartan los que fabrica un script, así que la
 * app busca el elemento con evaluateJavascript (solo lectura: la página no ve la regla ni puede provocar el toque) y manda un
 * MotionEvent al WebView en esas coordenadas. Mientras la app está en primer plano y la pestaña activa tiene reglas, se entera de
 * que apareció el elemento de dos maneras (Aspecto › Interfaz de Optimo › Toque automático): por el aviso de la propia página
 * ([senal], sin consultas periódicas) y/o preguntando cada cierto tiempo. El aviso solo despierta a la app, que vuelve a buscar el
 * elemento por su cuenta antes de tocar. Sin reglas para el sitio no hace nada. Un toque que no hace desaparecer el elemento se
 * repite hasta 3 veces.
 */
class ToqueAuto(
    private val contexto: Context,
    private val pestana: () -> Pestana?,
    private val avisar: (String) -> Unit,
    private val avisoActivo: () -> Boolean = { true },
    private val periodoMs: () -> Int = { PERIODO.toInt() },
    private val pausado: (String) -> Boolean = { false },
    private val metodo: () -> Int = { METODO_AMBOS },
    /** ¿La página de esta pestaña puede avisar? (si no, con el método «Aviso» se consulta igualmente: nunca se queda sin funcionar). */
    private val canalCompleto: (WebView) -> Boolean = { true }
) {
    private val mano = Handler(Looper.getMainLooper())
    private var activo = false
    private var consultando = false
    private var visto = false
    private var intentos = 0
    private var ultimoToque = 0L
    private var plantillaJs: String? = null
    private var repetir = false
    private var diferida = false
    private var ultimaSenal = 0L

    private val tic = object : Runnable {
        override fun run() {
            if (!activo) return
            val m = metodo()
            val w = pestana()?.web
            if (m != METODO_AVISO || (w != null && !canalCompleto(w))) {
                try {
                    consultar()
                } catch (e: Exception) {
                    consultando = false
                }
            }
            mano.postDelayed(this, if (m == METODO_AMBOS || m == METODO_AVISO) PERIODO else periodoMs().toLong())
        }
    }

    fun iniciar() {
        if (activo) return
        activo = true
        mano.postDelayed(tic, periodoMs().toLong())
    }

    /**
     * La página de [w] avisó de que algo cambió. Se ignora si no es la pestaña actual o si el método es solo consulta; no más de una
     * búsqueda cada 120 ms (una web que envíe muchos avisos no puede saturar el móvil) y, si había una en curso, se repite al acabar.
     */
    fun senal(w: WebView) {
        if (!activo || metodo() == METODO_CONSULTA) return
        if (pestana()?.web !== w) return
        if (consultando) {
            repetir = true
            return
        }
        val ahora = SystemClock.uptimeMillis()
        val falta = MIN_ENTRE_SENALES - (ahora - ultimaSenal)
        if (falta <= 0L) {
            ultimaSenal = ahora
            buscar()
        } else if (!diferida) {
            diferida = true
            mano.postDelayed({
                diferida = false
                ultimaSenal = SystemClock.uptimeMillis()
                if (activo) buscar()
            }, falta)
        }
    }

    /** Busca ya (al cambiar de pestaña o volver a la app: el elemento puede estar desde antes, sin ningún cambio que avise). */
    fun revisarYa() {
        if (activo) buscar()
    }

    private fun buscar() {
        try {
            consultar()
        } catch (e: Exception) {
            consultando = false
        }
    }

    fun parar() {
        activo = false
        mano.removeCallbacks(tic)
        consultando = false
    }

    private fun plantilla(): String {
        plantillaJs?.let { return it }
        val t = try {
            contexto.assets.open("anuncios/toque_auto.js").bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            ""
        }
        plantillaJs = t
        return t
    }

    private fun consultar() {
        if (consultando || !ReglasUsuario.hayToques()) return
        val p = pestana() ?: return
        val w = p.web ?: return
        if (p.inicio || !w.isShown) return
        val host = (try { Uri.parse(w.url ?: p.url).host } catch (e: Exception) { null } ?: "").lowercase()
        if (host.isEmpty()) return
        // «Ver sin protección» / bloqueo pausado en el sitio: tampoco se toca nada solo.
        val reglas = if (pausado(w.url ?: p.url)) emptyList() else ReglasUsuario.toquesPara(host)
        if (reglas.isEmpty()) {
            visto = false
            return
        }
        val plant = plantilla()
        if (plant.isEmpty()) return
        val arr = JSONArray()
        for (r in reglas) arr.put(JSONObject().put("t", r.texto).put("s", r.selector))
        consultando = true
        w.evaluateJavascript(plant.replace("__REGLAS__", arr.toString())) { crudo ->
            consultando = false
            if (!activo) return@evaluateJavascript
            if (repetir) {
                // Llegó un aviso mientras se buscaba: el resultado puede estar desfasado, se busca otra vez.
                repetir = false
                mano.post { if (activo) buscar() }
                return@evaluateJavascript
            }
            val texto = try { JSONTokener(crudo ?: "null").nextValue() as? String } catch (e: Exception) { null }
            val o = if (texto.isNullOrEmpty()) null else try { JSONObject(texto) } catch (e: Exception) { null }
            alResultado(w, o)
        }
    }

    private fun alResultado(w: WebView, o: JSONObject?) {
        if (o == null) {
            // Ya no está (se cerró, o aún no ha salido): la próxima vez que aparezca se vuelve a tocar.
            visto = false
            intentos = 0
            return
        }
        if (!visto) {
            visto = true
            intentos = 0
        }
        val ahora = SystemClock.uptimeMillis()
        if (intentos >= MAX_INTENTOS || ahora - ultimoToque < ESPERA_TOQUE) return
        // Píxeles de la vista por píxel CSS: la parte visible de la página (ya con el zoom) ocupa todo el WebView.
        val vw = o.optDouble("W", 0.0)
        val vh = o.optDouble("H", 0.0)
        if (vw <= 0.0 || vh <= 0.0 || w.width <= 0 || w.height <= 0) return
        val x = ((o.optDouble("x") - o.optDouble("oL")) * (w.width / vw)).toFloat()
        val y = ((o.optDouble("y") - o.optDouble("oT")) * (w.height / vh)).toFloat()
        if (x < 0f || y < 0f || x > w.width || y > w.height) return
        if (intentos == 0 && avisoActivo()) avisar("Toque automático")
        intentos++
        ultimoToque = ahora
        tocar(w, x, y)
        // Sin consulta periódica nadie vuelve a mirar: se comprueba si el elemento sigue ahí para repetir el toque.
        mano.postDelayed({ if (activo) buscar() }, ESPERA_TOQUE + 100L)
    }

    /** Un toque corto en ([x], [y]) coordenadas de la vista, como un dedo. */
    private fun tocar(w: WebView, x: Float, y: Float) {
        val t0 = SystemClock.uptimeMillis()
        val abajo = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, x, y, 0)
        abajo.source = InputDevice.SOURCE_TOUCHSCREEN
        w.dispatchTouchEvent(abajo)
        abajo.recycle()
        mano.postDelayed({
            val t1 = SystemClock.uptimeMillis()
            val arriba = MotionEvent.obtain(t0, t1, MotionEvent.ACTION_UP, x, y, 0)
            arriba.source = InputDevice.SOURCE_TOUCHSCREEN
            w.dispatchTouchEvent(arriba)
            arriba.recycle()
        }, DURACION_TOQUE)
    }

    companion object {
        const val METODO_AVISO = 0
        const val METODO_CONSULTA = 1
        const val METODO_AMBOS = 2
        private const val MIN_ENTRE_SENALES = 120L
        private const val PERIODO = 1000L
        private const val ESPERA_TOQUE = 1500L
        private const val DURACION_TOQUE = 60L
        private const val MAX_INTENTOS = 3
    }
}
