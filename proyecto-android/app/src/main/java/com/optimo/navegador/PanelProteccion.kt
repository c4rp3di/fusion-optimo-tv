package com.optimo.navegador

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View

private val manejadorUi = Handler(Looper.getMainLooper())

private fun num(n: Int): String = if (n >= 100000) (n / 1000).toString() + " k" else n.toString()

/** Color y trazo del escudo según el estado. */
private fun pintarEscudo(v: VistaEscudo, e: EstadoEscudo, paleta: Paleta) {
    when (e) {
        EstadoEscudo.ACTIVO -> v.fijar(paleta.seguro, true, false, true)
        EstadoEscudo.PAUSADO -> v.fijar(paleta.advertencia, false, true, false)
        EstadoEscudo.APAGADO -> v.fijar(paleta.tenue, false, true, false)
        EstadoEscudo.NO_APLICA -> v.fijar(paleta.tenue, false, false, false)
    }
}

/**
 * Hoja del escudo de la barra de direcciones: qué hace la protección en la página activa (estado, cifras, dominios más
 * bloqueados) y sus ajustes por sitio, con acceso al resto (datos del sitio, personalizar, centro de protección).
 */
class PanelProteccion(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val g: AnfitrionProteccion,
    private val p: Pestana
) {
    private val hoja = Hoja(act, paleta, p.privada, true)
    private val host = ReglasUsuario.clave(Omnibox.hostDe(p.url))

    fun mostrar() {
        pintar()
        hoja.mostrar()
    }

    /** Se vuelve a pintar después de que termine la acción actual (no dentro del propio evento del interruptor). */
    private fun repintar() {
        manejadorUi.post { pintar() }
    }

    private fun pintar() {
        hoja.limpiar()
        val estado = g.estado(p)
        val icono = VistaEscudo(act)
        pintarEscudo(icono, estado, paleta)
        val sub = when (estado) {
            EstadoEscudo.ACTIVO -> if (p.privada) "Pestaña privada · protección activa" else "Protección activa en este sitio"
            EstadoEscudo.PAUSADO -> "Protección pausada en este sitio"
            EstadoEscudo.APAGADO -> "Bloqueo desactivado en todos los sitios"
            EstadoEscudo.NO_APLICA -> "Nada que bloquear en esta página"
        }
        val colorSub = if (estado == EstadoEscudo.ACTIVO) paleta.seguro else if (estado == EstadoEscudo.NO_APLICA) paleta.tenue else paleta.advertencia
        val cerrarBtn = hoja.botonIcono("✕") { hoja.cerrar() }
        hoja.cabecera(icono, if (host.isEmpty()) "Esta página" else host, sub, colorSub, cerrarBtn)

        if (!p.privada) {
            hoja.interruptor(
                "Protección en este sitio",
                if (estado == EstadoEscudo.APAGADO) "Desactivada para todos los sitios: al activarla se enciende para todos"
                else "Anuncios, rastreadores, emergentes y redirecciones",
                estado == EstadoEscudo.ACTIVO
            ) { v ->
                if (estado == EstadoEscudo.APAGADO) {
                    if (v) {
                        g.fijarBloqueoGlobal(true)
                        g.recargarConAjustes(p, host)
                    }
                } else if ((estado == EstadoEscudo.ACTIVO) != v) {
                    g.alternarPausa(p) { repintar() }
                }
                repintar()
            }
        }

        val hoy = EstadisticasBloqueo.hoy()
        hoja.cifras(
            listOf(
                Pair(num(p.bloqueados.get()), "anuncios y\nrastreadores"),
                Pair(num(p.emergentesBloqueados.get()), "emergentes y\nredirecciones"),
                Pair(num(hoy[0] + hoy[1] + hoy[2] + hoy[3]), "hoy en todos\nlos sitios")
            )
        )

        val tops = p.dev.bloqueadosPorHost()
        if (tops.isNotEmpty()) {
            hoja.seccion("Más bloqueados en esta página")
            for ((dominio, n) in tops.take(4)) {
                hoja.fila(dominio, null, n.toString()) { g.permitirDominio(p, dominio) }
            }
            if (tops.size > 4) hoja.fila("Ver todos (" + tops.size + ")…") {
                hoja.cerrar()
                g.verBloqueados(p, host)
            }
            hoja.nota("Toca un dominio para permitirlo si algo de la página deja de funcionar.")
        }

        if (!p.privada && host.isNotEmpty()) {
            hoja.seccion("En este sitio")
            hoja.fila("Ventanas emergentes", null, NombresSitio.EMERGENTES[ajustes.emergentesEn(host) + 1]) {
                g.elegirEmergentes(p, host) { repintar() }
            }
            hoja.fila("Cookies de terceros", "Al cambiar se recarga la página", NombresSitio.COOKIES[ajustes.cookiesTercerosModoEn(host)]) {
                ajustes.fijarCookiesTercerosEn(host, (ajustes.cookiesTercerosModoEn(host) + 1) % 3)
                g.recargarConAjustes(p, host)
                repintar()
            }
            hoja.fila("Imágenes", "Al cambiar se recarga la página", NombresSitio.IMAGENES[ajustes.imagenesEn(host)]) {
                ajustes.fijarImagenesEn(host, (ajustes.imagenesEn(host) + 1) % 3)
                g.recargarConAjustes(p, host)
                repintar()
            }
        }

        if (estado != EstadoEscudo.NO_APLICA) {
            hoja.seccion("En la página")
            hoja.fila("Quitar capa que tapa la página", "Avisos, muros anti-bloqueador, ventanas modales") {
                hoja.cerrar()
                g.quitarCapa(p)
            }
            hoja.fila("Bloquear un anuncio o elemento", "Toca lo que quieres ocultar o bloquear") {
                hoja.cerrar()
                g.elegirElemento(p)
            }
            if (!p.privada && host.isNotEmpty()) {
                if (ReglasUsuario.bloqueaDominio(host.lowercase())) {
                    hoja.fila("Desbloquear este sitio", "Lo bloqueaste tú") {
                        hoja.cerrar()
                        g.desbloquearSitio(p)
                    }
                } else {
                    hoja.fila("Bloquear este sitio", "Sale de la página y no vuelve a cargar") {
                        hoja.cerrar()
                        g.bloquearSitio(p)
                    }
                }
            }
        }

        hoja.seccion("Más")
        if (!p.privada && host.isNotEmpty()) {
            hoja.fila("Datos y permisos de este sitio", "Cookies, almacenamiento, permisos, reglas") {
                hoja.cerrar()
                g.datosDelSitio(host)
            }
            hoja.fila("Personalizar este sitio", "CSS propio, versión de escritorio, modo oscuro…") {
                hoja.cerrar()
                g.personalizar(p)
            }
        }
        if (estado != EstadoEscudo.NO_APLICA) {
            hoja.fila("Conexión y certificado") {
                hoja.cerrar()
                g.conexion()
            }
        }
        hoja.fila("Todas las opciones de protección") {
            hoja.cerrar()
            g.abrirCentro()
        }
        if (p.privada) hoja.nota("En pestañas privadas no se guardan ajustes, reglas ni estadísticas por sitio.")
    }
}

/**
 * Protección: la categoría del menú para todo el bloqueo. Estado y estadísticas arriba, lo que se puede hacer en la página
 * abierta, y después las listas, reglas, emergentes y rastreo. Se abre desde el menú, desde el ⚙ del escudo y desde el
 * icono de escudo de la pantalla de inicio.
 */
class CentroProteccion(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val g: AnfitrionProteccion,
    private val privada: Boolean
) {
    private val hoja = Hoja(act, paleta, privada, true)

    /** Estado de Orbot (null mientras se comprueba). Se mide una vez al abrir y tras cada acción, no al repintar. */
    private var estadoOrbot: String? = null

    fun mostrar() {
        pintar()
        hoja.interceptarAtras {
            hoja.cerrar()
            g.volverAlMenu()
            true
        }
        hoja.mostrar()
        refrescarOrbot()
        // Mientras el panel está abierto, se repinta cuando OptimoTor avisa de un cambio (conectando, conectada, IP de salida…).
        OptimoTorControl.alCambiarPanel = { repintar() }
        hoja.alCerrar { OptimoTorControl.alCambiarPanel = null }
        if (OptimoTorControl.instalado(act) && OptimoTorControl.estado == OptimoTorControl.DESCONOCIDO) OptimoTorControl.pedirEstado(act)
    }

    private fun refrescarOrbot() {
        Thread {
            val t = OrbotControl.textoEstado(act, ajustes.anonProxy)
            manejadorUi.post { estadoOrbot = t; repintar() }
        }.also { it.isDaemon = true }.start()
    }

    private fun menuOptimoTor() {
        if (!OptimoTorControl.instalado(act)) {
            g.avisar("OptimoTor no está instalada. Con ella, Optimo conecta y desconecta Tor solo")
            return
        }
        if (!OptimoTorControl.permitido(act)) {
            g.avisar("Optimo no tiene permiso para controlar OptimoTor: deben ir firmadas con la misma clave y OptimoTor instalarse primero")
            return
        }
        val enMarcha = OptimoTorControl.estado == OptimoTorControl.CONECTADO || OptimoTorControl.estado == OptimoTorControl.INICIANDO
        val opciones = listOf(
            if (enMarcha) "Desconectar Tor" else "Conectar Tor",
            "Nueva identidad",
            "Abrir OptimoTor",
            "Actualizar estado"
        )
        Dialogos.elegir(act, paleta, privada, "OptimoTor", opciones, -1) { i ->
            when (i) {
                0 -> if (enMarcha) {
                    OptimoTorControl.detener(act)
                    g.avisar("Desconectando Tor…")
                } else if (OptimoTorControl.iniciar(act)) {
                    g.avisar("Conectando Tor…")
                } else {
                    g.avisar("No se pudo abrir OptimoTor")
                }
                1 -> if (OptimoTorControl.estado == OptimoTorControl.CONECTADO) {
                    OptimoTorControl.nuevaIdentidad(act)
                    g.avisar("Identidad nueva pedida. Recarga las páginas para usar la nueva salida")
                } else {
                    g.avisar("Tor no está conectado")
                }
                2 -> if (!OptimoTorControl.abrir(act)) g.avisar("No se pudo abrir OptimoTor")
                else -> OptimoTorControl.pedirEstado(act)
            }
            manejadorUi.postDelayed({ repintar() }, 1500L)
        }
    }

    private fun menuOrbot() {
        Dialogos.elegir(act, paleta, privada, "Orbot", listOf("Abrir Orbot", "Actualizar estado"), -1) { i ->
            if (i == 1) {
                estadoOrbot = null
                repintar()
                refrescarOrbot()
            } else if (!OrbotControl.instalado(act)) {
                g.avisar("Orbot no está instalado")
            } else if (!OrbotControl.abrir(act)) {
                g.avisar("No se pudo abrir Orbot")
            } else {
                g.avisar("Pulsa Conectar en Orbot y vuelve: usa «Actualizar estado»")
            }
        }
    }

    private fun repintar() {
        manejadorUi.post { pintar() }
    }

    /** Cierra la hoja y abre otra pantalla (las pantallas de ajustes son diálogos propios de MainActivity). */
    private fun ir(d: Destino) {
        hoja.cerrar()
        g.abrir(d)
    }

    private fun pintar() {
        hoja.limpiar()
        hoja.barraTitulo("Protección", {
            hoja.cerrar()
            g.volverAlMenu()
        }, { hoja.cerrar() })
        val activo = ajustes.bloquearAnuncios
        val hoy = EstadisticasBloqueo.hoy()
        val nHoy = hoy[0] + hoy[1] + hoy[2] + hoy[3]
        val icono = VistaEscudo(act)
        pintarEscudo(icono, if (activo) EstadoEscudo.ACTIVO else EstadoEscudo.APAGADO, paleta)
        hoja.tarjetaEstado(
            icono,
            if (activo) "Protección activa" else "Protección desactivada",
            if (activo) nHoy.toString() + (if (nHoy == 1) " bloqueo hoy" else " bloqueos hoy") else "Los anuncios y rastreadores no se bloquean",
            if (activo) paleta.seguro else paleta.advertencia,
            activo
        ) { v ->
            g.fijarBloqueoGlobal(v)
            repintar()
        }

        // ---- estadísticas
        val total = EstadisticasBloqueo.total()
        val sem = EstadisticasBloqueo.ultimos(7)
        val sumaTotal = total.sum()
        if (!EstadisticasBloqueo.activas && sumaTotal == 0) {
            hoja.nota("Las estadísticas están desactivadas: no se guarda nada de lo que se bloquea.")
        } else if (sumaTotal == 0) {
            hoja.nota("Aún no hay datos. Se irán sumando mientras navegas (las pestañas privadas no cuentan).")
        } else {
            hoja.cifras(listOf(Pair(num(nHoy), "hoy"), Pair(num(sem.sum()), "últimos 7 días"), Pair(num(sumaTotal), "en total")))
            hoja.barras(EstadisticasBloqueo.serieDiaria(14), "hace 14 días", "hoy")
            for (i in 0..3) {
                if (total[i] > 0) hoja.dato(EstadisticasBloqueo.NOMBRES[i], num(total[i]))
            }
            val desde = EstadisticasBloqueo.desdeFecha()
            if (desde.isNotEmpty()) hoja.nota("Datos desde el " + desde + " (se guardan hasta 90 días).")
            val dominios = EstadisticasBloqueo.topDominios(5)
            if (dominios.isNotEmpty()) {
                hoja.seccion("Dominios más bloqueados")
                for ((d, n) in dominios) hoja.dato(d, num(n))
                hoja.fila("Ver los 50 más bloqueados…") { verTop(true) }
            }
            val sitios = EstadisticasBloqueo.topSitios(5)
            if (sitios.isNotEmpty()) {
                hoja.seccion("Sitios con más bloqueos")
                for ((s, n) in sitios) hoja.dato(s, num(n))
                hoja.fila("Ver los 50 sitios con más bloqueos…") { verTop(false) }
            }
        }

        // ---- la página abierta
        val p = g.pestanaActual()
        if (p != null && g.estado(p) != EstadoEscudo.NO_APLICA) {
            val host = ReglasUsuario.clave(Omnibox.hostDe(p.url))
            hoja.seccion("En esta página · " + host)
            if (!p.privada && activo) {
                hoja.interruptor("Protección en este sitio", "Apágala un rato para ver la página tal cual (anuncios, reglas, emergentes y cookies)", g.estado(p) != EstadoEscudo.PAUSADO) {
                    g.alternarPausa(p) { repintar() }
                    repintar()
                }
            }
            if (!p.privada && host.isNotEmpty()) {
                hoja.fila("Ventanas emergentes", null, NombresSitio.EMERGENTES[ajustes.emergentesEn(host) + 1]) {
                    g.elegirEmergentes(p, host) { repintar() }
                }
            }
            val nb = p.bloqueados.get()
            if (nb > 0) hoja.fila("Ver lo bloqueado en esta página", "Dominios y cuántas veces", nb.toString()) {
                hoja.cerrar()
                g.verBloqueados(p, host)
            }
            hoja.fila("Quitar capa que tapa la página", "Avisos, muros anti-bloqueador, ventanas modales") {
                hoja.cerrar()
                g.quitarCapa(p)
            }
            hoja.fila("Bloquear un anuncio o elemento", "Toca lo que quieres ocultar o bloquear") {
                hoja.cerrar()
                g.elegirElemento(p)
            }
        }

        // ---- reglas y listas
        hoja.seccion("Reglas y listas")
        hoja.fila("Listas de bloqueo", "OISD, HaGeZi, EasyList… y las tuyas") { ir(Destino.LISTAS) }
        hoja.fila("Técnicas contra anuncios", "Scripts sustitutos, vídeo vacío, rutas, huecos") { ir(Destino.TECNICAS) }
        hoja.fila("Reglas de sitios y anuncios", "Ocultar elementos, estilos y excepciones", ReglasUsuario.total.toString()) { ir(Destino.REGLAS) }
        hoja.fila("Mis dominios bloqueados", null, ReglasUsuario.listaDominios().size.toString()) { ir(Destino.DOMINIOS) }
        hoja.fila("Sitios vistos sin protección", null, ajustes.sitiosPausados().size.toString()) { ir(Destino.PAUSADOS) }

        // ---- emergentes
        hoja.seccion("Ventanas emergentes y redirecciones")
        val modos = listOf("recomendado", "estricto", "permitir todas")
        hoja.fila("Pestañas emergentes", null, modos[ajustes.emergentes.coerceIn(0, 2)]) { ir(Destino.EMERGENTES_MODO) }
        hoja.interruptor("Bloquear redirecciones automáticas", "Cuando la página te lleva a otro sitio sin que toques nada", ajustes.bloquearRedirecciones) { v ->
            ajustes.bloquearRedirecciones = v
            repintar()
        }
        hoja.fila("Sitios con permiso", null, ajustes.emergentesPermitidos().size.toString()) { ir(Destino.EMERGENTES_SITIOS) }

        // ---- rastreo y conexión
        hoja.seccion("Rastreo y conexión")
        hoja.interruptor("Cookies de terceros", "Las que ponen otros sitios dentro de la página", ajustes.cookiesTerceros) { v ->
            g.fijarCookiesTerceros(v)
            repintar()
        }
        hoja.interruptor("Usar HTTPS primero", "Prueba la versión cifrada y vuelve a http solo si falla", ajustes.httpsPrimero) { v ->
            ajustes.httpsPrimero = v
            repintar()
        }
        hoja.interruptor(
            "Rechazar archivos con rutas privadas", "Otra app no podrá hacer que Optimo muestre sus propios datos internos (file://)",
            ajustes.rechazarRutasPropias
        ) { v -> ajustes.rechazarRutasPropias = v }

        // ---- anonimato
        hoja.seccion("Anonimato")
        val niveles = listOf("Desactivado", "Estándar", "Estricto")
        hoja.fila("Huella digital del navegador", "Lo que una web puede medir para reconocerte", niveles[ajustes.anonHuella]) {
            Dialogos.elegir(act, paleta, privada, "Huella digital del navegador", listOf(
                "Desactivado",
                "Estándar: «no me rastrees», sin batería, red ni núcleos",
                "Estricto: además altera canvas, WebGL y audio, sin referer entre sitios y sin WebRTC"
            ), ajustes.anonHuella) { i ->
                ajustes.anonHuella = i
                g.aplicarAnonimato()
                repintar()
            }
        }
        hoja.fila("Hora e idioma", "La zona horaria y el idioma que anuncia el navegador", Anonimato.nombreRegion(ajustes.anonRegion)) { elegirRegion() }
        hoja.interruptor("Quitar rastreadores de los enlaces", "utm_, fbclid, gclid… al tocar un enlace", ajustes.anonLimpiarUrl) { v ->
            ajustes.anonLimpiarUrl = v
        }
        hoja.fila("Proxy o Tor", "Oculta tu IP: todo el tráfico sale por otro equipo", Anonimato.nombreProxy(ajustes.anonProxy)) { elegirProxy() }
        hoja.fila("OptimoTor", "Tor hecho para Optimo: toca para conectar, desconectar o cambiar de identidad", OptimoTorControl.textoEstado(act)) { menuOptimoTor() }
        if (OptimoTorControl.instalado(act)) {
            hoja.interruptor(
                "Conectar OptimoTor solo",
                "Se conecta al elegir Tor o abrir Optimo con Tor, y se desconecta al dejar de usar Tor o al cerrar Optimo",
                ajustes.anonTorAuto
            ) { v ->
                ajustes.anonTorAuto = v
                repintar()
            }
        }
        if (estadoOrbot != null && estadoOrbot != "no instalado") {
            hoja.fila("Orbot", "Alternativa a OptimoTor: toca para abrirlo o actualizar el estado", estadoOrbot) { menuOrbot() }
        }
        if (Anonimato.hayVpn(act)) {
            hoja.fila("VPN activa", "El tráfico sale por ella aunque el proxy esté desactivado. Si es la de Orbot, quita Optimo de su lista de apps o apágala", null, true) { }
        }
        if (ajustes.anonProxy.isNotEmpty()) {
            hoja.interruptor(
                "Permitir pestañas privadas con proxy", "Su perfil aislado puede no usar el proxy: compruébalo antes con «Comprobar mi IP» en una pestaña privada",
                ajustes.anonPrivadasProxy
            ) { v ->
                ajustes.anonPrivadasProxy = v
                repintar()
            }
        }
        hoja.fila("Comprobar mi IP y país", "Con el proxy activo, debe salir el del proxy") { comprobarIp() }
        hoja.nota("Con un proxy, si no está en marcha las páginas no cargan ni se descarga (no se vuelve a la conexión directa). Para Tor usa OptimoTor (Optimo la conecta sola) u Orbot arrancado antes; elige «Tor (SOCKS)»: solo con Tor se abren las direcciones .onion, y el túnel HTTP de Tor no abre bien las de http://. Con proxy se desactivan WebRTC, la ubicación y Safe Browsing. En un sitio que se rompa, usa «Protección en este sitio».")

        // ---- privacidad
        hoja.seccion("Privacidad y datos")
        hoja.fila("Privacidad y datos", "Historial, datos por sitio, permisos, borrado al salir") { ir(Destino.PRIVACIDAD) }
        hoja.fila("Ajustes propios de cada sitio", null, ajustes.sitiosConAjustes().size.toString()) { ir(Destino.POR_SITIO) }

        // ---- estadísticas
        hoja.seccion("Estadísticas")
        hoja.interruptor("Guardar estadísticas de bloqueo", "Solo en este dispositivo, cifradas", EstadisticasBloqueo.activas) { v ->
            EstadisticasBloqueo.fijarActivas(v)
            repintar()
        }
        if (sumaTotal > 0) {
            hoja.boton("Borrar estadísticas", true) {
                g.confirmar("Borrar estadísticas", "Se borran los contadores y las listas de sitios y dominios bloqueados. El bloqueo no cambia.", "Borrar") {
                    EstadisticasBloqueo.reiniciar()
                    g.avisar("Estadísticas borradas")
                    repintar()
                }
            }
        }
    }

    private fun elegirProxy() {
        val actual = ajustes.anonProxy
        val opciones = listOf("Desactivado", "Tor (SOCKS 127.0.0.1:9050) · recomendado, abre .onion", "Tor (HTTP 127.0.0.1:8118) · solo https", "Otro proxy…")
        val sel = when (actual) { "" -> 0; Anonimato.PROXY_TOR_SOCKS -> 1; Anonimato.PROXY_TOR_HTTP -> 2; else -> 3 }
        val fijar = { dir: String ->
            ajustes.anonProxy = dir
            g.aplicarAnonimato()
            repintar()
        }
        Dialogos.elegir(act, paleta, privada, "Proxy o Tor", opciones, sel) { i ->
            when (i) {
                0 -> fijar("")
                1 -> fijar(Anonimato.PROXY_TOR_SOCKS)
                2 -> fijar(Anonimato.PROXY_TOR_HTTP)
                else -> Dialogos.texto(act, paleta, privada, "Proxy (http://equipo:puerto o socks5://equipo:puerto)", actual) { t -> fijar(t) }
            }
        }
    }

    private fun elegirRegion() {
        val actual = ajustes.anonRegion
        val partes = Anonimato.partesRegion(actual)
        val nombres = ArrayList<String>()
        nombres.add("Real (sin cambios)")
        for (r in Anonimato.REGIONES) nombres.add(r.first + " · " + r.second + " · " + r.third)
        nombres.add("Otra… (zona|idioma)")
        val sel = when {
            partes == null -> 0
            else -> {
                val i = Anonimato.REGIONES.indexOfFirst { it.second == partes.first && it.third == partes.second }
                if (i >= 0) i + 1 else nombres.size - 1
            }
        }
        val fijar = { r: String ->
            ajustes.anonRegion = r
            g.aplicarAnonimato()
            repintar()
        }
        Dialogos.elegir(act, paleta, privada, "Hora e idioma", nombres, sel) { i ->
            when {
                i == 0 -> fijar("")
                i <= Anonimato.REGIONES.size -> Anonimato.REGIONES[i - 1].let { fijar(it.second + "|" + it.third) }
                else -> Dialogos.texto(act, paleta, privada, "Zona e idioma, p. ej. Europe/Berlin|de-DE", actual) { t ->
                    val x = Anonimato.partesRegion(t)
                    val valida = x != null && (x.first == "UTC" || java.util.TimeZone.getAvailableIDs().contains(x.first))
                    if (x != null && valida) fijar(x.first + "|" + x.second)
                    else g.avisar("Formato no válido: usa una zona como Europe/Berlin, una barra | y un idioma como de-DE")
                }
            }
        }
    }

    private fun comprobarIp() {
        g.avisar("Comprobando…")
        Thread {
            val texto = try { Anonimato.comprobarIp() } catch (e: Exception) { "No se pudo comprobar: " + (e.message ?: e.javaClass.simpleName) }
            manejadorUi.post {
                val h = Hoja(act, paleta, privada)
                h.encabezado("Tu salida a internet")
                for (linea in texto.split('\n')) h.nota(linea)
                if (Anonimato.hayVpn(act)) h.nota("Hay una VPN activa: esta salida puede ser la de la VPN (p. ej. Orbot) y no la del proxy de Optimo.")
                h.nota("Esto lo ve la red propia de Optimo. Para las páginas, abre check.torproject.org o una web de IP en una pestaña.")
                h.boton("Cerrar") { h.cerrar() }
                h.mostrar()
            }
        }.start()
    }

    /** Lista larga (hasta 50) de los dominios bloqueados o de los sitios con más bloqueos. */
    private fun verTop(dominios: Boolean) {
        val h = Hoja(act, paleta, privada)
        h.encabezado(if (dominios) "Dominios más bloqueados" else "Sitios con más bloqueos")
        val lista = if (dominios) EstadisticasBloqueo.topDominios(50) else EstadisticasBloqueo.topSitios(50)
        for ((d, n) in lista) h.dato(d, num(n))
        h.boton("Cerrar") { h.cerrar() }
        h.mostrar()
    }
}
