package com.optimo.navegador

import android.app.Activity
import android.os.Handler
import android.os.Looper

/** Acciones del menú que ejecuta MainActivity. [cierra] indica si el panel se cierra antes (las que solo cambian un ajuste lo dejan abierto). */
enum class AccionMenu(val cierra: Boolean = true) {
    NUEVA, PRIVADA, MARCADORES, HISTORIAL, DESCARGAS, COMPARTIR, COPIAR_DIRECCION, IR_INICIO,
    PROTECCION_PAGINA, CENTRO, PRIVACIDAD, ASPECTO, OCULTAR_ELEMENTO, QUITAR_CAPA, PESTANAS,
    BUSCAR_PAGINA, LEER, ESCRITORIO(false), MANTENER_ACTIVA(false), PANTALLA, GUARDAR_SIN_CONEXION, EXPORTAR_PAGINA, BUSCAR_ENLACES, RASTREAR, VER_RASTREO,
    CARGAR_IMAGENES, PERSONALIZAR, HERRAMIENTAS, REPRODUCIR_MEDIO, GUARDAR_MEDIO, ABRIR_MEGA,
    CORREO_TEMPORAL, PAGINAS_GUARDADAS, APPS_LOCALES, LISTAS_ENLACES, REABRIR, CERRAR_TODAS, SALIR,
    MEDIA, SEGUNDO_PLANO, LECTURA_VOZ,
    BARRA, INICIO_AJUSTES, OSCURECER(false), AHORRO(false),
    INSTALAR_APP, MOTOR, ARRANQUE, DEV_CAPTURA(false), COPIA, ACERCA, BUSCADOR,
    COMPARTIR_REGLAS, SCRIPTS_GLOBALES, SCRIPTS_SITIO
}

/** Un botón de los accesos rápidos del menú. */
class AccesoMenu(val accion: AccionMenu, val icono: String, val etiqueta: String, val nombre: String)

/** Accesos rápidos del menú: los posibles, los de por defecto y cuáles ha elegido el usuario (Aspecto › Accesos rápidos). */
object AccesosMenu {
    const val MAX = 12

    val POOL: List<AccesoMenu> = listOf(
        AccesoMenu(AccionMenu.OCULTAR_ELEMENTO, "👆", "Ocultar", "Ocultar un elemento (tocar)"),
        AccesoMenu(AccionMenu.QUITAR_CAPA, "🧹", "Quitar capa", "Quitar capa que tapa la página"),
        AccesoMenu(AccionMenu.NUEVA, "＋", "Nueva", "Pestaña nueva"),
        AccesoMenu(AccionMenu.PRIVADA, "🕶", "Privada", "Pestaña privada"),
        AccesoMenu(AccionMenu.PESTANAS, "🗂", "Pestañas", "Gestor de pestañas"),
        AccesoMenu(AccionMenu.MARCADORES, "🔖", "Marcadores", "Marcadores"),
        AccesoMenu(AccionMenu.HISTORIAL, "🕘", "Historial", "Historial"),
        AccesoMenu(AccionMenu.DESCARGAS, "⬇", "Descargas", "Descargas"),
        AccesoMenu(AccionMenu.COMPARTIR, "⤴", "Compartir", "Compartir la página"),
        AccesoMenu(AccionMenu.COPIAR_DIRECCION, "⧉", "Copiar", "Copiar la dirección"),
        AccesoMenu(AccionMenu.BUSCAR_PAGINA, "🔎", "Buscar", "Buscar en la página"),
        AccesoMenu(AccionMenu.BUSCADOR, "🔍", "Buscar todo", "Buscador universal"),
        AccesoMenu(AccionMenu.LEER, "📖", "Lectura", "Modo lectura"),
        AccesoMenu(AccionMenu.PANTALLA, "⛶", "Completa", "Pantalla completa"),
        AccesoMenu(AccionMenu.IR_INICIO, "⌂", "Inicio", "Ir a la pantalla de inicio"),
        AccesoMenu(AccionMenu.PERSONALIZAR, "🎛", "Personalizar", "Personalizar este sitio"),
        AccesoMenu(AccionMenu.CORREO_TEMPORAL, "✉", "Correo", "Correo temporal"),
        AccesoMenu(AccionMenu.HERRAMIENTAS, "🛠", "Desarrollo", "Herramientas de desarrollo"),
        AccesoMenu(AccionMenu.ESCRITORIO, "🖥", "Escritorio", "Versión de escritorio (activar o quitar)"),
        AccesoMenu(AccionMenu.OSCURECER, "🌙", "Oscurecer", "Oscurecer las páginas (activar o quitar)"),
        AccesoMenu(AccionMenu.PROTECCION_PAGINA, "🛡", "Protección", "Protección de esta página"),
        AccesoMenu(AccionMenu.CARGAR_IMAGENES, "🖼", "Imágenes", "Cargar las imágenes de la página"),
        AccesoMenu(AccionMenu.GUARDAR_SIN_CONEXION, "💾", "Guardar", "Guardar la página sin conexión"),
        AccesoMenu(AccionMenu.RASTREAR, "🕸", "Rastrear", "Rastrear los enlaces de la página"),
        AccesoMenu(AccionMenu.REABRIR, "↩", "Reabrir", "Reabrir una pestaña cerrada"),
        AccesoMenu(AccionMenu.COMPARTIR_REGLAS, "📤", "Compartir reglas", "Compartir las reglas de este sitio"),
        AccesoMenu(AccionMenu.COPIA, "🗄", "Copia", "Copia de seguridad"),
        AccesoMenu(AccionMenu.MANTENER_ACTIVA, "🔴", "Activa", "Mantener activa con la pantalla bloqueada"),
        AccesoMenu(AccionMenu.EXPORTAR_PAGINA, "🗃", "Guardar como", "Guardar la página como… (HTML, ZIP, PDF)"),
        AccesoMenu(AccionMenu.AHORRO, "📉", "Ahorro", "Ahorro de datos (cambia de modo)"),
        AccesoMenu(AccionMenu.INSTALAR_APP, "📲", "Instalar", "Instalar como aplicación"),
        AccesoMenu(AccionMenu.LISTAS_ENLACES, "📋", "Listas", "Listas de enlaces"),
        AccesoMenu(AccionMenu.VER_RASTREO, "📊", "Rastreo", "Ver el último rastreo"),
        AccesoMenu(AccionMenu.PRIVACIDAD, "🔒", "Privacidad", "Privacidad y datos"),
        AccesoMenu(AccionMenu.SCRIPTS_SITIO, "📜", "Scripts", "Scripts de este sitio"),
        AccesoMenu(AccionMenu.SCRIPTS_GLOBALES, "🌍", "Globales", "Scripts globales (todos los sitios)")
    )

    private val DEFECTO = listOf(
        AccionMenu.OCULTAR_ELEMENTO, AccionMenu.NUEVA, AccionMenu.PRIVADA,
        AccionMenu.MARCADORES, AccionMenu.HISTORIAL, AccionMenu.DESCARGAS
    )

    /** Los accesos que se muestran, en orden. */
    fun lista(ajustes: Ajustes): List<AccesoMenu> {
        val texto = ajustes.accesosMenu
        val acciones = ArrayList<AccionMenu>()
        if (texto.isNotBlank()) {
            for (n in texto.split(',')) {
                val a = try {
                    AccionMenu.valueOf(n.trim())
                } catch (e: Exception) {
                    null
                }
                if (a != null && !acciones.contains(a) && POOL.any { it.accion == a }) acciones.add(a)
            }
        }
        if (acciones.isEmpty()) acciones.addAll(DEFECTO)
        return acciones.take(MAX).mapNotNull { a -> POOL.firstOrNull { it.accion == a } }
    }

    fun guardar(ajustes: Ajustes, acciones: List<AccionMenu>) {
        ajustes.accesosMenu = acciones.take(MAX).joinToString(",") { it.name }
    }
}

/** Lo que el menú lateral necesita saber de MainActivity y cómo pedirle cosas. */
interface AnfitrionMenu {
    fun pestana(): Pestana?
    fun ejecutar(a: AccionMenu)
    fun estado(p: Pestana): EstadoEscudo
    fun cerradas(): Int
    fun paginasGuardadas(): Int
    fun listasEnlaces(): Int

    /** Enlaces del último rastreo, o -1 si no hay. */
    fun enlacesRastreo(): Int
    fun hayMedio(p: Pestana): Boolean
    fun hayMega(p: Pestana): Boolean
    fun imagenesBloqueadas(p: Pestana): Boolean
    fun escritorio(p: Pestana): Boolean
    fun mantenerActiva(p: Pestana): Boolean
    fun buscador(): String
    fun arranque(): String

    /** Nombre corto del modo elegido para abrir los .html del dispositivo. */
    fun htmlLocales(): String

    /** Abre una aplicación web guardada (la dirección de su copia) en una pestaña. */
    fun abrirApp(url: String)
    fun oscurecer(): Boolean
    fun ahorro(): String
    fun devCaptura(): Boolean

    /** Abre el buscador universal con [consulta] ya escrita. */
    fun buscarTodo(consulta: String)
}

/**
 * Menú de Optimo: panel lateral con la página actual, accesos rápidos y seis categorías que se abren dentro del propio
 * panel (con «‹» para volver). Sustituye al menú ⋮ y a la lista de Ajustes.
 */
class MenuLateral(
    private val act: Activity,
    private val paleta: Paleta,
    private val g: AnfitrionMenu,
    private val ajustes: Ajustes,
    private val inicial: String = RAIZ
) {
    companion object {
        const val RAIZ = "raiz"
        const val PAGINA = "pagina"
        const val MULTIMEDIA = "multimedia"
        const val GENERAL = "general"
        const val CONSERVAR = "conservar"
        const val HTMLLOCAL = "html_local"
        const val APPS_INST = "apps_inst"
    }

    private val privada = g.pestana()?.privada == true
    private val hoja = Hoja(act, paleta, privada, true)
    private val ui = Handler(Looper.getMainLooper())
    private var pagina = inicial

    fun mostrar() {
        pintar()
        hoja.interceptarAtras {
            if (pagina == CONSERVAR) {
                ir(PAGINA)
                true
            } else if (pagina == HTMLLOCAL || pagina == APPS_INST) {
                ir(GENERAL)
                true
            } else if (pagina != RAIZ) {
                ir(RAIZ)
                true
            } else {
                false
            }
        }
        hoja.mostrar()
    }

    private var consulta = ""

    private fun repintar() {
        ui.post { pintar() }
    }

    private fun ir(p: String) {
        pagina = p
        pintar()
    }

    /** Ejecuta una acción: las que abren otra pantalla cierran antes el panel; las de ajuste lo dejan y lo repintan. */
    private fun hacer(a: AccionMenu) {
        if (a.cierra) hoja.cerrar()
        g.ejecutar(a)
        if (!a.cierra) repintar()
    }

    private fun pintar() {
        hoja.limpiar()
        when (pagina) {
            PAGINA -> pintarPagina()
            MULTIMEDIA -> pintarMultimedia()
            GENERAL -> pintarGeneral()
            CONSERVAR -> pintarConservar()
            HTMLLOCAL -> pintarHtmlLocal()
            APPS_INST -> pintarAppsInstaladas()
            else -> pintarRaiz()
        }
    }

    private fun sub(titulo: String) {
        hoja.barraTitulo(titulo, { ir(RAIZ) }, { hoja.cerrar() })
    }

    private fun si(v: Boolean): String = if (v) "activado" else "desactivado"

    // ---------------------------------------------------------------- raíz

    private fun pintarRaiz() {
        val p = g.pestana()
        val estado = if (p != null) g.estado(p) else EstadoEscudo.NO_APLICA
        val icono = VistaEscudo(act)
        when (estado) {
            EstadoEscudo.ACTIVO -> icono.fijar(paleta.seguro, true, false, true)
            EstadoEscudo.PAUSADO -> icono.fijar(paleta.advertencia, false, true, false)
            EstadoEscudo.APAGADO -> icono.fijar(paleta.tenue, false, true, false)
            EstadoEscudo.NO_APLICA -> icono.fijar(paleta.tenue, false, false, false)
        }
        icono.isClickable = true
        icono.setOnClickListener { hacer(AccionMenu.PROTECCION_PAGINA) }
        val host = if (p == null || p.inicio) "" else ReglasUsuario.clave(Omnibox.hostDe(p.url))
        val titulo = if (p == null || p.inicio) "Optimo" else if (host.isNotEmpty()) host else p.titulo
        val sub = when (estado) {
            EstadoEscudo.ACTIVO -> "Protección activa"
            EstadoEscudo.PAUSADO -> "Protección pausada en este sitio"
            EstadoEscudo.APAGADO -> "Bloqueo desactivado"
            EstadoEscudo.NO_APLICA -> if (privada) "Pestaña privada" else "Menú"
        }
        val colorSub = if (estado == EstadoEscudo.ACTIVO) paleta.seguro else if (estado == EstadoEscudo.NO_APLICA) paleta.tenue else paleta.advertencia
        hoja.cabecera(icono, titulo, sub, colorSub, hoja.botonIcono("✕") { hoja.cerrar() })

        val rapidos = AccesosMenu.lista(ajustes)
        hoja.accesos(
            // Los interruptores (escritorio, oscurecer) no muestran su estado en un botón: se cierra el menú para ver el efecto y el aviso.
            rapidos.map { a ->
                Triple(a.icono, a.etiqueta, {
                    if (a.accion.cierra) hacer(a.accion) else {
                        hoja.cerrar()
                        g.ejecutar(a.accion)
                    }
                })
            },
            if (rapidos.size <= 6) 3 else 4
        )

        if (!ajustes.menuBuscador) {
            pintarRestoRaiz()
            return
        }
        val zRes = hoja.zona()
        val zResto = hoja.zona()
        hoja.llenar(zResto) { pintarRestoRaiz() }
        val campo = hoja.campo("Buscar en el menú: opciones, ajustes…", consulta) { q ->
            consulta = q
            val rs = BuscadorMenu.buscar(q)
            if (q.isBlank()) {
                zRes.removeAllViews()
                zRes.visibility = android.view.View.GONE
                zResto.visibility = android.view.View.VISIBLE
            } else {
                zResto.visibility = android.view.View.GONE
                zRes.visibility = android.view.View.VISIBLE
                hoja.llenar(zRes) {
                    hoja.fila("Buscar «" + q.trim() + "» en pestañas, marcadores, historial…", "Buscador universal", null, false, "🔍") {
                        hoja.cerrar()
                        g.buscarTodo(q.trim())
                    }
                    if (rs.isEmpty()) hoja.nota("Ningún ajuste coincide con «" + q.trim() + "».")
                    for (r in rs) hoja.fila(r.titulo, r.ruta, null, icono = r.icono) { abrirResultado(r) }
                }
            }
        }
        // El campo debe ir antes que las zonas: se recoloca al principio del bloque tras los accesos.
        (campo.parent as? android.view.ViewGroup)?.let { padre ->
            padre.removeView(campo)
            padre.addView(campo, padre.indexOfChild(zRes))
        }
        if (consulta.isNotBlank()) campo.setText(consulta)
    }

    private fun abrirResultado(r: EntradaBusqueda) {
        consulta = ""
        if (r.pagina != null) ir(r.pagina) else if (r.accion != null) hacer(r.accion)
    }

    private fun pintarRestoRaiz() {
        val hoy = EstadisticasBloqueo.hoy()
        val nHoy = hoy[0] + hoy[1] + hoy[2] + hoy[3]
        hoja.tarjeta("🛡", "Protección",
            if (ajustes.bloquearAnuncios) "Bloqueo activo · " + nHoy + " bloqueos hoy" else "Bloqueo desactivado"
        ) { hacer(AccionMenu.CENTRO) }
        hoja.tarjeta("🔒", "Privacidad y datos", "Historial, datos por sitio, permisos, borrado al salir") { hacer(AccionMenu.PRIVACIDAD) }
        hoja.tarjeta("📄", "Esta página", "Buscar, leer, escritorio, pantalla completa, guardar…") { ir(PAGINA) }
        hoja.tarjeta("🔖", "Guardados", "Marcadores, historial, páginas guardadas, listas, descargas") { hacer(AccionMenu.MARCADORES) }
        hoja.tarjeta("🎬", "Multimedia", "Enlaces de vídeo, segundo plano, lectura y voz") { ir(MULTIMEDIA) }
        hoja.tarjeta("🎨", "Aspecto", "Ocultar elementos, texto y zoom, barra de direcciones, inicio") { hacer(AccionMenu.ASPECTO) }
        hoja.tarjeta("⚙", "General", "Buscador, arranque, copia de seguridad, acerca de") { ir(GENERAL) }

        if (g.cerradas() > 0) hoja.fila("Reabrir pestaña cerrada (" + g.cerradas() + ")…", icono = "↺") { hacer(AccionMenu.REABRIR) }
        hoja.fila("Cerrar todas las pestañas", icono = "✕") { hacer(AccionMenu.CERRAR_TODAS) }
        hoja.fila("Cerrar Optimo", "Sale de la app sin ir pestaña por pestaña", icono = "⏻") { hacer(AccionMenu.SALIR) }
    }

    // ---------------------------------------------------------------- esta página

    private fun pintarPagina() {
        sub("Esta página")
        val p = g.pestana()
        if (p == null) {
            hoja.nota("No hay ninguna pestaña abierta.")
            return
        }
        val conPagina = !p.inicio && p.url.isNotEmpty()
        val http = p.url.startsWith("http")
        hoja.fila("Buscar en la página", icono = "🔎") { hacer(AccionMenu.BUSCAR_PAGINA) }
        if (g.hayMedio(p)) hoja.fila("Reproducir vídeo en otra app…", "Hay un vídeo en esta página", icono = "▶") { hacer(AccionMenu.REPRODUCIR_MEDIO) }
        val medioGuardable = p.medioDetectado?.let { EnlacesArchivo.esDescargable(it) && !ReproductorExterno.esMagnet(it) } == true
        if (medioGuardable) hoja.fila("Guardar el vídeo en el dispositivo", (if (ReproductorExterno.esManifiesto(p.medioDetectado ?: "")) "Se bajan los trozos y se unen en un archivo" else "El archivo que se reproduciría"), icono = "⬇") { hacer(AccionMenu.GUARDAR_MEDIO) }
        if (g.hayMega(p)) hoja.fila("Abrir enlace de Mega en otra app…", icono = "▶") { hacer(AccionMenu.ABRIR_MEGA) }
        if (conPagina && http) hoja.fila("Modo lectura", icono = "📖") { hacer(AccionMenu.LEER) }
        hoja.interruptor("Versión de escritorio", null, g.escritorio(p)) { hacer(AccionMenu.ESCRITORIO) }
        hoja.fila("Pantalla completa", icono = "⛶") { hacer(AccionMenu.PANTALLA) }
        if (conPagina && http && g.imagenesBloqueadas(p)) {
            hoja.fila("Cargar imágenes en esta página", "Ahorro de datos activo", icono = "🖼") { hacer(AccionMenu.CARGAR_IMAGENES) }
        }

        if (conPagina) {
            hoja.seccion("Compartir y guardar")
            if (!p.archivoLocal) hoja.fila("Compartir página", icono = "⤴") { hacer(AccionMenu.COMPARTIR) }
            hoja.fila("Copiar dirección", icono = "⧉") { hacer(AccionMenu.COPIAR_DIRECCION) }
            if (http && !p.privada && !p.sinConexion && !p.appWeb) {
                hoja.fila("Guardar para leer sin conexión", icono = "💾") { hacer(AccionMenu.GUARDAR_SIN_CONEXION) }
            }
            if (http && !p.sinConexion && !p.appWeb) {
                hoja.fila("Guardar página como…", "HTML completo, ZIP o PDF", icono = "📥") { hacer(AccionMenu.EXPORTAR_PAGINA) }
            }
        }
        if (conPagina && http && !p.appWeb) {
            hoja.seccion("Enlaces")
            hoja.fila("Buscar enlaces en la página…", icono = "🔗") { hacer(AccionMenu.BUSCAR_ENLACES) }
            hoja.fila("Rastrear este sitio…", icono = "🕸") { hacer(AccionMenu.RASTREAR) }
            val n = g.enlacesRastreo()
            if (n >= 0) hoja.fila("Ver el último rastreo", null, n.toString() + " enlaces", icono = "📋") { hacer(AccionMenu.VER_RASTREO) }
        }
        hoja.seccion("Más")
        if (conPagina && http && !p.privada && !p.appWeb && !p.sinConexion) pintarInstalar(p)
        if (conPagina && http && !p.privada && !p.appWeb && !p.sinConexion) {
            hoja.interruptor(
                "Mantener activa con la pantalla bloqueada", "Esta pestaña y las del mismo sitio siguen funcionando en segundo plano. Gasta batería (máx. 3 pestañas)",
                g.mantenerActiva(p)
            ) { hacer(AccionMenu.MANTENER_ACTIVA) }
        }
        if (conPagina && http && !p.privada) hoja.fila("Personalizar este sitio…", "CSS propio, modo oscuro, emergentes…", icono = "🎛") { hacer(AccionMenu.PERSONALIZAR) }
        if (conPagina && (http || p.appWeb) && !p.privada) {
            val host = ReglasUsuario.clave(Omnibox.hostDe(p.url))
            if (host.isNotEmpty()) {
                hoja.fila("Conservar este sitio", "Que los borrados globales no le afecten", Conservar.resumen(ajustes.conservadoDe(host)), icono = "🔒") { ir(CONSERVAR) }
            }
        }
        hoja.fila("Correo temporal", icono = "✉") { hacer(AccionMenu.CORREO_TEMPORAL) }
        if (conPagina) hoja.fila("Herramientas de desarrollo", icono = "🛠") { hacer(AccionMenu.HERRAMIENTAS) }
        hoja.fila("Ir a la pantalla de inicio", icono = "⌂") { hacer(AccionMenu.IR_INICIO) }
    }

    // ---------------------------------------------------------------- aplicaciones instaladas (PWA)

    /** «Instalar como aplicación»: siempre está, haya o no aviso. Si el sitio se rechazó, se instala igualmente y se puede revertir. */
    private fun pintarInstalar(p: Pestana) {
        val host = ReglasUsuario.clave(Omnibox.hostDe(p.url))
        val rechazado = ajustes.pwaRechazado(host)
        val trae = p.pwa?.takeIf { it.valido } != null
        val detalle = if (rechazado) "Dijiste «no volver a preguntar»: se instala igualmente"
        else if (trae) "La web trae manifiesto: se instala tal cual" else "Se instala con su propia ventana y datos aislados"
        hoja.fila("Instalar como aplicación", detalle, if (rechazado) "avisos off" else null, icono = "⬇") { hacer(AccionMenu.INSTALAR_APP) }
        if (rechazado) {
            hoja.interruptor("Volver a recibir avisos de este sitio", null, false) { v ->
                if (v) {
                    ajustes.fijarPwaRechazado(host, false)
                    repintar()
                }
            }
        }
    }

    private fun pintarAppsInstaladas() {
        hoja.barraTitulo("Aplicaciones instaladas", { ir(GENERAL) }, { hoja.cerrar() })
        hoja.fila("Instalar desde un archivo…", "Un .zip con index y manifiesto, o un .html del dispositivo", icono = "📦") {
            InstalarApp.desdeArchivo(act, paleta, ajustes) { repintar() }
        }
        hoja.seccion("Avisar de que una web se puede instalar")
        val modos = listOf(
            Pair("Solo si la web es una PWA", "Con manifiesto válido: icono en la barra y cartel. Recomendado"),
            Pair("Solo el icono en la barra", "Sin cartel; se instala tocando el icono"),
            Pair("No avisar nunca", "Se instala solo desde Menú › Esta página")
        )
        for (i in modos.indices) {
            hoja.fila(modos[i].first, modos[i].second, null, icono = if (ajustes.pwaAviso == i) "●" else "○") {
                ajustes.pwaAviso = i
                repintar()
            }
        }
        val rechazados = ajustes.pwaRechazados()
        hoja.seccion("Sitios a los que dijiste que no (" + rechazados.size + ")")
        if (rechazados.isEmpty()) hoja.nota("Ninguno. Si pulsas «No volver a preguntar» en un aviso, el sitio aparece aquí.")
        for (h in rechazados) {
            hoja.fila(h, null, "Volver a avisar") {
                ajustes.fijarPwaRechazado(h, false)
                repintar()
            }
        }
        val apps = AppsInstaladas.todas()
        hoja.seccion("Aplicaciones instaladas (" + apps.size + ")")
        if (apps.isEmpty()) hoja.nota("Ninguna todavía. Abre una web y usa Menú › Esta página › Instalar como aplicación.")
        for (x in apps) {
            val origen = if (x.local) "archivos locales" else if (x.manifiestoCreado) "manifiesto creado" else "manifiesto de la web"
            hoja.fila(x.nombre, x.host + " · " + origen + if (PerfilesApps.ok) " · datos aislados" else "", null, icono = x.letra) { acciones(x) }
        }
        val guardadas = AppLocal.registradas().filter { it.copia.startsWith("optimo://local/") }
        if (guardadas.isNotEmpty()) {
            hoja.seccion("Archivos .html guardados (" + guardadas.size + ")")
            for (r in guardadas) {
                hoja.fila(r.nombre, "Instalar como aplicación propia, con datos nuevos", null, icono = "📄") {
                    InstalarApp.desdeAppWeb(act, paleta, ajustes, r) { repintar() }
                }
            }
        }
        hoja.seccion("Datos")
        hoja.interruptor("«Borrar todo» también vacía las aplicaciones", "Cookies y almacenamiento de cada aplicación, que tiene su propio perfil", ajustes.pwaBorrarConTodo) { v ->
            ajustes.pwaBorrarConTodo = v
        }
        hoja.nota("Aparecen en la pantalla de inicio de Optimo según Aspecto › Pantalla de inicio.")
    }

    private fun accion(n: String, aviso: Boolean, f: () -> Unit) = Triple(n, aviso, f)

    private fun acciones(x: AppInstalada) {
        Dialogos.acciones(act, paleta, privada, x.nombre, listOfNotNull(
            accion("Abrir", false) { hoja.cerrar(); act.startActivity(AppsInstaladas.intentAbrir(act, x)) },
            accion("Cambiar nombre", false) {
                Dialogos.texto(act, paleta, privada, "Nombre de la aplicación", x.nombre) { t ->
                    AppsInstaladas.cambiarNombre(x, t)
                    AtajosApps.actualizar(act, x)
                    repintar()
                }
            },
            if (x.local) accion("Reemplazar archivos (.zip o .html)…", false) { InstalarApp.reemplazar(act, x) { repintar() } } else null,
            accion("Añadir icono a la pantalla de inicio", false) {
                if (!AtajosApps.fijar(act, x)) android.widget.Toast.makeText(act, "Tu lanzador no permite añadir iconos desde aquí", android.widget.Toast.LENGTH_LONG).show()
            },
            accion("Al abrir: " + (if (x.recordar) "la última página" else "la página de inicio"), false) {
                Dialogos.elegir(act, paleta, privada, "Al abrir la aplicación", listOf("La página de inicio", "La última página"), if (x.recordar) 1 else 0) { i ->
                    AppsInstaladas.fijarRecordar(x, i == 1)
                }
            },
            if (x.local) accion("Dirección: " + (if (x.esquemaHttp) "http" else "https") + " (cambiar)", false) {
                Dialogos.elegir(act, paleta, privada, "Dirección de la aplicación", listOf("https (segura, con service workers)", "http (receptores y redes locales)"), if (x.esquemaHttp) 1 else 0) { i ->
                    AppsInstaladas.cambiarEsquema(x, i == 1)
                    android.widget.Toast.makeText(act, "Cambiado. Lo guardado por la aplicación con la dirección anterior no se ve; ábrela de nuevo.", android.widget.Toast.LENGTH_LONG).show()
                    repintar()
                }
            } else null,
            accion("Borrar sus datos", true) {
                Dialogos.confirmar(act, paleta, privada, "Borrar datos de «" + x.nombre + "»", "Se cierra su sesión y se borran cookies y almacenamiento de la aplicación.", "Borrar") {
                    val ok = PerfilesApps.borrarDatos(x)
                    android.widget.Toast.makeText(act, if (ok) "Datos borrados" else "Tu WebView no admite perfiles; no hay datos propios que borrar", android.widget.Toast.LENGTH_LONG).show()
                }
            },
            accion("Desinstalar", true) {
                Dialogos.confirmar(act, paleta, privada, "Desinstalar «" + x.nombre + "»", "Se quita la aplicación, su icono y sus datos.", "Desinstalar") {
                    AtajosApps.quitar(act, x)
                    AppsInstaladas.quitar(x)
                    AppsInstaladas.borrarIcono(x)
                    PerfilesApps.eliminar(x)
                    if (x.local) PaquetesLocales.borrar(act, x.id)
                    repintar()
                }
            }
        ))
    }

    // ---------------------------------------------------------------- archivos .html y aplicaciones web

    private fun pintarHtmlLocal() {
        hoja.barraTitulo("Archivos .html y aplicaciones", { ir(GENERAL) }, { hoja.cerrar() })
        hoja.seccion("Al abrir un .html con JavaScript")
        val modos = listOf(
            Pair("Preguntar siempre", "Eliges cada vez cómo abrirlo"),
            Pair("Sin JavaScript", "Solo se ve el archivo; nada se ejecuta"),
            Pair("Con JavaScript, sin red ni datos", "Se ejecuta, pero no usa internet ni guarda nada"),
            Pair("Aplicación web", "Con red y datos propios, como en otro navegador. Directo si el archivo es tuyo; si viene de fuera, pregunta")
        )
        val modo = ajustes.htmlLocalModo
        for (i in modos.indices) {
            hoja.fila(modos[i].first, modos[i].second, null, icono = if (modo == i) "●" else "○") {
                ajustes.htmlLocalModo = i
                repintar()
            }
        }
        hoja.nota("Un .html sin JavaScript se abre siempre sin preguntar.")

        hoja.seccion("Origen del archivo")
        hoja.interruptor(
            "Descargas cuenta como del dispositivo",
            if (modo == 3) "Los .html de la carpeta Descargas se abren sin preguntar. Desactívalo para que pregunten" else "Solo se usa con el modo «Aplicación web»",
            ajustes.htmlDescargasConfianza
        ) { v ->
            ajustes.htmlDescargasConfianza = v
            repintar()
        }
        hoja.nota("Los archivos que llegan por correo, mensajería, la nube u otro navegador siempre preguntan.")

        val apps = AppLocal.registradas()
        hoja.seccion("Aplicaciones web guardadas · " + apps.size)
        if (apps.isEmpty()) {
            hoja.nota("Aún no hay ninguna. Aparecen al abrir un .html como aplicación web.")
        }
        val fecha = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT)
        for (a in apps.take(3)) {
            val conservada = (ajustes.conservadoDe(AppLocal.host(a.espacio)) and Conservar.DATOS) != 0
            hoja.filaLista(
                a.nombre.firstOrNull()?.uppercase() ?: "?", tonoDe(a.espacio), a.nombre,
                "espacio " + a.espacio + " · " + fecha.format(java.util.Date(a.ultima)) + (if (conservada) " · 🔒 datos conservados" else ""), null,
                {
                    if (a.copia.isEmpty()) {
                        hacer(AccionMenu.APPS_LOCALES)
                    } else {
                        hoja.cerrar()
                        g.abrirApp(a.copia)
                    }
                },
                { hacer(AccionMenu.APPS_LOCALES) }, { hacer(AccionMenu.APPS_LOCALES) }
            )
        }
        hoja.fila("Ver todas, abrir y borrar datos", null, apps.size.toString(), icono = "🧩") { hacer(AccionMenu.APPS_LOCALES) }
        hoja.nota("«Borrar todo» y «Borrar cookies y datos de todos los sitios» también borran los datos de las aplicaciones, salvo las que conserven los suyos.")

        hoja.seccion("También")
        hoja.fila("Privacidad y datos por sitio", icono = "🔒") { hacer(AccionMenu.PRIVACIDAD) }
    }

    // ---------------------------------------------------------------- conservar el sitio de la pestaña

    private fun pintarConservar() {
        hoja.barraTitulo("Conservar este sitio", { ir(PAGINA) }, { hoja.cerrar() })
        val p = g.pestana()
        val host = if (p == null || p.inicio) "" else ReglasUsuario.clave(Omnibox.hostDe(p.url))
        if (host.isEmpty()) {
            hoja.nota("Abre una página para elegir qué conservar de su sitio.")
            return
        }
        hoja.nota("Sitio: " + host)
        Conservar.pintar(hoja, ajustes, host) { repintar() }
    }

    // ---------------------------------------------------------------- multimedia

    private fun pintarMultimedia() {
        sub("Multimedia")
        hoja.fila("Enlaces multimedia, magnets y Mega", "Qué hacer con vídeos, audio y torrents", icono = "🔗") { hacer(AccionMenu.MEDIA) }
        hoja.fila("Reproducción en segundo plano", "Seguir oyendo con la pantalla apagada", icono = "🎧") { hacer(AccionMenu.SEGUNDO_PLANO) }
        hoja.fila("Lectura y voz", "Voz del modo lectura y aspecto de la vista", icono = "📖") { hacer(AccionMenu.LECTURA_VOZ) }
    }

    // ---------------------------------------------------------------- general

    private fun pintarGeneral() {
        sub("General")
        hoja.fila("Buscador", null, g.buscador(), icono = "🔍") { hacer(AccionMenu.MOTOR) }
        hoja.fila("Al abrir Optimo", null, g.arranque(), icono = "🚀") { hacer(AccionMenu.ARRANQUE) }
        hoja.fila("Archivos .html y aplicaciones", "Cómo se abren, aplicaciones guardadas", g.htmlLocales(), icono = "📄") { ir(HTMLLOCAL) }
        hoja.fila("Aplicaciones instaladas", "Avisos de instalación, tus aplicaciones y sitios rechazados", AppsInstaladas.todas().size.toString(), icono = "📲") { ir(APPS_INST) }
        hoja.interruptor("Herramientas de desarrollo: capturar desde el inicio", "Recarga las páginas abiertas para aplicarlo", g.devCaptura()) { hacer(AccionMenu.DEV_CAPTURA) }
        hoja.interruptor(
            "Proteger tu red local", "Las webs de internet no pueden pedir nada a tu router, NAS o localhost desde la página",
            ajustes.bloquearRedLocal
        ) { v -> ajustes.bloquearRedLocal = v }
        hoja.fila("Copia de seguridad", "Exportar e importar tus datos", icono = "💽") { hacer(AccionMenu.COPIA) }
        val motor = MotorWeb.estado()
        if (motor != null) {
            hoja.fila(
                "Motor web (WebView)", motor.detalle() + (if (motor.viejo) " · conviene actualizarlo" else ""),
                if (motor.viejo) "Actualizar" else null, motor.viejo, "🧩"
            ) { MotorWeb.menu(act, paleta, privada) }
        }
        hoja.fila("Acerca de Optimo", icono = "ℹ") { hacer(AccionMenu.ACERCA) }
    }
}
