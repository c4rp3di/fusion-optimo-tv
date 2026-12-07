package com.optimo.navegador

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Una aplicación instalada (1.63.0): una web abierta en su propia ventana (VentanaApp), con su icono, su tarea en Recientes y
 * un perfil de WebView propio (cookies y almacenamiento aislados de las pestañas y de las demás aplicaciones).
 *
 * [ambito]: dirección base (origen + ruta); lo que queda fuera se abre en Optimo. [modo]: 0 ventana sin barras, 1 con barra mínima.
 */
class AppInstalada(
    val id: String,
    var nombre: String,
    val inicio: String,
    val ambito: String,
    var colorTema: Int,
    var modo: Int,
    val manifiestoCreado: Boolean,
    var colorIcono: Int,
    var letra: String,
    /** Paquete local (1.64.0): sus archivos viven en el móvil y se sirven en una dirección falsa propia. */
    val local: Boolean = false
) {
    /** Nombre del perfil de WebView donde viven los datos de esta aplicación. */
    val perfil: String get() = "optimo_app_$id"

    val host: String get() = if (local) "archivo local" else Omnibox.hostDe(inicio)

    /** Al abrirla: false = página de inicio; true = la última donde estuvo (dentro del ámbito). */
    var recordar: Boolean = false
    var ultima: String = ""

    /** Paquete local servido por http (para apps que hablan con receptores o dispositivos http de la red; sin contexto seguro). */
    val esquemaHttp: Boolean get() = local && inicio.startsWith("http://")

    val hostLocal: String get() = "app-$id" + AppLocal.SUFIJO

    fun aJson(): JSONObject = JSONObject()
        .put("id", id).put("n", nombre).put("i", inicio).put("a", ambito).put("t", colorTema).put("m", modo)
        .put("c", manifiestoCreado).put("ci", colorIcono).put("l", letra).put("loc", local).put("r", recordar).put("u", ultima)

    companion object {
        fun deJson(o: JSONObject): AppInstalada? {
            val id = o.optString("id")
            if (!Regex("[a-z0-9]{6,16}").matches(id)) return null
            val inicio = o.optString("i")
            if (!inicio.startsWith("https://") && !inicio.startsWith("http://")) return null
            return AppInstalada(
                id, o.optString("n", "Aplicación").take(60), inicio, o.optString("a", inicio),
                o.optInt("t", 0), o.optInt("m", 0).coerceIn(0, 1), o.optBoolean("c", false),
                o.optInt("ci", Color.parseColor("#3949AB")), o.optString("l", "?").take(2), o.optBoolean("loc", false)
            ).also { it.recordar = o.optBoolean("r", false); it.ultima = o.optString("u", "").take(2000) }
        }
    }
}

/** Registro de las aplicaciones instaladas (prefs `optimo_pwas`) y de sus iconos (`filesDir/pwa_iconos/<id>.png`). */
object AppsInstaladas {
    const val ESQUEMA = "optimo-app"
    const val ACCION = "com.optimo.navegador.ABRIR_APP"
    const val TAM_ICONO = 432

    val COLORES = intArrayOf(
        Color.parseColor("#E57373"), Color.parseColor("#FFB74D"), Color.parseColor("#81C784"),
        Color.parseColor("#64B5F6"), Color.parseColor("#C0577A"), Color.parseColor("#BA68C8"), Color.parseColor("#A1887F")
    )

    private var app: Context? = null
    private val lista = ArrayList<AppInstalada>()
    private var cargado = false

    private fun prefs() = app!!.getSharedPreferences("optimo_pwas", Context.MODE_PRIVATE)

    @Synchronized
    fun iniciar(c: Context) {
        if (app == null) app = c.applicationContext
        if (cargado) return
        cargado = true
        PaquetesLocales.limpiarTemporales(c)
        try {
            val a = JSONArray(prefs().getString("lista", "[]"))
            for (i in 0 until a.length()) AppInstalada.deJson(a.getJSONObject(i))?.let { lista.add(it) }
        } catch (e: Exception) {
            // Registro dañado: se empieza vacío.
        }
    }

    @Synchronized
    private fun guardar() {
        val a = JSONArray()
        for (x in lista) a.put(x.aJson())
        prefs().edit().putString("lista", a.toString()).apply()
    }

    @Synchronized fun todas(): List<AppInstalada> = ArrayList(lista)
    @Synchronized fun obtener(id: String): AppInstalada? = lista.firstOrNull { it.id == id }

    /** ¿Hay una aplicación instalada cuyo ámbito contiene [url]? */
    @Synchronized fun paraUrl(url: String): AppInstalada? = lista.firstOrNull { dentroDelAmbito(it.ambito, url) }

    @Synchronized
    fun agregar(x: AppInstalada) {
        lista.removeAll { it.id == x.id }
        lista.add(x)
        guardar()
    }

    @Synchronized
    fun cambiarNombre(x: AppInstalada, nombre: String) {
        x.nombre = nombre.take(60)
        guardar()
    }

    /** Cambia el esquema (http/https) de una aplicación local. Cambia su origen: lo guardado en `localStorage`/IndexedDB del anterior no se ve. */
    @Synchronized
    fun cambiarEsquema(x: AppInstalada, http: Boolean): AppInstalada {
        if (!x.local || x.esquemaHttp == http) return x
        val de = if (http) "https://" else "http://"
        val a = if (http) "http://" else "https://"
        fun m(u: String) = if (u.startsWith(de)) a + u.removePrefix(de) else u
        val n = AppInstalada(x.id, x.nombre, m(x.inicio), m(x.ambito), x.colorTema, x.modo, x.manifiestoCreado, x.colorIcono, x.letra, true)
        n.recordar = x.recordar
        n.ultima = m(x.ultima)
        lista.removeAll { it.id == x.id }
        lista.add(n)
        guardar()
        subirVersion(x.id)
        return n
    }

    @Synchronized
    fun fijarRecordar(x: AppInstalada, v: Boolean) {
        x.recordar = v
        if (!v) x.ultima = ""
        guardar()
    }

    @Synchronized
    fun guardarUltima(x: AppInstalada, url: String) {
        if (!x.recordar || x.ultima == url) return
        x.ultima = url.take(2000)
        guardar()
    }

    private val versiones = HashMap<String, Int>()

    /** Cambia cuando se reemplazan los archivos de una aplicación local: su ventana abierta se recarga al volver a primer plano. */
    @Synchronized fun version(id: String): Int = versiones[id] ?: 0
    @Synchronized fun subirVersion(id: String) { versiones[id] = (versiones[id] ?: 0) + 1 }

    @Synchronized
    fun quitar(x: AppInstalada) {
        lista.removeAll { it.id == x.id }
        guardar()
    }

    fun nuevoId(): String {
        val abc = "abcdefghijklmnopqrstuvwxyz0123456789"
        val r = java.security.SecureRandom()
        return (1..10).map { abc[r.nextInt(abc.length)] }.joinToString("")
    }

    /** Misma web (sin «www.») y ruta dentro de la del ámbito. Solo https (y http para la red local, que ya pidió confirmación). */
    fun dentroDelAmbito(ambito: String, url: String): Boolean {
        return try {
            val a = Uri.parse(ambito)
            val u = Uri.parse(url)
            val es = u.scheme?.lowercase()
            if (es != "https" && es != "http") return false
            val ha = (a.host ?: return false).lowercase().removePrefix("www.")
            val hu = (u.host ?: return false).lowercase().removePrefix("www.")
            if (ha != hu) return false
            val ra = (a.path ?: "/").ifEmpty { "/" }
            val ru = (u.path ?: "/").ifEmpty { "/" }
            ru.startsWith(ra.substringBeforeLast('/') + "/") || ru == ra
        } catch (e: Exception) {
            false
        }
    }

    /** Mismo origen web exacto: esquema, host (sin equivalencia «www») y puerto efectivo. */
    fun origenExacto(a: String, b: String): Boolean {
        return try {
            val x = Uri.parse(a)
            val y = Uri.parse(b)
            val ex = x.scheme?.lowercase() ?: return false
            val ey = y.scheme?.lowercase() ?: return false
            if (ex != ey || (ex != "https" && ex != "http")) return false
            val hx = (x.host ?: return false).lowercase()
            val hy = (y.host ?: return false).lowercase()
            val px = if (x.port >= 0) x.port else if (ex == "https") 443 else 80
            val py = if (y.port >= 0) y.port else if (ey == "https") 443 else 80
            hx == hy && px == py
        } catch (e: Exception) {
            false
        }
    }

    /**
     * ¿[url] es del mismo origen que [ambito] (esquema, host —sin «www.»— y puerto)? Se usa para conceder cámara, micrófono y ubicación:
     * la ruta no cuenta (el permiso del WebView es por origen), pero otro esquema o puerto sí es otro origen.
     */
    fun mismoOrigen(ambito: String, url: String): Boolean {
        return try {
            val a = Uri.parse(ambito)
            val u = Uri.parse(url)
            val ea = a.scheme?.lowercase() ?: return false
            val eu = u.scheme?.lowercase() ?: return false
            if (ea != eu || (ea != "https" && ea != "http")) return false
            val ha = (a.host ?: return false).lowercase().removePrefix("www.")
            val hu = (u.host ?: return false).lowercase().removePrefix("www.")
            val pa = if (a.port >= 0) a.port else if (ea == "https") 443 else 80
            val pu = if (u.port >= 0) u.port else if (eu == "https") 443 else 80
            ha == hu && pa == pu
        } catch (e: Exception) {
            false
        }
    }

    /** Intent que abre la aplicación (acceso directo, lanzador de Optimo). La dirección distinta de cada una da una tarea distinta. */
    fun intentAbrir(c: Context, x: AppInstalada): Intent =
        Intent(c, VentanaApp::class.java).setAction(ACCION).setData(Uri.parse("$ESQUEMA://${x.id}"))

    // ---------------------------------------------------------------- iconos

    fun archivoIcono(x: AppInstalada): File = File(File(app!!.filesDir, "pwa_iconos"), x.id + ".png")

    fun icono(x: AppInstalada): Bitmap? {
        val f = archivoIcono(x)
        if (f.exists()) {
            try { BitmapFactory.decodeFile(f.path)?.let { return it } } catch (e: Throwable) { }
        }
        return iconoDeLetra(x.letra, x.colorIcono)
    }

    fun guardarIcono(x: AppInstalada, b: Bitmap) {
        val f = archivoIcono(x)
        f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun borrarIcono(x: AppInstalada) {
        try { archivoIcono(x).delete() } catch (e: Exception) { }
    }

    /** Icono adaptable de 432 px: fondo de color a toda la superficie y la letra en la zona segura (el centro). */
    fun iconoDeLetra(letra: String, color: Int): Bitmap {
        val b = Bitmap.createBitmap(TAM_ICONO, TAM_ICONO, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(color)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = if (luminancia(color) > 0.6f) Color.parseColor("#202124") else Color.WHITE
        p.textSize = TAM_ICONO * 0.42f
        p.typeface = android.graphics.Typeface.DEFAULT_BOLD
        p.textAlign = Paint.Align.CENTER
        val y = TAM_ICONO / 2f - (p.descent() + p.ascent()) / 2f
        c.drawText(letra.uppercase(), TAM_ICONO / 2f, y, p)
        return b
    }

    /** Un icono recibido de la web (cualquier tamaño) pasa a 432 px con margen para que el sistema lo recorte sin comerlo. */
    fun iconoDeImagen(origen: Bitmap, fondo: Int): Bitmap {
        val b = Bitmap.createBitmap(TAM_ICONO, TAM_ICONO, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(fondo)
        val zona = TAM_ICONO * 0.66f
        val esc = minOf(zona / origen.width, zona / origen.height)
        val w = origen.width * esc
        val h = origen.height * esc
        val x = (TAM_ICONO - w) / 2f
        val y = (TAM_ICONO - h) / 2f
        c.drawBitmap(origen, null, RectF(x, y, x + w, y + h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return b
    }

    /** Las aplicaciones tal como las pinta la pantalla de inicio (icono pequeño como imagen data:). */
    fun paraInicio(): List<Paginas.AppInicio> = todas().mapNotNull { x ->
        try {
            val b = Bitmap.createScaledBitmap(icono(x) ?: return@mapNotNull null, 96, 96, true)
            val o = java.io.ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.PNG, 100, o)
            Paginas.AppInicio(x.id, x.nombre, "data:image/png;base64," + android.util.Base64.encodeToString(o.toByteArray(), android.util.Base64.NO_WRAP))
        } catch (e: Throwable) {
            null
        }
    }

    fun luminancia(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

    /** Color de fondo para un icono de la web: el de su tema si lo hay, si no blanco. */
    fun fondoPara(tema: Int): Int = if (tema != 0) tema else Color.WHITE
}
