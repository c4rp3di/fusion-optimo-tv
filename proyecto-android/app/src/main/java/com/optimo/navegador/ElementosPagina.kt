package com.optimo.navegador

import android.app.Activity
import android.net.Uri
import android.webkit.WebView
import org.json.JSONObject
import org.json.JSONTokener

/** Lo que el selector de elementos necesita de MainActivity. */
interface AnfitrionElementos : ConAviso, ConAnuncios {
    fun scriptElemento(x: Float, y: Float, nivel: Int): String
    fun escala(web: WebView): Float
    fun aplicarReglas(web: WebView, host: String)
    /** Único flujo de «Ocultar siempre»: guarda la regla, la aplica y avisa con «Deshacer». Devuelve un mensaje si no pudo (vacío si ya avisó). */
    fun ocultarSiempre(web: WebView, host: String, sitio: String, sel: String): String
    fun aplicarCss(web: WebView, css: String)
    fun editarCss(titulo: String, inicial: String, pista: String, conAyuda: Boolean, alGuardar: (String) -> Unit)
    /** Abre el Estilo rápido (herramientas de desarrollo) sobre el elemento que cumple el selector. */
    fun estiloRapido(web: WebView, p: Pestana, sel: String)
    fun avisarConAccion(texto: String, boton: String, accion: () -> Unit)
}

/**
 * Elegir un elemento de la página tocándolo y decidir qué hacer con él. La página sigue a la vista con el elemento resaltado y
 * una hoja pequeña (arriba si el elemento está abajo) ofrece, en este orden: ocultarlo siempre en el sitio, solo ahora, cambiar su
 * apariencia, bloquear su origen y ver o editar su selector, con botones para elegir el contenedor o algo más pequeño.
 */
class ElementosPagina(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionElementos
) {
    /** Lo que se sabe del elemento elegido. */
    private class Datos(var sel: String, var tag: String, var w: Int, var h: Int, var n: Int, var hayPadre: Boolean, var texto: String, var dom: String)

    private fun analizar(crudo: String?): JSONObject? {
        return try {
            val v = JSONTokener(crudo ?: "null").nextValue()
            if (v is String) JSONObject(v) else null
        } catch (e: Exception) {
            null
        }
    }

    fun quitarMarca(web: WebView) {
        web.evaluateJavascript(
            "(function(){var m=window.__optimoMarca;if(m){try{m.el.style.outline=m.o;m.el.style.outlineOffset=m.oo;}catch(e){}window.__optimoMarca=null;}})()",
            null
        )
    }

    private fun hostDe(web: WebView, p: Pestana): String =
        (try { Uri.parse(web.url ?: p.url).host } catch (e: Exception) { null } ?: "").lowercase()

    /** Identifica el elemento en (x, y) —píxeles de pantalla—, subiendo [nivel] contenedores, y abre la hoja. */
    fun elegir(web: WebView, p: Pestana, x: Float, y: Float, nivel: Int) {
        val escala = g.escala(web)
        web.evaluateJavascript(g.scriptElemento(x / escala, y / escala, nivel)) { crudo ->
            val d = analizar(crudo)
            if (d == null) g.avisar("No he podido seleccionar nada ahí") else mostrar(web, p, x, y, nivel, d, null, false)
        }
    }

    /** Resultado de tocar un anuncio (script de anuncios, con su dominio de origen): misma hoja, sin niveles. */
    fun ofrecerAnuncio(web: WebView, p: Pestana, imagen: String?, d: JSONObject, x: Float, y: Float) {
        mostrar(web, p, x, y, 0, d, imagen, true)
    }

    private fun mostrar(web: WebView, p: Pestana, x: Float, y: Float, nivel0: Int, j: JSONObject, imagen: String?, anuncio: Boolean) {
        val paginaHost = hostDe(web, p)
        val sel0 = j.optString("sel")
        if (paginaHost.isEmpty() || sel0.isEmpty()) {
            quitarMarca(web)
            g.avisar("No se pudo crear la regla para esta página")
            return
        }
        val sitio = ReglasUsuario.clave(paginaHost)
        val d = Datos(sel0, j.optString("tag"), j.optInt("w"), j.optInt("h"), j.optInt("n", 1), j.optBoolean("hayPadre"), j.optString("texto"), "")
        var dom = j.optString("dom").lowercase().removePrefix("www.")
        if (dom.isEmpty() && imagen != null) {
            dom = (try { Uri.parse(imagen).host } catch (e: Exception) { null } ?: "").lowercase().removePrefix("www.")
        }
        d.dom = dom
        // Nunca se ofrece bloquear el propio dominio de la página (o uno emparentado): rompería el sitio entero.
        val propio = dom.isEmpty() || dom == paginaHost || paginaHost.endsWith(".$dom") || dom.endsWith(".$paginaHost") ||
            UtilDominio.normalizar(dom) == null
        val abajo = y > act.resources.displayMetrics.heightPixels * 0.5f
        var nivel = nivel0
        val hoja = Hoja(act, paleta, p.privada)
        hoja.atenuar(0.12f)
        if (abajo) hoja.anclarArriba()

        fun cambiarNivel(nuevo: Int) {
            val escala = g.escala(web)
            web.evaluateJavascript(g.scriptElemento(x / escala, y / escala, nuevo)) { crudo ->
                val n = analizar(crudo)
                if (n == null) {
                    g.avisar(if (nuevo > nivel) "No hay un contenedor mayor" else "No se pudo elegir")
                } else {
                    d.sel = n.optString("sel")
                    d.tag = n.optString("tag")
                    d.w = n.optInt("w")
                    d.h = n.optInt("h")
                    d.n = n.optInt("n", 1)
                    d.hayPadre = n.optBoolean("hayPadre")
                    d.texto = n.optString("texto")
                    nivel = nuevo
                    pintar(hoja, web, p, d, anuncio, sitio, paginaHost, propio, nivel, ::cambiarNivel)
                }
            }
        }
        hoja.alCerrar { quitarMarca(web) }
        pintar(hoja, web, p, d, anuncio, sitio, paginaHost, propio, nivel, ::cambiarNivel)
        hoja.mostrar()
    }

    private fun pintar(
        hoja: Hoja, web: WebView, p: Pestana, d: Datos, anuncio: Boolean, sitio: String, paginaHost: String,
        propio: Boolean, nivel: Int, cambiarNivel: (Int) -> Unit
    ) {
        hoja.limpiar()
        hoja.encabezado(if (anuncio) "Bloquear este anuncio" else "Elemento seleccionado")
        val dim = if (d.w > 0 && d.h > 0) " · " + d.w + "×" + d.h else ""
        hoja.parrafo(d.tag + dim + (if (d.texto.isNotEmpty()) "\n«" + d.texto + "»" else ""))
        TextosRegla.coincidencias(d.n)?.let { hoja.nota(if (d.n > 1) it + " Prueba con «Más pequeño» o «Más grande»." else it) }
        if (!anuncio) {
            val tamanos = ArrayList<Triple<String, Boolean, () -> Unit>>()
            if (d.hayPadre) tamanos.add(Triple("▲ Más grande", false, { cambiarNivel(nivel + 1) }))
            if (nivel > 0) tamanos.add(Triple("▼ Más pequeño", false, { cambiarNivel(nivel - 1) }))
            if (tamanos.isNotEmpty()) hoja.barraAcciones("Lo resaltado en naranja", tamanos)
        }

        hoja.seccion("Qué hacer")
        hoja.fila("Ocultar siempre en " + sitio, "Se mantiene cada vez que entres", icono = "👁") {
            hoja.cerrar()
            val sel = d.sel
            val hacer = {
                val m = g.ocultarSiempre(web, paginaHost, sitio, sel)
                if (m.isNotEmpty()) g.avisar(m)
            }
            if (d.n > 1) {
                Dialogos.confirmar(act, paleta, p.privada, "Ocultar " + d.n + " elementos", TextosRegla.coincidencias(d.n) ?: "", "Ocultar", true) { hacer() }
            } else {
                hacer()
            }
        }
        hoja.fila("Ocultar solo ahora", "Hasta que recargues la página", icono = "⏱") {
            hoja.cerrar()
            g.aplicarCss(web, d.sel + "{display:none!important}")
            g.avisar("Oculto hasta que recargues")
        }
        hoja.fila("Cambiar su apariencia…", "Estilo rápido: sus propiedades, colores, tamaño, posición y atajos", icono = "🎨") {
            hoja.cerrar()
            g.estiloRapido(web, p, d.sel)
        }
        if (!propio) {
            hoja.fila("Bloquear su origen: " + d.dom, "Bloquea ese dominio en todas las páginas", aviso = true, icono = "🚫") {
                hoja.cerrar()
                g.avisar(if (ReglasUsuario.agregarDominio(d.dom)) "Dominio bloqueado: " + d.dom + ". Recarga la página" else "Ya estaba bloqueado")
            }
        }
        hoja.fila("Ver y editar el selector", d.sel, icono = "✎") {
            Dialogos.texto(act, paleta, p.privada, "Selector CSS", d.sel) { nuevo ->
                web.evaluateJavascript(
                    "(function(s){try{return document.querySelectorAll(s).length}catch(e){return -1}})(" + JSONObject.quote(nuevo) + ")"
                ) { r ->
                    val n = r?.trim()?.toIntOrNull() ?: -1
                    if (n < 0) {
                        g.avisar("Selector no válido")
                    } else {
                        d.sel = nuevo
                        d.n = n
                        d.tag = "selector"
                        d.w = 0
                        d.h = 0
                        d.texto = ""
                        d.hayPadre = false
                        pintar(hoja, web, p, d, anuncio, sitio, paginaHost, propio, nivel, cambiarNivel)
                    }
                }
            }
        }
        hoja.boton("Cancelar") { hoja.cerrar() }
    }
}
