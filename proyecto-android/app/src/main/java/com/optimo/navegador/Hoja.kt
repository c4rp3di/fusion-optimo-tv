package com.optimo.navegador

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import kotlin.math.abs

/** ¿Hay bajo el punto (x, y) de la pantalla algo que se arrastra por sí mismo (fila de chips, deslizador)? Entonces el gesto de cerrar no se toma. */
private fun hayArrastrableDentro(v: View, x: Int, y: Int): Boolean {
    if (v.visibility != View.VISIBLE) return false
    val p = IntArray(2)
    v.getLocationOnScreen(p)
    if (x < p[0] || x > p[0] + v.width || y < p[1] || y > p[1] + v.height) return false
    if (v is HorizontalScrollView || v is android.widget.SeekBar) return true
    if (v is ViewGroup) {
        for (i in 0 until v.childCount) {
            if (hayArrastrableDentro(v.getChildAt(i), x, y)) return true
        }
    }
    return false
}

/**
 * Raíz de un panel lateral que se cierra arrastrándola hacia el borde por el que entra (hacia la derecha). No roba el gesto a lo que
 * se desplaza o se arrastra por dentro (listas de chips, deslizadores) ni al desplazamiento vertical.
 */
private class RaizPanelLateral(c: Context, private val alCerrar: () -> Unit) : LinearLayout(c) {
    private var x0 = 0f
    private var y0 = 0f
    private var arrastrando = false
    private var ignorar = false
    private val margen = ViewConfiguration.get(c).scaledTouchSlop

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!Gestos.activo(Gestos.PANELES)) {
            arrastrando = false
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = ev.rawX
                y0 = ev.rawY
                arrastrando = false
                ignorar = hayArrastrableDentro(this, ev.rawX.toInt(), ev.rawY.toInt())
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - x0
                val dy = ev.rawY - y0
                if (!ignorar && !arrastrando && dx > margen && dx > 1.5f * abs(dy)) {
                    arrastrando = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
        }
        return arrastrando
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = ev.rawX
            }
            MotionEvent.ACTION_MOVE -> translationX = (ev.rawX - x0).coerceAtLeast(0f)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dx = ev.rawX - x0
                arrastrando = false
                if (ev.actionMasked == MotionEvent.ACTION_UP && dx > width * 0.3f) {
                    animate().translationX(width.toFloat()).setDuration(130L).withEndAction { alCerrar() }
                } else {
                    animate().translationX(0f).setDuration(130L)
                }
            }
        }
        return true
    }
}

/**
 * Raíz de una hoja anclada abajo (o arriba): se arrastra hacia su borde, abajo si está abajo y arriba si está arriba. Una hoja que deja ver la
 * página ([plegable]) se pliega a una tira, como las barras (hay que arrastrar el 40 % de su alto); las demás se cierran (30 %). Si se suelta
 * antes, vuelve. No roba el gesto al desplazamiento de su contenido (solo arrastra cuando ya no puede desplazarse más en ese sentido, o si el
 * dedo empieza en el tirador) ni a lo que se arrastra por dentro (chips, deslizadores).
 */
private class RaizHoja(
    c: Context,
    private val anclaArriba: () -> Boolean,
    private val contenido: () -> View?,
    private val plegable: () -> Boolean,
    private val alPlegar: () -> Unit,
    private val alCerrar: () -> Unit
) : LinearLayout(c) {
    private var x0 = 0f
    private var y0 = 0f
    private var enTirador = false
    private var arrastrando = false
    private var ignorar = false
    private val margen = ViewConfiguration.get(c).scaledTouchSlop
    private val zonaTirador = 36f * c.resources.displayMetrics.density

    private fun sentidoValido(dy: Float): Boolean = if (anclaArriba()) dy < 0f else dy > 0f

    /** ¿El contenido todavía puede desplazarse en el sentido del gesto? Entonces el gesto es suyo. */
    private fun desplazaAun(): Boolean {
        val v = contenido() ?: return false
        if (v.visibility != View.VISIBLE) return false
        return if (anclaArriba()) v.canScrollVertically(1) else v.canScrollVertically(-1)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!Gestos.activo(if (plegable()) Gestos.HOJA_PLEGAR else Gestos.HOJA_CERRAR)) {
            arrastrando = false
            return false
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = ev.rawX
                y0 = ev.rawY
                arrastrando = false
                ignorar = hayArrastrableDentro(this, ev.rawX.toInt(), ev.rawY.toInt())
                enTirador = if (anclaArriba()) ev.y > height - zonaTirador else ev.y < zonaTirador
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.rawY - y0
                val dx = ev.rawX - x0
                if (!ignorar && !arrastrando && abs(dy) > margen && abs(dy) > 1.5f * abs(dx) && sentidoValido(dy) &&
                    (enTirador || !desplazaAun())
                ) {
                    arrastrando = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
        }
        return arrastrando
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> y0 = ev.rawY
            MotionEvent.ACTION_MOVE -> {
                val dy = ev.rawY - y0
                translationY = if (sentidoValido(dy)) dy else 0f
                alpha = (1f - abs(translationY) / height.coerceAtLeast(1)).coerceIn(0.3f, 1f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dy = ev.rawY - y0
                arrastrando = false
                val umbral = if (plegable()) 0.4f else 0.3f
                if (ev.actionMasked == MotionEvent.ACTION_UP && sentidoValido(dy) && abs(dy) > height * umbral) {
                    val fuera = if (anclaArriba()) -height.toFloat() else height.toFloat()
                    animate().translationY(fuera).alpha(0f).setDuration(130L).withEndAction {
                        if (plegable()) {
                            // Mientras se pliega, la raíz sigue fuera de pantalla y transparente: solo vuelve a su sitio cuando la tira ya
                            // está maquetada. Si no, durante un fotograma se vería el marco de la hoja entera.
                            viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                                override fun onPreDraw(): Boolean {
                                    if (viewTreeObserver.isAlive) viewTreeObserver.removeOnPreDrawListener(this)
                                    translationY = 0f
                                    alpha = 1f
                                    return true
                                }
                            })
                            alPlegar()
                        } else {
                            // Al cerrar no se devuelve a su sitio (se vería la hoja durante la animación de salida de la ventana).
                            alCerrar()
                        }
                    }
                } else {
                    animate().translationY(0f).alpha(1f).setDuration(130L)
                }
            }
        }
        return true
    }
}

/** ScrollView que no pasa de [maxAlto] píxeles (la hoja deja siempre ver un trozo de la página detrás). */
private class ScrollLimitado(c: Context, var maxAlto: Int) : ScrollView(c) {
    override fun onMeasure(anchoSpec: Int, altoSpec: Int) {
        super.onMeasure(anchoSpec, View.MeasureSpec.makeMeasureSpec(maxAlto, View.MeasureSpec.AT_MOST))
    }
}

/** Gráfico de barras sencillo: un valor por barra, la última (hoy) resaltada. */
private class VistaBarras(c: Context, private val valores: IntArray, private val color: Int, private val tenue: Int) : View(c) {
    private val pincel = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val n = valores.size
        if (n == 0 || width == 0 || height == 0) return
        val max = maxOf(valores.maxOrNull() ?: 0, 1)
        val hueco = width / 60f
        val ancho = (width - hueco * (n - 1)) / n
        for (i in 0 until n) {
            val h = if (valores[i] == 0) 2f * resources.displayMetrics.density else height * valores[i] / max.toFloat()
            val izq = i * (ancho + hueco)
            pincel.color = if (i == n - 1) color else Color.argb(110, Color.red(color), Color.green(color), Color.blue(color))
            if (valores[i] == 0) pincel.color = tenue and 0x00FFFFFF or 0x55000000
            canvas.drawRoundRect(izq, height - h, izq + ancho, height.toFloat(), ancho / 3f, ancho / 3f, pincel)
        }
    }
}

/**
 * Hoja inferior con el aspecto de Optimo: título, secciones, filas, interruptores, cifras y gráfico.
 * Se vuelve a pintar entera con [pintar] cuando cambia algo (así los interruptores y los números siempre están al día).
 */
class Hoja(private val act: Activity, private val paleta: Paleta, private val privada: Boolean, private val lateral: Boolean = false) {
    private val dialogo = Dialog(act)
    private val contenido = LinearLayout(act)
    private var cuandoCierra: (() -> Unit)? = null
    private var destino: LinearLayout = contenido
    private val fondo = GradientDrawable()

    // Hoja inferior (o superior): gestos de arrastre y plegado a tira.
    private var anclada = false
    private var plegableActiva = false
    private var plegada = false
    private var dimActual = 0.45f
    private var cancelableBase = true
    private var raizVista: LinearLayout? = null
    private var tirador: View? = null
    private var scrollVista: ScrollView? = null
    private var scrollLimitado: ScrollLimitado? = null
    private var maxAltoBase = 0

    /** Zona fija encima de la parte desplazable (p. ej. la vista previa de las barras): no se mueve al hacer scroll. */
    private val zonaFija = LinearLayout(act)
    private var asa: AsaBarra? = null
    private var sinBloqueo = false

    /** ¿Está plegada a la tira del borde? */
    val estaPlegada: Boolean get() = plegada

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    init {
        dialogo.requestWindowFeature(Window.FEATURE_NO_TITLE)
        contenido.orientation = LinearLayout.VERTICAL
        contenido.setPadding(dp(16), dp(if (lateral) 20 else 8), dp(16), dp(20))
        val raiz: LinearLayout = if (lateral) {
            RaizPanelLateral(act) { if (dialogo.isShowing) dialogo.dismiss() }
        } else {
            RaizHoja(
                act, { anclada }, { scrollVista }, { plegableActiva }, { plegar() },
                { if (dialogo.isShowing) dialogo.dismiss() }
            )
        }
        raizVista = raiz
        raiz.orientation = LinearLayout.VERTICAL
        zonaFija.orientation = LinearLayout.VERTICAL
        zonaFija.visibility = View.GONE
        zonaFija.setPadding(dp(16), dp(if (lateral) 0 else 2), dp(16), dp(6))
        fondo.setColor(paleta.barra)
        val r = dp(20).toFloat()
        fondo.cornerRadii = if (lateral) floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r) else floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        raiz.background = fondo
        if (lateral) {
            val scroll = ScrollView(act)
            scroll.addView(contenido, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            raiz.addView(zonaFija, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            raiz.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        } else {
            val maxAlto = (act.resources.displayMetrics.heightPixels * 0.86f).toInt()
            val scroll = ScrollLimitado(act, maxAlto)
            scrollLimitado = scroll
            maxAltoBase = maxAlto
            scrollVista = scroll
            scroll.addView(contenido, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // Tirador: la pastilla va dentro de una zona táctil más alta; tocarla pliega la hoja (si deja ver la página).
            val pastilla = View(act)
            val formaTirador = GradientDrawable()
            formaTirador.setColor(paleta.tenue)
            formaTirador.cornerRadius = dp(2).toFloat()
            pastilla.background = formaTirador
            pastilla.alpha = 0.5f
            val tirador = FrameLayout(act)
            tirador.addView(pastilla, FrameLayout.LayoutParams(dp(36), dp(4), Gravity.CENTER))
            tirador.isClickable = true
            tirador.contentDescription = "Plegar el menú"
            tirador.setOnClickListener { if (plegableActiva && Gestos.activo(Gestos.TIRADOR)) plegar() }
            this.tirador = tirador
            raiz.addView(tirador, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(26)))
            raiz.addView(zonaFija, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            raiz.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        dialogo.setContentView(raiz)
        dialogo.setCanceledOnTouchOutside(true)
        val w = dialogo.window
        if (w != null) {
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (lateral) {
                val ancho = minOf((act.resources.displayMetrics.widthPixels * 0.88f).toInt(), dp(420))
                w.setLayout(ancho, ViewGroup.LayoutParams.MATCH_PARENT)
                w.setGravity(Gravity.END)
                w.attributes.windowAnimations = R.style.AnimPanelLateral
            } else {
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                w.setGravity(Gravity.BOTTOM)
                w.attributes.windowAnimations = android.R.style.Animation_InputMethod
            }
            w.setDimAmount(0.45f)
            if (privada) w.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        dialogo.setOnDismissListener { cuandoCierra?.invoke() }
    }

    fun mostrar() {
        raizVista?.let {
            it.translationY = 0f
            it.alpha = 1f
        }
        if (plegada) desplegar()
        if (!act.isFinishing) dialogo.show()
    }

    /** Cuánto se oscurece la página detrás (0 = nada). Para ver lo que se está eligiendo en la página. */
    fun atenuar(cantidad: Float) {
        dimActual = cantidad
        // Una hoja que deja ver la página se puede plegar a una tira para verla entera; las que la oscurecen, no.
        plegableActiva = !lateral && cantidad < 0.3f
        if (!plegada) dialogo.window?.setDimAmount(cantidad)
    }

    /** Hoja que no bloquea la página ni lo que haya detrás: se puede tocar fuera de ella aunque esté desplegada. Sin oscurecer. */
    fun sinBloquearDetras() {
        sinBloqueo = true
        dimActual = 0f
        dialogo.window?.let {
            it.setDimAmount(0f)
            it.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        }
        dialogo.setCanceledOnTouchOutside(false)
    }

    /** Pliega la hoja si deja ver la página y no está ya plegada. Devuelve true si la ha plegado. */
    fun plegarAhora(): Boolean {
        if (!plegableActiva || plegada || lateral || !dialogo.isShowing) return false
        plegar()
        return true
    }

    /** Pliega la hoja a una tira del borde (la página queda a la vista y se puede tocar). Tocar la tira, o arrastrarla hacia dentro, la despliega. */
    private fun plegar() {
        val raiz = raizVista ?: return
        if (plegada || lateral || !dialogo.isShowing) return
        plegada = true
        tirador?.visibility = View.GONE
        scrollVista?.visibility = View.GONE
        zonaFija.visibility = View.GONE
        var t = asa
        if (t == null) {
            t = AsaBarra(act, paleta, anclada) { desplegar() }
            t.contentDescription = "Mostrar el menú"
            asa = t
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(20))
            if (anclada) raiz.addView(t, lp) else raiz.addView(t, 0, lp)
        }
        t.visibility = View.VISIBLE
        val w = dialogo.window
        if (w != null) {
            w.setDimAmount(0f)
            w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        }
        dialogo.setCanceledOnTouchOutside(false)
    }

    private fun desplegar() {
        if (!plegada) return
        plegada = false
        asa?.visibility = View.GONE
        tirador?.visibility = View.VISIBLE
        scrollVista?.visibility = View.VISIBLE
        if (zonaFija.childCount > 0) zonaFija.visibility = View.VISIBLE
        val w = dialogo.window
        if (w != null) {
            if (sinBloqueo) w.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
            else w.clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
            w.setDimAmount(dimActual)
        }
        dialogo.setCanceledOnTouchOutside(cancelableBase && !sinBloqueo)
    }

    /** Coloca la hoja arriba en vez de abajo (para no tapar un elemento elegido en la parte baja de la página). */
    fun anclarArriba() {
        val r = dp(20).toFloat()
        fondo.cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
        dialogo.window?.setGravity(Gravity.TOP)
        anclada = true
        // El tirador pasa al borde de abajo, que es por donde se agarra una hoja anclada arriba.
        val raiz = raizVista
        val t = tirador
        if (raiz != null && t != null && !lateral) {
            raiz.removeView(t)
            raiz.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(26)))
        }
    }

    fun cerrar() {
        if (dialogo.isShowing) dialogo.dismiss()
    }

    /** Para que «atrás» pueda volver a la página anterior del panel: [f] devuelve true si lo ha gestionado. */
    fun interceptarAtras(f: () -> Boolean) {
        dialogo.setOnKeyListener { _, tecla, ev ->
            tecla == android.view.KeyEvent.KEYCODE_BACK && ev.action == android.view.KeyEvent.ACTION_UP && f()
        }
    }

    fun alCerrar(accion: () -> Unit) {
        cuandoCierra = accion
    }

    fun limpiar() {
        contenido.removeAllViews()
        fijar(null)
    }

    /**
     * Deja [v] fija arriba, fuera del scroll (null la quita). [limpiar] la quita, así que cada página decide si la usa.
     * En la hoja inferior se descuenta su alto del máximo del scroll para que todo siga cabiendo.
     */
    fun fijar(v: View?) {
        zonaFija.removeAllViews()
        if (v == null) {
            zonaFija.visibility = View.GONE
            scrollLimitado?.maxAlto = maxAltoBase
            return
        }
        zonaFija.addView(v)
        zonaFija.visibility = View.VISIBLE
        val sl = scrollLimitado
        if (sl != null) {
            v.measure(
                View.MeasureSpec.makeMeasureSpec(act.resources.displayMetrics.widthPixels - dp(32), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            sl.maxAlto = maxOf(dp(160), maxAltoBase - v.measuredHeight - dp(8))
        }
    }

    private fun texto(t: String, tam: Float, color: Int, negrita: Boolean = false): TextView {
        val v = TextView(act)
        v.text = t
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, tam)
        v.setTextColor(color)
        if (negrita) v.typeface = Typeface.DEFAULT_BOLD
        return v
    }

    private fun conRipple(v: View) {
        v.background = RippleDrawable(ColorStateList.valueOf(Color.argb(40, 128, 128, 128)), null, ColorDrawable(Color.WHITE))
    }

    fun agregar(v: View, lp: LinearLayout.LayoutParams? = null) {
        if (lp == null) destino.addView(v) else destino.addView(v, lp)
    }

    /** Zona de la hoja que se puede rellenar y vaciar sola (para listas que se filtran sin repintar el resto). */
    fun zona(): LinearLayout {
        val z = LinearLayout(act)
        z.orientation = LinearLayout.VERTICAL
        contenido.addView(z, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return z
    }

    /** Vacía [z] y ejecuta [bloque] con todo lo que se añada yendo a esa zona. */
    fun llenar(z: LinearLayout, bloque: () -> Unit) {
        z.removeAllViews()
        val previo = destino
        destino = z
        try {
            bloque()
        } finally {
            destino = previo
        }
    }

    /** Teclado: [visible] lo abre al mostrar la hoja (formularios); si no, la hoja se ajusta cuando salga por otro motivo. */
    fun teclado(visible: Boolean) {
        val w = dialogo.window ?: return
        w.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                (if (visible) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        )
    }

    /**
     * Para formularios cuyo valor casi siempre se acepta tal cual (un nombre propuesto): no abre el teclado y ningún campo toma el
     * foco al mostrarse (lo retiene la propia hoja). Al tocar un campo se edita con normalidad.
     */
    fun sinFocoInicial() {
        teclado(false)
        val r = raizVista ?: return
        r.isFocusableInTouchMode = true
        r.defaultFocusHighlightEnabled = false
        r.requestFocus()
    }

    /** Campo de texto de una línea con el estilo de Optimo. [alCambiar] se llama a cada pulsación. */
    fun campo(pista: String, inicial: String, uri: Boolean = false, alCambiar: ((String) -> Unit)? = null): EditText {
        val c = EditText(act)
        c.setSingleLine(true)
        c.hint = pista
        c.setText(inicial)
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        c.setTextColor(paleta.texto)
        c.setHintTextColor(paleta.tenue)
        c.setPadding(dp(14), dp(10), dp(14), dp(10))
        c.inputType = if (uri) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI else InputType.TYPE_CLASS_TEXT
        val f = GradientDrawable()
        f.setColor(paleta.campo)
        f.cornerRadius = dp(12).toFloat()
        c.background = f
        if (alCambiar != null) {
            c.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun onTextChanged(t: CharSequence?, a: Int, b: Int, d: Int) {}
                override fun afterTextChanged(e: Editable?) {
                    alCambiar(e?.toString() ?: "")
                }
            })
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(4)
        lp.bottomMargin = dp(8)
        agregar(c, lp)
        return c
    }

    /** Campo de texto de varias líneas (CSS, notas), en letra monoespaciada. */
    fun campoMultilinea(pista: String, inicial: String, lineas: Int): EditText {
        val c = EditText(act)
        c.hint = pista
        c.setText(inicial)
        c.minLines = lineas
        c.gravity = Gravity.TOP or Gravity.START
        c.typeface = Typeface.MONOSPACE
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        c.setTextColor(paleta.texto)
        c.setHintTextColor(paleta.tenue)
        c.setPadding(dp(14), dp(10), dp(14), dp(10))
        c.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        c.setHorizontallyScrolling(false)
        val f = GradientDrawable()
        f.setColor(paleta.campo)
        f.cornerRadius = dp(12).toFloat()
        c.background = f
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(4)
        lp.bottomMargin = dp(8)
        agregar(c, lp)
        return c
    }

    /** Etiqueta pequeña sobre un campo. */
    fun etiqueta(t: String) {
        val v = texto(t, 12f, paleta.tenue)
        v.setPadding(dp(4), dp(6), 0, 0)
        agregar(v)
    }

    /**
     * Fila de lista con círculo (letra del sitio o ✓ si está marcada), título, detalle, «⋮» opcional y pulsación larga.
     * [marcado] null = sin selección en curso.
     */
    fun filaLista(
        letra: String, tono: Int, titulo: String, detalle: String?, marcado: Boolean?,
        alTocar: () -> Unit, alMantener: (() -> Unit)?, alMenu: (() -> Unit)?, alCerrar: (() -> Unit)? = null,
        alMover: ((Int) -> Unit)? = null
    ) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(56)
        fila.setPadding(dp(2), dp(6), dp(2), dp(6))
        val sel = marcado == true
        val c = texto(if (sel) "✓" else letra, 14f, if (sel) Color.WHITE else paleta.texto, true)
        c.gravity = Gravity.CENTER
        val fc = GradientDrawable()
        fc.shape = GradientDrawable.OVAL
        fc.setColor(if (sel) paleta.acento else Color.argb(60, Color.red(tono), Color.green(tono), Color.blue(tono)))
        c.background = fc
        fila.addView(c, LinearLayout.LayoutParams(dp(38), dp(38)))
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val t = texto(titulo, 14.5f, paleta.texto)
        t.setSingleLine(true)
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(t)
        if (!detalle.isNullOrEmpty()) {
            val d = texto(detalle, 12f, paleta.tenue)
            d.setSingleLine(true)
            d.ellipsize = android.text.TextUtils.TruncateAt.END
            col.addView(d)
        }
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = dp(12)
        fila.addView(col, lp)
        if (alMover != null) fila.addView(asaArrastre(fila, alMover), LinearLayout.LayoutParams(dp(36), dp(40)))
        if (alMenu != null) fila.addView(botonIcono("⋮") { alMenu() }, LinearLayout.LayoutParams(dp(40), dp(40)))
        if (alCerrar != null) fila.addView(botonIcono("✕") { alCerrar() }, LinearLayout.LayoutParams(dp(40), dp(40)))
        fila.isClickable = true
        conRipple(fila)
        fila.setOnClickListener { alTocar() }
        if (alMantener != null) {
            fila.setOnLongClickListener {
                alMantener()
                true
            }
        }
        agregar(fila)
    }

    /**
     * Asa «≡» para arrastrar una fila dentro de su contenedor: mientras se arrastra la fila sigue al dedo y, al soltar, [alMover] recibe
     * la posición (entre los hijos del contenedor) donde ha quedado. El contenedor solo debe tener filas de la misma lista.
     */
    private fun asaArrastre(fila: View, alMover: (Int) -> Unit): View {
        val asa = texto("≡", 22f, paleta.tenue, true)
        asa.gravity = Gravity.CENTER
        var y0 = 0f
        asa.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    y0 = e.rawY
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    fila.elevation = dp(8).toFloat()
                    fila.alpha = 0.9f
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    fila.translationY = e.rawY - y0
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val cont = fila.parent as? LinearLayout
                    var destino = -1
                    if (cont != null && e.actionMasked == android.view.MotionEvent.ACTION_UP) {
                        val centro = fila.top + fila.height / 2f + (e.rawY - y0)
                        destino = 0
                        for (i in 0 until cont.childCount) {
                            val c = cont.getChildAt(i)
                            if (c !== fila && c.top + c.height / 2f < centro) destino++
                        }
                        if (destino == cont.indexOfChild(fila)) destino = -1
                    }
                    fila.translationY = 0f
                    fila.alpha = 1f
                    fila.elevation = 0f
                    v.parent.requestDisallowInterceptTouchEvent(false)
                    if (destino >= 0) alMover(destino)
                    true
                }
                else -> false
            }
        }
        return asa
    }

    /** Barra de acciones en «píldoras»: [texto] a la izquierda (puede ir vacío) y acciones (nombre, en rojo, acción). */
    fun barraAcciones(izquierda: String, acciones: List<Triple<String, Boolean, () -> Unit>>, repartir: Boolean = false) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(0, dp(8), 0, dp(4))
        if (!repartir) {
            val t = texto(izquierda, 12f, paleta.tenue)
            t.setSingleLine(true)
            t.ellipsize = android.text.TextUtils.TruncateAt.END
            fila.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        for ((i, a) in acciones.withIndex()) {
            val p = texto(a.first, 12f, if (a.second) paleta.advertencia else paleta.texto, true)
            p.gravity = Gravity.CENTER
            // Repartidas: mismo ancho para todas, con el texto en dos líneas si no cabe; un botón de solo un símbolo («⋯») queda estrecho.
            p.setPadding(dp(if (repartir) 6 else 12), dp(8), dp(if (repartir) 6 else 12), dp(8))
            val f = GradientDrawable()
            f.cornerRadius = dp(16).toFloat()
            f.setColor(paleta.campo)
            p.background = f
            p.isClickable = true
            p.setOnClickListener { a.third() }
            val estrecho = repartir && a.first.length <= 2
            val lp = if (repartir && !estrecho) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                else LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (i > 0 || !repartir) lp.leftMargin = dp(6)
            fila.addView(p, lp)
        }
        agregar(fila)
    }

    /** Tarjeta de estado con icono, título, subtítulo e interruptor (la protección general, por ejemplo). */
    fun tarjetaEstado(icono: View, titulo: String, sub: String, color: Int, activo: Boolean, alCambiar: (Boolean) -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(14), dp(12), dp(14), dp(12))
        val f = GradientDrawable()
        f.setColor(Color.argb(45, Color.red(color), Color.green(color), Color.blue(color)))
        f.cornerRadius = dp(16).toFloat()
        fila.background = f
        fila.addView(icono, LinearLayout.LayoutParams(dp(40), dp(40)))
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.addView(texto(titulo, 15f, paleta.texto, true))
        col.addView(texto(sub, 12f, paleta.tenue))
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = dp(12)
        fila.addView(col, lp)
        val sw = Switch(act)
        val estados = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(estados, intArrayOf(color, paleta.tenue))
        sw.trackTintList = ColorStateList(
            estados,
            intArrayOf(Color.argb(110, Color.red(color), Color.green(color), Color.blue(color)), Color.argb(70, Color.red(paleta.tenue), Color.green(paleta.tenue), Color.blue(paleta.tenue)))
        )
        sw.isChecked = activo
        sw.setOnCheckedChangeListener { _, v -> alCambiar(v) }
        fila.addView(sw)
        val lpf = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpf.bottomMargin = dp(6)
        agregar(fila, lpf)
    }

    /** Cabecera: [icono] (una vista), título grande, subtítulo y, opcional, un botón a la derecha. */
    fun cabecera(icono: View, titulo: String, subtitulo: String, colorSub: Int, derecha: View? = null) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(0, dp(8), 0, dp(8))
        fila.addView(icono, LinearLayout.LayoutParams(dp(44), dp(44)))
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val t = texto(titulo, 18f, paleta.texto, true)
        t.setSingleLine(true)
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(t)
        col.addView(texto(subtitulo, 13f, colorSub))
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = dp(12)
        fila.addView(col, lp)
        if (derecha != null) fila.addView(derecha, LinearLayout.LayoutParams(dp(44), dp(44)))
        agregar(fila)
    }

    /** Botón de icono redondo (para la cabecera). */
    fun botonIcono(simbolo: String, accion: () -> Unit): TextView {
        val b = texto(simbolo, 20f, paleta.texto)
        b.gravity = Gravity.CENTER
        b.isClickable = true
        conRipple(b)
        b.setOnClickListener { accion() }
        return b
    }

    fun seccion(t: String) {
        val v = texto(t.uppercase(), 11f, paleta.acento, true)
        v.letterSpacing = 0.08f
        v.setPadding(dp(4), dp(18), 0, dp(4))
        agregar(v)
    }

    fun nota(t: String) {
        val v = texto(t, 12f, paleta.tenue)
        v.setPadding(dp(4), dp(4), dp(4), dp(4))
        agregar(v)
    }

    /** Fila táctil: título, detalle opcional debajo y [valor] a la derecha (si no hay, una flecha). */
    fun fila(titulo: String, detalle: String? = null, valor: String? = null, aviso: Boolean = false, icono: String? = null, accion: () -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(52)
        fila.setPadding(dp(4), dp(6), dp(4), dp(6))
        if (icono != null) {
            val ic = texto(icono, 18f, paleta.texto)
            ic.gravity = Gravity.CENTER
            fila.addView(ic, LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.addView(texto(titulo, 15f, paleta.texto))
        if (!detalle.isNullOrEmpty()) col.addView(texto(detalle, 12f, paleta.tenue))
        fila.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val der = texto(if (valor != null) valor + "  ›" else "›", 14f, if (aviso) paleta.advertencia else paleta.tenue)
        der.gravity = Gravity.END
        fila.addView(der, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fila.isClickable = true
        conRipple(fila)
        fila.setOnClickListener { accion() }
        agregar(fila)
    }

    /** Fila con interruptor. [alCambiar] recibe el nuevo valor; quien llama suele volver a pintar la hoja. */
    fun interruptor(titulo: String, detalle: String? = null, activo: Boolean, alCambiar: (Boolean) -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(56)
        fila.setPadding(dp(4), dp(6), dp(4), dp(6))
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.addView(texto(titulo, 15f, paleta.texto))
        if (!detalle.isNullOrEmpty()) col.addView(texto(detalle, 12f, paleta.tenue))
        fila.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(act)
        val estados = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        sw.thumbTintList = ColorStateList(estados, intArrayOf(paleta.acento, paleta.tenue))
        val pista = Color.argb(110, Color.red(paleta.acento), Color.green(paleta.acento), Color.blue(paleta.acento))
        val pistaOff = Color.argb(70, Color.red(paleta.tenue), Color.green(paleta.tenue), Color.blue(paleta.tenue))
        sw.trackTintList = ColorStateList(estados, intArrayOf(pista, pistaOff))
        sw.isChecked = activo
        sw.setOnCheckedChangeListener { _, v -> alCambiar(v) }
        fila.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fila.isClickable = true
        conRipple(fila)
        fila.setOnClickListener { sw.toggle() }
        agregar(fila)
    }

    /** Fila de tarjetas con un número grande y su etiqueta. */
    fun cifras(items: List<Pair<String, String>>) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.setPadding(0, dp(8), 0, dp(4))
        for ((i, par) in items.withIndex()) {
            val tarjeta = LinearLayout(act)
            tarjeta.orientation = LinearLayout.VERTICAL
            tarjeta.gravity = Gravity.CENTER
            tarjeta.setPadding(dp(6), dp(12), dp(6), dp(12))
            val f = GradientDrawable()
            f.setColor(paleta.campo)
            f.cornerRadius = dp(14).toFloat()
            tarjeta.background = f
            val n = texto(par.first, 24f, paleta.texto, true)
            n.gravity = Gravity.CENTER
            tarjeta.addView(n)
            val e = texto(par.second, 11f, paleta.tenue)
            e.gravity = Gravity.CENTER
            tarjeta.addView(e)
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            if (i > 0) lp.leftMargin = dp(8)
            fila.addView(tarjeta, lp)
        }
        agregar(fila)
    }

    /** Gráfico de barras con una línea de pie (izquierda y derecha). */
    fun barras(valores: IntArray, izquierda: String, derecha: String) {
        val caja = LinearLayout(act)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(4), dp(10), dp(4), dp(4))
        caja.addView(VistaBarras(act, valores, paleta.acento, paleta.tenue), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))
        val pie = LinearLayout(act)
        pie.orientation = LinearLayout.HORIZONTAL
        pie.addView(texto(izquierda, 11f, paleta.tenue), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val d = texto(derecha, 11f, paleta.tenue)
        d.gravity = Gravity.END
        pie.addView(d, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        caja.addView(pie)
        agregar(caja)
    }

    /** Línea «nombre ........ valor» sin acción (desglose). */
    fun dato(nombre: String, valor: String) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.setPadding(dp(4), dp(5), dp(4), dp(5))
        fila.addView(texto(nombre, 14f, paleta.texto), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(texto(valor, 14f, paleta.tenue))
        agregar(fila)
    }

    /** Encabezado grande de un diálogo (confirmar, elegir). */
    fun encabezado(t: String) {
        val v = texto(t, 18f, paleta.texto, true)
        v.setPadding(dp(4), dp(12), dp(4), dp(6))
        agregar(v)
    }

    /** Párrafo de texto normal (mensaje de un diálogo). */
    fun parrafo(t: String): TextView {
        val v = texto(t, 14f, paleta.texto)
        v.setPadding(dp(4), dp(4), dp(4), dp(10))
        agregar(v)
        return v
    }

    /** Si la hoja se puede cerrar tocando fuera o con «atrás». */
    fun fijarCancelable(b: Boolean) {
        cancelableBase = b
        dialogo.setCancelable(b)
        dialogo.setCanceledOnTouchOutside(b && !plegada)
    }

    /** Fila de «chips» para filtrar (se desplaza en horizontal si no cabe). */
    fun chips(etiquetas: List<String>, seleccion: Int, alElegir: (Int) -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.setPadding(0, dp(8), 0, dp(8))
        for ((i, e) in etiquetas.withIndex()) {
            val marcado = i == seleccion
            val t = texto(e, 12f, if (marcado) Color.WHITE else paleta.texto, marcado)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(12), dp(8), dp(12), dp(8))
            val f = GradientDrawable()
            f.cornerRadius = dp(16).toFloat()
            f.setColor(if (marcado) paleta.acento else paleta.campo)
            t.background = f
            t.isClickable = true
            t.setOnClickListener { alElegir(i) }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (i > 0) lp.leftMargin = dp(6)
            fila.addView(t, lp)
        }
        val desplazable = HorizontalScrollView(act)
        desplazable.isHorizontalScrollBarEnabled = false
        desplazable.addView(fila)
        agregar(desplazable)
    }

    /** Título de una lista sencilla (varias líneas si hace falta). */
    fun titulo(t: String) {
        val v = texto(t, 15f, paleta.tenue)
        v.setPadding(dp(4), dp(12), dp(4), dp(8))
        agregar(v)
    }

    /** Barra de título de una página del panel lateral: «‹» para volver (si [atras] no es null), título y «✕» para cerrar. */
    fun barraTitulo(t: String, atras: (() -> Unit)?, cerrar: () -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(0, dp(4), 0, dp(8))
        if (atras != null) fila.addView(botonIcono("‹") { atras() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        val tt = texto(t, 20f, paleta.texto, true)
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        if (atras == null) lp.leftMargin = dp(4)
        fila.addView(tt, lp)
        fila.addView(botonIcono("✕") { cerrar() }, LinearLayout.LayoutParams(dp(44), dp(44)))
        agregar(fila)
    }

    /** Cuadrícula de accesos rápidos: (icono, etiqueta, acción), [porFila] por fila. */
    fun accesos(items: List<Triple<String, String, () -> Unit>>, porFila: Int = 3) {
        var i = 0
        while (i < items.size) {
            val fila = LinearLayout(act)
            fila.orientation = LinearLayout.HORIZONTAL
            fila.setPadding(0, dp(4), 0, dp(4))
            for (j in 0 until porFila) {
                val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                if (j > 0) lp.leftMargin = dp(8)
                if (i + j < items.size) {
                    val it3 = items[i + j]
                    val t = LinearLayout(act)
                    t.orientation = LinearLayout.VERTICAL
                    t.gravity = Gravity.CENTER
                    t.setPadding(dp(4), dp(12), dp(4), dp(10))
                    val f = GradientDrawable()
                    f.setColor(paleta.campo)
                    f.cornerRadius = dp(14).toFloat()
                    t.background = f
                    val ic = texto(it3.first, 22f, paleta.texto)
                    ic.gravity = Gravity.CENTER
                    t.addView(ic)
                    val et = texto(it3.second, 11f, paleta.tenue)
                    et.gravity = Gravity.CENTER
                    et.setSingleLine(true)
                    t.addView(et)
                    t.isClickable = true
                    t.setOnClickListener { it3.third() }
                    fila.addView(t, lp)
                } else {
                    fila.addView(View(act), lp)
                }
            }
            agregar(fila)
            i += porFila
        }
    }

    /** Tarjeta de categoría: icono en círculo, título, detalle y flecha. */
    fun tarjeta(icono: String, titulo: String, detalle: String?, accion: () -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(12), dp(12), dp(12), dp(12))
        val f = GradientDrawable()
        f.setColor(paleta.campo)
        f.cornerRadius = dp(16).toFloat()
        fila.background = f
        val circulo = texto(icono, 20f, paleta.texto)
        circulo.gravity = Gravity.CENTER
        val fc = GradientDrawable()
        fc.setColor(Color.argb(40, Color.red(paleta.acento), Color.green(paleta.acento), Color.blue(paleta.acento)))
        fc.shape = GradientDrawable.OVAL
        circulo.background = fc
        fila.addView(circulo, LinearLayout.LayoutParams(dp(42), dp(42)))
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.addView(texto(titulo, 15f, paleta.texto, true))
        if (!detalle.isNullOrEmpty()) col.addView(texto(detalle, 12f, paleta.tenue))
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = dp(12)
        fila.addView(col, lp)
        fila.addView(texto("›", 20f, paleta.tenue))
        fila.isClickable = true
        fila.setOnClickListener { accion() }
        val lpf = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpf.topMargin = dp(8)
        agregar(fila, lpf)
    }

    /** Una ficha de la cuadrícula (pestañas): círculo grande con la letra, título y detalle. */
    class Ficha(
        val letra: String, val tono: Int, val titulo: String, val detalle: String, val marcado: Boolean?, val activa: Boolean,
        val alTocar: () -> Unit, val alMantener: (() -> Unit)?, val alCerrar: (() -> Unit)?,
        val miniatura: android.graphics.Bitmap? = null, val nueva: Boolean = false
    )

    /** Cuadrícula de dos columnas de fichas. */
    fun cuadricula(items: List<Ficha>) {
        var i = 0
        while (i < items.size) {
            val fila = LinearLayout(act)
            fila.orientation = LinearLayout.HORIZONTAL
            fila.setPadding(0, dp(4), 0, dp(4))
            for (j in 0..1) {
                val lp = LinearLayout.LayoutParams(0, dp(150), 1f)
                if (j == 1) lp.leftMargin = dp(8)
                if (i + j >= items.size) {
                    fila.addView(View(act), lp)
                    continue
                }
                fila.addView(fichaVista(items[i + j]), lp)
            }
            agregar(fila)
            i += 2
        }
    }

    /**
     * Una ficha: la miniatura ocupa toda la tarjeta, el título y el sitio van encima sobre un fondo semitransparente, y el cierre
     * es un botón pequeño en la esquina. La página de «nueva pestaña» no lleva miniatura: es un panel con un «+» grande.
     */
    private fun fichaVista(f: Ficha): View {
        val r = dp(14).toFloat()
        val sel = f.marcado == true
        val marco = android.widget.FrameLayout(act)
        val fondoMarco = GradientDrawable()
        fondoMarco.cornerRadius = r
        fondoMarco.setColor(paleta.campo)
        if (f.activa || sel) fondoMarco.setStroke(dp(2), paleta.acento)
        marco.background = fondoMarco
        marco.setPadding(dp(2), dp(2), dp(2), dp(2))
        marco.clipToOutline = true
        marco.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                o.setRoundRect(0, 0, v.width, v.height, r)
            }
        }
        val llenar = android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        val mini = f.miniatura
        if (f.nueva) {
            val centro = LinearLayout(act)
            centro.orientation = LinearLayout.VERTICAL
            centro.gravity = Gravity.CENTER
            val mas = texto("+", 36f, paleta.texto, true)
            mas.gravity = Gravity.CENTER
            val caja = GradientDrawable()
            caja.cornerRadius = dp(14).toFloat()
            caja.setColor(Color.TRANSPARENT)
            caja.setStroke(dp(2), paleta.tenue)
            mas.background = caja
            centro.addView(mas, LinearLayout.LayoutParams(dp(64), dp(64)))
            val t = texto("Nueva pestaña", 13f, paleta.texto)
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(8), 0, 0)
            centro.addView(t)
            marco.addView(centro, llenar)
        } else if (mini != null) {
            // Se rellena el ancho y se recorta por abajo: se ve la parte de arriba de la página.
            val iv = android.widget.ImageView(act)
            iv.scaleType = android.widget.ImageView.ScaleType.MATRIX
            iv.setImageBitmap(mini)
            iv.addOnLayoutChangeListener { v, l, _, rr, _, _, _, _, _ ->
                val ancho = rr - l
                if (ancho > 0) {
                    val m = android.graphics.Matrix()
                    val e = ancho.toFloat() / mini.width
                    m.setScale(e, e)
                    (v as android.widget.ImageView).imageMatrix = m
                }
            }
            marco.addView(iv, llenar)
        } else {
            val letra = texto(f.letra, 36f, paleta.texto, true)
            letra.gravity = Gravity.CENTER
            letra.setBackgroundColor(Color.argb(60, Color.red(f.tono), Color.green(f.tono), Color.blue(f.tono)))
            marco.addView(letra, llenar)
        }
        if (!f.nueva) {
            val velo = LinearLayout(act)
            velo.orientation = LinearLayout.VERTICAL
            velo.setBackgroundColor(Color.argb(165, 0, 0, 0))
            velo.setPadding(dp(8), dp(5), dp(8), dp(6))
            val t = texto(f.titulo, 12.5f, Color.WHITE, true)
            t.setSingleLine(true)
            t.ellipsize = android.text.TextUtils.TruncateAt.END
            velo.addView(t)
            val d = texto(f.detalle, 10.5f, Color.argb(215, 255, 255, 255))
            d.setSingleLine(true)
            d.ellipsize = android.text.TextUtils.TruncateAt.END
            velo.addView(d)
            marco.addView(
                velo,
                android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            )
        }
        // Marca de selección (arriba a la izquierda) mientras se eligen varias.
        if (f.marcado != null) {
            val b = texto(if (sel) "✓" else "", 13f, Color.WHITE, true)
            b.gravity = Gravity.CENTER
            val fb = GradientDrawable()
            fb.shape = GradientDrawable.OVAL
            if (sel) {
                fb.setColor(paleta.acento)
            } else {
                fb.setColor(Color.argb(110, 0, 0, 0))
                fb.setStroke(dp(2), Color.WHITE)
            }
            b.background = fb
            val lpb = android.widget.FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.START)
            lpb.setMargins(dp(6), dp(6), dp(6), dp(6))
            marco.addView(b, lpb)
        }
        // Cierre pequeño (arriba a la derecha).
        val cierre = f.alCerrar
        if (cierre != null) {
            val x = texto("✕", 12f, Color.WHITE, true)
            x.gravity = Gravity.CENTER
            val fx = GradientDrawable()
            fx.shape = GradientDrawable.OVAL
            fx.setColor(Color.argb(150, 0, 0, 0))
            x.background = fx
            x.isClickable = true
            x.setOnClickListener { cierre() }
            val lpx = android.widget.FrameLayout.LayoutParams(dp(28), dp(28), Gravity.TOP or Gravity.END)
            lpx.setMargins(dp(6), dp(6), dp(6), dp(6))
            marco.addView(x, lpx)
        }
        marco.isClickable = true
        marco.setOnClickListener { f.alTocar() }
        val mantener = f.alMantener
        if (mantener != null) {
            marco.setOnLongClickListener {
                mantener()
                true
            }
        }
        return marco
    }

    /** Rótulo de un ajuste (encima de sus segmentos). */
    /** Como [chips], pero cada uno se marca o desmarca por separado. [alCambiar] recibe la posición y el nuevo estado. */
    fun chipsMultiples(etiquetas: List<String>, marcados: BooleanArray, alCambiar: (Int, Boolean) -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.setPadding(0, dp(8), 0, dp(8))
        for ((i, e) in etiquetas.withIndex()) {
            val marcado = marcados[i]
            val t = texto(e, 12f, if (marcado) Color.WHITE else paleta.texto, marcado)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(12), dp(8), dp(12), dp(8))
            val f = GradientDrawable()
            f.cornerRadius = dp(16).toFloat()
            f.setColor(if (marcado) paleta.acento else paleta.campo)
            t.background = f
            t.isClickable = true
            t.setOnClickListener { alCambiar(i, !marcado) }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (i > 0) lp.leftMargin = dp(6)
            fila.addView(t, lp)
        }
        val desplazable = HorizontalScrollView(act)
        desplazable.isHorizontalScrollBarEnabled = false
        desplazable.addView(fila)
        agregar(desplazable)
    }

    fun rotulo(t: String) {
        val v = texto(t, 15f, paleta.texto)
        v.setPadding(dp(4), dp(10), dp(4), dp(2))
        agregar(v)
    }

    /** Control segmentado: una fila de opciones excluyentes con la elegida resaltada. */
    fun segmentos(etiquetas: List<String>, seleccion: Int, alElegir: (Int) -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.setPadding(dp(3), dp(3), dp(3), dp(3))
        val f = GradientDrawable()
        f.setColor(paleta.campo)
        f.cornerRadius = dp(12).toFloat()
        fila.background = f
        for ((i, e) in etiquetas.withIndex()) {
            val marcado = i == seleccion
            val t = texto(e, 12.5f, if (marcado) paleta.texto else paleta.tenue, marcado)
            t.gravity = Gravity.CENTER
            t.setSingleLine(true)
            t.ellipsize = android.text.TextUtils.TruncateAt.END
            t.setPadding(dp(4), dp(9), dp(4), dp(9))
            if (marcado) {
                val fs = GradientDrawable()
                fs.setColor(paleta.barra)
                fs.setStroke(dp(1), paleta.tenue)
                fs.cornerRadius = dp(10).toFloat()
                t.background = fs
            }
            t.isClickable = true
            t.setOnClickListener { if (!marcado) alElegir(i) }
            fila.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(4)
        lp.bottomMargin = dp(4)
        agregar(fila, lp)
    }

    /** Fila de insignias informativas (no se pulsan). */
    fun insignias(textos: List<String>) {
        if (textos.isEmpty()) return
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.setPadding(0, dp(6), 0, dp(2))
        val desplazable = HorizontalScrollView(act)
        desplazable.isHorizontalScrollBarEnabled = false
        for ((i, t) in textos.withIndex()) {
            val v = texto(t, 12f, paleta.acento, true)
            v.setPadding(dp(10), dp(6), dp(10), dp(6))
            val f = GradientDrawable()
            f.setColor(Color.argb(40, Color.red(paleta.acento), Color.green(paleta.acento), Color.blue(paleta.acento)))
            f.cornerRadius = dp(14).toFloat()
            v.background = f
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (i > 0) lp.leftMargin = dp(6)
            fila.addView(v, lp)
        }
        desplazable.addView(fila)
        agregar(desplazable)
    }

    /** Aviso de «cambios pendientes» con un botón (recargar la página, por ejemplo). */
    fun avisoPendiente(mensaje: String, boton: String, alPulsar: () -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(14), dp(10), dp(10), dp(10))
        val f = GradientDrawable()
        f.setColor(Color.argb(60, Color.red(paleta.advertencia), Color.green(paleta.advertencia), Color.blue(paleta.advertencia)))
        f.cornerRadius = dp(12).toFloat()
        fila.background = f
        fila.addView(texto(mensaje, 13.5f, paleta.texto), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val b = texto(boton, 13f, Color.WHITE, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(14), dp(8), dp(14), dp(8))
        val fb = GradientDrawable()
        fb.setColor(paleta.advertencia)
        fb.cornerRadius = dp(14).toFloat()
        b.background = fb
        b.isClickable = true
        b.setOnClickListener { alPulsar() }
        fila.addView(b)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(8)
        agregar(fila, lp)
    }

    /** Tarjeta de una operación en curso: título, detalle, barra de progreso (0–1000, o -1 si no se sabe) y un botón opcional. */
    private fun pastillaTarjeta(t: String, color: Int, accion: () -> Unit): TextView {
        val b = texto(t, 12f, color, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(12), dp(8), dp(12), dp(8))
        val fb = GradientDrawable()
        fb.setColor(paleta.barra)
        fb.cornerRadius = dp(16).toFloat()
        b.background = fb
        b.isClickable = true
        b.setOnClickListener { accion() }
        return b
    }

    fun tarjetaProgreso(
        titulo: String, detalle: String, progreso: Int, boton: String?, alBoton: (() -> Unit)?,
        boton2: String? = null, alBoton2: (() -> Unit)? = null
    ) {
        val caja = LinearLayout(act)
        caja.orientation = LinearLayout.VERTICAL
        caja.setPadding(dp(12), dp(10), dp(12), dp(12))
        val f = GradientDrawable()
        f.setColor(Color.argb(40, Color.red(paleta.acento), Color.green(paleta.acento), Color.blue(paleta.acento)))
        f.cornerRadius = dp(14).toFloat()
        caja.background = f
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        val t = texto(titulo, 14f, paleta.texto, true)
        t.setSingleLine(true)
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(t)
        val d = texto(detalle, 12f, paleta.tenue)
        d.setSingleLine(true)
        d.ellipsize = android.text.TextUtils.TruncateAt.END
        col.addView(d)
        fila.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (boton2 != null && alBoton2 != null) {
            val b2 = pastillaTarjeta(boton2, paleta.acento, alBoton2)
            val par = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            par.setMargins(0, 0, dp(6), 0)
            fila.addView(b2, par)
        }
        if (boton != null && alBoton != null) fila.addView(pastillaTarjeta(boton, paleta.advertencia, alBoton))
        caja.addView(fila)
        val barra = android.widget.ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal)
        barra.max = 1000
        barra.isIndeterminate = progreso < 0
        if (progreso >= 0) barra.progress = progreso.coerceIn(0, 1000)
        barra.progressTintList = ColorStateList.valueOf(paleta.acento)
        barra.indeterminateTintList = ColorStateList.valueOf(paleta.acento)
        val lpb = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(6))
        lpb.topMargin = dp(8)
        caja.addView(barra, lpb)
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.topMargin = dp(6)
        lp.bottomMargin = dp(2)
        agregar(caja, lp)
    }

    /** Botón grande de acción principal (color de acento) con icono, título y subtítulo. */
    fun botonGrande(icono: String, titulo: String, sub: String, activo: Boolean = true, accion: () -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.setPadding(dp(14), dp(14), dp(14), dp(14))
        val f = GradientDrawable()
        f.setColor(if (activo) paleta.acento else paleta.campo)
        f.cornerRadius = dp(16).toFloat()
        fila.background = f
        val ic = texto(icono, 26f, if (activo) Color.WHITE else paleta.tenue)
        ic.gravity = Gravity.CENTER
        fila.addView(ic, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT))
        val col = LinearLayout(act)
        col.orientation = LinearLayout.VERTICAL
        col.addView(texto(titulo, 15f, if (activo) Color.WHITE else paleta.texto, true))
        col.addView(texto(sub, 12f, if (activo) Color.argb(220, 255, 255, 255) else paleta.tenue))
        val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        lp.leftMargin = dp(10)
        fila.addView(col, lp)
        fila.addView(texto("›", 22f, if (activo) Color.WHITE else paleta.tenue))
        fila.isClickable = true
        fila.setOnClickListener { accion() }
        val lpf = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpf.bottomMargin = dp(8)
        agregar(fila, lpf)
    }

    /** «Etiqueta   −  valor  +». */
    fun paso(etiqueta: String, valor: String, puedeBajar: Boolean, puedeSubir: Boolean, menos: () -> Unit, mas: () -> Unit) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(48)
        fila.setPadding(dp(4), 0, 0, 0)
        fila.addView(texto(etiqueta, 15f, paleta.texto), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(miniBoton("−", puedeBajar, menos), LinearLayout.LayoutParams(dp(42), dp(42)))
        val v = texto(valor, 14f, paleta.texto)
        v.gravity = Gravity.CENTER
        fila.addView(v, LinearLayout.LayoutParams(dp(60), ViewGroup.LayoutParams.WRAP_CONTENT))
        fila.addView(miniBoton("+", puedeSubir, mas), LinearLayout.LayoutParams(dp(42), dp(42)))
        agregar(fila)
    }

    private fun miniBoton(t: String, activo: Boolean, accion: () -> Unit): TextView {
        val b = texto(t, 18f, paleta.texto)
        b.gravity = Gravity.CENTER
        b.alpha = if (activo) 1f else 0.3f
        b.isClickable = activo
        conRipple(b)
        if (activo) b.setOnClickListener { accion() }
        return b
    }

    /** Deslizador de [min] a [max] de [paso] en [paso]. [alCambiar] mientras se arrastra; [alSoltar] al terminar. */
    fun deslizador(min: Int, max: Int, paso: Int, valor: Int, alCambiar: (Int) -> Unit, alSoltar: (Int) -> Unit) {
        val sb = android.widget.SeekBar(act)
        sb.max = (max - min) / paso
        sb.progress = ((valor.coerceIn(min, max) - min) / paso)
        sb.progressTintList = ColorStateList.valueOf(paleta.acento)
        sb.thumbTintList = ColorStateList.valueOf(paleta.acento)
        sb.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: android.widget.SeekBar?, p: Int, deUsuario: Boolean) {
                if (deUsuario) alCambiar(min + p * paso)
            }

            override fun onStartTrackingTouch(b: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(b: android.widget.SeekBar?) {
                alSoltar(min + (b?.progress ?: 0) * paso)
            }
        })
        agregar(sb, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /** Fila de lista ordenable: nombre, ▲ ▼ y, si [visible] no es null, un interruptor para mostrarla u ocultarla. */
    fun filaOrden(
        nombre: String, visible: Boolean?, puedeSubir: Boolean, puedeBajar: Boolean,
        alSubir: () -> Unit, alBajar: () -> Unit, alVisible: (Boolean) -> Unit
    ) {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.CENTER_VERTICAL
        fila.minimumHeight = dp(52)
        fila.setPadding(dp(4), dp(2), dp(2), dp(2))
        fila.addView(texto(nombre, 15f, if (visible == false) paleta.tenue else paleta.texto), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fila.addView(miniBoton("▲", puedeSubir, alSubir), LinearLayout.LayoutParams(dp(40), dp(40)))
        fila.addView(miniBoton("▼", puedeBajar, alBajar), LinearLayout.LayoutParams(dp(40), dp(40)))
        if (visible != null) {
            val sw = Switch(act)
            val estados = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            sw.thumbTintList = ColorStateList(estados, intArrayOf(paleta.acento, paleta.tenue))
            sw.trackTintList = ColorStateList(
                estados,
                intArrayOf(Color.argb(110, Color.red(paleta.acento), Color.green(paleta.acento), Color.blue(paleta.acento)), Color.argb(70, Color.red(paleta.tenue), Color.green(paleta.tenue), Color.blue(paleta.tenue)))
            )
            sw.isChecked = visible
            sw.setOnCheckedChangeListener { _, v -> alVisible(v) }
            fila.addView(sw, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            fila.addView(View(act), LinearLayout.LayoutParams(dp(56), dp(1)))
        }
        agregar(fila)
    }

    /** Botón de texto ancho (acciones destructivas o principales). */
    fun boton(t: String, aviso: Boolean = false, accion: () -> Unit) {
        val b = texto(t, 14f, if (aviso) paleta.advertencia else paleta.acento, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(8), dp(14), dp(8), dp(14))
        b.isClickable = true
        conRipple(b)
        b.setOnClickListener { accion() }
        agregar(b)
    }
}
