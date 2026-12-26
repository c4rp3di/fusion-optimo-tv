package com.optimo.navegador

/** Diferencias entre dos textos, por líneas (para enseñar qué cambia una actualización de script antes de aceptarla). */
object DiffTexto {
    /** [tipo] es '+' (línea nueva) o '-' (línea que desaparece). */
    class Linea(val tipo: Char, val texto: String)

    class Resultado(val lineas: List<Linea>, val anadidas: Int, val quitadas: Int)

    private const val MAX_LINEAS = 2000

    private fun partir(t: String): List<String> = t.replace("\r\n", "\n").replace('\r', '\n').trim('\n').split('\n')

    /** Líneas que cambian entre [antes] y [despues], en orden. Con textos muy largos compara por conjuntos (sin orden). */
    fun comparar(antes: String, despues: String): Resultado {
        val a = partir(antes)
        val b = partir(despues)
        val sal = ArrayList<Linea>()
        if (a.size > MAX_LINEAS || b.size > MAX_LINEAS) {
            val sa = a.toSet()
            val sb = b.toSet()
            for (l in a) if (l !in sb) sal.add(Linea('-', l))
            for (l in b) if (l !in sa) sal.add(Linea('+', l))
        } else {
            val n = a.size
            val m = b.size
            // Subsecuencia común más larga, de abajo arriba.
            val t = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
                t[i][j] = if (a[i] == b[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
            }
            var i = 0
            var j = 0
            while (i < n && j < m) {
                when {
                    a[i] == b[j] -> { i++; j++ }
                    t[i + 1][j] >= t[i][j + 1] -> { sal.add(Linea('-', a[i])); i++ }
                    else -> { sal.add(Linea('+', b[j])); j++ }
                }
            }
            while (i < n) { sal.add(Linea('-', a[i])); i++ }
            while (j < m) { sal.add(Linea('+', b[j])); j++ }
        }
        return Resultado(sal, sal.count { it.tipo == '+' }, sal.count { it.tipo == '-' })
    }
}
