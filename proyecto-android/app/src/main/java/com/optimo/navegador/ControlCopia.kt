package com.optimo.navegador

import android.app.Activity
import android.content.Intent
import android.net.Uri
import org.json.JSONObject

/** Lo que la copia de seguridad necesita de MainActivity. */
interface AnfitrionControlCopia : ConAviso, ConAnuncios {
    /** Lista de opciones (en el panel lateral): título y (texto, acción). */
    fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>)
    fun nuevoDialogo(): DialogoHoja
}

/**
 * Copia de seguridad: exporta a un archivo JSON (marcadores, reglas de sitios y anuncios, y ajustes) e importa una copia hecha
 * antes, validándola y pidiendo confirmación. El resultado del selector de archivos llega a MainActivity (`onActivityResult`),
 * que lo entrega a [escribir] o [leer] con el código de petición correspondiente.
 *
 * También comparte e importa las reglas y ajustes de UN sitio (archivo pequeño `optimo-sitio-…json`): [compartirSitio], [importarSitio],
 * [escribirSitio] y [leerSitio]. Al importar, solo se aplica al sitio que declara el archivo y nunca pisa lo que ya tengas.
 */
class ControlCopia(
    private val act: Activity,
    private val ajustes: Ajustes,
    private val marcadores: Marcadores,
    private val g: AnfitrionControlCopia
) {
    companion object {
        const val REQ_EXPORTAR = 106
        const val REQ_IMPORTAR = 107
        const val REQ_EXPORTAR_SITIO = 109
        const val REQ_IMPORTAR_SITIO = 110
        private const val MAX_SITIO = 1024 * 1024
    }

    private var sitioPorExportar: String? = null
    private var alTerminarSitio: (() -> Unit)? = null

    fun mostrar() {
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(Pair<String, () -> Unit>("Exportar a un archivo…", { confirmarExportar() }))
        items.add(Pair<String, () -> Unit>("Importar desde un archivo…", { elegirArchivoCopia() }))
        g.opciones("Copia de seguridad\nMarcadores, reglas de sitios y anuncios, y ajustes. No incluye historial, cookies ni permisos de sitios.", items)
    }

    private fun confirmarExportar() {
        g.nuevoDialogo()
            .setTitle("Exportar copia")
            .setMessage(
                "El archivo se guarda SIN cifrar (texto legible) con tus marcadores, reglas y ajustes. " +
                    "Guárdalo en un sitio privado y no lo compartas. No incluye historial, cookies, contraseñas ni permisos."
            )
            .setPositiveButton("Exportar") { _, _ ->
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "application/json"
                i.putExtra(
                    Intent.EXTRA_TITLE,
                    "optimo-copia-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".json"
                )
                try {
                    act.startActivityForResult(i, REQ_EXPORTAR)
                } catch (e: Exception) {
                    g.avisar("Este móvil no tiene selector de archivos")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun elegirArchivoCopia() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        try {
            act.startActivityForResult(i, REQ_IMPORTAR)
        } catch (e: Exception) {
            g.avisar("Este móvil no tiene selector de archivos")
        }
    }

    fun escribir(uri: Uri) {
        try {
            val j = JSONObject()
            j.put("optimo", 1)
            j.put("fecha", System.currentTimeMillis())
            j.put("ajustes", ajustes.exportarJson())
            j.put("marcadores", marcadores.exportarJson())
            j.put("reglas", ReglasUsuario.exportarJson())
            val bytes = j.toString(2).toByteArray(Charsets.UTF_8)
            val salida = act.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("sin salida")
            salida.use { it.write(bytes) }
            g.avisar("Copia guardada (" + (bytes.size / 1024 + 1) + " KB)")
        } catch (e: Exception) {
            g.avisar("No se pudo guardar la copia")
        }
    }

    /** Lee el archivo [uri] como JSON (máx. [max] bytes); null si no se puede leer o no es JSON. */
    private fun leerJson(uri: Uri, max: Int): JSONObject? = try {
        val entrada = act.contentResolver.openInputStream(uri) ?: throw java.io.IOException("sin entrada")
        val buf = java.io.ByteArrayOutputStream()
        entrada.use { f ->
            val b = ByteArray(8192)
            while (true) {
                val n = f.read(b)
                if (n < 0) break
                buf.write(b, 0, n)
                if (buf.size() > max) throw java.io.IOException("demasiado grande")
            }
        }
        JSONObject(buf.toString("UTF-8"))
    } catch (e: Exception) {
        null
    }

    /** Lee y valida la copia (máx. 5 MB) y pide confirmación antes de aplicarla. Si es un archivo de un sitio, lo trata como tal. */
    fun leer(uri: Uri) {
        val j = leerJson(uri, 5 * 1024 * 1024)
        if (j != null && j.optInt("optimo_sitio", 0) == 1) {
            confirmarSitio(j, null)
            return
        }
        if (j == null || j.optInt("optimo", 0) != 1) {
            g.avisar("No es una copia válida de Optimo")
            return
        }
        val nM = j.optJSONObject("marcadores")?.optJSONArray("marcadores")?.length() ?: 0
        val r = j.optJSONObject("reglas")
        val nR = (r?.optJSONArray("ocultar")?.length() ?: 0) + (r?.optJSONArray("estilos")?.length() ?: 0) +
            (r?.optJSONArray("dominios")?.length() ?: 0) + (r?.optJSONArray("scripts")?.length() ?: 0) +
            (r?.optJSONArray("urls")?.length() ?: 0) + (r?.optJSONArray("toques")?.length() ?: 0)
        val nJs = r?.optJSONArray("scripts")?.length() ?: 0
        val nToq = r?.optJSONArray("toques")?.length() ?: 0
        val nA = j.optJSONObject("ajustes")?.optJSONArray("valores")?.length() ?: 0
        g.nuevoDialogo()
            .setTitle("Importar copia")
            .setMessage(
                "La copia tiene " + nM + " marcadores, " + nR + " reglas y " + nA + " ajustes.\n\n" +
                    "Marcadores y reglas se AÑADEN a los que ya tienes (no se borra nada ni se duplican los repetidos). " +
                    "Los ajustes de la copia sustituyen a los actuales. Importa solo copias que hayas hecho tú." +
                    (if (nJs > 0) "\n\nATENCIÓN: incluye " + nJs + (if (nJs == 1) " script propio" else " scripts propios") + " que se ejecutarán en esos sitios." else "") +
                    (if (nToq > 0) "\n\nIncluye " + nToq + (if (nToq == 1) " toque automático" else " toques automáticos") + ": Optimo tocará solo esos elementos." else "")
            )
            .setPositiveButton("Importar") { _, _ ->
                try {
                    val ra = ajustes.importarJson(j.optJSONObject("ajustes") ?: JSONObject())
                    val rm = marcadores.importarJson(j.optJSONObject("marcadores") ?: JSONObject())
                    val rr = ReglasUsuario.importarJson(j.optJSONObject("reglas") ?: JSONObject())
                    g.avisar("Importado: " + rm.second + " marcadores, " + rr + " reglas, " + ra + " ajustes. Reinicia Optimo para aplicarlo todo")
                } catch (e: Exception) {
                    g.avisar("No se pudo importar la copia")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------------------------------------------------------- reglas y ajustes de un solo sitio

    /** Pide confirmación y guarda en un archivo las reglas y ajustes propios de [sitio] para compartirlos. */
    fun compartirSitio(sitio: String) {
        val h = ReglasUsuario.clave(sitio)
        val reglas = ReglasUsuario.exportarSitioJson(h)
        val nR = ReglasUsuario.contarSitio(reglas)
        val nA = ajustes.contarSitioJson(ajustes.exportarSitioJson(h))
        if (nR + nA == 0) {
            g.avisar("Este sitio no tiene reglas ni ajustes propios que compartir")
            return
        }
        val nJs = reglas.optJSONArray("scripts")?.length() ?: 0
        val nToq = reglas.optJSONArray("toques")?.length() ?: 0
        g.nuevoDialogo()
            .setTitle("Compartir reglas de " + h)
            .setMessage(
                "Se guardará un archivo con " + nR + " reglas y " + nA + " ajustes propios de " + h + " (solo lo guardado para ese sitio). " +
                    "No lleva marcadores, historial, cookies ni tus dominios bloqueados. Va SIN cifrar. " +
                    "Después envíalo desde tu gestor de archivos." +
                    (if (nJs > 0) "\n\nIncluye " + nJs + (if (nJs == 1) " script propio" else " scripts propios") + ": revisa que no contenga nada privado." else "") +
                    (if (nToq > 0) "\n\nIncluye " + nToq + (if (nToq == 1) " toque automático." else " toques automáticos.") else "")
            )
            .setPositiveButton("Guardar archivo") { _, _ ->
                sitioPorExportar = h
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT)
                i.addCategory(Intent.CATEGORY_OPENABLE)
                i.type = "application/json"
                i.putExtra(Intent.EXTRA_TITLE, "optimo-sitio-" + h.replace(Regex("[^A-Za-z0-9.-]"), "-") + ".json")
                try {
                    act.startActivityForResult(i, REQ_EXPORTAR_SITIO)
                } catch (e: Exception) {
                    sitioPorExportar = null
                    g.avisar("Este móvil no tiene selector de archivos")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    fun escribirSitio(uri: Uri) {
        val h = sitioPorExportar
        sitioPorExportar = null
        if (h == null) return
        try {
            val j = JSONObject()
            j.put("optimo_sitio", 1)
            j.put("sitio", h)
            j.put("fecha", System.currentTimeMillis())
            j.put("reglas", ReglasUsuario.exportarSitioJson(h))
            j.put("ajustes", ajustes.exportarSitioJson(h))
            val bytes = j.toString(2).toByteArray(Charsets.UTF_8)
            val salida = act.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException("sin salida")
            salida.use { it.write(bytes) }
            g.avisar("Guardado (" + (bytes.size / 1024 + 1) + " KB). Envíalo desde tu gestor de archivos")
        } catch (e: Exception) {
            g.avisar("No se pudo guardar el archivo")
        }
    }

    /** Abre el selector para importar un archivo de reglas de un sitio; [alTerminar] se llama si se importa algo. */
    fun importarSitio(alTerminar: () -> Unit) {
        alTerminarSitio = alTerminar
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        try {
            act.startActivityForResult(i, REQ_IMPORTAR_SITIO)
        } catch (e: Exception) {
            alTerminarSitio = null
            g.avisar("Este móvil no tiene selector de archivos")
        }
    }

    fun leerSitio(uri: Uri) {
        val alTerminar = alTerminarSitio
        alTerminarSitio = null
        val j = leerJson(uri, MAX_SITIO)
        if (j != null && j.optInt("optimo", 0) == 1 && j.optInt("optimo_sitio", 0) != 1) {
            g.avisar("Es una copia completa. Impórtala desde Menú › Copia de seguridad")
            return
        }
        if (j == null || j.optInt("optimo_sitio", 0) != 1) {
            g.avisar("No es un archivo de reglas de un sitio de Optimo")
            return
        }
        confirmarSitio(j, alTerminar)
    }

    /** Valida el archivo de un sitio, enseña qué trae y, si se acepta, lo aplica solo a ese sitio sin pisar lo existente. */
    private fun confirmarSitio(j: JSONObject, alTerminar: (() -> Unit)?) {
        val h = ReglasUsuario.clave(j.optString("sitio").trim())
        val valido = h.length in 3..253 && h.contains('.') && h.all { it.isLetterOrDigit() || it == '.' || it == '-' }
        if (!valido) {
            g.avisar("El archivo no indica un sitio válido")
            return
        }
        val reglas = ReglasUsuario.filtrarSitio(h, j.optJSONObject("reglas") ?: JSONObject())
        val ajs = j.optJSONObject("ajustes") ?: JSONObject()
        val nR = ReglasUsuario.contarSitio(reglas)
        val nA = ajustes.contarSitioJson(ajs)
        if (nR + nA == 0) {
            g.avisar("El archivo no trae nada para " + h)
            return
        }
        fun n(k: String): Int = reglas.optJSONArray(k)?.length() ?: 0
        val partes = ArrayList<String>()
        if (n("ocultar") > 0) partes.add(n("ocultar").toString() + " elementos ocultos")
        if (n("estilos") > 0) partes.add(n("estilos").toString() + " estilos")
        if (n("scripts") > 0) partes.add(n("scripts").toString() + " scripts")
        if (n("urls") > 0) partes.add(n("urls").toString() + " URL bloqueadas")
        if (n("toques") > 0) partes.add(n("toques").toString() + " toques automáticos")
        if (n("permisos") > 0) partes.add(n("permisos").toString() + " dominios permitidos")
        if (nA > 0) partes.add(nA.toString() + " ajustes del sitio")
        g.nuevoDialogo()
            .setTitle("Importar reglas de " + h)
            .setMessage(
                "Trae: " + partes.joinToString(", ") + ".\n\n" +
                    "Solo se aplica a " + h + ". Se AÑADE a lo que ya tienes: lo que ya esté decidido en este móvil para ese sitio no se cambia. " +
                    "Importa solo archivos de alguien de confianza." +
                    (if (n("scripts") > 0) "\n\nATENCIÓN: incluye " + n("scripts") + (if (n("scripts") == 1) " script propio" else " scripts propios") + " que se ejecutarán en ese sitio." else "") +
                    (if (n("toques") > 0) "\n\nIncluye " + n("toques") + (if (n("toques") == 1) " toque automático" else " toques automáticos") + ": Optimo tocará solo esos elementos." else "")
            )
            .setPositiveButton("Importar") { _, _ ->
                try {
                    val rr = ReglasUsuario.importarJson(reglas)
                    val ra = ajustes.importarSitioJson(h, ajs)
                    g.reinstalarAnuncios()
                    g.avisar("Importado en " + h + ": " + rr + " reglas y " + ra + " ajustes. Recarga las páginas abiertas de ese sitio")
                    alTerminar?.invoke()
                } catch (e: Exception) {
                    g.avisar("No se pudo importar")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
