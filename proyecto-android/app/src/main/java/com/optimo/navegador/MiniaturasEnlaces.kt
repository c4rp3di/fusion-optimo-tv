package com.optimo.navegador

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Miniaturas de las imágenes encontradas por el rastreador, en una rejilla de 3 columnas. Solo se descargan cuando el grupo de imágenes
 * está abierto y la opción activada; dos descargas a la vez, con tope de tamaño, la página de origen como referencia (muchas webs
 * bloquean las imágenes enlazadas desde fuera) y sin saltarse el bloqueador. Quedan solo en memoria (unos pocos MB); no se escribe nada
 * en disco. [cerrar] las suelta al cerrar el panel de resultados.
 */
class MiniaturasEnlaces(
    private val act: Activity, private val paleta: Paleta, private val bloquear: Boolean, private val ua: String,
    /** Sitio de donde salen los enlaces: decide si se permiten direcciones de la red local (ver [RedSegura]). */
    private val hostOrigen: String = ""
) {
    companion object {
        const val COLUMNAS = 3
        private const val MAX_BYTES = 1_500_000
        private const val LADO_DESTINO = 256
        private const val CACHE_BYTES = 8 * 1024 * 1024
    }

    private val principal = Handler(Looper.getMainLooper())
    private val ejecutor: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        val t = Thread(r)
        t.isDaemon = true
        t
    }
    private val cache = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(clave: String, valor: Bitmap): Int = valor.byteCount
    }
    private val fallidas = HashSet<String>()

    @Volatile
    private var generacion = 0

    @Volatile
    private var cerrado = false

    private fun dp(v: Int): Int = (v * act.resources.displayMetrics.density + 0.5f).toInt()

    /** Las miniaturas que aún no han llegado de un pintado anterior se descartan (sus vistas ya no existen). */
    fun reiniciar() {
        generacion++
    }

    fun cerrar() {
        cerrado = true
        generacion++
        ejecutor.shutdownNow()
        cache.evictAll()
    }

    /** Lado de cada celda: el ancho del panel lateral menos sus márgenes, entre las columnas. */
    fun lado(): Int {
        val pantalla = act.resources.displayMetrics.widthPixels
        val panel = minOf((pantalla * 0.88f).toInt(), dp(420))
        return (panel - dp(32) - dp(6) * COLUMNAS) / COLUMNAS
    }

    /** Una fila de la rejilla con hasta [COLUMNAS] celdas. */
    fun fila(celdas: List<View>, lado: Int): View {
        val fila = LinearLayout(act)
        fila.orientation = LinearLayout.HORIZONTAL
        for (i in 0 until COLUMNAS) {
            val lp = LinearLayout.LayoutParams(lado, lado)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            if (i < celdas.size) fila.addView(celdas[i], lp) else fila.addView(View(act), lp)
        }
        return fila
    }

    /**
     * Celda con la miniatura de [e]. [marcado]: null = sin selección; true/false = casilla. [referencia]: página donde se encontró.
     */
    fun celda(e: EnlaceEncontrado, marcado: Boolean?, referencia: String, alTocar: () -> Unit, alMantener: () -> Unit): View {
        val caja = FrameLayout(act)
        val fondo = GradientDrawable()
        fondo.setColor(paleta.campo)
        fondo.cornerRadius = dp(10).toFloat()
        caja.background = fondo
        caja.clipToOutline = true
        caja.outlineProvider = ViewOutlineProvider.BACKGROUND
        val relleno = TextView(act)
        relleno.text = Enlaces.extension(e.url).uppercase().ifEmpty { "IMG" }
        relleno.gravity = Gravity.CENTER
        relleno.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        relleno.setTextColor(paleta.tenue)
        caja.addView(relleno, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val img = ImageView(act)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        caja.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (marcado != null) {
            val sel = TextView(act)
            sel.gravity = Gravity.CENTER
            sel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            val forma = GradientDrawable()
            forma.shape = GradientDrawable.OVAL
            forma.setColor(if (marcado) paleta.acento else Color.argb(120, 0, 0, 0))
            forma.setStroke(dp(2), Color.WHITE)
            sel.background = forma
            sel.setTextColor(Color.WHITE)
            if (marcado) sel.text = "✓"
            val lp = FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP or Gravity.START)
            lp.setMargins(dp(6), dp(6), 0, 0)
            caja.addView(sel, lp)
            if (marcado) {
                val velo = View(act)
                velo.setBackgroundColor(Color.argb(60, Color.red(paleta.acento), Color.green(paleta.acento), Color.blue(paleta.acento)))
                caja.addView(velo, 1, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
        caja.isClickable = true
        caja.contentDescription = e.nombre
        caja.setOnClickListener { alTocar() }
        caja.setOnLongClickListener {
            alMantener()
            true
        }
        pedir(e.url, referencia, img, relleno)
        return caja
    }

    private fun pedir(url: String, referencia: String, img: ImageView, relleno: TextView) {
        if (cerrado) return
        img.tag = url
        val ya = cache.get(url)
        if (ya != null) {
            img.setImageBitmap(ya)
            relleno.visibility = View.GONE
            return
        }
        if (fallidas.contains(url)) return
        val gen = generacion
        try {
            ejecutor.execute {
                if (cerrado || gen != generacion) return@execute
                val bmp = descargar(url, referencia)
                principal.post {
                    if (cerrado) return@post
                    if (bmp == null) {
                        fallidas.add(url)
                    } else {
                        cache.put(url, bmp)
                        if (gen == generacion && img.tag == url) {
                            img.setImageBitmap(bmp)
                            relleno.visibility = View.GONE
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // Ejecutor cerrado: ya no hace falta.
        }
    }

    private fun hostDe(url: String): String = try { (URI(url).host ?: "").lowercase() } catch (e: Exception) { "" }

    private fun leer(entrada: InputStream): ByteArray? {
        val salida = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = entrada.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_BYTES) return null
            salida.write(buf, 0, n)
        }
        return salida.toByteArray()
    }

    /** Descarga y reduce la imagen. Null si no se puede (bloqueada, demasiado grande, formato que el móvil no lee…). */
    private fun descargar(inicio: String, referencia: String): Bitmap? {
        var url = inicio
        for (salto in 0..3) {
            val host = hostDe(url)
            if (host.isEmpty() || (bloquear && AdBlock.bloquea(host)) || !RedSegura.permitido(host, hostOrigen)) return null
            val c = try { URL(url).openConnection() as HttpURLConnection } catch (e: Exception) { return null }
            try {
                c.connectTimeout = 8000
                c.readTimeout = 10000
                c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", ua)
                c.setRequestProperty("Accept", "image/avif,image/webp,image/*;q=0.8,*/*;q=0.3")
                if (referencia.startsWith("http")) c.setRequestProperty("Referer", referencia)
                val codigo = c.responseCode
                if (codigo in 301..308 && codigo != 304) {
                    val destino = c.getHeaderField("Location") ?: return null
                    url = try { URI(url).resolve(destino.trim()).toString() } catch (e: Exception) { return null }
                    continue
                }
                if (codigo != 200) return null
                if (c.contentLengthLong > MAX_BYTES) return null
                val tipo = (c.contentType ?: "").lowercase()
                if (tipo.isNotEmpty() && !tipo.startsWith("image/")) return null
                val bytes = leer(c.inputStream) ?: return null
                return reducir(bytes)
            } catch (e: Exception) {
                return null
            } finally {
                c.disconnect()
            }
        }
        return null
    }

    private fun reducir(bytes: ByteArray): Bitmap? {
        val medida = BitmapFactory.Options()
        medida.inJustDecodeBounds = true
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medida)
        if (medida.outWidth <= 0 || medida.outHeight <= 0) return null
        var muestra = 1
        while (medida.outWidth / (muestra * 2) >= LADO_DESTINO && medida.outHeight / (muestra * 2) >= LADO_DESTINO) muestra *= 2
        val o = BitmapFactory.Options()
        o.inSampleSize = muestra
        o.inPreferredConfig = Bitmap.Config.RGB_565
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
    }
}
