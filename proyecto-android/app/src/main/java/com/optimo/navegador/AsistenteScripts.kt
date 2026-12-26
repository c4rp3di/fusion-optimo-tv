package com.optimo.navegador

import android.app.Activity
import android.widget.EditText
import org.json.JSONObject

/** Un dato que pide una receta. [numero]: se guarda como entero entre [min] y [max]. */
class CampoReceta(
    val clave: String,
    val etiqueta: String,
    val pista: String,
    val defecto: String = "",
    val numero: Boolean = false,
    val min: Int = 0,
    val max: Int = 0,
    val obligatorio: Boolean = false
)

/** Una receta: plantilla en assets/anuncios/recetas/[id].js con marcas __SELECTOR__, __TEXTO__, __VALOR__, __ATRIBUTO__, __SEGUNDOS__ y __MAX__. */
class Receta(val id: String, val icono: String, val titulo: String, val resumen: String, val campos: List<CampoReceta>, val nota: String = "")

object Recetas {
    private val SELECTOR = CampoReceta("selector", "Selector CSS del elemento", ".modal, #aviso", obligatorio = true)
    private fun texto(etq: String = "Solo si su texto contiene (opcional)") = CampoReceta("texto", etq, "Aceptar")

    val todas: List<Receta> = listOf(
        Receta(
            "tocar", "👆", "Tocar cuando aparezca", "Pulsa un botón o aviso en cuanto aparece.",
            listOf(SELECTOR, texto(), CampoReceta("max", "Máximo de toques", "3", "3", true, 1, 50)),
            "El toque es un click() de la página. Si un botón solo reacciona a un toque real, usa mejor «Tocar automáticamente» (Elementos › Editar)."
        ),
        Receta("ocultar", "👁", "Ocultar", "Lo esconde con una hoja de estilo; aguanta que la página lo vuelva a dibujar.", listOf(SELECTOR)),
        Receta("quitar", "🗑", "Quitar del todo", "Lo borra del documento cada vez que aparezca.", listOf(SELECTOR, texto())),
        Receta(
            "texto", "✏️", "Cambiar un texto", "Sustituye el texto de un elemento y lo mantiene.",
            listOf(SELECTOR, CampoReceta("valor", "Texto nuevo", "Nuevo texto", "", false, 0, 0, true))
        ),
        Receta(
            "atributo", "🏷", "Cambiar un atributo", "Pone un atributo (href, class, style…) a los elementos que encajen.",
            listOf(SELECTOR, CampoReceta("atributo", "Atributo", "href", "", false, 0, 0, true), CampoReceta("valor", "Valor", "https://…"))
        ),
        Receta(
            "repetir", "🔁", "Repetir un toque cada X segundos", "Pulsa un elemento cada cierto tiempo, con la pestaña a la vista.",
            listOf(
                SELECTOR, texto(),
                CampoReceta("segundos", "Cada cuántos segundos", "30", "30", true, 1, 3600),
                CampoReceta("max", "Máximo de veces", "100", "100", true, 1, 1000)
            ),
            "Para en cuanto llega al máximo o recargas la página. Ten en cuenta la batería: no pongas intervalos muy cortos."
        ),
        Receta(
            "rellenar", "⌨️", "Rellenar un campo", "Escribe un valor en un campo (una vez) y avisa a la página.",
            listOf(SELECTOR, CampoReceta("valor", "Valor", "texto a escribir", "", false, 0, 0, true)),
            "No guardes contraseñas aquí: el script se guarda como texto en el móvil."
        )
    )

    private fun entero(v: String?, c: CampoReceta): Int = (v?.trim()?.toIntOrNull() ?: c.defecto.toIntOrNull() ?: c.min).coerceIn(c.min, c.max)

    /** Mensaje de lo que falta o está mal, o null si se puede generar. */
    fun validar(r: Receta, v: Map<String, String>): String? {
        for (c in r.campos) {
            val x = v[c.clave]?.trim() ?: ""
            if (c.obligatorio && x.isEmpty()) return "Falta: " + c.etiqueta
            if (c.numero && x.isNotEmpty() && x.toIntOrNull() == null) return c.etiqueta + " debe ser un número"
        }
        if (r.id == "atributo" && !Regex("^[A-Za-z_:][-A-Za-z0-9_:.]*$").matches((v["atributo"] ?: "").trim())) return "Nombre de atributo no válido"
        return null
    }

    /** Sustituye las marcas de [plantilla] por los datos ([v]); los textos van entrecomillados con JSONObject.quote. */
    fun rellenar(plantilla: String, r: Receta, v: Map<String, String>): String {
        var s = plantilla
        fun q(k: String) = JSONObject.quote((v[k] ?: "").trim())
        s = s.replace("__SELECTOR__", q("selector")).replace("__TEXTO__", q("texto")).replace("__ATRIBUTO__", q("atributo"))
        // El valor se guarda tal cual (puede llevar espacios al principio o al final).
        s = s.replace("__VALOR__", JSONObject.quote(v["valor"] ?: ""))
        for (c in r.campos) if (c.numero) s = s.replace(if (c.clave == "segundos") "__SEGUNDOS__" else "__MAX__", entero(v[c.clave], c).toString())
        return s
    }

    /** Script completo (cabecera de userscript + código) listo para guardar. */
    fun generar(plantilla: String, r: Receta, v: Map<String, String>, host: String, nombre: String): String {
        val n = nombre.replace(Regex("[\r\n]+"), " ").trim().ifEmpty { r.titulo }
        return "// ==UserScript==\n// @name        $n\n// @match       *://*.$host/*\n// @run-at      document-end\n// ==/UserScript==\n\n" +
            rellenar(plantilla, r, v).trim() + "\n"
    }
}

/**
 * Asistente de recetas: en vez de escribir JavaScript, se elige qué hacer (tocar, ocultar, quitar, cambiar, repetir, rellenar) y se
 * rellenan unos datos. Genera un script normal del sitio, que luego se puede editar a mano.
 */
class AsistenteScripts(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionScripts,
    private val p: Pestana,
    private val sitio: String
) {
    /** [selector] y [texto] vienen rellenados cuando se llega desde un elemento del inspector. */
    fun mostrar(selector: String = "", texto: String = "") {
        val h = Hoja(act, paleta, p.privada)
        h.encabezado("🪄 Asistente de scripts · $sitio")
        h.nota("Elige qué quieres hacer. Se crea un script del sitio, que podrás ver y editar después en «Scripts».")
        for (r in Recetas.todas) {
            h.fila(r.titulo, r.resumen, null, false, r.icono) {
                h.cerrar()
                formulario(r, selector, texto)
            }
        }
        h.boton("Cerrar") { h.cerrar() }
        h.mostrar()
    }

    private fun plantilla(r: Receta): String =
        try { act.assets.open("anuncios/recetas/" + r.id + ".js").bufferedReader().use { it.readText() } } catch (e: Exception) { "" }

    private fun formulario(r: Receta, selector: String, texto: String) {
        val h = Hoja(act, paleta, p.privada)
        h.teclado(true)
        h.encabezado(r.icono + " " + r.titulo)
        h.nota(r.resumen)
        val campos = LinkedHashMap<String, EditText>()
        for (c in r.campos) {
            h.etiqueta(c.etiqueta)
            val inicial = when {
                c.clave == "selector" -> selector
                c.clave == "texto" -> texto
                else -> c.defecto
            }
            campos[c.clave] = h.campo(c.pista, inicial)
        }
        h.etiqueta("Nombre del script (opcional)")
        val nombre = h.campo(r.titulo, "")
        if (r.nota.isNotEmpty()) h.nota(r.nota)
        fun datos(): Map<String, String> = campos.mapValues { it.value.text.toString() }
        fun codigo(): String? {
            val v = datos()
            val err = Recetas.validar(r, v)
            if (err != null) {
                g.avisar(err)
                return null
            }
            val pl = plantilla(r)
            if (pl.isEmpty()) {
                g.avisar("No se encontró la plantilla de esta receta")
                return null
            }
            val n = nombre.text.toString().ifBlank { r.titulo + " · " + sitio }
            return Recetas.generar(pl, r, v, sitio, n)
        }
        h.boton("Probar sin guardar") {
            val c = codigo() ?: return@boton
            g.probar(p, c) { err -> g.avisar(if (err == null) "Ejecutado en la página" else "Error de sintaxis: $err") }
        }
        h.boton("Guardar script") {
            val c = codigo() ?: return@boton
            val n = nombre.text.toString().ifBlank { r.titulo + " · " + sitio }
            if (ReglasUsuario.agregarJs(sitio, c, n) == null) {
                g.avisar("No se guardó: máximo " + ReglasUsuario.MAX_SCRIPTS_SITIO + " scripts por sitio")
                return@boton
            }
            h.cerrar()
            g.reinstalar()
            g.avisar("Script guardado. Recarga la página para verlo en acción")
        }
        h.boton("Ver el código antes de guardar") {
            val c = codigo() ?: return@boton
            h.cerrar()
            verCodigo(r, c, selector, texto)
        }
        h.boton("Atrás") {
            h.cerrar()
            mostrar(selector, texto)
        }
        h.mostrar()
    }

    private fun verCodigo(r: Receta, c: String, selector: String, texto: String) {
        val h = Hoja(act, paleta, p.privada)
        h.encabezado("Código generado")
        val vista = h.campoMultilinea("", c, 14)
        vista.keyListener = null
        vista.setTextIsSelectable(true)
        h.boton("Volver") {
            h.cerrar()
            formulario(r, selector, texto)
        }
        h.mostrar()
    }
}
