package com.optimo.navegador

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

class GanchosScripts(
    /** Clave del sitio abierto (vacía si no es http/https). */
    val sitio: () -> String,
    val propios: () -> List<ReglaJs>,
    /** Pausa o reactiva uno de tus scripts (guarda y reinstala). */
    val activar: (ReglaJs, Boolean) -> Unit,
    /** Abre la lista de scripts del sitio (crear, editar, probar, borrar, importar). */
    val gestionar: () -> Unit,
    /** Evalúa JavaScript en la página abierta y entrega el texto devuelto. */
    val evaluar: (String, (String?) -> Unit) -> Unit,
    val reglaDe: (String) -> ReglaUrl?,
    /** Abre el diálogo de «Bloquear esta URL en este sitio». */
    val bloquear: (String) -> Unit,
    val quitarRegla: (ReglaUrl) -> Unit,
    val copiar: (String) -> Unit,
    val avisar: (String) -> Unit,
    /** Guarda el archivo en Descargas con el gestor del sistema (para los scripts demasiado grandes para verlos aquí). */
    val descargar: (String) -> Unit,
    val agenteUsuario: () -> String?,
    /** Recarga la página una vez sin ejecutar tus scripts (para saber si son ellos los que la rompen). */
    val recargarSinScripts: () -> Unit = {}
)

/** Un script de la página: [url] vacía si va escrito en la propia página (entonces [tam] son sus caracteres). */
class ScriptPagina(val indice: Int, val url: String, val tam: Long, val tipo: String, val asinc: Boolean, val diferido: Boolean, val modulo: Boolean, val dinamico: Boolean)

/**
 * Pestaña «Script» de las herramientas de desarrollo: arriba tus scripts del sitio (pausar, abrir el editor) y debajo los scripts que
 * carga la página, con su dominio y un botón para bloquear los de archivo. Solo lee: la lista sale de document.scripts y de los
 * recursos que la página ya cargó; no descarga nada.
 */
/** Estado de un script propio en la página: [s] espera/ok/error/omitido, [c] veces, [e] mensaje, [menu] comandos de GM_registerMenuCommand. */
class EstadoScript(val s: String, val c: Int, val e: String, val menu: List<String>)

class VistaScripts(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: GanchosScripts
) {
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private var cuerpo: LinearLayout? = null
    private var lista: List<ScriptPagina>? = null
    private var urlPagina = ""
    private var cargando = false
    private var firmaPropios = ""
    /** Estado de cada script tuyo en la página abierta, por clave («__optimoJs_hash»): s = espera/ok/error/omitido, c = veces, e = mensaje. */
    private var estados: Map<String, EstadoScript>? = null

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    private fun fondo(color: Int, radio: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = radio.toFloat()
        return d
    }

    private fun texto(t: CharSequence, sp: Float, color: Int, negrita: Boolean = false, mono: Boolean = false): TextView {
        val v = TextView(act)
        v.text = t
        v.textSize = sp
        v.setTextColor(color)
        if (mono) v.typeface = Typeface.MONOSPACE
        if (negrita) v.setTypeface(v.typeface, Typeface.BOLD)
        return v
    }

    private fun chip(t: String, color: Int = paleta.texto, accion: () -> Unit): TextView {
        val v = texto(t, 12f, color)
        v.gravity = Gravity.CENTER
        v.setPadding(dp(12), dp(6), dp(12), dp(6))
        v.background = fondo(paleta.campo, dp(8))
        v.isClickable = true
        v.setOnClickListener { accion() }
        return v
    }

    private fun lpm(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.setMargins(dp(l), dp(t), dp(r), dp(b))
        return p
    }

    fun construir(): View {
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val barra = LinearLayout(act)
        barra.orientation = LinearLayout.HORIZONTAL
        barra.gravity = Gravity.CENTER_VERTICAL
        barra.setBackgroundColor(paleta.barra)
        barra.setPadding(dp(8), dp(4), dp(8), dp(4))
        barra.addView(chip("＋ / Editar mis scripts") { g.gestionar() }, lpm(0, dp(34), 0, 0, 6, 0).also { it.weight = 1f })
        barra.addView(chip("↻ Releer") { cargar() }, lpm(WRAP, dp(34), 0, 0, 0, 0))
        barra.addView(chip("Sin scripts") { g.recargarSinScripts() }, lpm(WRAP, dp(34), 6, 0, 0, 0))
        col.addView(barra, LinearLayout.LayoutParams(MATCH, WRAP))
        val sv = ScrollView(act)
        sv.setBackgroundColor(paleta.fondo)
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(8), dp(8), dp(8), dp(16))
        sv.addView(c, FrameLayout.LayoutParams(MATCH, WRAP))
        col.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
        cuerpo = c
        pintar()
        val raiz = FrameLayout(act)
        raiz.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        val v = LinearLayout(act)
        v.orientation = LinearLayout.VERTICAL
        v.setBackgroundColor(paleta.fondo)
        v.visibility = View.GONE
        v.isClickable = true
        raiz.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        visor = v
        return raiz
    }

    // ---------------------------------------------------------------- visor de código

    private var visor: LinearLayout? = null
    private var visorTitulo = ""
    private var visorUrl = ""
    private var original: String? = null
    private var conFormato: String? = null
    private var verFormato = false
    private var paginas: List<String> = emptyList()
    private var pag = 0
    private var mensajeVisor: String? = null
    private var cargandoVisor = false
    private var grandeBytes = -2L
    private var generacion = 0
    private val formateador by lazy { FormateadorJs(act) }

    /** ¿Está abierto el visor? (el botón Atrás del panel lo cierra antes de salir). */
    fun visorAbierto(): Boolean = visor?.visibility == View.VISIBLE

    fun cerrarVisor() {
        generacion++
        visor?.visibility = View.GONE
        visor?.removeAllViews()
        original = null
        conFormato = null
        paginas = emptyList()
    }

    private fun abrirVisor(s: ScriptPagina) {
        val v = visor ?: return
        generacion++
        val mia = generacion
        visorUrl = s.url
        visorTitulo = if (s.url.isEmpty()) "Script en la página" else DevFormato.nombreUrl(s.url)
        original = null
        conFormato = null
        verFormato = false
        paginas = emptyList()
        pag = 0
        mensajeVisor = null
        grandeBytes = -2L
        cargandoVisor = true
        v.visibility = View.VISIBLE
        pintarVisor()
        if (s.url.isEmpty()) {
            if (s.indice < 0) {
                cargandoVisor = false
                mensajeVisor = "No se encuentra este script en la página."
                pintarVisor()
                return
            }
            if (s.tam > CodigoScript.MAX_VER) {
                cargandoVisor = false
                grandeBytes = s.tam
                pintarVisor()
                return
            }
            g.evaluar("(function(){var s=document.scripts[" + s.indice + "];return s?s.text:null})()") lector@{ t ->
                if (mia != generacion) return@lector
                cargandoVisor = false
                if (t == null) mensajeVisor = "La página ya no tiene este script." else ponerTexto(t)
                pintarVisor()
            }
            return
        }
        val hostPagina = RedSegura.hostDe(urlPagina)
        val ua = g.agenteUsuario()
        Thread {
            val r = CodigoScript.bajar(s.url, hostPagina, ua)
            act.runOnUiThread {
                if (mia != generacion) return@runOnUiThread
                cargandoVisor = false
                when (r) {
                    is CodigoScript.Resultado.Texto -> ponerTexto(r.texto)
                    is CodigoScript.Resultado.Grande -> grandeBytes = r.bytes
                    is CodigoScript.Resultado.Error -> mensajeVisor = "No se pudo leer: " + r.motivo
                }
                pintarVisor()
            }
        }.start()
    }

    private fun ponerTexto(t: String) {
        original = t
        conFormato = null
        verFormato = false
        pag = 0
        paginas = CodigoScript.paginar(t)
    }

    private fun textoActual(): String? = if (verFormato) conFormato else original

    private fun alternarFormato() {
        val o = original ?: return
        if (verFormato) {
            verFormato = false
            paginas = CodigoScript.paginar(o)
            pag = 0
            pintarVisor()
            return
        }
        val ya = conFormato
        if (ya != null) {
            verFormato = true
            paginas = CodigoScript.paginar(ya)
            pag = 0
            pintarVisor()
            return
        }
        if (o.length > CodigoScript.MAX_FORMATO) {
            g.avisar("Pesa " + CodigoScript.tam(o.length.toLong()) + ": dar formato solo funciona hasta " + CodigoScript.tam(CodigoScript.MAX_FORMATO.toLong()))
            return
        }
        val mia = generacion
        mensajeVisor = "Dando formato…"
        pintarVisor()
        formateador.formatear(o) { r ->
            if (mia != generacion) return@formatear
            mensajeVisor = null
            if (r == null) {
                g.avisar("No se pudo dar formato a este código")
            } else {
                conFormato = r
                verFormato = true
                paginas = CodigoScript.paginar(r)
                pag = 0
            }
            pintarVisor()
        }
    }

    private fun copiarVisor() {
        val t = textoActual() ?: return
        if (t.length <= CodigoScript.MAX_COPIAR) {
            g.copiar(t)
            g.avisar("Código copiado (" + CodigoScript.tam(t.length.toLong()) + ")")
        } else {
            g.copiar(paginas.getOrNull(pag) ?: "")
            g.avisar("Pesa " + CodigoScript.tam(t.length.toLong()) + ": el portapapeles no admite tanto. Copié solo la parte que ves; para todo, usa «Descargar».")
        }
    }

    private fun pintarVisor() {
        val v = visor ?: return
        if (v.visibility != View.VISIBLE) return
        v.removeAllViews()
        val cab = LinearLayout(act)
        cab.orientation = LinearLayout.HORIZONTAL
        cab.gravity = Gravity.CENTER_VERTICAL
        cab.setBackgroundColor(paleta.barra)
        cab.setPadding(dp(4), dp(3), dp(4), dp(3))
        cab.addView(chip("←") { cerrarVisor() }, lpm(dp(44), dp(34), 0, 0, 6, 0))
        val tt = texto(visorTitulo, 13f, paleta.acento, true, true)
        tt.maxLines = 1
        tt.ellipsize = TextUtils.TruncateAt.END
        cab.addView(tt, LinearLayout.LayoutParams(0, WRAP, 1f))
        v.addView(cab, LinearLayout.LayoutParams(MATCH, WRAP))

        val t = textoActual()
        val acciones = LinearLayout(act)
        acciones.orientation = LinearLayout.HORIZONTAL
        acciones.setPadding(dp(4), dp(4), dp(4), dp(4))
        if (t != null) {
            acciones.addView(chip("Copiar") { copiarVisor() }, lpm(0, dp(34), 0, 0, 6, 0).also { it.weight = 1f })
            acciones.addView(chip(if (verFormato) "Ver original" else "Dar formato") { alternarFormato() }, lpm(0, dp(34), 0, 0, 6, 0).also { it.weight = 1.3f })
        }
        if (visorUrl.isNotEmpty()) {
            acciones.addView(chip("URL") { g.copiar(visorUrl); g.avisar("URL copiada") }, lpm(0, dp(34), 0, 0, 6, 0).also { it.weight = 0.8f })
            acciones.addView(chip("Descargar") { g.descargar(visorUrl) }, lpm(0, dp(34), 0, 0, 0, 0).also { it.weight = 1.2f })
        }
        if (acciones.childCount > 0) v.addView(acciones, LinearLayout.LayoutParams(MATCH, WRAP))

        if (cargandoVisor) {
            v.addView(texto("Leyendo el código…", 12f, paleta.tenue), lpm(MATCH, WRAP, 10, 10, 10, 0))
            return
        }
        if (grandeBytes != -2L) {
            val aviso = (if (grandeBytes >= 0) "Este script pesa " + CodigoScript.tam(grandeBytes) else "Este script pesa más de " + CodigoScript.tam(CodigoScript.MAX_VER.toLong())) +
                ". Para no cargar Optimo no se muestra aquí." +
                (if (visorUrl.isNotEmpty()) " Con «Descargar» se guarda en tu dispositivo (carpeta Descargas) y lo abres con la app que prefieras." else " Es parte de la página: guarda la página para tenerlo.")
            v.addView(texto(aviso, 13f, paleta.advertencia), lpm(MATCH, WRAP, 12, 12, 12, 0))
            return
        }
        val m = mensajeVisor
        if (m != null) {
            v.addView(texto(m, 12f, paleta.tenue), lpm(MATCH, WRAP, 10, 10, 10, 0))
            if (t == null) return
        }
        if (t == null) return
        val info = CodigoScript.tam(t.length.toLong()) + " · " + t.count { it == '\n' } + " líneas" + (if (verFormato) " · con formato" else "") +
            (if (t.length > CodigoScript.MAX_COPIAR) " · «Copiar» copia solo esta parte" else "")
        v.addView(texto(info, 11f, paleta.tenue), lpm(MATCH, WRAP, 10, 4, 10, 2))
        if (paginas.size > 1) {
            val nav = LinearLayout(act)
            nav.orientation = LinearLayout.HORIZONTAL
            nav.gravity = Gravity.CENTER_VERTICAL
            nav.setPadding(dp(4), dp(2), dp(4), dp(2))
            nav.addView(chip("◀") { if (pag > 0) { pag--; pintarVisor() } }, lpm(dp(48), dp(32), 0, 0, 6, 0))
            val lbl = texto("Parte " + (pag + 1) + " de " + paginas.size, 12f, paleta.texto)
            lbl.gravity = Gravity.CENTER
            nav.addView(lbl, LinearLayout.LayoutParams(0, WRAP, 1f))
            nav.addView(chip("▶") { if (pag < paginas.size - 1) { pag++; pintarVisor() } }, lpm(dp(48), dp(32), 6, 0, 0, 0))
            v.addView(nav, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val sv = ScrollView(act)
        val codigo = texto(paginas.getOrNull(pag) ?: "", 11f, paleta.texto, false, true)
        codigo.setTextIsSelectable(true)
        codigo.setPadding(dp(8), dp(4), dp(8), dp(16))
        sv.addView(codigo, FrameLayout.LayoutParams(MATCH, WRAP))
        v.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
    }

    /** Olvida la lista de la página anterior (al cambiar de página o de pestaña del navegador). */
    fun olvidar() {
        lista = null
        cargando = false
        cerrarVisor()
    }

    /** Vuelve a pintar solo si cambiaron tus scripts (por ejemplo tras cerrar el editor). */
    fun refrescarPropios() {
        if (cuerpo == null) return
        if (firmaDePropios() != firmaPropios) pintar()
    }

    private fun firmaDePropios(): String = g.sitio() + "|" + g.propios().joinToString(";") { it.titulo + (if (it.activa) "+" else "-") + it.js.length }

    private fun leerEstados() {
        g.evaluar(EXPR_ESTADOS) { s ->
            val o = DevFormato.objeto(s)
            val m = HashMap<String, EstadoScript>()
            if (o != null) {
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val x = o.optJSONObject(k) ?: continue
                    val nombres = ArrayList<String>()
                    val ja = x.optJSONArray("m")
                    if (ja != null) for (i in 0 until minOf(ja.length(), 20)) nombres.add(ja.optString(i))
                    m[k] = EstadoScript(x.optString("s"), x.optInt("c"), x.optString("e"), nombres)
                }
            }
            estados = m
            pintar()
        }
    }

    private fun claveEstado(r: ReglaJs) = "__optimoJs_" + r.js.hashCode()

    /** Lanza el comando de menú [i] del script (GM_registerMenuCommand): la app se lo pide a la página, nada viaja en sentido contrario. */
    private fun lanzarComando(r: ReglaJs, i: Int) {
        g.evaluar("(function(){try{var H=window[Symbol.for('optimo.scripts')];var e=H['" + claveEstado(r) + "'];if(e&&e.f&&e.f[" + i + "])e.f[" + i + "]();}catch(x){}})()") { }
        g.avisar("Comando lanzado")
    }

    /** Qué dice la página de un script tuyo, con palabras. */
    private fun estadoTexto(r: ReglaJs): Pair<String, Int> {
        val m = estados ?: return Pair("", paleta.tenue)
        val e = m[claveEstado(r)]
        if (!r.activa) return Pair("", paleta.tenue)
        return when (e?.s) {
            null -> Pair("No se cargó en esta página (recarga o mira si el sitio coincide)", paleta.tenue)
            "ok" -> Pair("✓ Se ejecutó en esta página", paleta.acento)
            "error" -> Pair("⚠ Error: " + (e?.e ?: ""), 0xFFE57373.toInt())
            "omitido" -> Pair("Omitido en esta carga («Sin scripts»)", paleta.tenue)
            else -> Pair("No encaja con esta página (@match/@exclude)", paleta.tenue)
        }
    }

    fun cargar() {
        leerEstados()
        pintar()
        if (cargando) return
        cargando = true
        g.evaluar(EXPR) { s ->
            cargando = false
            val o = DevFormato.objeto(s)
            if (o == null) {
                lista = null
            } else {
                urlPagina = o.optString("u")
                val arr = o.optJSONArray("l")
                val res = ArrayList<ScriptPagina>()
                if (arr != null) for (i in 0 until minOf(arr.length(), 400)) {
                    val x = arr.optJSONObject(i) ?: continue
                    res.add(ScriptPagina(x.optInt("i", -1), x.optString("u"), x.optLong("n"), x.optString("t"), x.optInt("a") == 1, x.optInt("d") == 1, x.optInt("m") == 1, x.optInt("x") == 1))
                }
                lista = res
            }
            pintar()
        }
    }

    private fun seccion(c: LinearLayout, titulo: String) {
        val t = texto(titulo, 12f, paleta.acento, true)
        c.addView(t, lpm(MATCH, WRAP, 2, 10, 2, 4))
    }

    private fun pintar() {
        val c = cuerpo ?: return
        c.removeAllViews()
        firmaPropios = firmaDePropios()
        val sitio = g.sitio()

        seccion(c, "TUS SCRIPTS" + if (sitio.isEmpty()) "" else " EN $sitio")
        if (sitio.isEmpty()) {
            c.addView(texto("Solo se guardan scripts en páginas http/https.", 12f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
        } else {
            val propios = g.propios()
            if (propios.isEmpty()) {
                c.addView(texto("Aún no hay ninguno. Usa «＋ / Editar mis scripts» (o 💾 en la consola) para crear uno.", 12f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
            }
            for (r in propios) {
                val fila = LinearLayout(act)
                fila.orientation = LinearLayout.HORIZONTAL
                fila.gravity = Gravity.CENTER_VERTICAL
                fila.background = fondo(paleta.barra, dp(8))
                fila.setPadding(dp(10), dp(6), dp(6), dp(6))
                val tx = LinearLayout(act)
                tx.orientation = LinearLayout.VERTICAL
                val nombre = texto(r.titulo, 13f, if (r.activa) paleta.texto else paleta.tenue, true)
                nombre.maxLines = 1
                nombre.ellipsize = TextUtils.TruncateAt.END
                tx.addView(nombre, LinearLayout.LayoutParams(MATCH, WRAP))
                val cab = Userscripts.cabecera(r.js)
                val detalle = (if (r.host == ReglasUsuario.GLOBAL) "🌍 Global · " else "") + (if (r.activa) "Activo" else "En pausa") + " · " + r.js.length + " caracteres" +
                    (if (cab.hay) " · " + Userscripts.resumenPaginas(cab) else "")
                tx.addView(texto(detalle, 11f, paleta.tenue), LinearLayout.LayoutParams(MATCH, WRAP))
                val est = estadoTexto(r)
                if (est.first.isNotEmpty()) tx.addView(texto(est.first, 11f, est.second), LinearLayout.LayoutParams(MATCH, WRAP))
                val cmds = estados?.get(claveEstado(r))?.menu ?: emptyList()
                if (r.activa && cmds.any { it.isNotEmpty() }) {
                    val fc = LinearLayout(act)
                    fc.orientation = LinearLayout.HORIZONTAL
                    for ((i, n) in cmds.withIndex()) {
                        if (n.isEmpty()) continue
                        fc.addView(chip("▶ " + n, paleta.acento) { lanzarComando(r, i) }, lpm(WRAP, dp(32), 0, 4, 6, 0))
                    }
                    val hs = android.widget.HorizontalScrollView(act)
                    hs.isHorizontalScrollBarEnabled = false
                    hs.addView(fc)
                    tx.addView(hs, LinearLayout.LayoutParams(MATCH, WRAP))
                }
                tx.isClickable = true
                tx.setOnClickListener { g.gestionar() }
                fila.addView(tx, LinearLayout.LayoutParams(0, WRAP, 1f))
                fila.addView(chip(if (r.activa) "Pausar" else "Activar") {
                    g.activar(r, !r.activa)
                    pintar()
                }, lpm(WRAP, dp(34), 6, 0, 0, 0))
                c.addView(fila, lpm(MATCH, WRAP, 0, 0, 0, 5))
            }
        }

        seccion(c, "SCRIPTS QUE CARGA LA PÁGINA")
        val ls = lista
        if (ls == null) {
            if (cargando) c.addView(texto("Leyendo la página…", 12f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
            else c.addView(chip("Leer los scripts de esta página") { cargar() }, lpm(WRAP, dp(36), 4, 2, 4, 4))
            return
        }
        val host = hostDe(urlPagina)
        val externos = ls.filter { it.url.isNotEmpty() }
        val enLinea = ls.filter { it.url.isEmpty() }
        val ajenos = externos.count { !esPropio(hostDe(it.url), host) }
        c.addView(
            texto(externos.size.toString() + " de archivo (" + ajenos + " de otros dominios) · " + enLinea.size + " escritos en la propia página", 11f, paleta.tenue),
            lpm(MATCH, WRAP, 4, 0, 4, 6)
        )
        for (s in externos.sortedBy { if (esPropio(hostDe(it.url), host)) 1 else 0 }) filaArchivo(c, s, host)
        if (enLinea.isNotEmpty()) {
            seccion(c, "ESCRITOS EN LA PROPIA PÁGINA")
            c.addView(texto("Forman parte del HTML: no se pueden bloquear por separado, pero puedes leerlos (toca uno).", 11f, paleta.tenue), lpm(MATCH, WRAP, 4, 0, 4, 4))
            for (s in enLinea) {
                val t = texto("script " + (if (s.tipo.isEmpty()) "" else "(" + s.tipo + ") ") + "· " + s.tam + " caracteres  ›", 12f, paleta.texto, false, true)
                t.background = fondo(paleta.barra, dp(8))
                t.setPadding(dp(10), dp(6), dp(10), dp(6))
                t.isClickable = true
                t.setOnClickListener { abrirVisor(s) }
                c.addView(t, lpm(MATCH, WRAP, 0, 0, 0, 4))
            }
        }
    }

    private fun filaArchivo(c: LinearLayout, s: ScriptPagina, host: String) {
        val h = hostDe(s.url)
        val propio = esPropio(h, host)
        val regla = g.reglaDe(s.url)
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.background = fondo(paleta.barra, dp(8))
        fila.setPadding(dp(10), dp(6), dp(6), dp(6))
        val tx = LinearLayout(act)
        tx.orientation = LinearLayout.VERTICAL
        val nombre = texto(DevFormato.nombreUrl(s.url), 12f, paleta.texto, true, true)
        nombre.maxLines = 1
        nombre.ellipsize = TextUtils.TruncateAt.END
        tx.addView(nombre, LinearLayout.LayoutParams(MATCH, WRAP))
        val marcas = ArrayList<String>()
        marcas.add(if (propio) "del propio sitio" else "de otro dominio")
        if (s.modulo) marcas.add("módulo")
        if (s.asinc) marcas.add("async")
        if (s.diferido) marcas.add("defer")
        if (s.dinamico) marcas.add("añadido por otro script")
        val sub = texto(h + " · " + marcas.joinToString(", "), 11f, if (propio) paleta.tenue else paleta.advertencia)
        sub.maxLines = 2
        sub.ellipsize = TextUtils.TruncateAt.END
        tx.addView(sub, LinearLayout.LayoutParams(MATCH, WRAP))
        if (regla != null) {
            tx.addView(texto("⛔ Regla «Bloquear " + regla.patron + "»" + if (regla.activa) "" else " (en pausa)", 11f, paleta.advertencia), LinearLayout.LayoutParams(MATCH, WRAP))
        }
        tx.isClickable = true
        tx.setOnClickListener { abrirVisor(s) }
        tx.setOnLongClickListener { g.copiar(s.url); g.avisar("URL copiada"); true }
        fila.addView(tx, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (regla != null) {
            fila.addView(chip("Quitar regla") {
                g.quitarRegla(regla)
                pintar()
            }, lpm(WRAP, dp(34), 6, 0, 0, 0))
        } else {
            fila.addView(chip("Bloquear", Color.parseColor("#E53935")) { g.bloquear(s.url) }, lpm(WRAP, dp(34), 6, 0, 0, 0))
        }
        c.addView(fila, lpm(MATCH, WRAP, 0, 0, 0, 5))
    }

    private fun hostDe(url: String): String =
        (try { java.net.URI(url).host } catch (e: Exception) { null } ?: "").lowercase().removePrefix("www.")

    /** «Del propio sitio»: el mismo dominio o un subdominio (y al revés: cdn.sitio.com y sitio.com). */
    private fun esPropio(h: String, pagina: String): Boolean {
        if (h.isEmpty() || pagina.isEmpty()) return true
        return h == pagina || h.endsWith(".$pagina") || pagina.endsWith(".$h")
    }

    companion object {
        /**
         * Lee los scripts de la página: los de document.scripts y los que ya cargó y se quitaron del documento. La lista se arma a mano
         * porque webs con Prototype.js hacen que JSON.stringify de una lista devuelva un texto (ver probar_agente_prototype.py).
         */
        /** Lee lo que dejaron los scripts propios en la página; cada valor se serializa por separado (Prototype.js). */
        const val EXPR_ESTADOS = "(function(){try{var H=window[Symbol.for('optimo.scripts')];if(!H)return '{}';var S=JSON.stringify,o=[],n=0;" +
            "for(var k in H){if(++n>60)break;var e=H[k]||{},mn=[];for(var i=0;i<20&&e.m&&i<e.m.length;i++)mn.push(S(String(e.m[i]).slice(0,60)));o.push(S(String(k))+':{\\\"s\\\":'+S(String(e.s))+',\\\"c\\\":'+(+e.c||0)+',\\\"e\\\":'+S(String(e.e||'').slice(0,200))+',\\\"m\\\":['+mn.join(',')+']}');}" +
            "return '{'+o.join(',')+'}';}catch(x){return '{}';}})()"
        const val EXPR = "(function(){try{var o=[],v={},ss=document.scripts;" +
            "for(var i=0;i<ss.length&&o.length<400;i++){var s=ss[i],u=s.src||'';o.push({i:i,u:u,n:u?0:(s.text||'').length,t:s.type||'',a:s.async?1:0,d:s.defer?1:0,m:s.type==='module'?1:0});if(u)v[u]=1;}" +
            "try{var r=performance.getEntriesByType('resource');for(var j=0;j<r.length&&o.length<400;j++){var e=r[j];" +
            "if(e.initiatorType==='script'&&!v[e.name]){v[e.name]=1;o.push({i:-1,u:e.name,n:0,t:'',a:0,d:0,m:0,x:1});}}}catch(e){}" +
            "var q=[];for(var k=0;k<o.length;k++)q.push(JSON.stringify(o[k]));" +
            "return '{\"u\":'+JSON.stringify(location.href)+',\"l\":['+q.join(',')+']}';}catch(e){return '{}';}})()"
    }
}
