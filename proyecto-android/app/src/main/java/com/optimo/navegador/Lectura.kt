package com.optimo.navegador

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.JSONObject
import java.util.Locale

/**
 * Modo lectura. El artículo se extrae y se muestra con JavaScript (assets/lectura/lectura.js): una vista aislada (Shadow DOM)
 * encima de la propia página, sin interfaz JavaScript hacia la app. Los controles de la vista avisan con mensajes de consola
 * «optimo-lectura:...» que recoge MainActivity (guardar preferencias, voz, cerrar).
 */
object Lectura {

    private var guion: String? = null

    private fun leerGuion(c: Context): String {
        val texto = try {
            c.assets.open("lectura/lectura.js").bufferedReader().use { it.readText() }.trim()
        } catch (e: Exception) {
            ""
        }
        guion = texto
        return texto
    }

    /** Script de apertura/cierre con las preferencias del usuario. */
    fun guion(c: Context, ajustes: Ajustes, noche: Boolean): String {
        val js: String = guion ?: leerGuion(c)
        if (js.isEmpty()) return "'error'"
        val tema = if (ajustes.lecturaTema.isEmpty()) (if (noche) "oscuro" else "claro") else ajustes.lecturaTema
        val o = JSONObject()
            .put("tam", ajustes.lecturaTam)
            .put("tema", tema)
            .put("fuente", ajustes.lecturaFuente)
            .put("inter", ajustes.lecturaInter)
        return "($js)($o)"
    }

    /** Guarda las preferencias que envía la vista, validándolas (la página podría enviar cualquier cosa). */
    fun guardarPrefs(ajustes: Ajustes, json: String) {
        try {
            val o = JSONObject(json)
            ajustes.lecturaTam = o.optInt("tam", ajustes.lecturaTam)
            val tema = o.optString("tema", "")
            if (tema.isNotEmpty()) ajustes.lecturaTema = tema
            ajustes.lecturaFuente = o.optString("fuente", "serif")
            ajustes.lecturaInter = o.optInt("inter", ajustes.lecturaInter)
        } catch (e: Exception) {
            // Mensaje no válido: se ignora.
        }
    }
}

/**
 * Lectura en voz alta con el motor de síntesis de Android (sin dependencias). El texto llega en bloques (título, párrafos, ítems…):
 * cada bloque se lee como uno o varios trozos y el lector avisa de qué bloque empieza ([alBloque]) y, si el motor lo permite
 * (`onRangeStart`, API 26+), de la palabra que va diciendo ([alPalabra]). Los trozos se encolan de pocos en pocos para poder
 * cambiar de sitio al instante (tocar otra palabra) sin tener cientos de frases pendientes en el motor.
 */
class LectorVoz(private val ctx: Context) {

    private class Trozo(val bloque: Int, val base: Int, val texto: String)

    private class Plan(val trozos: List<Trozo>, val idioma: String)

    private var tts: TextToSpeech? = null
    private var listo = false
    private var pendiente: Plan? = null
    private val principal = Handler(Looper.getMainLooper())

    // Lectura en curso. Solo se toca desde el hilo principal; las respuestas del motor llegan por otro y se pasan con `principal`.
    private var plan: Plan? = null
    private var generacion = 0
    private var siguiente = 0
    private var encolados = 0

    @Volatile
    var hablando = false
        private set

    /** Se llama (en el hilo principal) cuando termina la lectura o falla. */
    var alTerminar: (() -> Unit)? = null

    /** Se llama (en el hilo principal) con el motivo si no se puede hablar. */
    var alFallo: ((String) -> Unit)? = null

    /** Empieza a leerse el bloque (índice). */
    var alBloque: ((Int) -> Unit)? = null

    /** Se está diciendo la palabra [inicio, fin) del texto del bloque (solo si el motor informa de ello). */
    var alPalabra: ((Int, Int, Int) -> Unit)? = null

    /** Velocidad y tono (1.0 = normal). */
    var velocidad: Float = 1f
    var tono: Float = 1f

    // Por dónde va la lectura (bloque y posición en él): sirve para seguir donde se dejó tras una pausa.
    private var bloqueActual = 0
    private var posicionActual = 0

    /** Bloque y posición de la última palabra (o trozo) que el motor empezó a decir. */
    fun punto(): Pair<Int, Int> = Pair(bloqueActual, posicionActual)

    fun leer(texto: String, idioma: String) = leerBloques(listOf(texto), 0, 0, idioma)

    /** Lee desde el bloque [desde], a partir del carácter [posicion] de ese bloque, hasta el final. */
    fun leerBloques(bloques: List<String>, desde: Int, posicion: Int, idioma: String) {
        parar()
        bloqueActual = desde
        posicionActual = posicion
        val max = minOf(TextToSpeech.getMaxSpeechInputLength() - 100, 3000)
        val trozos = ArrayList<Trozo>()
        for (i in desde until bloques.size) {
            for ((pos, t) in trocear(bloques[i], if (i == desde) posicion else 0, max)) trozos.add(Trozo(i, pos, t))
        }
        hablando = true
        if (trozos.isEmpty()) {
            terminar()
            return
        }
        val nuevo = Plan(trozos, idioma)
        if (tts == null) {
            pendiente = nuevo
            tts = TextToSpeech(ctx.applicationContext) { estado ->
                principal.post {
                    listo = estado == TextToSpeech.SUCCESS
                    val pend = pendiente
                    pendiente = null
                    if (listo && pend != null && hablando) {
                        empezar(pend)
                    } else if (!listo) {
                        // Se descarta el motor para que el próximo intento vuelva a crearlo (si no, quedaba muerto).
                        try {
                            tts?.shutdown()
                        } catch (e: Exception) {
                            // Ya cerrado.
                        }
                        tts = null
                        fallar("No se pudo iniciar la voz. Comprueba en «ajustes de voz de Android» que hay un motor de síntesis instalado")
                    }
                }
            }
        } else if (listo) {
            empezar(nuevo)
        } else {
            pendiente = nuevo
        }
    }

    private fun empezar(p: Plan) {
        val t = tts ?: return
        try {
            val loc = if (p.idioma.isNotBlank()) Locale.forLanguageTag(p.idioma) else Locale.getDefault()
            t.setLanguage(if (t.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE) loc else Locale.getDefault())
        } catch (e: Exception) {
            // Se queda con el idioma por defecto.
        }
        try {
            t.setSpeechRate(velocidad)
            t.setPitch(tono)
        } catch (e: Exception) {
            // Se queda con los valores por defecto.
        }
        plan = p
        siguiente = 0
        encolados = 0
        val g = ++generacion
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                val n = numero(utteranceId, g) ?: return
                principal.post {
                    val tz = if (g == generacion) plan?.trozos?.getOrNull(n) else null
                    if (tz != null) {
                        bloqueActual = tz.bloque
                        posicionActual = tz.base
                        alBloque?.invoke(tz.bloque)
                    }
                }
            }

            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {
                val n = numero(utteranceId, g) ?: return
                principal.post {
                    val tz = if (g == generacion) plan?.trozos?.getOrNull(n) else null
                    if (tz != null) {
                        bloqueActual = tz.bloque
                        posicionActual = tz.base + start
                        alPalabra?.invoke(tz.bloque, tz.base + start, tz.base + end)
                    }
                }
            }

            override fun onDone(utteranceId: String?) {
                val n = numero(utteranceId, g) ?: return
                principal.post { if (g == generacion) trozoTerminado(n) }
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(utteranceId: String?) {
                onError(utteranceId, -1)
            }

            /** Un fallo del motor (voz sin descargar, voz que pide internet…) no acaba en silencio: se dice el motivo. */
            override fun onError(utteranceId: String?, errorCode: Int) {
                if (numero(utteranceId, g) == null) return
                principal.post {
                    if (g == generacion && hablando) {
                        fallar(
                            when (errorCode) {
                                -9 -> "Falta descargar los datos de la voz: instálalos en «Voz e idioma» de Ajustes de Android" // ERROR_NOT_INSTALLED_YET
                                -6, -7 -> "La voz elegida necesita conexión a internet" // ERROR_NETWORK, ERROR_NETWORK_TIMEOUT
                                else -> "La voz falló (código " + errorCode + "). Prueba otro motor en «Voz e idioma» de Ajustes de Android"
                            }
                        )
                    }
                }
            }
        })
        encolar()
    }

    /** Identificador «generación:número»: las respuestas de una lectura anterior (ya parada) se ignoran. */
    private fun numero(id: String?, generacionEsperada: Int): Int? {
        val partes = id?.split(':') ?: return null
        if (partes.size != 2 || partes[0].toIntOrNull() != generacionEsperada) return null
        return partes[1].toIntOrNull()
    }

    private fun encolar() {
        val t = tts ?: return
        val p = plan ?: return
        while (hablando && siguiente < p.trozos.size && encolados < POR_DELANTE) {
            val n = siguiente
            val r = t.speak(p.trozos[n].texto, TextToSpeech.QUEUE_ADD, null, generacion.toString() + ":" + n)
            if (r != TextToSpeech.SUCCESS) {
                fallar("La voz no pudo leer el texto. Revisa el motor de voz en los ajustes de Android")
                return
            }
            siguiente++
            encolados++
        }
    }

    private fun trozoTerminado(n: Int) {
        val p = plan ?: return
        if (encolados > 0) encolados--
        if (n >= p.trozos.size - 1) terminar() else encolar()
    }

    private fun fallar(motivo: String) {
        parar()
        principal.post {
            alFallo?.invoke(motivo)
            alTerminar?.invoke()
        }
    }

    private fun terminar() {
        if (!hablando) return
        hablando = false
        plan = null
        principal.post { alTerminar?.invoke() }
    }

    fun parar() {
        hablando = false
        pendiente = null
        plan = null
        generacion++
        try {
            tts?.stop()
        } catch (e: Exception) {
            // Nada que parar.
        }
    }

    fun cerrar() {
        parar()
        try {
            tts?.shutdown()
        } catch (e: Exception) {
            // Ya cerrado.
        }
        tts = null
        listo = false
    }

    companion object {
        /** Trozos que se mantienen encolados en el motor. */
        private const val POR_DELANTE = 6

        /**
         * Trozos de [texto] a partir de la posición [desde], de como mucho [max] caracteres, cortando por frase o, si no hay,
         * por espacio. Cada uno lleva su posición en [texto] (para saber dónde cae la palabra que dice el motor).
         */
        fun trocear(texto: String, desde: Int, max: Int): List<Pair<Int, String>> {
            val res = ArrayList<Pair<Int, String>>()
            var pos = desde.coerceIn(0, texto.length)
            while (pos < texto.length) {
                while (pos < texto.length && texto[pos].isWhitespace()) pos++
                if (pos >= texto.length) break
                var fin = minOf(texto.length, pos + max)
                if (fin < texto.length) {
                    var corte = -1
                    var k = fin - 1
                    while (k > pos) { // la última frase completa que quepa
                        val c = texto[k - 1]
                        if (texto[k].isWhitespace() && (c == '.' || c == '!' || c == '?' || c == '…')) {
                            corte = k
                            break
                        }
                        k--
                    }
                    if (corte < 0) { // sin final de frase: el último espacio
                        k = fin - 1
                        while (k > pos && !texto[k].isWhitespace()) k--
                        if (k > pos) corte = k
                    }
                    if (corte > pos) fin = corte
                }
                val t = texto.substring(pos, fin).trimEnd()
                if (t.isNotEmpty()) res.add(Pair(pos, t))
                pos = fin
            }
            return res
        }
    }
}
