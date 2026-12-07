package com.optimo.navegador

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.webkit.URLUtil

/** Lo que el control de medios necesita de MainActivity. */
interface AnfitrionControlMedios {
    fun pestanaActual(): Pestana?
    fun avisar(texto: String)
    fun copiar(texto: String)
    fun cargarEnActual(url: String)

    /** Lista de opciones (en el panel lateral): título y (texto, acción). */
    fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>)
    fun nuevoDialogo(): DialogoHoja

    /** Vuelve a abrir la pantalla de ajustes de enlaces multimedia tras cambiar algo. */
    fun volverAAjustesMedia()
}

/**
 * Qué hacer con un vídeo, audio, torrent, magnet o enlace que no es una página: abrirlo en el navegador, en Optimo Play u otra
 * app (preguntando, o siempre con la app elegida en Ajustes › Enlaces multimedia y magnets) y entregar al sistema los enlaces
 * externos (mailto:, intent:, tel:…) con las precauciones de seguridad de siempre.
 */
class ControlMedios(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val g: AnfitrionControlMedios
) {
    private fun Int.dp(): Int = (this * act.resources.displayMetrics.density + 0.5f).toInt()

    private fun ripple(v: View) {
        v.background = RippleDrawable(ColorStateList.valueOf(Color.argb(40, 128, 128, 128)), null, ColorDrawable(Color.WHITE))
    }

    private class FilaApp(val etiqueta: String, val icono: Drawable?, val accion: (Boolean) -> Unit)

    /**
     * Decide qué hacer con un vídeo, audio, torrent o magnet según Ajustes › «Enlaces multimedia y magnets»:
     * preguntar, hacerlo en el navegador (como antes) o enviarlo siempre a la app elegida (Optimo Play u otra).
     * [enNavegador] es lo que ocurre «aquí» (null en magnets, que un navegador no puede abrir); [etiquetaNavegador] su texto.
     */
    fun gestionar(
        url: String, mime: String?, p: Pestana, ua: String?, titulo: String?,
        etiquetaNavegador: String?, enNavegador: (() -> Unit)?
    ) {
        val magnet = ReproductorExterno.esMagnet(url)
        val modo = if (magnet) ajustes.modoMagnet else ajustes.modoMedio
        val paqueteFijo = if (magnet) ajustes.appMagnet else ajustes.appMedio
        val apps = AppsMedia.apps(act, url, mime)
        val lanzar = { app: AppDestino ->
            if (!AppsMedia.abrir(act, app, url, mime, null, p.url.ifEmpty { null }, ua)) g.avisar("No se pudo abrir con " + app.etiqueta)
        }

        if (modo == 1) {
            // Navegador / automático: el comportamiento de siempre.
            if (!magnet) {
                enNavegador?.invoke()
            } else {
                val play = apps.firstOrNull { it.paquete == ReproductorExterno.PAQUETE }
                if (play != null) lanzar(play) else abrirExternoSistema(url)
            }
            return
        }
        if (modo == 2) {
            val app = apps.firstOrNull { it.paquete == paqueteFijo }
            if (app != null) {
                lanzar(app)
                return
            }
            // La app elegida ya no está instalada: se pregunta.
        }
        if (apps.isEmpty()) {
            // Nada que ofrecer: no se pregunta.
            if (enNavegador != null) enNavegador() else abrirExternoSistema(url)
            return
        }
        val filas = ArrayList<FilaApp>()
        if (enNavegador != null) {
            filas.add(FilaApp(etiquetaNavegador ?: "Abrir en el navegador", null) { recordar ->
                if (recordar) ajustes.modoMedio = 1
                enNavegador()
            })
        }
        for (a in apps) {
            filas.add(FilaApp(a.etiqueta, a.icono) { recordar ->
                if (recordar) {
                    if (magnet) {
                        ajustes.modoMagnet = 2
                        ajustes.appMagnet = a.paquete
                    } else {
                        ajustes.modoMedio = 2
                        ajustes.appMedio = a.paquete
                    }
                }
                lanzar(a)
            })
        }
        filas.add(FilaApp("Copiar enlace", null) { g.copiar(url) })
        val cabecera = if (magnet) "Abrir enlace magnet con…"
        else (titulo ?: URLUtil.guessFileName(url, null, mime)).ifBlank { "Abrir con…" }
        dialogoApps(cabecera, filas, true)
    }

    /** Elección manual de app para un enlace o vídeo detectado (menú ⋮ y pulsación larga): sin «recordar» ni opción de navegador. */
    fun elegirApp(url: String, mime: String?, p: Pestana, ua: String?, titulo: String?) {
        val apps = AppsMedia.apps(act, url, mime)
        if (apps.isEmpty()) {
            g.avisar("No hay ninguna aplicación para abrir esto")
            return
        }
        val abrir = { a: AppDestino ->
            if (!AppsMedia.abrir(act, a, url, mime, titulo, p.url.ifEmpty { null }, ua)) g.avisar("No se pudo abrir con " + a.etiqueta)
        }
        if (apps.size == 1) {
            abrir(apps[0])
            return
        }
        val filas = ArrayList<FilaApp>()
        for (a in apps) filas.add(FilaApp(a.etiqueta, a.icono) { abrir(a) })
        filas.add(FilaApp("Copiar enlace", null) { g.copiar(url) })
        dialogoApps("Abrir con…", filas, false)
    }

    /** Diálogo con una fila por app (icono y nombre) y, opcionalmente, la casilla «Recordar mi elección». */
    private fun dialogoApps(titulo: String, filas: List<FilaApp>, conRecordar: Boolean) {
        var dialogo: DialogoHoja? = null
        val casilla = CheckBox(act)
        casilla.text = "Recordar mi elección (se cambia en Ajustes)"
        casilla.textSize = 13f
        casilla.setTextColor(paleta.tenue)
        val lista = LinearLayout(act)
        lista.setOrientation(LinearLayout.VERTICAL)
        for (f in filas) {
            val fila = LinearLayout(act)
            fila.setOrientation(LinearLayout.HORIZONTAL)
            fila.setGravity(Gravity.CENTER_VERTICAL)
            fila.setPadding(20.dp(), 10.dp(), 20.dp(), 10.dp())
            if (f.icono != null) {
                val ic = ImageView(act)
                ic.setImageDrawable(f.icono)
                fila.addView(ic, LinearLayout.LayoutParams(36.dp(), 36.dp()))
            }
            val t = TextView(act)
            t.text = f.etiqueta
            t.textSize = 16f
            t.setTextColor(paleta.texto)
            t.setPadding(if (f.icono != null) 14.dp() else 0, 0, 0, 0)
            fila.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            fila.isClickable = true
            ripple(fila)
            fila.setOnClickListener {
                dialogo?.dismiss()
                f.accion(conRecordar && casilla.isChecked)
            }
            lista.addView(fila, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val desplazable = android.widget.ScrollView(act)
        desplazable.addView(lista)
        val caja = LinearLayout(act)
        caja.setOrientation(LinearLayout.VERTICAL)
        caja.addView(desplazable, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (conRecordar) {
            casilla.setPadding(0, 0, 0, 0)
            val marco = FrameLayout(act)
            marco.setPadding(20.dp(), 6.dp(), 20.dp(), 6.dp())
            marco.addView(casilla)
            caja.addView(marco, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val d = g.nuevoDialogo()
            .setTitle(titulo)
            .setView(caja)
            .setNegativeButton("Cancelar", null)
            .create()
        dialogo = d
        d.show()
    }

    // ---------------------------------------------------------------- ajustes de enlaces multimedia y magnets

    fun descripcionModo(magnet: Boolean): String {
        val modo = if (magnet) ajustes.modoMagnet else ajustes.modoMedio
        val paquete = if (magnet) ajustes.appMagnet else ajustes.appMedio
        return when (modo) {
            0 -> "preguntar cada vez"
            1 -> if (magnet) "automático (Optimo Play si está instalada)" else "en el navegador"
            else -> "siempre en " + (AppsMedia.etiquetaDe(act, paquete) ?: "una app (no instalada: se preguntará)")
        }
    }

    fun elegirModo(magnet: Boolean) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        val modo = if (magnet) ajustes.modoMagnet else ajustes.modoMedio
        fun fijar(m: Int) {
            if (magnet) ajustes.modoMagnet = m else ajustes.modoMedio = m
            g.volverAAjustesMedia()
        }
        items.add(Pair((if (modo == 0) "● " else "") + "Preguntar cada vez") { fijar(0) })
        items.add(Pair(
            (if (modo == 1) "● " else "") +
                (if (magnet) "Automático (Optimo Play si está instalada; si no, el selector del sistema)"
                else "En el navegador (abrir o descargar aquí, como antes)")
        ) { fijar(1) })
        items.add(Pair((if (modo == 2) "● " else "") + "Siempre en una app…") { elegirAppFija(magnet) })
        g.opciones(if (magnet) "Enlaces magnet" else "Vídeo, audio y torrents", items)
    }

    private fun elegirAppFija(magnet: Boolean) {
        val apps = AppsMedia.appsGenericas(act, magnet)
        if (apps.isEmpty()) {
            g.avisar("No hay aplicaciones compatibles instaladas")
            g.volverAAjustesMedia()
            return
        }
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (a in apps) {
            items.add(Pair(a.etiqueta) {
                if (magnet) {
                    ajustes.modoMagnet = 2
                    ajustes.appMagnet = a.paquete
                } else {
                    ajustes.modoMedio = 2
                    ajustes.appMedio = a.paquete
                }
                g.volverAAjustesMedia()
            })
        }
        g.opciones("Siempre abrir con…", items)
    }

    /** Enlaces que salen del navegador. Los magnet pasan por la decisión de Ajustes (preguntar / app fija / automático). */
    fun abrirExterno(url: String) {
        if (ReproductorExterno.esMagnet(url)) {
            val p = g.pestanaActual()
            if (p != null) {
                gestionar(url, null, p, null, null, null, null)
                return
            }
        }
        abrirExternoSistema(url)
    }

    private fun abrirExternoSistema(url: String) {
        try {
            val intent = if (url.startsWith("intent:")) {
                Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
            } else {
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
            val respaldo = intent.getStringExtra("browser_fallback_url")
            // Un enlace de una web no puede concedir acceso a archivos ni apuntar a archivos locales (como hace Chrome).
            val esquemaDatos = intent.data?.scheme?.lowercase()
            if (esquemaDatos == "file" || esquemaDatos == "content") {
                g.avisar("Enlace bloqueado por seguridad")
                return
            }
            intent.flags = intent.flags and (
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                ).inv()
            intent.addCategory(Intent.CATEGORY_BROWSABLE)
            intent.component = null
            intent.selector = null
            try {
                act.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                if (respaldo != null && (respaldo.startsWith("https://") || respaldo.startsWith("http://"))) {
                    g.cargarEnActual(respaldo)
                } else {
                    g.avisar("No hay ninguna aplicación para abrir este enlace")
                }
            }
        } catch (e: Exception) {
            g.avisar("No se pudo abrir el enlace")
        }
    }
}
