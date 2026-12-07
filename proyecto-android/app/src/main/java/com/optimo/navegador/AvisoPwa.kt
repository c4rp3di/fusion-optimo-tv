package com.optimo.navegador

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Avisa de que la página se puede instalar como aplicación: mira el manifiesto al terminar de cargar, enseña un icono en la barra de
 * direcciones y, según Ajustes, un cartel con «Instalar / No volver a preguntar / ✕». Solo las PWA con manifiesto válido avisan solas;
 * el resto se instala a mano desde Menú › Esta página. El rechazo («No volver a preguntar») se recuerda por sitio.
 */
class AvisoPwa(
    private val act: Activity,
    private val raiz: FrameLayout,
    caja: FrameLayout,
    private val omnibox: EditText,
    private val ajustes: Ajustes,
    private val paleta: Paleta,
    private val actual: () -> Pestana?,
    private val instalar: (Pestana) -> Unit
) {
    private val boton = TextView(act)
    private val padDer = omnibox.paddingRight
    private var cartel: View? = null
    private val ui = Handler(Looper.getMainLooper())
    private val quitarYa = Runnable { quitarCartel() }

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    init {
        boton.text = "⬇"
        boton.textSize = 16f
        boton.gravity = Gravity.CENTER
        boton.setTextColor(paleta.acento)
        boton.contentDescription = "Instalar como aplicación"
        boton.visibility = View.GONE
        boton.setOnClickListener { actual()?.let { instalar(it) } }
        caja.addView(boton, FrameLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL))
    }

    /** Al terminar de cargar una página: mirar si es instalable (solo si los avisos están activos y el sitio no se rechazó). */
    fun alTerminarPagina(p: Pestana, w: WebView, url: String) {
        if (p.privada || p.inicio || p.appWeb || p.sinConexion || !url.startsWith("https://")) return
        if (ajustes.pwaAviso == 2 || p.pwaUrl == url) return
        val host = Omnibox.hostDe(url)
        if (ajustes.pwaRechazado(host) || AppsInstaladas.paraUrl(url) != null) return
        Pwa.sondear(act, w, url) { info ->
            if (p.web !== w) return@sondear
            p.pwa = info
            p.pwaUrl = url
            if (p !== actual()) return@sondear
            refrescar()
            if (info != null && info.valido && ajustes.pwaAviso == 0 && p.pwaAvisadoHost != host && Omnibox.hostDe(p.url) == host) {
                p.pwaAvisadoHost = host
                mostrarCartel(p, info)
            }
        }
    }

    private fun aviable(p: Pestana): Boolean {
        val info = p.pwa ?: return false
        if (!info.valido || p.privada || ajustes.pwaAviso == 2) return false
        val host = Omnibox.hostDe(p.url)
        if (host.isEmpty() || Omnibox.hostDe(p.pwaUrl).removePrefix("www.") != host.removePrefix("www.")) return false
        return !ajustes.pwaRechazado(host) && AppsInstaladas.paraUrl(p.url) == null
    }

    /** Muestra u oculta el icono de la barra (se llama al cambiar de pestaña, de página o el foco del cuadro de direcciones). */
    fun refrescar() {
        val p = actual()
        val ver = p != null && !omnibox.hasFocus() && aviable(p)
        boton.visibility = if (ver) View.VISIBLE else View.GONE
        val der = if (ver) padDer + dp(30) else padDer
        if (omnibox.paddingRight != der) omnibox.setPadding(omnibox.paddingLeft, omnibox.paddingTop, der, omnibox.paddingBottom)
        if (p == null || !ver) quitarCartel()
    }

    private fun mostrarCartel(p: Pestana, info: InfoPwa) {
        quitarCartel()
        val c = LinearLayout(act)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(16), dp(12), dp(12), dp(10))
        val f = GradientDrawable()
        f.cornerRadius = dp(16).toFloat()
        f.setColor(paleta.barra)
        f.setStroke(dp(1), paleta.acento)
        c.background = f
        c.elevation = dp(8).toFloat()
        val cab = LinearLayout(act)
        cab.orientation = LinearLayout.HORIZONTAL
        cab.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(act)
        t.text = "«" + info.nombre + "» se puede instalar como aplicación"
        t.textSize = 14f
        t.setTextColor(paleta.texto)
        cab.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val x = TextView(act)
        x.text = "✕"
        x.textSize = 16f
        x.gravity = Gravity.CENTER
        x.setTextColor(paleta.tenue)
        x.setOnClickListener { quitarCartel() }
        cab.addView(x, LinearLayout.LayoutParams(dp(40), dp(40)))
        c.addView(cab)
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        fila.gravity = Gravity.END
        val no = TextView(act)
        no.text = "No volver a preguntar"
        no.textSize = 13f
        no.setTextColor(paleta.tenue)
        no.setPadding(dp(10), dp(10), dp(10), dp(10))
        no.setOnClickListener {
            ajustes.fijarPwaRechazado(Omnibox.hostDe(p.url), true)
            quitarCartel()
            refrescar()
            Toast.makeText(act, "No se volverá a avisar de este sitio. Se revierte en Menú › Esta página.", Toast.LENGTH_LONG).show()
        }
        val si = TextView(act)
        si.text = "Instalar"
        si.textSize = 14f
        si.setTextColor(paleta.acento)
        si.typeface = android.graphics.Typeface.DEFAULT_BOLD
        si.setPadding(dp(14), dp(10), dp(14), dp(10))
        si.setOnClickListener {
            quitarCartel()
            instalar(p)
        }
        fila.addView(no)
        fila.addView(si)
        c.addView(fila)
        val lp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        lp.setMargins(dp(12), 0, dp(12), dp(88))
        raiz.addView(c, lp)
        cartel = c
        ui.postDelayed(quitarYa, 15000L)
    }

    fun quitarCartel() {
        ui.removeCallbacks(quitarYa)
        cartel?.let { raiz.removeView(it) }
        cartel = null
    }
}
