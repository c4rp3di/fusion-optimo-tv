package com.optimo.navegador

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import java.io.File
import android.util.LruCache
import android.webkit.WebView

/**
 * Miniaturas de las pestañas para la cuadrícula del gestor. Se toman al salir de una pestaña (y al abrir el gestor, la activa).
 * Las de pestañas normales también se guardan en disco, cifradas, junto con la sesión (ver [SesionPestanas]) para que sigan ahí al volver
 * a abrir Optimo; nunca se hacen de pestañas privadas, y se borran con el historial o al dejar de guardar la sesión.
 */
object Miniaturas {
    private const val ANCHO = 320
    private const val ALTO_MAX = 480
    private val cache = object : LruCache<Int, Bitmap>(16 * 1024 * 1024) {
        override fun sizeOf(clave: Int, valor: Bitmap): Int = valor.byteCount
    }

    private var carpeta: File? = null
    private val lock = Any()
    private val sucias = HashSet<Int>()
    private val sinArchivo = HashSet<Int>()

    fun iniciar(ctx: Context) {
        carpeta = File(ctx.filesDir, "miniaturas")
    }

    private fun archivo(id: Int): File? = carpeta?.let { File(it, "$id.m") }

    /** Toma la miniatura de lo que muestra ahora la página de [p]. Hay que llamarlo en el hilo principal. */
    fun capturar(p: Pestana) {
        if (p.privada || p.inicio) return
        val w = p.web ?: return
        capturarWeb(p.id, w)
    }

    private fun capturarWeb(id: Int, w: WebView) {
        try {
            if (w.width <= 0 || w.height <= 0) return
            val escala = ANCHO.toFloat() / w.width
            val alto = minOf(ALTO_MAX, maxOf(1, (w.height * escala).toInt()))
            val bmp = Bitmap.createBitmap(ANCHO, alto, Bitmap.Config.RGB_565)
            val c = Canvas(bmp)
            c.drawColor(0xFFFFFFFF.toInt())
            c.scale(escala, escala)
            w.draw(c)
            cache.put(id, bmp)
            synchronized(lock) {
                sucias.add(id)
                sinArchivo.remove(id)
            }
        } catch (e: Exception) {
            // Sin memoria o WebView en un estado raro: simplemente no hay miniatura.
        } catch (e: OutOfMemoryError) {
            cache.evictAll()
        }
    }

    /** La miniatura de [p]: la de memoria o, si es de una sesión anterior, la del disco. */
    fun obtener(p: Pestana): Bitmap? {
        if (p.privada) return null
        cache.get(p.id)?.let { return it }
        synchronized(lock) { if (p.id in sinArchivo) return null }
        val b = leerDisco(p.id)
        synchronized(lock) {
            if (b == null) sinArchivo.add(p.id)
        }
        if (b != null) cache.put(p.id, b)
        return b
    }

    private fun leerDisco(id: Int): Bitmap? {
        return try {
            val f = archivo(id) ?: return null
            if (!f.exists()) return null
            val claro = AlmacenSeguro.descifrarBytes(f.readBytes(), "miniatura") ?: return null
            BitmapFactory.decodeByteArray(claro, 0, claro.size)
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    fun olvidar(p: Pestana) {
        cache.remove(p.id)
        synchronized(lock) {
            sucias.remove(p.id)
            sinArchivo.add(p.id)
        }
        val f = archivo(p.id) ?: return
        Thread { synchronized(lock) { f.delete() } }.start()
    }

    fun vaciar() {
        cache.evictAll()
        borrarDisco()
    }

    /** Borra todas las miniaturas guardadas en disco (la memoria no se toca). */
    fun borrarDisco() {
        val d = carpeta ?: return
        synchronized(lock) {
            sucias.clear()
            sinArchivo.clear()
        }
        Thread { synchronized(lock) { d.listFiles()?.forEach { it.delete() } } }.start()
    }

    /**
     * Guarda en disco las miniaturas nuevas de las pestañas de la sesión [ids] y borra las de las demás. Las que no han cambiado no se
     * vuelven a escribir. La escritura va en un hilo aparte.
     */
    fun guardar(ids: List<Int>) {
        val d = carpeta ?: return
        val nuevas = ArrayList<Pair<Int, Bitmap>>()
        synchronized(lock) {
            for (id in ids) {
                if (id !in sucias) continue
                val b = cache.get(id) ?: continue
                nuevas.add(Pair(id, b))
                sucias.remove(id)
            }
        }
        Thread {
            synchronized(lock) {
                try {
                    d.mkdirs()
                    val validos = ids.map { "$it.m" }.toSet()
                    d.listFiles()?.forEach { if (it.name !in validos) it.delete() }
                    for ((id, b) in nuevas) {
                        val sal = java.io.ByteArrayOutputStream()
                        b.compress(Bitmap.CompressFormat.JPEG, 70, sal)
                        val cif = AlmacenSeguro.cifrarBytes(sal.toByteArray(), "miniatura") ?: continue
                        File(d, "$id.m").writeBytes(cif)
                    }
                } catch (e: Exception) {
                    // Sin espacio o sin permiso: simplemente no habrá miniatura al volver.
                }
            }
        }.start()
    }
}
