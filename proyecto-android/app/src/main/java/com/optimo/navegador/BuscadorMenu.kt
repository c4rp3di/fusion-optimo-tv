package com.optimo.navegador

import java.text.Normalizer

/**
 * Buscador global del menú: un índice de todo lo que se puede encontrar (menús, opciones, ajustes) con su ruta
 * y las palabras con las que la gente lo buscaría. La lógica vive aquí; MenuLateral solo pinta el campo y los resultados.
 * Cada entrada abre una acción del menú ([accion]) o una página interna del propio menú ([pagina]).
 */
class EntradaBusqueda(
    val titulo: String,
    val ruta: String,
    val icono: String,
    val claves: String,
    val accion: AccionMenu? = null,
    val pagina: String? = null
)

object BuscadorMenu {
    const val MAX_RESULTADOS = 25

    fun normalizar(t: String): String =
        Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").trim()

    private fun e(t: String, r: String, i: String, c: String, accion: AccionMenu? = null, pagina: String? = null) =
        EntradaBusqueda(t, r, i, c, accion, pagina)

    private val INDICE: List<EntradaBusqueda> by lazy {
        val pag = "Esta página"
        val asp = "Aspecto"
        val pri = "Privacidad y datos"
        val gen = "General"
        listOf(
            // Raíz y accesos
            e("Pestaña nueva", "Menú", "＋", "abrir nueva tab", AccionMenu.NUEVA),
            e("Pestaña privada", "Menú", "🕶", "incognito privada secreta", AccionMenu.PRIVADA),
            e("Gestor de pestañas", "Menú", "🗂", "pestanas tabs grupos cambiar", AccionMenu.PESTANAS),
            e("Marcadores", "Guardados", "🔖", "favoritos guardados bookmarks", AccionMenu.MARCADORES),
            e("Historial", "Guardados", "🕘", "visitadas recientes", AccionMenu.HISTORIAL),
            e("Descargas", "Guardados", "⬇", "bajadas archivos lista", AccionMenu.DESCARGAS),
            e("Páginas guardadas", "Guardados", "📥", "sin conexion offline mhtml", AccionMenu.PAGINAS_GUARDADAS),
            e("Listas de enlaces", "Guardados", "📋", "rastreo enlaces listas", AccionMenu.LISTAS_ENLACES),
            e("Reabrir pestaña cerrada", "Menú", "↺", "deshacer cerrada recuperar", AccionMenu.REABRIR),
            e("Cerrar todas las pestañas", "Menú", "✕", "cerrar limpiar tabs", AccionMenu.CERRAR_TODAS),
            e("Cerrar Optimo", "Menú", "⏻", "salir apagar", AccionMenu.SALIR),
            e("Ocultar un elemento", "Menú", "👆", "quitar banner anuncio tocar", AccionMenu.OCULTAR_ELEMENTO),
            e("Quitar capa que tapa la página", "Menú", "🧹", "overlay capa cookies cartel", AccionMenu.QUITAR_CAPA),
            e("Correo temporal", "Menú", "✉", "email desechable duckmail guerrilla codigo verificacion registro regex", AccionMenu.CORREO_TEMPORAL),
            // Protección
            e("Protección", "Menú", "🛡", "escudo bloqueo anuncios rastreadores adblock centro", AccionMenu.CENTRO),
            e("Protección en este sitio", "Protección", "🛡", "pausar escudo sitio tecnicas ventanas emergentes cookies terceros", AccionMenu.PROTECCION_PAGINA),
            e("Excepciones de certificado", "Privacidad y datos", "🔐", "https certificado seguro ssl", AccionMenu.PRIVACIDAD),
            // Esta página
            e("Buscar en la página", pag, "🔎", "encontrar texto find", AccionMenu.BUSCAR_PAGINA),
            e("Modo lectura", pag, "📖", "leer articulo limpio reader", AccionMenu.LEER),
            e("Versión de escritorio", pag, "🖥", "pc desktop movil sitio", AccionMenu.ESCRITORIO),
            e("Mantener activa con la pantalla bloqueada", pag, "🔴", "segundo plano colab bloquear pantalla seguir viva activa pestaña", AccionMenu.MANTENER_ACTIVA),
            e("Pantalla completa", pag, "⛶", "fullscreen inmersivo", AccionMenu.PANTALLA),
            e("Compartir la página", pag, "⤴", "enviar compartir enlace", AccionMenu.COMPARTIR),
            e("Copiar la dirección", pag, "⧉", "url enlace portapapeles", AccionMenu.COPIAR_DIRECCION),
            e("Guardar página sin conexión", pag, "📥", "offline guardar mhtml", AccionMenu.GUARDAR_SIN_CONEXION),
            e("Guardar página como… (HTML, ZIP, PDF)", pag, "💾", "exportar pdf html zip descargar pagina", AccionMenu.EXPORTAR_PAGINA),
            e("Buscar enlaces en la página", pag, "🔗", "links extraer", AccionMenu.BUSCAR_ENLACES),
            e("Rastrear este sitio", pag, "🕸", "crawler sitemap enlaces", AccionMenu.RASTREAR),
            e("Ver el último rastreo", pag, "📋", "resultado rastreo", AccionMenu.VER_RASTREO),
            e("Cargar imágenes en esta página", pag, "🖼", "ahorro datos fotos", AccionMenu.CARGAR_IMAGENES),
            e("Personalizar este sitio", pag, "🎛", "css propio modo oscuro emergentes sitio", AccionMenu.PERSONALIZAR),
            e("Conservar este sitio", pag, "🔒", "no borrar cookies datos conservar", pagina = MenuLateral.CONSERVAR),
            e("Instalar como aplicación", pag, "⬇", "pwa app instalar web aplicacion", AccionMenu.INSTALAR_APP),
            e("Herramientas de desarrollo", pag, "🛠", "dev consola red inspeccionar devtools", AccionMenu.HERRAMIENTAS),
            e("Ir a la pantalla de inicio", pag, "⌂", "home portada", AccionMenu.IR_INICIO),
            e("Reproducir vídeo en otra app", pag, "▶", "video externo reproductor", AccionMenu.REPRODUCIR_MEDIO),
            e("Guardar el vídeo en el dispositivo", pag, "⬇", "video descargar medio archivo guardar", AccionMenu.GUARDAR_MEDIO),
            e("Abrir enlace de Mega en otra app", pag, "▶", "mega", AccionMenu.ABRIR_MEGA),
            e("Esta página", "Menú", "📄", "pagina actual", pagina = MenuLateral.PAGINA),
            // Multimedia
            e("Multimedia", "Menú", "🎬", "video audio", pagina = MenuLateral.MULTIMEDIA),
            e("Enlaces multimedia, magnets y Mega", "Multimedia", "🔗", "torrent magnet video audio reproductor", AccionMenu.MEDIA),
            e("Reproducción en segundo plano", "Multimedia", "🎧", "audio pantalla apagada background", AccionMenu.SEGUNDO_PLANO),
            e("Lectura y voz", "Multimedia", "📖", "tts voz leer en voz alta", AccionMenu.LECTURA_VOZ),
            // Aspecto
            e("Aspecto", "Menú", "🎨", "apariencia tema diseno", AccionMenu.ASPECTO),
            e("Texto y zoom", asp, "🔠", "tamano letra fuente zoom", AccionMenu.ASPECTO),
            e("Zoom con los dedos", asp, "🤏", "pellizcar pinch zoom en todas las paginas forzar aunque la pagina lo prohiba", AccionMenu.ASPECTO),
            e("Oscurecer páginas web", asp, "🌙", "modo oscuro noche dark", AccionMenu.OSCURECER),
            e("Páginas en modo claro (por sitio)", pag, "☀", "claro light tema sistema oscuro web", AccionMenu.PERSONALIZAR),
            e("Alto contraste", asp, "◐", "accesibilidad contraste", AccionMenu.ASPECTO),
            e("Reducir animaciones", asp, "🐢", "animaciones movimiento accesibilidad", AccionMenu.ASPECTO),
            e("Ahorro de datos (sin imágenes)", asp, "📉", "imagenes datos moviles", AccionMenu.AHORRO),
            e("Accesos rápidos del menú", asp, "⚡", "botones rapidos menu atajos", AccionMenu.ASPECTO),
            e("Barras superior e inferior", asp, "▭", "barra herramientas botones omnibox direcciones", AccionMenu.BARRA),
            e("Pantalla de inicio", asp, "🏠", "inicio portada accesos directos colores fondo iconos cuadrados buscador", AccionMenu.INICIO_AJUSTES),
            e("Mis accesos de la pantalla de inicio", asp, "🏠", "lista propia accesos origen editar mover quitar marcadores", AccionMenu.INICIO_AJUSTES),
            e("Aplicaciones en el inicio", asp, "📲", "mostrar apps inicio", AccionMenu.INICIO_AJUSTES),
            e("Colores del inicio", asp, "🎨", "colores personalizados tema", AccionMenu.INICIO_AJUSTES),
            // Privacidad
            e("Privacidad y datos", "Menú", "🔒", "privacidad datos borrar", AccionMenu.PRIVACIDAD),
            e("Datos por sitio", pri, "🌐", "cookies almacenamiento permisos sitio", AccionMenu.PRIVACIDAD),
            e("Permisos concedidos", pri, "✔", "camara microfono ubicacion notificaciones permisos", AccionMenu.PRIVACIDAD),
            e("Sitios conservados", pri, "🔒", "conservar excepciones borrado", AccionMenu.PRIVACIDAD),
            e("Borrar la caché", pri, "🧽", "cache limpiar espacio", AccionMenu.PRIVACIDAD),
            e("Borrar al salir de Optimo", pri, "🚪", "cookies historial cache salir limpiar automatico", AccionMenu.PRIVACIDAD),
            e("Limpieza total", pri, "💣", "borrar todo reset", AccionMenu.PRIVACIDAD),
            e("Recordar pestañas abiertas", pri, "🗂", "restaurar sesion", AccionMenu.PRIVACIDAD),
            e("Guardar historial", pri, "🕘", "historial desactivar", AccionMenu.PRIVACIDAD),
            // Descargas
            e("Abrir PDFs y textos en una pestaña", "Descargas", "📄", "visor pdf texto nativo", AccionMenu.DESCARGAS),
            e("Confirmar antes de descargar", "Descargas", "❓", "preguntar descarga", AccionMenu.DESCARGAS),
            e("Descargar solo con Wi-Fi", "Descargas", "📶", "wifi datos moviles", AccionMenu.DESCARGAS),
            e("Carpeta de descargas", "Descargas", "📁", "carpeta abrir", AccionMenu.DESCARGAS),
            // General
            e("General", "Menú", "⚙", "ajustes opciones configuracion", pagina = MenuLateral.GENERAL),
            e("Buscador", gen, "🔍", "motor google duckduckgo bing busqueda predeterminado", AccionMenu.MOTOR),
            e("Al abrir Optimo", gen, "🚀", "arranque inicio pagina de inicio", AccionMenu.ARRANQUE),
            e("Archivos .html y aplicaciones", gen, "📄", "html local javascript abrir archivo", pagina = MenuLateral.HTMLLOCAL),
            e("Aplicaciones web guardadas", "Archivos .html", "🧩", "apps locales espacios datos", AccionMenu.APPS_LOCALES),
            e("Aplicaciones instaladas", gen, "📲", "pwa apps avisos instalar zip", pagina = MenuLateral.APPS_INST),
            e("Instalar desde un archivo (.zip / .html)", "Aplicaciones instaladas", "📦", "zip importar app manifiesto", pagina = MenuLateral.APPS_INST),
            e("Avisos de instalación de apps", "Aplicaciones instaladas", "🔔", "pwa aviso rechazados", pagina = MenuLateral.APPS_INST),
            // Scripts
            e("Scripts de este sitio", pag, "📜", "javascript userscript tampermonkey greasemonkey codigo js script sitio importar user.js", AccionMenu.SCRIPTS_SITIO),
            e("Todos mis scripts", "Scripts", "📚", "userscripts lista todos sitios buscar pausar editar exportar", AccionMenu.SCRIPTS_SITIO),
            e("Scripts globales (todos los sitios)", "Scripts", "🌍", "userscript tampermonkey global todas las paginas traducir pausar", AccionMenu.SCRIPTS_GLOBALES),
            e("Sitios sin scripts globales", "Scripts", "🚫", "excluir banco pagos correo global scripts exclusion", AccionMenu.SCRIPTS_GLOBALES),
            e("Scripts globales en este sitio", pag, "🌍", "excluir globales sitio activar pausar scripts", AccionMenu.PERSONALIZAR),
            e("Toque automático (aviso al tocar, intervalo)", asp, "👆", "toque automatico aviso tocar elemento intervalo ms regla sitio cookies", AccionMenu.ASPECTO),
            e("Bloquear una URL en este sitio", pag, "⛔", "bloquear url peticion js red patron sitio", AccionMenu.PERSONALIZAR),
            e("No suspender por inactividad", pag, "🔴", "mantener activa suspender inactividad pestana colab segundo plano", AccionMenu.PERSONALIZAR),
            // Protección
            e("Anonimato: proxy y OptimoTor", "Protección", "🧅", "tor orbot proxy socks anonimato conectar pestanas privadas vpn", AccionMenu.CENTRO),
            e("Bloquear redirecciones automáticas", "Protección", "↪", "redirecciones saltos ventanas emergentes popups", AccionMenu.CENTRO),
            e("Usar HTTPS primero", "Protección", "🔐", "https http seguro conexion cifrada primero", AccionMenu.CENTRO),
            e("Quitar rastreadores de los enlaces", "Protección", "🧼", "utm fbclid parametros seguimiento limpiar enlaces tracking", AccionMenu.CENTRO),
            e("Estadísticas de bloqueo", "Protección", "📊", "guardar estadisticas dominios mas bloqueados sitios contador", AccionMenu.CENTRO),
            e("Listas de filtros y actualización", "Protección", "📃", "listas easylist adblock reglas filtros actualizar bloqueo", AccionMenu.CENTRO),
            // Aspecto e interfaz
            e("Contador de bloqueos sobre el escudo", asp, "🔢", "escudo numero insignia contador barra", AccionMenu.BARRA),
            e("Buscador del menú", asp, "🔍", "campo buscar opciones ajustes menu", AccionMenu.ASPECTO),
            e("Candado: qué sale al pulsarlo", asp, "🔒", "candado conexion red anonimato proxy tor vpn conectar desconectar un toque certificado panel opciones datos personalizar barra", AccionMenu.ASPECTO),
            e("Gestos de arrastre, tirador y paneles", asp, "↕", "gestos arrastrar plegar tirador hoja panel cerrar barras", AccionMenu.ASPECTO),
            e("Mostrar accesos en el inicio", asp, "🏠", "accesos directos inicio marcadores iconos", AccionMenu.INICIO_AJUSTES),
            e("Escudo y enlace «Personalizar» en el inicio", asp, "🏠", "icono escudo atajo personalizar pie inicio", AccionMenu.INICIO_AJUSTES),
            // Descargas y rastreo
            e("Descargador propio de Optimo", "Descargas", "⬇", "motor descargas propio reanudar hilos paralelo", AccionMenu.DESCARGAS),
            e("Recordar las descargas en la lista", "Descargas", "📋", "historial descargas lista recordar borrar", AccionMenu.DESCARGAS),
            e("Rastreo: robots.txt y otros sitios", pag, "🕸", "respetar robots seguir otros sitios imagenes video feeds crawler", AccionMenu.RASTREAR),
            // General
            e("Volver a recibir avisos de instalación de un sitio", "Aplicaciones instaladas", "🔔", "pwa avisos rechazados sitio instalar", pagina = MenuLateral.APPS_INST),
            e("«Borrar todo» también vacía las aplicaciones", pri, "💣", "limpieza total apps instaladas borrar aplicaciones", AccionMenu.PRIVACIDAD),
            e("Descargas cuenta como del dispositivo", gen, "📄", "html local descargas archivos del dispositivo abrir", pagina = MenuLateral.HTMLLOCAL),
            e("Herramientas de desarrollo: capturar desde el inicio", gen, "🛠", "dev captura", AccionMenu.DEV_CAPTURA),
            e("Copia de seguridad", gen, "💽", "exportar importar backup restaurar", AccionMenu.COPIA),
            e("Buscador universal", "Menú", "🔍", "buscar todo pestanas marcadores historial descargas reglas arroba filtro", AccionMenu.BUSCADOR),
            e("Rechazar archivos con rutas privadas", "Protección", "🛡", "file rutas datos privados html otras apps", AccionMenu.CENTRO),
            e("Proteger tu red local", gen, "🛡", "router nas localhost lan bloquear webs red privada", pagina = MenuLateral.GENERAL),
            e("Motor web (WebView): actualizar", gen, "🧩", "webview chromium actualizar seguridad version", pagina = MenuLateral.GENERAL),
            e("Acerca de Optimo", gen, "ℹ", "version informacion licencia", AccionMenu.ACERCA)
        )
    }

    /** Resultados para [consulta]: todas las palabras deben aparecer (sin acentos ni mayúsculas); el título pesa más que las claves. */
    fun buscar(consulta: String): List<EntradaBusqueda> {
        val palabras = normalizar(consulta).split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (palabras.isEmpty()) return emptyList()
        val puntuados = ArrayList<Pair<Int, EntradaBusqueda>>()
        for (x in INDICE) {
            val t = normalizar(x.titulo)
            val r = normalizar(x.ruta)
            val c = normalizar(x.claves)
            var total = 0
            var ok = true
            for (w in palabras) {
                total += when {
                    t.startsWith(w) -> 6
                    t.contains(" $w") -> 5
                    t.contains(w) -> 4
                    c.contains(w) -> 3
                    r.contains(w) -> 1
                    else -> {
                        ok = false
                        0
                    }
                }
                if (!ok) break
            }
            if (ok) puntuados.add(Pair(total, x))
        }
        return puntuados.sortedByDescending { it.first }.take(MAX_RESULTADOS).map { it.second }
    }
}
