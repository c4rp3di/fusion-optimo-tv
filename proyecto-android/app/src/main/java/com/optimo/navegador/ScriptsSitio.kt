package com.optimo.navegador

import android.app.Activity
import android.content.Intent
import android.net.Uri

/** Lo que la lista de scripts de un sitio necesita de MainActivity. */
interface AnfitrionScripts : ConAviso {
    fun reinstalar()

    /** Ejecuta [js] en la página de [p] sin guardarlo; [alTerminar] recibe el error de sintaxis, o null. */
    fun probar(p: Pestana, js: String, alTerminar: (String?) -> Unit)

    /** Abre el selector de archivos para importar un .user.js en [sitio]; [alVolver] repinta la lista al terminar. */
    fun importar(sitio: String, alVolver: () -> Unit)

    /** Pide al usuario dónde guardar [texto] como archivo [nombre] (selector del sistema). */
    fun exportar(nombre: String, texto: String)
}

/**
 * Scripts de un sitio: lista con interruptor para pausar cada uno, editor (nombre y código con cabecera de userscript) y botón
 * para importar un archivo .user.js. Se ejecutan en cada visita al sitio y sus subdominios (ver MotorAnuncios.guionJs).
 */
class ScriptsSitio(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionScripts,
    private val p: Pestana,
    private val sitio: String
) {
    private var hoja: Hoja? = null

    fun mostrar() {
        val h = Hoja(act, paleta, p.privada)
        hoja = h
        val global = sitio == ReglasUsuario.GLOBAL
        h.encabezado(if (global) "Scripts globales (todos los sitios)" else "Scripts de $sitio")
        if (global) {
            h.nota(
                "⚠ Estos scripts se ejecutan en TODAS las páginas http/https, menos en los sitios que excluyas. Instala aquí solo lo que entiendas: " +
                    "ve lo que lees y escribes en cualquier web."
            )
        }
        val zona = h.zona()
        pintar(h, zona)
        h.boton(if (global) "＋ Nuevo script global" else "＋ Nuevo script") {
            h.cerrar()
            editar(null)
        }
        if (!global) {
            h.boton("🪄 Asistente: crear un script sin programar") {
                h.cerrar()
                AsistenteScripts(act, paleta, g, p, sitio).mostrar()
            }
            h.boton("📥 Importar un archivo .user.js…") {
                h.cerrar()
                g.importar(sitio) { mostrar() }
            }
        }
        if (global) {
            h.boton("🚫 Sitios sin scripts globales") {
                h.cerrar()
                ScriptsGlobales(act, paleta, g, p).mostrar()
            }
        }
        h.boton("📚 Todos mis scripts (de todos los sitios)") {
            h.cerrar()
            TodosScripts(act, paleta, g, p).mostrar()
        }
        h.boton("Cerrar") { h.cerrar() }
        h.mostrar()
    }

    private fun pintar(h: Hoja, zona: android.widget.LinearLayout) {
        h.llenar(zona) {
            val lista = ReglasUsuario.scriptsDe(sitio)
            if (lista.isEmpty()) {
                h.nota(
                    if (sitio == ReglasUsuario.GLOBAL) "Aún no hay scripts globales. Para instalar uno de un archivo .user.js, impórtalo desde un sitio y elige «Todos los sitios»."
                    else "Aún no hay scripts en este sitio. Un script es JavaScript que se ejecuta solo en cada visita: " +
                        "puede cerrar un aviso, esconder algo o rellenar un campo."
                )
                return@llenar
            }
            for (r in lista) {
                val cab = Userscripts.cabecera(r.js)
                val lineas = r.js.lines().size
                val detalle = Userscripts.resumenPaginas(cab) + " · " + lineas + (if (lineas == 1) " línea" else " líneas")
                h.interruptor(r.titulo, detalle, r.activa) { v ->
                    ReglasUsuario.activarJs(r, v)
                    g.reinstalar()
                    g.avisar(if (v) "Script activado. Recarga la página" else "Script pausado. Recarga la página")
                    pintar(h, zona)
                }
                h.fila("Editar «" + r.titulo + "»", null, null, false, "🧩") {
                    h.cerrar()
                    editar(r)
                }
            }
        }
    }

    /** Editor de un script ([r] = null para uno nuevo). Al terminar vuelve a la lista. */
    fun editar(r: ReglaJs?) {
        val h = Hoja(act, paleta, p.privada)
        h.teclado(true)
        h.encabezado(if (r == null) "Script nuevo" else "Editar script")
        h.etiqueta("Nombre (opcional; si lo dejas vacío se usa el @name de la cabecera)")
        val nombre = h.campo("Cerrar aviso", r?.nombre ?: "")
        h.etiqueta("Código")
        val codigo = h.campoMultilinea("document.querySelector('.modal')?.remove();", r?.js ?: "", 10)
        h.nota(
            (if (sitio == ReglasUsuario.GLOBAL) "Se ejecuta en la ventana principal de TODAS las páginas (salvo los sitios excluidos). " else "Se ejecuta en la ventana principal, solo en este sitio. ") + "Cabecera de userscript opcional: @name, @match / @include / @exclude (en qué páginas), " +
                "@run-at (document-start o document-end), @require y @resource (se descargan una vez y se guardan), @connect (dominios a los que puede pedir datos) " +
                "y @grant. Funciones: GM_addStyle, GM_getValue / GM_setValue / GM_deleteValue / GM_listValues, GM_log, GM_registerMenuCommand " +
                "(botones en la pestaña Script), GM_xmlhttpRequest (solo a los @connect, sin cookies ni red local), GM_openInTab y GM_setClipboard (tras un toque tuyo), " +
                "GM_notification, GM_download y GM_getResourceText / GM_getResourceURL, con sus versiones GM.*. Para las que piden permiso hay que declarar su @grant. " +
                "Los errores salen en la consola de las herramientas de desarrollo."
        )
        h.boton("Probar sin guardar") {
            g.probar(p, codigo.text.toString()) { err -> g.avisar(if (err == null) "Ejecutado en la página" else "Error de sintaxis: $err") }
        }
        h.boton("Guardar") {
            val texto = codigo.text.toString()
            if (texto.isBlank()) {
                g.avisar("El script está vacío")
                return@boton
            }
            val guardado = if (r == null) ReglasUsuario.agregarJs(sitio, texto, nombre.text.toString())
            else ReglasUsuario.reemplazarJs(r, texto, nombre.text.toString())
            if (guardado == null) {
                g.avisar("No se guardó: máximo " + ReglasUsuario.MAX_JS + " caracteres y " + ReglasUsuario.MAX_SCRIPTS_SITIO + " scripts por sitio")
                return@boton
            }
            h.cerrar()
            g.reinstalar()
            val al = Userscripts.alcance(Userscripts.cabecera(texto))
            val fuera = sitio != ReglasUsuario.GLOBAL && !al.global && al.hosts.isNotEmpty() && al.hosts.none { sitio == it || sitio.endsWith(".$it") || it.endsWith(".$sitio") }
            g.avisar(
                if (fuera) "Guardado, pero sus @match no incluyen $sitio: aquí no se ejecutará"
                else "Guardado. Se ejecutará en tus visitas; recarga la página para verlo"
            )
            mostrar()
        }
        if (r != null) {
            if (ActualizarScript.direccion(r.js).isNotEmpty()) {
                h.boton("🔄 Buscar actualización (a mano)") {
                    ActualizarScript(act, paleta, g, p).buscar(r) {
                        h.cerrar()
                        mostrar()
                    }
                }
            }
            h.boton("📤 Exportar como .user.js…") {
                // Con lo que hay ahora en el editor, no solo con lo guardado.
                val texto = Userscripts.paraExportar(nombre.text.toString().ifBlank { r.titulo }, sitio, codigo.text.toString())
                g.exportar(Userscripts.nombreArchivo(nombre.text.toString().ifBlank { r.titulo }), texto)
            }
            h.boton("Borrar el script", true) {
                h.cerrar()
                ReglasUsuario.quitarJs(r)
                g.reinstalar()
                g.avisar("Script borrado. Recarga la página")
                mostrar()
            }
        }
        h.boton("Cancelar") {
            h.cerrar()
            mostrar()
        }
        h.mostrar()
    }
}

/**
 * Importar un archivo .user.js (o .js) desde el móvil: se elige el archivo, se muestra lo que pide (nombre, páginas, cuándo
 * arranca, lo que Optimo no admite) con su código, y solo se instala si el usuario lo acepta.
 */
class ImportarUserscript(private val act: Activity, private val paleta: Paleta, private val g: AnfitrionScripts) {

    companion object {
        const val REQ_IMPORTAR_SCRIPT = 111
        private const val MAX_BYTES = 400 * 1024
        private const val MAX_SITIOS = 5
        private const val VISTA_CODIGO = 6000
    }

    private var sitio = ""
    private var alVolver: (() -> Unit)? = null

    fun elegir(sitio: String, alVolver: () -> Unit) {
        this.sitio = sitio
        this.alVolver = alVolver
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        try {
            @Suppress("DEPRECATION")
            act.startActivityForResult(i, REQ_IMPORTAR_SCRIPT)
        } catch (e: Exception) {
            g.avisar("Este móvil no tiene selector de archivos")
            alVolver()
        }
    }

    /** Resultado del selector: [uri] es null si se canceló. */
    fun leer(uri: Uri?) {
        if (uri == null) {
            alVolver?.invoke()
            return
        }
        val texto = try {
            act.contentResolver.openInputStream(uri)?.use { ent ->
                val buf = java.io.ByteArrayOutputStream()
                val tmp = ByteArray(16 * 1024)
                while (true) {
                    val n = ent.read(tmp)
                    if (n < 0) break
                    buf.write(tmp, 0, n)
                    if (buf.size() > MAX_BYTES) return@use null
                }
                val b = buf.toByteArray()
                if (b.any { it.toInt() == 0 }) null else String(b, Charsets.UTF_8).removePrefix("\uFEFF")
            }
        } catch (e: Exception) {
            null
        }
        if (texto == null) {
            g.avisar("No se pudo leer el archivo: debe ser un texto de menos de " + (MAX_BYTES / 1024) + " KB")
            alVolver?.invoke()
            return
        }
        if (texto.isBlank() || texto.length > ReglasUsuario.MAX_JS) {
            g.avisar(if (texto.isBlank()) "El archivo está vacío" else "El script es demasiado largo (máximo " + ReglasUsuario.MAX_JS + " caracteres)")
            alVolver?.invoke()
            return
        }
        revisar(texto)
    }

    private fun revisar(texto: String) = revisarTexto(texto, sitio, alVolver)

    /**
     * Muestra el script para revisarlo y lo instala si se acepta. En los sitios que nombra con @match; si pide todas las páginas
     * (o no se entiende), en [sitioPorDefecto], o, si es null (enlace tocado en una web de scripts), en el que escriba el usuario.
     */
    fun revisarTexto(texto: String, sitioDado: String?, alTerminar: (() -> Unit)?) {
        // «*» (el sitio de los scripts globales) nunca se toma como destino por defecto: lo global se elige a propósito abajo.
        val sitioPorDefecto = sitioDado?.takeIf { it != ReglasUsuario.GLOBAL }
        val cab = Userscripts.cabecera(texto)
        val al = Userscripts.alcance(cab)
        val propio = al.global || al.hosts.isEmpty()
        val destinoBase = sitioPorDefecto ?: ""
        val destinos: List<String> = if (propio) listOf(destinoBase) else al.hosts.take(MAX_SITIOS)
        val h = Hoja(act, paleta, false)
        h.encabezado("Importar script")
        h.nota(
            "Revisa lo que hace antes de instalarlo. Un script de otra persona puede hacer lo que quiera en las páginas donde se ejecuta, " +
                "incluidas tus sesiones. Instálalo solo si lo entiendes o confías en quien lo hizo."
        )
        h.etiqueta("Nombre")
        val nombre = h.campo("Nombre del script", cab.nombre)
        val campoSitio: android.widget.EditText? = if (propio && sitioPorDefecto == null) {
            h.etiqueta("¿En qué sitio se instala? (ej. songsterr.com)")
            h.campo("sitio.com", "")
        } else {
            h.fila("Se instalará en", destinos.joinToString(", "), null, false, "🌐") {}
            null
        }
        h.fila("Páginas", Userscripts.resumenPaginas(cab), null, false, "📄") {}
        h.fila("Cuándo arranca", Userscripts.resumenArranque(cab), null, false, "⏱") {}
        if (!cab.hay) h.nota("No lleva cabecera de userscript: se ejecutará en todo el sitio, al terminar de cargar la página.")
        val dondeTexto = if (sitioPorDefecto == null) "el sitio que indiques" else destinoBase
        var comoGlobal = false
        if (al.global) {
            h.nota("⚠ Pide ejecutarse en todas las páginas. Por defecto se instala solo en $dondeTexto; si quieres, puedes instalarlo para todos los sitios.")
            h.interruptor("Instalar para todos los sitios", "Se ejecutará en cualquier página (menos los sitios que excluyas)", false) { v -> comoGlobal = v }
            val permisos = permisosDe(cab)
            h.nota(
                "Como script global podrá: " + (if (permisos.isEmpty()) "solo leer y cambiar las páginas donde se ejecute" else permisos.joinToString(", ")) +
                    ". Verá todo lo que leas y escribas en esas páginas."
            )
        }
        if (al.indeterminado && !al.global) h.nota("⚠ Algún @match no se pudo leer; se instalará en $dondeTexto.")
        if (al.hosts.size > MAX_SITIOS) h.nota("⚠ Nombra " + al.hosts.size + " sitios: se instalará solo en los " + MAX_SITIOS + " primeros.")
        for (a in Userscripts.avisos(cab, texto)) h.nota("⚠ $a")
        h.etiqueta("Código")
        val vista = h.campoMultilinea("", texto.take(VISTA_CODIGO) + (if (texto.length > VISTA_CODIGO) "\n… (" + (texto.length - VISTA_CODIGO) + " caracteres más)" else ""), 8)
        vista.keyListener = null
        vista.setTextIsSelectable(true)
        h.boton("Instalar") {
            var lista = destinos
            if (comoGlobal) {
                lista = listOf(ReglasUsuario.GLOBAL)
            } else if (campoSitio != null) {
                val escrito = ReglasUsuario.clave(Omnibox.hostDe(campoSitio.text.toString().trim().let { if (it.contains("://")) it else "https://$it" }))
                if (escrito.isEmpty() || !escrito.contains('.')) {
                    g.avisar("Escribe el sitio donde instalarlo (por ejemplo songsterr.com)")
                    return@boton
                }
                lista = listOf(escrito)
            }
            if (comoGlobal) {
                val permisos = permisosDe(cab)
                android.app.AlertDialog.Builder(act)
                    .setTitle("Instalar para todos los sitios")
                    .setMessage(
                        "«" + nombre.text.toString().ifBlank { cab.nombre.ifBlank { "Script" } } + "» se ejecutará en TODAS las páginas http/https" +
                            (if (permisos.isEmpty()) "." else " y podrá: " + permisos.joinToString(", ") + ".") +
                            "\n\nPodrás excluir sitios (banco, pagos) desde Todos mis scripts o desde «Personalizar este sitio». ¿Instalarlo?"
                    )
                    .setPositiveButton("Instalar") { _, _ -> h.cerrar(); instalarEn(lista, texto, nombre.text.toString(), alTerminar) }
                    .setNegativeButton("Cancelar", null)
                    .show()
                return@boton
            }
            h.cerrar()
            instalarEn(lista, texto, nombre.text.toString(), alTerminar)
        }
        h.boton("Cancelar") {
            h.cerrar()
            alTerminar?.invoke()
        }
        h.mostrar()
    }

    /** Frases cortas de lo que el script puede hacer además de tocar la página (según sus @grant y @connect). */
    private fun permisosDe(cab: CabeceraUserscript): List<String> {
        val r = ArrayList<String>()
        if (Userscripts.pideRed(cab) && Userscripts.dominiosRed(cab).isNotEmpty()) r.add("enviar y pedir datos a " + Userscripts.dominiosRed(cab).joinToString(", "))
        if (Userscripts.tieneGrant(cab, "gm_openintab", "gm.openintab")) r.add("abrir pestañas")
        if (Userscripts.tieneGrant(cab, "gm_notification", "gm.notification")) r.add("mostrar avisos")
        if (Userscripts.tieneGrant(cab, "gm_setclipboard", "gm.setclipboard")) r.add("copiar al portapapeles")
        if (Userscripts.tieneGrant(cab, "gm_download", "gm.download")) r.add("descargar archivos")
        return r
    }

    private fun instalarEn(lista: List<String>, texto: String, nombre: String, alTerminar: (() -> Unit)?) {
        run {
            var n = 0
            for (d in lista) {
                if (ReglasUsuario.scriptsDe(d).any { it.js == texto.trim() }) continue
                if (ReglasUsuario.agregarJs(d, texto, nombre) != null) n++
            }
            g.reinstalar()
            g.avisar(
                if (n == 0) "Ya estaba instalado (o no cabe)"
                else if (lista.size == 1 && lista[0] == ReglasUsuario.GLOBAL) "Instalado para todos los sitios. Abre las páginas en pestañas nuevas"
                else "Instalado en $n " + (if (n == 1) "sitio" else "sitios") + ". Recarga la página"
            )
            alTerminar?.invoke()
        }
    }
}
