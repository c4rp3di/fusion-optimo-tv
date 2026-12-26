package com.optimo.navegador

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import kotlin.concurrent.thread

/** Aviso en registros, creación del buzón, espera del código y ajustes. Se usa solo desde el hilo principal. */
class PanelCorreo(
    private val act: Activity,
    private val paleta: () -> Paleta,
    private val web: () -> WebView?,
    private val privada: () -> Boolean
) {
    private val h = Handler(Looper.getMainLooper())
    private val prefs = act.getSharedPreferences("correo_temporal", Context.MODE_PRIVATE)
    private val js by lazy { act.assets.open("correo/detectar_registro.js").bufferedReader().use { it.readText() } }
    private var aviso: View? = null
    private var buzon: Buzon? = null
    private var ultimoTexto = ""
    private var turno = 0
    private val descartados = HashSet<String>()

    private val patron get() = prefs.getString("regex", null) ?: ExtractorCodigo.POR_DEFECTO

    private val vigia = object : Runnable {
        override fun run() {
            val w = web()
            val host = host(w)
            val url = w?.url
            // El aviso pertenece a una dirección concreta: al volver atrás o navegar, desaparece.
            if (aviso != null && aviso?.tag != url) quitarAviso()
            if (w != null && url != null && host != null && prefs.getBoolean("avisar", true) && host !in descartados &&
                host !in prefs.getStringSet("no", emptySet())!!
            ) w.evaluateJavascript(js) {
                // También se quita si el campo deja de estar enfocado o desaparece sin cambiar la dirección.
                if (web() === w && w.url == url) {
                    if (it != "true") quitarAviso() else if (aviso == null) mostrarAviso(host, url)
                }
            } else quitarAviso()
            h.postDelayed(this, 1500)
        }
    }

    fun reanudar() { h.removeCallbacks(vigia); h.post(vigia) }
    fun pausar() { h.removeCallbacks(vigia) }

    private fun host(w: WebView?): String? = w?.url?.takeIf { it.startsWith("http") }?.let { android.net.Uri.parse(it).host }

    private fun quitarAviso() {
        aviso?.let { (it.parent as? ViewGroup)?.removeView(it) }
        aviso = null
    }

    private fun mostrarAviso(host: String, url: String) {
        val caja = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(paleta().campo)
            setPadding(24, 24, 24, 24)
            tag = url
            elevation = 24f
        }
        caja.addView(TextView(act).apply { text = "¿Usar un correo desechable?" })
        val fila = LinearLayout(act)
        fun boton(t: String, f: () -> Unit) = fila.addView(
            Button(act).apply { text = t; setOnClickListener { quitarAviso(); f() } },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        boton(Buzon.DUCK) { crear(Buzon.DUCK) }
        boton(Buzon.GUERRILLA) { crear(Buzon.GUERRILLA) }
        boton("Ahora no") { descartados.add(host) }
        boton("Nunca aquí") { prefs.edit().putStringSet("no", prefs.getStringSet("no", emptySet())!! + host).apply() }
        caja.addView(fila)
        act.findViewById<ViewGroup>(android.R.id.content)
            .addView(caja, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        aviso = caja
    }

    fun crear(proveedor: String) {
        val w = web()
        val host = host(w)
        val oculto = privada()
        if (host != null) descartados.add(host)
        val mio = ++turno
        decir("Creando dirección en $proveedor…")
        thread {
            val r = runCatching { Buzon.crear(proveedor) }
            h.post {
                if (mio != turno || act.isDestroyed) return@post
                val b = r.getOrNull()
                if (b == null) {
                    val otro = if (proveedor == Buzon.DUCK) Buzon.GUERRILLA else Buzon.DUCK
                    DialogoHoja(act, paleta(), oculto).setTitle("$proveedor no responde")
                        .setMessage(r.exceptionOrNull()?.message)
                        .setPositiveButton("Probar $otro") { _, _ -> crear(otro) }
                        .setNegativeButton("Cancelar", null).show()
                    return@post
                }
                buzon = b
                ultimoTexto = ""
                copiar(b.direccion, "Dirección copiada: ${b.direccion}")
                // Solo se rellena si sigue en la misma web y el campo enfocado está vacío.
                if (w != null && host != null && web() === w && host(w) == host) w.evaluateJavascript(
                    "(function(v){var e=document.activeElement;if(!e||e.tagName!=='INPUT'||e.value)return;" +
                        "Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,v);" +
                        "['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})})(${JSONObject.quote(b.direccion)})", null
                )
                if (!oculto && host != null) recordar(host, b)
                esperar(b, mio, System.currentTimeMillis() + 600_000, HashSet())
            }
        }
    }

    private fun esperar(b: Buzon, mio: Int, fin: Long, vistos: HashSet<String>) {
        if (mio != turno || act.isDestroyed) return
        if (System.currentTimeMillis() > fin) return decir("Fin de la espera del correo")
        val p = patron
        thread {
            val nuevo = runCatching {
                b.listar().firstOrNull { it.id !in vistos }?.let { m -> val t = b.leer(m); Triple(m.id, t, ExtractorCodigo.extraer(t, p)) }
            }.getOrNull()
            h.post {
                if (mio != turno || act.isDestroyed) return@post
                if (nuevo != null) {
                    vistos.add(nuevo.first)
                    ultimoTexto = nuevo.second
                    val codigo = nuevo.third
                    if (codigo == null) decir("Ha llegado un correo sin código: ábrelo en Correo temporal")
                    else DialogoHoja(act, paleta(), privada()).setTitle("Código $codigo")
                        .setPositiveButton("Copiar") { _, _ -> copiar(codigo, "Código copiado") }
                        .setNegativeButton("Cerrar", null).show()
                }
                h.postDelayed({ esperar(b, mio, fin, vistos) }, 5000)
            }
        }
    }

    /** Entrada del menú. */
    fun abrir() {
        val activo = prefs.getBoolean("avisar", true)
        val opciones = arrayOf<CharSequence>(
            "Nueva dirección DuckMail", "Nueva dirección Guerrilla", "Ver último correo" + (buzon?.let { " (${it.direccion})" } ?: ""),
            "Editar regex del código", if (activo) "Desactivar aviso en registros" else "Activar aviso en registros"
        )
        DialogoHoja(act, paleta(), privada()).setTitle("Correo temporal").setItems(opciones) { _, i ->
            when (i) {
                0 -> crear(Buzon.DUCK)
                1 -> crear(Buzon.GUERRILLA)
                2 -> DialogoHoja(act, paleta(), privada()).setTitle("Último correo")
                    .setMessage(ultimoTexto.ifEmpty { "Aún no ha llegado nada" }.take(5000)).setPositiveButton("Cerrar", null).show()
                3 -> editarRegex()
                4 -> { prefs.edit().putBoolean("avisar", !activo).apply(); quitarAviso() }
            }
        }.show()
    }

    private fun editarRegex() {
        val campo = EditText(act).apply { setText(patron) }
        DialogoHoja(act, paleta(), privada()).setTitle("Regex del código").setMessage("Se usa el grupo 1 si existe.").setView(campo)
            .setPositiveButton("Guardar") { _, _ ->
                val nuevo = campo.text.toString()
                if (nuevo.isBlank()) prefs.edit().remove("regex").apply()
                else if (runCatching { Regex(nuevo) }.isFailure) decir("Regex no válido: no se ha guardado")
                else {
                    prefs.edit().putString("regex", nuevo).apply()
                    if (ultimoTexto.isNotEmpty()) decir("En el último correo: " + (ExtractorCodigo.extraer(ultimoTexto, nuevo) ?: "sin coincidencia"))
                }
            }
            .setNegativeButton("Cancelar", null).show()
    }

    /** Dirección usada en cada sitio, cifrada. Nunca en pestaña privada. */
    private fun recordar(host: String, b: Buzon) {
        val f = File(act.filesDir, "correo_sitios")
        val previo = AlmacenSeguro.leerTexto(f)
        if (previo == null && f.exists()) return
        val o = runCatching { JSONObject(previo ?: "{}") }.getOrDefault(JSONObject())
        AlmacenSeguro.escribirTexto(f, o.put(host, b.json()).toString())
    }

    private fun copiar(texto: String, mensaje: String) {
        (act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Optimo", texto))
        decir(mensaje)
    }

    private fun decir(t: String) = Toast.makeText(act, t, Toast.LENGTH_LONG).show()
}
