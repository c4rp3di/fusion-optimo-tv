package com.optimo.navegador

import android.app.Activity
import android.net.Uri
import java.io.File

/** Lo que el control de archivos locales necesita de MainActivity. */
interface AnfitrionControlLocales : ConAviso {
    fun pestanas(): List<Pestana>

    /** Crea una pestaña normal sin dirección (para abrir una copia local); null si no se pudo. */
    fun crearPestanaLocal(): Pestana?
    fun activar(p: Pestana)

    /** Refresca el aviso de «aplicaciones web abiertas» de la barra. */
    fun refrescarAvisoApps()
    fun nuevoDialogo(): DialogoHoja
    fun opciones(titulo: String?, items: List<Pair<String, () -> Unit>>)
}

/**
 * Archivos .html del dispositivo («abrir con Optimo») y aplicaciones web locales: elegir cómo abrirlos (copia temporal o
 * guardada, con o sin scripts), registrar y localizar las copias, identificar copias idénticas por su huella, mantener la
 * carpeta de copias locales y los marcadores de archivos locales. Es el código que antes estaba en MainActivity.
 */
class ControlLocales(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val marcadores: Marcadores,
    private val g: AnfitrionControlLocales
) {
    // ---------------------------------------------------------------- archivos .html del dispositivo (abrir con Optimo)

    private val MAX_ARCHIVO_LOCAL = 20L * 1024 * 1024

    /** Nombre legible del archivo (el del gestor de archivos si lo da), limpio para mostrar y para usarlo de título. */
    private fun nombreDeArchivo(uri: Uri): String {
        var nombre: String? = null
        try {
            if (uri.scheme == "content") {
                act.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) nombre = c.getString(0)
                    Unit
                }
            }
        } catch (e: Exception) {
            nombre = null
        }
        if (nombre.isNullOrBlank()) nombre = uri.lastPathSegment
        val limpio = (nombre ?: "archivo.html").replace(Regex("[^\\p{L}\\p{N} ._()\\-]"), "_")
        return if (limpio.isBlank()) "archivo.html" else limpio.take(80)
    }

    /** ¿Hay un <script en los primeros 4 MB del archivo? Sirve para avisar antes de abrirlo con JavaScript. */
    private fun contieneScripts(archivo: File): Boolean {
        return try {
            archivo.inputStream().use { ins ->
                val buf = ByteArray(4 * 1024 * 1024)
                var leidos = 0
                while (leidos < buf.size) {
                    val n = ins.read(buf, leidos, buf.size - leidos)
                    if (n < 0) break
                    leidos += n
                }
                String(buf, 0, leidos, Charsets.ISO_8859_1).lowercase().contains("<script")
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Un .html del dispositivo abierto desde otra app (gestor de archivos, descargas…). Se copia a la caché (máximo 20 MB) y se muestra
     * en el visor sin red. Los recursos de la misma carpeta (imágenes, estilos) no se cargan: Android solo da acceso al archivo.
     */
    /** Con «Rechazar rutas a datos privados» (Protección) activado, rechaza, sin preguntar nada, las rutas `file://` que apuntan a los datos privados de Optimo (ajustes, sesión, bases de datos). */
    fun rutaPropia(uri: Uri): Boolean {
        if (uri.scheme != "file") return false
        val ruta = try { File(uri.path ?: "").canonicalPath } catch (e: Exception) { "" }
        val propias = listOfNotNull(act.applicationInfo.dataDir, act.filesDir.parent).map { File(it).canonicalPath }
        return ruta.isEmpty() || propias.any { ruta == it || ruta.startsWith(it + File.separator) }
    }

    fun abrirArchivoLocal(uri: Uri, tipo: String?) {
        val nombre = nombreDeArchivo(uri)
        val minuscula = nombre.lowercase()
        val esZip = tipo == "application/zip" || tipo == "application/x-zip-compressed" || minuscula.endsWith(".zip")
        if (esZip) {
            // Un .zip: se ofrece instalarlo como aplicación local (la hoja de siempre, con confirmación).
            InstalarApp.desdeUri(act, paleta, ajustes, uri) { g.refrescarAvisoApps() }
            return
        }
        val esHtml = tipo == "text/html" || tipo == "application/xhtml+xml" ||
            minuscula.endsWith(".html") || minuscula.endsWith(".htm") || minuscula.endsWith(".xhtml")
        if (!esHtml) {
            g.avisar("Optimo solo abre archivos HTML desde el dispositivo")
            return
        }
        val delDispositivo = origenDelDispositivo(uri)
        origenLocalTexto = (uri.scheme ?: "?") + "://" + (uri.authority ?: "")
        Thread {
            var archivo: File? = null
            var error: String? = null
            try {
                val dir = File(act.cacheDir, "local")
                dir.mkdirs()
                val limite = System.currentTimeMillis() - 12 * 3600000L
                dir.listFiles()?.forEach { f ->
                    if (f.lastModified() < limite && !AppLocal.enUso(f)) f.delete()
                }
                val destino = File(dir, System.currentTimeMillis().toString() + ".html")
                val entrada = act.contentResolver.openInputStream(uri)
                if (entrada == null) {
                    error = "No se pudo leer el archivo"
                } else {
                    entrada.use { ins ->
                        destino.outputStream().use { out ->
                            val buf = ByteArray(16384)
                            var total = 0L
                            while (true) {
                                val n = ins.read(buf)
                                if (n < 0) break
                                total += n
                                if (total > MAX_ARCHIVO_LOCAL) {
                                    error = "El archivo es demasiado grande (máximo 20 MB)"
                                    break
                                }
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    if (error == null) archivo = destino else destino.delete()
                }
            } catch (e: Exception) {
                error = "No se pudo leer el archivo"
            }
            val a = archivo
            val err = error
            val conScripts = if (a != null) contieneScripts(a) else false
            act.runOnUiThread {
                if (a == null) g.avisar(err ?: "No se pudo leer el archivo") else decidirScriptsLocal(a, nombre, conScripts, delDispositivo)
            }
        }.start()
    }

    /**
     * ¿El archivo es del propio dispositivo (lo abrió el usuario desde un gestor de archivos) y no viene de correo, mensajería, la nube u otra
     * app? Se da por bueno el almacenamiento interno o la tarjeta vía el proveedor de documentos del sistema. La carpeta Descargas cuenta
     * como del dispositivo según el ajuste «Descargas cuenta como del dispositivo» (Menú › General). Cualquier otro proveedor cuenta como
     * «de fuera». Es una heurística: Android no dice de dónde vino un archivo.
     */
    /** Origen del último .html abierto (esquema y proveedor), para explicar por qué se pregunta. */
    private var origenLocalTexto = ""

    private fun origenDelDispositivo(uri: Uri): Boolean {
        val descargas = ajustes.htmlDescargasConfianza
        fun enDescargas(ruta: String) = ruta.lowercase().replace('\\', '/').split('/', ':').any { it == "download" || it == "downloads" }
        return try {
            when (uri.scheme?.lowercase()) {
                "file" -> descargas || !enDescargas(uri.path ?: "")
                "content" -> {
                    val aut = (uri.authority ?: "").lowercase()
                    when {
                        aut == "com.android.providers.downloads.documents" || aut == "downloads" -> descargas
                        aut == "com.android.externalstorage.documents" ->
                            descargas || !enDescargas(android.provider.DocumentsContract.getDocumentId(uri))
                        aut == "media" || aut == "com.android.providers.media.documents" -> {
                            // MediaStore: la carpeta sale de la ruta o de la ruta relativa, si el sistema la da
                            var ruta = uri.toString()
                            try {
                                act.contentResolver.query(uri, arrayOf("relative_path", "_data"), null, null, null)?.use { c ->
                                    if (c.moveToFirst()) for (k in 0 until c.columnCount) ruta += "/" + (c.getString(k) ?: "")
                                }
                            } catch (e: Exception) {
                            }
                            descargas || !enDescargas(ruta)
                        }
                        aut.startsWith(act.packageName) -> true
                        // Gestores de archivos (Archivos de Google, Samsung, MiXplorer…): no dicen la carpeta, se decide por la ruta del enlace
                        aut.contains("documentsui") || aut.contains("myfiles") || aut.contains("filemanager") ||
                            aut.contains("nbu.files") || aut.contains("gestorarchivos") || aut.contains("archivos") || aut.contains("mixplorer") || aut.contains("explorer") ->
                            descargas || !enDescargas(Uri.decode(uri.path ?: ""))
                        else -> false
                    }
                }
                else -> false
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun decidirScriptsLocal(archivo: File, nombre: String, conScripts: Boolean, delDispositivo: Boolean) {
        if (!conScripts) {
            abrirLocal(archivo, nombre, false)
            return
        }
        val modo = ajustes.htmlLocalModo
        when {
            modo == 1 -> {
                abrirLocal(archivo, nombre, false)
                return
            }
            modo == 2 -> {
                abrirLocal(archivo, nombre, true)
                return
            }
            modo == 3 && delDispositivo -> {
                abrirLocalApp(archivo, nombre, AppLocal.espacioPorDefecto(nombre))
                return
            }
        }
        val opciones = arrayOf(
            "Aplicación web: con almacenamiento y red, como en otro navegador",
            "Con JavaScript, sin red ni almacenamiento",
            "Sin JavaScript"
        )
        g.nuevoDialogo()
            .setTitle(nombre + (if (modo == 3) " viene de fuera (" + origenLocalTexto + ") y contiene JavaScript" else " contiene JavaScript"))
            .setItems(opciones) { _, i ->
                when (i) {
                    0 -> pedirEspacioApp(archivo, nombre)
                    1 -> abrirLocal(archivo, nombre, true)
                    else -> abrirLocal(archivo, nombre, false)
                }
            }
            .setNegativeButton("Cancelar") { _, _ -> archivo.delete() }
            .setOnCancelListener { archivo.delete() }
            .show()
    }

    /** Confirmación de «Aplicación web»: avisa de lo que puede hacer el archivo y deja elegir el espacio de datos. */
    private fun pedirEspacioApp(archivo: File, nombre: String) {
        val campo = android.widget.EditText(act)
        campo.setSingleLine(true)
        campo.setText(AppLocal.espacioPorDefecto(nombre))
        campo.setSelection(campo.text.length)
        g.nuevoDialogo()
            .sinFocoInicial()
            .setTitle("Abrir como aplicación web")
            .setMessage(
                "Este archivo podrá usar internet y guardar datos en Optimo, como una web. Ábrelo solo si confías en él.\n\n" +
                    "Espacio de datos: los archivos con el mismo espacio comparten sus datos. Usa el mismo nombre para las versiones de una " +
                    "misma aplicación y verán los mismos proyectos.\n\n" +
                    "«Borrar cookies y datos de sitios» también borra estos datos."
            )
            .setView(campo)
            .setPositiveButton("Abrir") { _, _ -> abrirLocalApp(archivo, nombre, campo.text.toString()) }
            .setNegativeButton("Cancelar") { _, _ -> archivo.delete() }
            .setOnCancelListener { archivo.delete() }
            .show()
    }

    /**
     * Abre el archivo como aplicación web (ver [AppLocal]): origen https propio por espacio, con IndexedDB/localStorage, red y descargas blob:.
     * Sin historial, sin sesión y sin suspensión. Al guardar el marcador (☆) se recuerda el espacio.
     */
    private fun abrirLocalApp(archivo: File, nombre: String, espacio: String, urlMarcador: String = "") {
        val q = g.crearPestanaLocal()
        if (q == null) {
            archivo.delete()
            return
        }
        val esp = AppLocal.limpiarEspacio(espacio).ifEmpty { "aplicacion" }
        q.archivoLocal = true
        q.appWeb = true
        q.appEspacio = esp
        q.appNombre = AppLocal.nombreSeguro(nombre)
        q.appHost = AppLocal.host(esp)
        q.permitirJs = true
        q.archivoRuta = archivo.absolutePath
        q.urlLocal = urlMarcador
        q.url = AppLocal.registrar(esp, q.appNombre, archivo)
        q.titulo = nombre
        g.activar(q)
        q.web?.loadUrl(q.url)
        // Se anota en Guardados › Aplicaciones y se guarda una copia para poder abrirla desde allí.
        AppLocal.anotar(esp, q.appNombre, urlMarcador)
        if (urlMarcador.isEmpty()) {
            val copia = guardarLocalPermanente(q)
            if (copia != null) AppLocal.actualizarCopia(esp, copia)
        }
    }

    /** Quita una aplicación de Guardados › Aplicaciones y borra su copia, salvo que un marcador u otra aplicación la use. Sus datos no se tocan. */
    fun quitarAppRegistrada(espacio: String) {
        val a = AppLocal.registradas().firstOrNull { it.espacio == espacio } ?: return
        AppLocal.olvidar(espacio)
        if (a.copia.isEmpty()) return
        val nombre = Uri.parse(a.copia).lastPathSegment ?: ""
        val usada = marcadores.todos().any { esMarcadorLocal(it.url) && Uri.parse(it.url).lastPathSegment == nombre } ||
            AppLocal.registradas().any { it.copia.isNotEmpty() && Uri.parse(it.copia).lastPathSegment == nombre }
        if (ID_LOCAL.matches(nombre) && !usada) File(dirLocales(), nombre).delete()
        for (q in g.pestanas()) {
            if (q.urlLocal == a.copia) q.urlLocal = ""
        }
    }

    /** Abre la copia en una pestaña visor: sin red, sin almacenamiento y sin historial; los enlaces se abren en una pestaña normal. */
    private fun abrirLocal(archivo: File, nombre: String, conJs: Boolean, urlMarcador: String = "") {
        val q = g.crearPestanaLocal()
        if (q == null) {
            archivo.delete()
            return
        }
        q.sinConexion = true
        q.archivoLocal = true
        q.permitirJs = conJs
        q.archivoRuta = archivo.absolutePath
        q.urlLocal = urlMarcador
        q.url = "file:///" + nombre.replace('/', '_')
        q.titulo = nombre
        g.activar(q)
        q.web?.loadUrl("file://" + archivo.absolutePath)
    }

    // ---------------------------------------------------------------- marcadores de archivos .html del dispositivo

    private val PREFIJO_LOCAL = "optimo://local/"
    private val ID_LOCAL = Regex("[0-9a-f]{8,32}\\.html")
    private val MAX_LOCALES_TOTAL = 200L * 1024 * 1024

    fun esMarcadorLocal(url: String): Boolean = url.startsWith(PREFIJO_LOCAL)

    private fun dirLocales(): File = File(act.filesDir, "locales")

    /**
     * Dirección del marcador de la pestaña. En un archivo local es optimo://local/<id>.html (con #js si se permitió su JavaScript).
     * [crear]: hace la copia permanente del archivo si todavía no existe (el archivo de la caché se borra a las 12 horas).
     */
    fun urlMarcador(p: Pestana, crear: Boolean): String {
        if (!p.archivoLocal) return p.url
        if (p.urlLocal.isNotEmpty()) return p.urlLocal
        return if (crear) (guardarLocalPermanente(p) ?: "") else ""
    }

    private fun guardarLocalPermanente(p: Pestana): String? {
        val origen = File(p.archivoRuta)
        if (!origen.exists()) {
            g.avisar("El archivo ya no está disponible: ábrelo de nuevo desde el gestor de archivos")
            return null
        }
        val dir = dirLocales()
        dir.mkdirs()
        var total = 0L
        dir.listFiles()?.forEach { f -> total += f.length() }
        if (total + origen.length() > MAX_LOCALES_TOTAL) {
            g.avisar("Ya hay 200 MB de archivos guardados en marcadores: borra alguno")
            return null
        }
        val sufijo = if (p.appWeb) "#app=" + p.appEspacio else if (p.permitirJs) "#js" else ""
        // Si ya hay una copia idéntica (mismo contenido) se reutiliza en vez de guardar otra.
        val igual = buscarLocalIdentico(origen)
        if (igual != null) {
            val url = PREFIJO_LOCAL + igual + sufijo
            p.urlLocal = url
            return url
        }
        val id = java.lang.Long.toHexString(System.currentTimeMillis()) + java.lang.Integer.toHexString(java.util.Random().nextInt(0xFFFF) + 0x1000)
        val destino = File(dir, id + ".html")
        return try {
            origen.copyTo(destino, false)
            val url = PREFIJO_LOCAL + id + ".html" + sufijo
            p.urlLocal = url
            url
        } catch (e: Exception) {
            destino.delete()
            g.avisar("No se pudo guardar el archivo")
            null
        }
    }

    private fun huellaArchivo(f: File): String? = try {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (e: Exception) {
        null
    }

    /** Nombre («<id>.html») de una copia permanente con el mismo contenido que [origen], o null. Solo se calcula la huella si coincide el tamaño. */
    private fun buscarLocalIdentico(origen: File): String? {
        val candidatos = dirLocales().listFiles()?.filter { it.isFile && ID_LOCAL.matches(it.name) && it.length() == origen.length() }
        if (candidatos.isNullOrEmpty()) return null
        val h = huellaArchivo(origen) ?: return null
        for (f in candidatos) {
            if (huellaArchivo(f) == h) return f.name
        }
        return null
    }

    /** Quita el marcador y, si era de un archivo local, borra su copia permanente (salvo que otro marcador la comparta). */
    fun quitarMarcadorUrl(url: String) {
        marcadores.quitar(url)
        if (esMarcadorLocal(url)) {
            val nombre = Uri.parse(url).lastPathSegment ?: ""
            val compartida = marcadores.todos().any { it.url != url && esMarcadorLocal(it.url) && Uri.parse(it.url).lastPathSegment == nombre } ||
                AppLocal.registradas().any { it.copia.isNotEmpty() && Uri.parse(it.copia).lastPathSegment == nombre }
            if (ID_LOCAL.matches(nombre) && !compartida) File(dirLocales(), nombre).delete()
            for (q in g.pestanas()) {
                if (q.urlLocal == url) q.urlLocal = ""
            }
        }
    }

    /** Abre un marcador de archivo local: copia la permanente a la caché y la muestra en el visor sin red. */
    fun abrirMarcadorLocal(url: String) {
        val u = Uri.parse(url)
        val nombre = u.lastPathSegment ?: ""
        if (!ID_LOCAL.matches(nombre)) {
            g.avisar("Marcador no válido")
            return
        }
        val permanente = File(dirLocales(), nombre)
        if (!permanente.exists()) {
            g.avisar("El archivo de este marcador ya no está en este dispositivo")
            return
        }
        val titulo = marcadores.buscar(url)?.titulo ?: nombre
        val conJs = u.fragment == "js"
        val espacioApp = u.fragment?.takeIf { it.startsWith("app=") }?.substring(4)
        Thread {
            var copia: File? = null
            try {
                val dir = File(act.cacheDir, "local")
                dir.mkdirs()
                val destino = File(dir, System.currentTimeMillis().toString() + ".html")
                permanente.copyTo(destino, true)
                copia = destino
            } catch (e: Exception) {
                copia = null
            }
            val c = copia
            act.runOnUiThread {
                if (c == null) g.avisar("No se pudo abrir el archivo")
                else if (espacioApp != null) abrirLocalApp(c, titulo.ifBlank { nombre }, espacioApp, url)
                else abrirLocal(c, titulo.ifBlank { nombre }, conJs, url)
            }
        }.start()
    }

    /** Al arrancar: borra las copias permanentes sin marcador (de más de un día, por si se estaba guardando alguna). */
    fun limpiarLocalesHuerfanos() {
        val archivos = dirLocales().listFiles() ?: return
        val usados = HashSet<String>()
        for (e in marcadores.todos()) {
            if (esMarcadorLocal(e.url)) usados.add(Uri.parse(e.url).lastPathSegment ?: "")
        }
        for (app in AppLocal.registradas()) {
            if (app.copia.isNotEmpty()) usados.add(Uri.parse(app.copia).lastPathSegment ?: "")
        }
        val limite = System.currentTimeMillis() - 24 * 3600000L
        for (f in archivos) {
            if (!usados.contains(f.name) && f.lastModified() < limite) f.delete()
        }
    }
}
