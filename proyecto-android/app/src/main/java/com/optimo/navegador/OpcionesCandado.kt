package com.optimo.navegador

/**
 * Un elemento del panel que sale al pulsar el candado de la barra. Si [info] es true es una línea de datos que se muestra arriba;
 * si no, es una opción que se puede pulsar. [nombre] es lo que se ve en Aspecto › Interfaz de Optimo › Candado.
 */
class ElementoCandado(val id: String, val nombre: String, val icono: String, val info: Boolean)

/**
 * Catálogo y elección de lo que muestra el panel del candado (ver [PanelCandado]). La elección se guarda como ids separados por comas y en orden
 * ([Ajustes.candadoOpciones]): vacío = los de por defecto, que son lo que el candado mostraba antes de poder personalizarlo; «-» = ninguno.
 * Los datos y las opciones se ordenan por separado, pero se guardan en una sola lista.
 */
object OpcionesCandado {
    val CATALOGO: List<ElementoCandado> = listOf(
        // Datos que se muestran arriba
        ElementoCandado("conexion", "Tipo de conexión (segura, sin cifrar…)", "🔒", true),
        ElementoCandado("mantenida", "Aviso de «mantenida activa»", "🔴", true),
        ElementoCandado("dominio", "Dominio de la página", "🌐", true),
        ElementoCandado("bloqueos", "Bloqueos en esta página", "🛡", true),
        ElementoCandado("cert_resumen", "Certificado: quién lo emitió y cuándo caduca", "📜", true),
        ElementoCandado("proxy", "Proxy, Tor y VPN", "🧅", true),
        ElementoCandado("huella", "Huella digital del navegador", "🕵", true),
        ElementoCandado("region", "Hora e idioma que anuncia el navegador", "🕓", true),
        // Opciones que se pueden pulsar
        ElementoCandado("silenciar", "Silenciar o activar el sonido", "🔇", false),
        ElementoCandado("mantener", "Mantener activa con la pantalla bloqueada", "🔴", false),
        ElementoCandado("certificado", "Certificado de la conexión", "🔒", false),
        ElementoCandado("privacidad", "Privacidad de este sitio", "🛡", false),
        ElementoCandado("bloquear", "Bloquear o desbloquear este sitio", "🚫", false),
        ElementoCandado("copiar", "Copiar la dirección", "⧉", false),
        ElementoCandado("compartir", "Compartir la página", "⤴", false),
        ElementoCandado("proteccion", "Protección de este sitio (escudo)", "🛡", false),
        ElementoCandado("tor", "Conectar o desconectar Tor (un toque)", "🧅", false),
        ElementoCandado("anonimato", "Anonimato: proxy, Tor y huella digital", "🧅", false),
        ElementoCandado("ip", "Comprobar mi IP y país", "📍", false),
        ElementoCandado("https", "Abrir la versión segura (HTTPS)", "🔁", false),
        ElementoCandado("escritorio", "Versión de escritorio (sí / no)", "🖥", false),
        ElementoCandado("personalizar", "Personalizar este sitio", "🎛", false),
        ElementoCandado("correo", "Correo temporal", "✉", false),
        ElementoCandado("copiar_dominio", "Copiar solo el dominio", "⧉", false)
    )

    private val DEFECTO = listOf(
        "conexion", "mantenida", "dominio",
        "silenciar", "mantener", "certificado", "privacidad", "bloquear", "copiar", "compartir"
    )

    /** Ids elegidos, en orden: los guardados que existan (sin repetir), o los de por defecto si no se ha tocado nada. */
    fun ids(ajustes: Ajustes): List<String> {
        val texto = ajustes.candadoOpciones
        if (texto.isBlank()) return DEFECTO
        if (texto.trim() == "-") return emptyList()
        val salida = ArrayList<String>()
        for (n in texto.split(',')) {
            val id = n.trim()
            if (id.isNotEmpty() && !salida.contains(id) && CATALOGO.any { it.id == id }) salida.add(id)
        }
        return salida
    }

    fun lista(ajustes: Ajustes): List<ElementoCandado> = ids(ajustes).mapNotNull { id -> CATALOGO.firstOrNull { it.id == id } }

    fun guardar(ajustes: Ajustes, ids: List<String>) {
        ajustes.candadoOpciones = if (ids.isEmpty()) "-" else ids.joinToString(",")
    }
}
