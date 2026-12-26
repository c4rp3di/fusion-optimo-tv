package com.optimo.navegador

object ExtractorCodigo {
    const val POR_DEFECTO = "(?i)(?:c[oó]digo|code|otp|verifica\\w*)\\D{0,30}?(\\d{4,8})\\b"

    /** Grupo 1 si existe; si no, la coincidencia entera. Corta a los 500 ms para que un regex malo no se cuelgue. */
    fun extraer(texto: String, patron: String): String? {
        val t = Limitado(texto.take(20_000), System.currentTimeMillis() + 500)
        return try {
            val m = Regex(patron).find(t) ?: if (patron == POR_DEFECTO) Regex("\\b\\d{6}\\b").find(t) else null
            m?.let { it.groups.let { g -> if (g.size > 1) g[1]?.value else it.value } }
        } catch (e: RuntimeException) { null }
    }

    private class Limitado(val s: CharSequence, val fin: Long) : CharSequence {
        override val length: Int get() = s.length
        override fun get(index: Int): Char {
            if (System.currentTimeMillis() > fin) throw IllegalStateException("tiempo agotado")
            return s[index]
        }
        override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = Limitado(s.subSequence(startIndex, endIndex), fin)
        override fun toString(): String = s.toString()
    }
}
