package com.optimo.navegador

import android.app.Activity

/** Lo que el panel del candado necesita de MainActivity. */
interface AnfitrionCandado : ConAviso, ConCopia, ConCompartir {
    fun correoTemporal()
    fun silenciar(p: Pestana)
    fun mantenidaActiva(p: Pestana): Boolean
    fun alternarMantenerActiva()
    fun certificado(p: Pestana)

    /** «Emitido por X · caduca …» del certificado de la página, o null si el WebView no lo ha dado. */
    fun resumenCertificado(p: Pestana): String?
    fun privacidadSitio(host: String)
    fun bloquear(p: Pestana)
    fun desbloquear(p: Pestana)
    fun abrirProteccion()
    fun abrirCentro()

    /** Un toque: con proxy elegido lo quita (y apaga OptimoTor si la encendió Optimo); sin proxy elige Tor (SOCKS) y lo conecta. */
    fun alternarTor()
    fun alternarEscritorio()
    fun personalizar(p: Pestana)
    fun cargar(p: Pestana, url: String)
    fun opciones(titulo: String, items: List<Pair<String, () -> Unit>>)
}

/**
 * El panel que sale al pulsar el candado de la barra: arriba, las líneas de datos que el usuario haya elegido (tipo de conexión, proxy, bloqueos…)
 * y debajo sus opciones, en el orden elegido en Aspecto › Interfaz de Optimo › Candado ([OpcionesCandado]). Cada elemento solo sale cuando tiene
 * sentido en la página (el certificado, solo en HTTPS; «mantener activa», solo en páginas web normales…).
 */
class PanelCandado(
    private val act: Activity,
    private val paleta: Paleta,
    private val ajustes: Ajustes,
    private val g: AnfitrionCandado,
    private val p: Pestana
) {
    private val https get() = p.url.startsWith("https://")
    private val http get() = p.url.startsWith("http://")
    private val host get() = Omnibox.hostDe(p.url)

    /** Página web normal (ni privada, ni inicio, ni guardada, ni aplicación local). */
    private val web get() = !p.privada && !p.inicio && !p.sinConexion && !p.appWeb && p.url.startsWith("http")

    fun mostrar() {
        val lineas = ArrayList<String>()
        val items = ArrayList<Pair<String, () -> Unit>>()
        for (e in OpcionesCandado.lista(ajustes)) {
            if (e.info) datos(e.id)?.let { lineas.add(it) } else opcion(e.id)?.let { items.add(it) }
        }
        val titulo = when {
            lineas.isNotEmpty() -> lineas.joinToString("\n")
            items.isNotEmpty() -> "Esta página"
            else -> "No hay nada elegido para el candado. Puedes añadirlo en Aspecto › Interfaz de Optimo › Candado."
        }
        g.opciones(titulo, items)
    }

    private fun estadoConexion(): String = when {
        p.appWeb -> "Archivo de este dispositivo abierto como aplicación web (almacenamiento y red)"
        p.archivoLocal -> "Archivo de este dispositivo (sin conexión)"
        p.sinConexion -> "Página guardada (sin conexión)"
        p.privada -> "Pestaña privada"
        p.inicio -> "Página de inicio de Optimo"
        https && ExcepcionesSsl.hayParaSitio(ExcepcionesSsl.clave(p.url), p.privada) -> "Conexión cifrada, pero con un certificado no válido que autorizaste"
        https -> "Conexión segura (HTTPS)"
        http -> "Conexión sin cifrar (HTTP)"
        else -> "Sin conexión"
    }

    private fun textoProxy(): String {
        val proxy = ajustes.anonProxy
        val partes = ArrayList<String>()
        partes.add(if (proxy.isEmpty()) "Sin proxy (conexión directa)" else "Proxy: " + Anonimato.nombreProxy(proxy))
        if (proxy == Anonimato.PROXY_TOR_HTTP || proxy == Anonimato.PROXY_TOR_SOCKS) partes.add("OptimoTor: " + OptimoTorControl.textoEstado(act))
        if (Anonimato.hayVpn(act)) partes.add("VPN activa")
        return partes.joinToString(" · ")
    }

    /** Línea de datos de [id], o null si no procede en esta página. */
    private fun datos(id: String): String? = when (id) {
        "conexion" -> estadoConexion()
        "mantenida" -> if (g.mantenidaActiva(p)) "Mantenida activa en segundo plano" else null
        "dominio" -> if (!p.inicio && p.url.isNotEmpty()) host else null
        "bloqueos" -> if (web) {
            val m = p.emergentesBloqueados.get()
            "Bloqueados en esta página: " + p.bloqueados.get() + (if (m > 0) " (y $m emergentes)" else "")
        } else null
        "cert_resumen" -> if (https && !p.sinConexion && !p.appWeb) g.resumenCertificado(p) else null
        "proxy" -> textoProxy()
        "huella" -> "Huella digital: " + listOf("desactivada", "estándar", "estricta")[ajustes.anonHuella]
        "region" -> "Hora e idioma: " + Anonimato.nombreRegion(ajustes.anonRegion)
        else -> null
    }

    /** Opción de [id] (texto y acción), o null si no procede en esta página. */
    private fun opcion(id: String): Pair<String, () -> Unit>? = when (id) {
        "silenciar" -> Pair(if (p.silenciada) "🔊 Activar el sonido de esta pestaña" else "🔇 Silenciar esta pestaña") { g.silenciar(p) }
        "mantener" -> if (web) {
            Pair(if (g.mantenidaActiva(p)) "🔴 Dejar de mantener activa esta pestaña" else "🔴 Mantener activa con la pantalla bloqueada") { g.alternarMantenerActiva() }
        } else null
        "certificado" -> if (https && !p.sinConexion && !p.appWeb && !p.inicio) Pair("🔒 Certificado de la conexión…") { g.certificado(p) } else null
        "privacidad" -> if (!p.privada && !p.inicio && !p.appWeb && p.url.startsWith("http")) Pair("🛡 Privacidad de este sitio…") { g.privacidadSitio(host) } else null
        "bloquear" -> if (web) {
            if (ReglasUsuario.bloqueaDominio(host.lowercase())) Pair("✅ Desbloquear este sitio…") { g.desbloquear(p) }
            else Pair("🚫 Bloquear este sitio…") { g.bloquear(p) }
        } else null
        "copiar" -> if (!p.inicio && p.url.isNotEmpty()) Pair("Copiar dirección") { g.copiar(p.url) } else null
        "compartir" -> if (!p.inicio && p.url.isNotEmpty()) Pair("Compartir página") { g.compartir(p.url) } else null
        "proteccion" -> if (web) Pair("🛡 Protección de este sitio…") { g.abrirProteccion() } else null
        "tor" -> opcionTor()
        "anonimato" -> Pair("🧅 Anonimato: proxy, Tor y huella digital…") { g.abrirCentro() }
        "ip" -> Pair("📍 Comprobar mi IP y país") { comprobarIp() }
        "https" -> if (web && http) Pair("🔁 Abrir la versión segura (HTTPS)") { g.cargar(p, "https://" + p.url.removePrefix("http://")) } else null
        "escritorio" -> if (web) Pair("🖥 Versión de escritorio (sí / no)") { g.alternarEscritorio() } else null
        "personalizar" -> if (web) Pair("🎛 Personalizar este sitio…") { g.personalizar(p) } else null
        "correo" -> Pair("✉ Correo temporal…") { g.correoTemporal() }
        "copiar_dominio" -> if (web) Pair("Copiar solo el dominio") { g.copiar(host) } else null
        else -> null
    }

    /** «Conectar Tor» si no hay proxy; «Desconectar» (o «Cancelar», mientras conecta) si lo hay. Siempre el mismo toque. */
    private fun opcionTor(): Pair<String, () -> Unit> {
        val proxy = ajustes.anonProxy.trim()
        val esTor = proxy == Anonimato.PROXY_TOR_HTTP || proxy == Anonimato.PROXY_TOR_SOCKS
        val texto = when {
            proxy.isEmpty() -> "🧅 Conectar Tor"
            esTor && OptimoTorControl.estado == OptimoTorControl.INICIANDO -> "🧅 Cancelar la conexión de Tor"
            esTor -> "🧅 Desconectar Tor"
            else -> "🧅 Desconectar el proxy (" + Anonimato.nombreProxy(proxy) + ")"
        }
        return Pair(texto) { g.alternarTor() }
    }

    /** Pide a un servicio de IP la dirección y el país con que sale la red propia de Optimo (con el proxy, debe salir el del proxy). */
    private fun comprobarIp() {
        g.avisar("Comprobando…")
        Thread {
            val texto = try {
                Anonimato.comprobarIp()
            } catch (e: Exception) {
                "No se pudo comprobar: " + (e.message ?: e.javaClass.simpleName)
            }
            act.runOnUiThread {
                val h = Hoja(act, paleta, p.privada)
                h.encabezado("Tu salida a internet")
                for (linea in texto.split('\n')) h.nota(linea)
                if (Anonimato.hayVpn(act)) h.nota("Hay una VPN activa: esta salida puede ser la de la VPN y no la del proxy de Optimo.")
                h.nota("Esto lo ve la red propia de Optimo. Para ver lo que ve una página, abre una web de IP en una pestaña.")
                h.boton("Cerrar") { h.cerrar() }
                h.mostrar()
            }
        }.start()
    }
}
