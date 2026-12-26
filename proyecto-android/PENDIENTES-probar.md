# Pendientes de probar — Optimo

Estado a **1.99.2**. Aquí solo hay **pruebas que hacer en el móvil**. Lo que falta por mejorar o construir está en `PENDIENTES-mejorar.md`.
Tacha lo que ya hayas visto funcionar y dímelo: lo paso al apartado «Ya probado».
Muchas pruebas de anonimato, scripts y bloqueos las hace sola la **Autoprueba** (`pruebas/autoprueba/Autoprueba-Optimo.html`, guía en su `LEEME.md`): ábrela en Optimo, pulsa «Iniciar batería» y pásame el informe.
Mientras no haya SDK en el entorno de trabajo, el Kotlin se comprueba con `pruebas/estatica/verificar.py` y el JS con Playwright (`pruebas/`); nada de eso sustituye a compilar y probar en el móvil.

## 1. Por probar en el móvil (versiones recientes)
Tacha lo que ya hayas visto funcionar. Si algo falla, el apartado entre paréntesis dice dónde mirar.
Muchas pruebas de anonimato, scripts y bloqueos las hace sola la **Autoprueba** (`pruebas/autoprueba/Autoprueba-Optimo.html`, guía en su `LEEME.md`): ábrela en Optimo, pulsa «Iniciar batería» y pásame el informe.

**Sin teclado al abrir (1.91.3, sin compilar)**
- [ ] Sin teclado al abrir (1.91.3): guardar una descarga, instalar una app web, abrir un archivo como app web («Espacio de datos») y el «Nombre» al añadir un acceso a inicio no deben abrir el teclado ni dar foco al campo; al tocar el campo, el teclado sale y el nombre queda seleccionado. Los demás formularios (nuevo grupo, bloquear dominio, renombrar…) siguen abriéndolo. Si algún campo sigue sacando el teclado, mirar `Hoja.sinFocoInicial`.

**Orbot desde Optimo (1.90.4, sin compilar)**
- [ ] Centro de protección › Anonimato › fila «Orbot»: con Orbot parado dice «parado»; con Tor conectado «en marcha (puertos…)». «Actualizar estado» lo repite. «Abrir Orbot» lo abre.
- [ ] Activar «Proxy o Tor» (HTTP/SOCKS) con Orbot parado: aviso con botón «Abrir Orbot»; con Orbot en marcha: toast «Proxy Tor activo (Orbot en marcha)».
- [ ] Con la VPN de Orbot activa: aparece la fila roja «VPN activa» y «Comprobar mi IP» añade el aviso. Sin VPN no sale. Con la VPN de Orbot solo para otras apps, no debe salir en Optimo.
- [ ] Si no compila: `OrbotControl.kt`, `CentroProteccion.menuOrbot`, `MainActivity.avisarSiOrbotParado`, `Anonimato.hayVpn`.
- Hecho y descartado: iniciar/detener Orbot desde Optimo (Orbot 17.9.9 ignora los intents). Para Tor solo como proxy sin VPN: Orbot › Ajustes › General › «Modo de usuario avanzado».

**Lectura y voz (1.76 – 1.78)**
- [ ] 🔊 lee; ⏸ pausa; ▶ sigue donde se dejó (también con velocidad alta).
- [ ] Con la voz activa, tocar una palabra sigue desde ella; en un enlace, lo abre; en pausa también funciona.
- [ ] Al pulsar 🔊 con el artículo desplazado, empieza por lo que se ve; sin desplazar, por el título.
- [ ] La marca de palabra se mueve con tu motor de voz (si no la informa, solo se marca el bloque).
- [ ] Tablas (celda a celda), citas y listas anidadas sin leerse dos veces, `<br>` separa palabras.
- [ ] Volumen multimedia a cero y motor de voz sin datos: debe avisar. ✕ o cambiar de página mientras lee: debe callar.
- [ ] Artículo muy largo (centenares de párrafos).

**Anonimato (1.90.1, sin compilar)**
- [ ] Escudo › Anonimato. Estándar: webs normales y con login funcionan. Estricto: probar una con vídeo, una con mapas y una videollamada (WebRTC no funciona: esperado; si molesta, «Protección en este sitio»).
- [ ] Hora e idioma: elegir «Japón» y abrir una web de hora (time.is): hora de Tokio y `navigator.language` ja-JP. Reloj de una web con calendario o reservas, por si algo se desajusta. «Real» lo deja como estaba.
- [ ] Enlace con solo `utm_*` (`?utm_source=x`) → sin `?`. Con el interruptor apagado no cambia. (Con el interruptor activo, `?utm_source=x&id=7` → `?id=7` ya está comprobado en el móvil con la Autoprueba.)
- [ ] Proxy Orbot HTTP (8118) con Orbot en marcha: «Comprobar mi IP y país» y una web de IP en una pestaña dan una salida de Tor; con Orbot parado nada carga, ni páginas ni descargas ni listas. Probar SOCKS (`socks5://` puede no admitirlo `addProxyRule` en algún WebView; si falla, queda la HTTP). Quitar el proxy vuelve a directo. Reiniciar con proxy puesto: sigue activo.
- [ ] **Pestaña privada con proxy**: sin el interruptor no debe navegar. Con el interruptor, abrir una web de IP en una privada: si NO sale la IP de Tor, el perfil aislado no usa el proxy (dejar el bloqueo). Si sale la de Tor, quitar el bloqueo (`anonimatoPermiteCargar` y `ClienteWebPagina`).
- [ ] Con proxy: descargar un archivo (descargador propio, con y sin «Descargador propio» activado), un PDF en el visor, una lista de bloqueo («Actualizar listas»), el rastreador y una miniatura. Ninguna debe salir con la IP real. «Comprobar mi IP» vía `ClienteSeguro`.
- [ ] `.onion` (con Tor): `http://…onion` abre sin avisos de http ni de https; sin Tor avisa y no carga. La barra de direcciones lo reconoce.
- [ ] Insignia del escudo: «Tor»/«P» con proxy; el contador de bloqueos tiene prioridad si lo activas.
- [ ] `DescargaSegura`: una lista o un PDF con redirección 302 a otro host (el servidor de `pruebas/descargas/servidor_pruebas.py` sirve): sigue y descarga; 302 a una IP privada o de https a http: falla con motivo. El visor no manda la cookie de A a B.
- [ ] Si no compila: `Anonimato.aplicarProxy` (`ProxyConfig`/`ProxyController` de androidx.webkit 1.11), `ClienteSeguro.abrir` (rama proxy), `PanelProteccion.elegirRegion`, `MainActivity.anonimatoPermiteCargar`.

**Seguridad y sitios (1.18 – 1.21)**
- [ ] Certificado autofirmado (router/NAS): aviso con huella, «Solo esta sesión», «Recordar», candado ⚠, panel del certificado, revocar en Ajustes y que **vuelva a preguntar** (`clearSslPreferences()`). En Android 8-9, que se obtiene la huella (clave `x509-certificate`). Retención y borrado por rango del historial.
- [ ] Bloquear desde el candado (emergente de anuncios, página normal, única pestaña) y desbloquear (candado y «Mis dominios bloqueados»).
- [ ] Ajustes por sitio en webs reales: emergentes (3 modos), cookies de terceros con un inicio de sesión, imágenes, suspensión; «Ajustes por sitio» (ver, restablecer); que `setAcceptThirdPartyCookies` se respeta al saltar de sitio en la misma pestaña.
- [ ] «Al abrir Optimo» en los dos modos con varias pestañas; abrir un enlace desde otra app con «pantalla de inicio» (sin pestaña de inicio de más) y con el guardado de pestañas apagado.

- [ ] 1.91 (sin compilar): flecha del buscador en el inicio: elegir YouTube y buscar; volver atrás y comprobar que vuelve el predeterminado; el menú se cierra al tocar fuera.
- [ ] 1.95.2 (sin compilar): Con Tor activo, pausa el bloqueo en un sitio («Ver sin protección») y pasa la Autoprueba con «Bloqueo: pausado» y «Proxy: Tor»: «WebRTC desactivado» y «WebRTC y tu IP» deben salir OK (antes fallaban). Sin proxy, la pausa sigue apagando todo (WebRTC existe).
- [ ] 1.95.0 (sin compilar): **a)** Sin tocar nada, pulsar el candado muestra lo mismo que antes. **b)** Aspecto › Interfaz de Optimo › Candado: salen «Datos que se muestran arriba» (8) y «Opciones» (14), con ▲ ▼ e interruptor; «Restablecer el candado» vuelve a lo de antes. **c)** Activa «Proxy, Tor y VPN», «Bloqueos en esta página», «Certificado» y «Huella digital»: al pulsar el candado en una web https salen en el panel (con proxy elegido, también el nombre del proxy y el estado de OptimoTor). **d)** Activa «Comprobar mi IP y país»: sale la pantalla «Tu salida a internet». **e)** En una página http (no https) «Abrir la versión segura (HTTPS)» recarga con https; en una https no sale. **f)** Quita todos los elementos: el panel avisa de dónde volver a añadirlos. **g)** En la pantalla de inicio o en una pestaña privada no salen las opciones que no aplican (certificado, bloquear…).
- [ ] 1.94.1 (sin compilar): Aspecto › Accesos rápidos del menú: se pueden elegir hasta 12 (el aviso dice «Máximo 12 botones»), salen los 9 nuevos (Mantener activa, Guardar como, Ahorro, Instalar, Listas, Rastreo, Privacidad, Scripts, Globales) y el menú los pinta en 3 filas de 4. Con 12 elegidos, todo cabe sin recortes en la pantalla del móvil.
- [ ] 1.94.0 (sin compilar): **a)** Aspecto › Barras › «Añadir»: salen los 13 botones nuevos (Personalizar este sitio, Mantener activa, Guardar como…, Cargar imágenes, Ahorro de datos, Instalar como aplicación, Compartir reglas, Listas de enlaces, Ver último rastreo, Scripts de este sitio, Scripts globales, Privacidad y datos, Copia de seguridad) y ninguno está puesto en las barras por defecto. **b)** Coloca «🌍 Scripts globales» y «📜 Scripts de este sitio»: el primero abre la lista de globales (con «🚫 Sitios sin scripts globales»); el segundo abre los scripts del sitio actual y en la pantalla de inicio avisa «Abre primero una página web». **c)** El resto de botones nuevos hacen lo mismo que su opción del menú. **d)** Buscador universal con @ajustes o el del menú: probar «script», «tampermonkey», «globales», «excluir», «toque», «tor», «proxy», «https», «robots», «filtros», «descargador».
- [ ] 1.93.0 (sin compilar), scripts globales: **a)** importa `Traducir-seleccion.user.js` (`@match *://*/*`): sale el interruptor «Instalar para todos los sitios» (apagado) con los permisos listados; apagado se instala solo en el sitio. **b)** Enciéndelo y pulsa «Instalar»: sale la confirmación aparte; tras aceptar, abre cualquier web en una pestaña nueva: aparece «🌐 Traducir» al seleccionar texto y traduce (hay red). **c)** Todos mis scripts: sección «🌍 Todos los sitios» con el script, aviso de globales activos, pausa y editar. **d)** «Sitios sin scripts globales» › «Excluir el sitio actual», o el interruptor en «Personalizar este sitio»: tras recargar, ahí no aparece el botón (ni en sus subdominios) y sí en el resto. **e)** Una copia de seguridad con un global lo restaura en pausa. Si falla la compilación, mirar `ScriptsSitio.revisarTexto`/`instalarEn`, `ScriptsGlobales.kt` y `ReglasUsuario` (jsPara, sinGlobales).
- [ ] 1.90.5 (sin compilar): botón «🗂 Pestaña» de `Prueba-GM.user.js`: el contador de la barra de abajo sube en uno al momento, sin recargar, y la pestaña (example.com) aparece en el gestor sin cargar hasta abrirla.
- [ ] Scripts 1.88.0 (sin compilar): un script con `@grant GM_notification`, `GM_setClipboard`, `GM_openInTab`, `GM_download` (+ `@connect`) y `@resource css https://…/x.css`. Tocando un botón de la página: se abre la pestaña (también en segundo plano) y sale el aviso; copiar muestra «copió un texto»; descargar pide confirmación si está activa; `GM_getResourceText('css')` devuelve el texto. Sin toque previo, abrir y copiar no hacen nada (la consola lo explica). Si falla la compilación, mirar `RedScripts.operacion`, `accionesScripts` en `MainActivity` y `Userscripts.recursos`.
- [ ] Gestor de scripts 1.87.0 (sin compilar): **a)** un script con `GM_registerMenuCommand('Hola', ()=>console.log(1))` muestra «▶ Hola» en la pestaña Script y al tocarlo lanza el comando. **b)** `@require https://code.jquery.com/jquery-1.12.4.min.js`: al guardar sale «Librería descargada»; el script puede usar `$`. **d)** Editor › «🔄 Buscar actualización» con un script de Greasy Fork: «Ya tienes la última versión» o la pantalla con diferencias. Si no compila: lo más probable está en `RedScripts.kt`, `LibreriasScripts.kt`, `ActualizarScript.kt` o el canal nuevo de `MotorAnuncios.instalarCanalRed`.
- [ ] DNS rebinding (1.85.10, `ClienteSeguro.kt`): con un servicio público de pruebas de rebinding, rastrear su dirección debe fallar sin llegar a la red local; y todo sigue igual en sitios normales (https y http, redirecciones, miniaturas, tamaños, scripts externos, vídeo/descargas de flujo) y rastreando un servidor de tu propia red. Si algún sitio http deja de cargar, mirar la cabecera `Host` (el camino http conecta a la IP); si falla https en todos, mirar `Vigilada`.

**Archivos .html, marcadores locales y aplicaciones web (1.22 – 1.24.1, 1.35, 1.63 – 1.65)**
- [ ] Abrir un `.html` desde el gestor y desde Descargas (con/sin `<script`, > 20 MB, un archivo que no sea HTML, app abierta y cerrada); que Optimo sale en «Abrir con» (algunos gestores envían `application/octet-stream`).
- [ ] ☆ en un `.html` local: abrir desde marcadores y desde la pantalla de inicio, quitar y volver a poner, borrar desde el gestor (se libera el archivo), renombrar y mover; ☆ dos veces sobre el mismo archivo no crea otra copia.
- [ ] Aplicación web (`Fusion-25-compila.html`): crear proyecto, cerrar y reabrir, otra versión con el mismo espacio ve los mismos proyectos; exportar ZIP por blob (nombre y tamaño correctos, uno ≥ 100 MB, dos seguidas; en Android 8-9 pide permiso).
- [ ] `shouldInterceptRequest` se llama para `*.optimo-local.invalid` sin DNS; `addWebMessageListener` acepta la regla; esos orígenes no activan Safe Browsing.
- [ ] Memoria: con ~400 MB de proyectos, que el WebView no se reinicia (`onRenderProcessGone`) al abrir o guardar; si pasa, guardar solo el proyecto cambiado.
- [ ] Aplicaciones instaladas: la lista «A probar» del README 1.63.0.

**Modo claro (1.81.1 – 1.81.2, experimental)**
- [ ] Con el sistema en oscuro: Personalizar este sitio › Modo oscuro › «Claro» en `google.com`, «Recargar»: la pestaña se recrea y Google sale en claro. Si sigue oscura, la técnica del tema claro no funciona en ese WebView (anotar versión de Android y de «Android System WebView»).
- [ ] Volver a «Auto»: aviso de que la pestaña sigue en claro → «Volver» la recrea y vuelve a oscuro. Abrir el sitio en una pestaña nueva con «Claro»: sale claro sin aviso.
- [ ] En una pestaña normal, entrar a un sitio con «Claro» por un enlace: sale el aviso «Aplicar» (una vez por sitio); al pulsar, recarga la misma página en claro.
- [ ] Que nada cambie en pestañas sin ningún sitio en «Claro» (no hay avisos ni recreaciones) y que vídeo, subidas de archivos, pantalla completa y ventanas emergentes funcionan en una pestaña «Claro» (el WebView va dentro de un `ContextThemeWrapper`).
- [ ] Aspecto › Visibilidad › Páginas web: `Normal / Oscurecer / Claro`. En «Claro», con pestañas abiertas: la pestaña activa ofrece «Aplicar» y las demás lo ofrecen al volver a ellas; las nuevas salen claras. Un sitio con «Siempre» o «Nunca» ignora el «Claro» global; uno con «Claro» lo aplica aunque el general sea «Normal».
- [ ] Acceso rápido «Oscurecer»: alterna Normal/Oscurecer, avisa del estado y desde «Claro» pasa a «Oscurecer». Aspecto › Esta página › botón «Oscuro: …» recorre los 4 modos sin fallar.
- [ ] La opción entra en «Compartir reglas de este sitio» / la copia de seguridad y se quita con «Restablecer ajustes de este sitio».

**Compartir reglas de un sitio, accesos rápidos y escritorio (1.81.0)**
- [ ] Reglas de este sitio › «Compartir reglas de este sitio»: con reglas de cada tipo y ajustes propios (Personalizar este sitio), guarda `optimo-sitio-….json`; abrirlo y ver que solo trae ese sitio (sin marcadores, sin dominios bloqueados). En un sitio sin nada, avisa y no guarda.
- [ ] En otro móvil (o tras «Restablecer ajustes de este sitio» y quitar las reglas): «Importar reglas de un sitio…» muestra el resumen y el aviso de scripts/toques; al importar aparecen las reglas y los ajustes en «Personalizar este sitio». Recargar el sitio y comprobar que se aplican (ocultar, URL bloqueadas, toque, escritorio, texto).
- [ ] Importar dos veces el mismo archivo: no duplica. Con un ajuste ya puesto en el sitio (p. ej. modo oscuro «nunca» frente a «siempre» del archivo), se queda el tuyo. Con CSS o script propio ya escrito, se queda el tuyo.
- [ ] Un archivo con reglas de otro sitio dentro (editado a mano), una copia completa en «Importar reglas de un sitio» (debe mandar a Copia de seguridad) y un archivo de sitio en «Copia de seguridad › Importar» (debe tratarse como de sitio).
- [ ] Aspecto › Accesos rápidos del menú: salen los nuevos; Personalizar, Desarrollo, Protección, Imágenes, Guardar, Rastrear, Reabrir, Compartir reglas y Copia funcionan desde el menú; Escritorio y Oscurecer cierran el menú y se ve el cambio. Una copia de seguridad hecha antes se importa igual.
- [ ] Escritorio desde el menú: sale «Recordar en <sitio>»; al pulsarlo, abrir un enlace del sitio en pestaña nueva y reiniciar Optimo: sigue en escritorio. Lo mismo para volver a móvil en un sitio con regla de escritorio. En pestaña privada no sale el aviso.
- [ ] Pendiente de decidir: compartir con la hoja de compartir del sistema (hace falta un `FileProvider`; hoy se guarda el archivo y se envía desde el gestor de archivos).

**Bloquear URL y toque automático (1.80.1)**
- [ ] Pestaña Red del panel › tocar una petición › «Bloquear»: propone el trozo de URL sin el hash (p. ej. `ConstraintsModal-`); guardar y recargar: la petición ya no sale (sale como bloqueada en Red). En «Reglas de este sitio» › «URL bloqueadas»: interruptor para pausarla y «Quitar». Vale aunque el bloqueo de anuncios esté desactivado; con «Ver sin protección» no actúa. Mirar si la web sigue funcionando sin ese archivo (si no, pausar la regla).
- [ ] Elementos › seleccionar el enlace del aviso › Editar › «👆 Tocar automáticamente en este sitio…» › «Por texto»: al volver a abrir el aviso, sale «Toque automático» y el aviso se cierra solo (con el parpadeo de un instante). En «Reglas de este sitio» › «Toques automáticos» se quita.
- [ ] El toque cae sobre el elemento correcto con la página normal, en versión de escritorio y con zoom (si cae desviado, es la conversión de coordenadas de `ToqueAuto.alResultado`). Si el aviso no se cierra, el toque se repite hasta 3 veces y para; vuelve a intentarlo la próxima vez que aparezca.
- [ ] Sin reglas de toque para el sitio, no hay ningún coste (ni consulta por segundo). En segundo plano (app fuera de pantalla) no toca.
- [ ] Copia de seguridad: exporta e importa las URL bloqueadas (con su interruptor) y los toques; el aviso de importar cuenta los toques.

**Script propio por sitio (1.80.0)**
- [ ] Personalizar este sitio › «Script propio»: escribir `document.querySelector('.modal')?.remove();` en una web con modal, «Probar sin guardar» (avisa si hay error de sintaxis), guardar y recargar: se ejecuta en cada visita y en subdominios.
- [ ] `// @run-at document-start` en la primera línea lo adelanta; sin ella espera a que la página se lea. Con «Ver sin protección» en el sitio, no se ejecuta.
- [ ] `GM_setValue`/`GM_getValue` persisten entre visitas; los errores del script salen en la consola de las herramientas de desarrollo y no rompen la página.
- [ ] Reglas añadidas (Protección) y el buscador universal listan el script; «Quitar» lo borra; exportar e importar la copia lo conserva (y el aviso de importar lo cuenta).
- [ ] Consola de desarrollo: escribir código, 💾 (pide confirmación) y comprobar que se añade al final del script propio del sitio; con el campo vacío guarda lo último ejecutado; repetirlo no lo duplica.
- [ ] Un sitio con CSP estricta: el script sigue ejecutándose (no usa `eval`); solo «Probar» no puede comprobar la sintaxis.

**Descargas `blob:` en webs normales (1.78.1)**
- [ ] Colab → `files.download(...)` y GitHub → menú «Raw file content» › Download: sale la hoja «Descargar archivo» (sitio y nombre editable) y el archivo queda en Descargas, con aviso y apunte en la lista.
- [ ] Cancelar la hoja: no se escribe nada. Dos descargas seguidas: la segunda dice «Ya hay una descarga en curso» hasta acabar la primera.
- [ ] Descarga desde un iframe (se confirma con el sitio del marco, no el de la página). Pestaña privada: se guarda pero no se anota en la lista.
- [ ] Que en webs sin descargas blob: no cambia nada (páginas con muchos scripts, vídeo, mapas, editores que usan `createObjectURL`); si alguna se comporta raro, ver «Protección y privacidad».

**Navegación y lectura**
- [ ] Modo lectura en una web sin `viewport` y en modo escritorio (letra legible, zoom recuperado), artículo con `<span>`, foro con texto en `div`; escritorio en una web responsive y con una regla de sitio.
- [ ] Deshacer tras ocultar: el elemento reaparece y la regla desaparece de Reglas.
- [ ] Si `WebView.draw` da miniaturas en blanco en algún móvil: pasar a `PixelCopy`.

**Herramientas, rastreador y vídeo**
- [ ] Herramientas de desarrollo (1.8.0): consola, «🎯 Elegir», atributos, Red (fetch/XHR) y Almacén. Inspector (1.15): pestaña Auditoría, «Ver en Elementos», «Ocultar siempre», «Bloquear dominio», «Modo lectura»; que `long-animation-frame` existe en tu WebView; contrastar cifras con Lighthouse.
- [ ] Rastreador (1.13 – 1.14): extraer y listar en una página y en una guardada; rastreo recursivo; lista de enlaces con teclado abierto, selección larga y «Acciones».
- [ ] Guardar vídeo por trozos (1.73): **la unión de pistas se escribió sin poder probarla**; si falla en un vídeo real, apuntar el formato (códecs).

**Medir (sin medir hasta hoy):** `adb shell dumpsys batterystats` y la pantalla de batería, 30 min con pantalla apagada en cada app (y una vez con una pestaña «Mantener activa» y la pantalla bloqueada); y el arranque en frío (`adb shell am start -W`).

### OptimoTor integrada (1.92.0, sin compilar)
- [ ] Con OptimoTor instalada ANTES que Optimo: en el escudo, la fila OptimoTor muestra «apagado» (o el estado) y no «sin permiso».
- [ ] Elegir «Tor (SOCKS)»: aparece «Conectando Tor…», OptimoTor se conecta sola y vuelve a Optimo; al terminar sale «Tor conectado · IP (país)».
- [ ] Abrir una web mientras conecta: avisa «Tor está conectando» y carga sola al terminar (no sale por la IP real).
- [ ] La dirección v3 de DuckDuckGo `.onion` abre con «Tor (SOCKS)».
- [ ] Quitar el proxy (Desactivado) desconecta OptimoTor; cerrar Optimo con el botón de salir y desde «apps recientes» también.
- [ ] «Conectar OptimoTor solo» desactivado: no arranca ni para nada solo; las opciones del menú OptimoTor sí funcionan a mano.
- [ ] Cambiar el puerto SOCKS en OptimoTor (p. ej. 9055): tras reconectar, Optimo sigue navegando por Tor (usa el puerto real).
- [ ] Abrir Optimo con Tor ya elegido: conecta OptimoTor al arrancar.
- [ ] Sin OptimoTor instalada y con Orbot: todo funciona como en 1.91.3.

## 2. Pruebas de versiones anteriores todavía sin ver (1.80 – 1.89)
Estaban mezcladas en el apartado de «hecho»; son pruebas pendientes de verdad.

### Estado a 1.80.2

- [ ] Toque automático: comprobar que el aviso de Songsterr se cierra antes con «Toque automático rápido» y que con el interruptor apagado no sale el mensaje.
- [ ] Menú › General: «Toque automático: mostrar aviso» y «Toque automático rápido» se guardan al reiniciar.
- [ ] Bloquear URL: con la regla creada, vaciar la lista de Red (papelera), recargar y ver si ConstraintsModal sale «bloqueado por Optimo». Si sale 200, abrir su detalle: debe avisar de que la regla encaja pero no pasó por el bloqueo (caché o service worker).

### Estado a 1.80.3

- [ ] Pausar el bloqueo en el sitio (o «Ver sin protección»): el toque automático no actúa; al reanudar, vuelve a actuar.
- [ ] Reglas de este sitio › Toques automáticos: el interruptor pausa/activa cada regla; persiste al reiniciar y en la copia de seguridad.

### Estado a 1.80.4

- [ ] Aspecto › Interfaz de Optimo › Toque automático: interruptor del aviso y deslizador de ms (100–2000); se guardan al reiniciar y el cambio se nota sin reiniciar.
- [ ] Probar con Songsterr 100, 250 y 500 ms: cuánto se ve el aviso antes de cerrarse y si se nota en la batería.

### Estado a 1.82.2 — herramientas unificadas (altura, minimizado, ocultar y CSS)

**Altura y minimizado del panel de desarrollo**
- [ ] Abrir las herramientas: arriba del panel hay un tirador (pastilla gris). Arrastrarlo hacia arriba/abajo cambia la altura al momento; no baja de ~120 dp ni deja menos de ~96 dp de página.
- [ ] Cerrar y volver a abrir: se mantiene la altura elegida. En modo sencillo y en modo profesional se guarda cada una por separado.
- [ ] Un toque en el tirador alterna entre la altura elegida y la grande (como ⬍); ⬍ sigue funcionando igual.
- [ ] Arrastrar el tirador hasta abajo (o pulsar ▾) deja solo la barra de pestañas; ▴, el tirador o tocar una pestaña lo despliegan. La consola y la red siguen registrando mientras está minimizado.
- [ ] Con el teclado abierto en el panel y con la pantalla girada, el panel no se sale de la pantalla. Arrastrar el tirador no hace scroll ni zoom en la página.

**Ocultar y CSS: un solo flujo**
- [ ] Elementos › ✎ › «👁 Ocultar siempre en este sitio…»: con un elemento único guarda al momento y sale «Oculto en … · Deshacer» (igual que Personalizar). Con varios coincidentes pregunta antes. «Deshacer» recarga y el elemento vuelve.
- [ ] Personalizar › Ocultar o cambiar un elemento › «Ocultar siempre»: con varios coincidentes pregunta antes; con uno solo guarda y avisa con «Deshacer».
- [ ] Mismo elemento tocado desde Personalizar y elegido en Elementos: el selector que se guarda es idéntico (ya comparten el mismo código).
- [ ] Escribir CSS propio en Personalizar, luego Elementos › 🎨 › «CSS…» o ✎ › «CSS propio de este sitio…»: el editor sale con tu CSS guardado (ya no lo pisa). «Probar sin guardar», «Guardar» y «Borrar el CSS» funcionan igual que en Personalizar.
- [ ] En una pestaña privada, «CSS propio de este sitio…» solo prueba en la página (no guarda) y «Ocultar siempre» avisa de que no se guardan reglas.

### Estado a 1.82.3 — Estilo rápido con las propiedades reales del elemento
- [ ] Elementos › elegir un elemento › 🎨: arriba aparece «Propiedades de este elemento» con las que tiene de verdad; tocar el valor de una de color abre la paleta (y campo libre), una de valores fijos abre su lista, y las medidas en px tienen − y ＋.
- [ ] «＋ Propiedad»: elegir grupo y propiedad parte del valor actual; «Escribir otra propiedad…» acepta cualquiera. «Atributos HTML…» abre el editor de atributos.
- [ ] Cada cambio se ve arriba al momento y el resumen muestra «Sin guardar: …»; ↶ Deshacer lo quita todo (también los atajos); 💾 Guardar crea una sola regla del sitio con propiedades y atajos.
- [ ] Atajos: «Fondo oscuro, texto claro» y los demás se ven en vivo, también en los hijos, y aparecen en la vista previa de Guardar.
- [ ] Personalizar › Ocultar o cambiar un elemento › «Cambiar su apariencia…»: se abre el panel de desarrollo con el Estilo rápido de ese elemento (en modo sencillo también). En pestaña privada se ve en vivo pero no se guarda.
- [ ] Lo que se guarda se ve igual que en vivo (los estilos en vivo llevan !important).

### Estado a 1.82.4 — Redimensionar elemento
- [ ] Estilo rápido › «↔ Redimensionar elemento»: aparecen asas naranjas sobre el elemento. Arrastrar una esquina o un lado cambia el tamaño (el borde contrario se queda quieto); arrastrar el ✥ del centro lo mueve. La página no se desplaza mientras arrastras con el dedo.
- [ ] Elegir una caja con hijos de ancho fijo, imágenes y algún hijo absoluto: en «Reflujo» los hijos no se salen de la caja al estrecharla, las imágenes mantienen su proporción y lo absoluto sigue pegado a su esquina.
- [ ] «Los hijos se adaptan» desactivado: solo cambia la caja. «Escalar»: la caja y todo su contenido crecen o encogen juntos. «Mantener proporción» en las esquinas y en los lados.
- [ ] Elementos más grandes que la pantalla: las asas siguen alcanzables. Los botones ◀ ▶ ▲ ▼ y Ancho/Alto − ＋ mueven y cambian el tamaño con el paso elegido.
- [ ] Un elemento dentro de un contenedor flex con ancho mínimo propio se puede estrechar. Un elemento en línea (inline) también se puede redimensionar.
- [ ] «Si el contenido no cabe»: Dejar visible / Recortar / Con desplazamiento.
- [ ] ↶ Deshacer vuelve a la posición y tamaño originales; 💾 Guardar crea una regla con width, height, translate (y scale) y los ajustes de los hijos. Al recargar la página la regla se aplica igual que se veía.
- [ ] Salir de la pantalla (←, ✔ Listo, cerrar el panel o cambiar de pestaña) quita las asas. Al volver al Estilo rápido, la lista de propiedades muestra los nuevos width/height/translate.

### Estado a 1.82.5 — pasos, ámbito, imán, porcentaje y copiar/pegar
- [ ] Estilo rápido: hacer 3 cambios; ↶ los deshace de uno en uno, ↷ los rehace, y un cambio nuevo borra lo que se podía rehacer. Sin pasos avisa «Nada que deshacer/rehacer».
- [ ] Redimensionar: un arrastre de asa es un solo paso; ↶ devuelve tamaño y posición. «Quitar todos los cambios» se recupera con ↶.
- [ ] Elemento repetido (p. ej. varias tarjetas iguales): aparece «Aplicar a: Todos los parecidos (N) / Solo este». Con «todos», el cambio se ve en todos; con «solo este», solo en el elegido y 💾 Guardar guarda con un selector único.
- [ ] Imán: al mover o estirar una caja a menos de ~6 px de un borde, del centro de la pantalla, del contenedor o de un hermano se pega y sale una guía azul. De más lejos no atrae. Con «Imán a bordes» desactivado no se pega.
- [ ] «Guardar el ancho en: % del contenedor»: tras estirar, el ancho de la regla guardada está en %. Al girar la pantalla la caja mantiene su proporción respecto al contenedor.
- [ ] 📋 Copiar estilo en un elemento y Pegar estilo en otro (también en otra página del sitio): copia colores, fondo, letra, bordes, esquinas y relleno, sin tocar el tamaño; «Pegar con tamaño» copia también ancho y alto. Pegar dos veces avisa de que ya tenía ese aspecto.
- [ ] Tras 💾 Guardar el historial del elemento empieza de nuevo (↶ ya no recupera lo guardado).


### Estado a 1.85.0 — por probar
- [ ] Pestaña Script › tocar un script de archivo: se ve el código; ← y Atrás cierran el visor.
- [ ] Copiar: pega el código completo en otra app; Descargar guarda el .js en Descargas.
- [ ] Dar formato / Ver original en un script minificado: se lee bien y la página sigue funcionando (no modifica nada).
- [ ] Script en línea (los «escritos en la propia página»): se abre y se puede copiar.
- [ ] Script de más de 2 MB: aparece el tamaño y «Descargar» (no se muestra el código).
- [ ] Script de más de 500 KB (y menos de 2 MB): se ve por partes; «Copiar» avisa de que copia solo la parte visible; «Dar formato» avisa del tope.
- [ ] Un script de red local desde una página de internet: no se descarga (mensaje claro).

### Estado a 1.85.1 — por probar
- [ ] En una web sin reglas de toque, en la consola: `typeof __optimoToque` → `"undefined"`.
- [ ] En un sitio con regla de toque y método «Aviso»: sigue tocando; si la regla se crea con la pestaña ya abierta, también toca (por consulta) y tras abrir una pestaña nueva usa el aviso.

### Estado a 1.85.2 — por probar
- [ ] Abrir una página de thepiratebay (usa Prototype.js) con el panel de desarrollo abierto en Red, Consola y Script: la app no se cierra y las listas se ven.

### Estado a 1.85.3 — por probar
- [ ] Con sitios conservados: Datos por sitio › «Borrar cookies y datos de todos los sitios» → accounts.google.com, colab y mail.google.com pasan a 0 cookies (lista «Con cookies»), y los conservados siguen igual.
- [ ] Borrar las cookies de un solo sitio (accounts.google.com) también las quita.
- [ ] Tras borrar, iniciar sesión en Google en una pestaña normal y volver a conectar Drive en Colab.

### Estado a 1.85.4 — por probar
- [ ] «Borrar cookies y datos de todos los sitios» con sitios conservados: `cf_clearance` de yifytorrentyify.net desaparece y el aviso es «Cookies y datos de sitios borrados».

### Estado a 1.89.0 — descargador propio y «Abrir» al terminar
Para estas pruebas, en el ordenador: `python3 pruebas/descargas/servidor_pruebas.py` y abrir `http://IP-DEL-ORDENADOR:8765/` en Optimo (ver `pruebas/descargas/LEEME.md`).
- [ ] Zip servido como octet-stream (`zip-octet.zip`): al terminar, «Abrir» (en la lista y en la notificación) ofrece los mismos compresores que el gestor de archivos. «Abrir con…» también. Si no hay app para el tipo, sale el selector con cualquier tipo.
- [ ] Descarga lenta (`grande-lento.bin`): notificación con progreso y velocidad; Pausar (en la notificación y en Descargas) detiene el avance; Reanudar sigue por donde iba; el sha256 del archivo final coincide con el de la página.
- [ ] Cuatro lentas a la vez: tres descargan y la cuarta queda «En cola» hasta que acaba una.
- [ ] Cancelar una en curso la quita de la lista y borra lo descargado a medias (no queda nada en Descargas).
- [ ] `corta-conexion.bin`: el servidor corta a mitad; la descarga se recupera sola («Reintentando») y el sha256 coincide.
- [ ] Modo avión a mitad: pasa a «Sin conexión» y sigue sola al volver la red. Con «Solo con Wi-Fi» y datos móviles: «Esperando Wi-Fi»; al conectarse a Wi-Fi sigue.
- [ ] `sin-rango.bin` y `cambia.bin`: pausar y reanudar empieza de cero y el archivo queda entero (sha256 correcto).
- [ ] `error503.bin`: reintenta solo y termina. `no-existe.bin`: falla con «No encontrado» y notificación de fallo; «Reintentar (sigue donde se quedó)» en el menú. `necesita-referer.bin` se descarga (con el gestor de Android, desactivando el ajuste, también).
- [ ] Cerrar Optimo (deslizar desde recientes) con una descarga a medias y volver a abrirlo: se retoma al cabo de unos segundos; lo pausado por el usuario sigue pausado.
- [ ] Pestaña privada: se descarga, no aparece en la lista y la notificación no muestra el nombre; al cerrar la app no queda ningún `.part`.
- [ ] Notificación «Descargado X»: tocarla abre el archivo; si no hay app, avisa y lleva a Optimo. Con el permiso de notificaciones denegado, las descargas funcionan y el aviso «Descargado: X · Abrir» sale dentro de la app.
- [ ] Ajustes › «Descargador propio de Optimo» desactivado: vuelve al gestor de Android (notificación del sistema, sin Pausar), con `Referer`.
- [ ] `blob:` y `data:` terminan con «Descargado: X · Abrir». GM_download pregunta con «Confirmar antes de descargar» activo.
- [ ] Vídeo por trozos: dos vídeos seguidos → el segundo en cola; «Solo con Wi-Fi» en datos móviles lo impide con aviso; la notificación final abre el vídeo.
- [ ] Android 14 o superior: el servicio en primer plano arranca sin errores al descargar; descarga larga con la pantalla apagada sigue avanzando.

## 3. Ya probado (retirado de la lista)
**Retirado en 1.99.1 por haberlo visto funcionar en el móvil:** conectar y desconectar Tor con un toque desde el candado (1.95.1); `GM_download` con `blob:` y `data:` y su diálogo con tamaño (1.89.1); scripts 1.86.0 (releer, sin scripts, instalar `.user.js`, todos mis scripts, exportar, asistente); varios scripts por sitio y toque por aviso (1.83.x); pestaña Script del panel de desarrollo (1.84.0); «Mantener activa» por sitio y su deslizador (1.82.0–1.82.1; la medida de batería pasó a «Medir»); `GM_xmlhttpRequest` con `@connect` permitido y no permitido (1.87.0 c); y, con la Autoprueba: huella estricta (canvas, WebGL, dispositivos, WebRTC), limpieza de enlaces, emergentes sin toque bloqueados y con toque abiertos, cookies de terceros bloqueadas, Tor con salida real por Tor y WebRTC desactivado con proxy.

Descargas `blob:` en webs normales con confirmación (1.78.1; prueba en `pruebas/lectura/probar_descarga_web.py`), extracción de `ClienteWeb` y `ClienteChrome` (`ClienteWebPagina.kt`, `ClienteChromeWeb.kt`), elementos y capas (`ElementosPagina.kt`, `CapasPagina.kt`, con «Probar sin guardar»), descargas, medios, archivos locales, copia y lectura (`ControlDescargas/Medios/Locales/Copia/Lectura.kt`); oferta de Optimo Play y exclusión de YouTube; Wi-Fi `FULL`, cierre del servicio a los ~60 s en pausa y scripts de vigilancia de anuncios; rastreador (fases 1 y 2, perfiles, reanudar, tamaño por HEAD, miniaturas, sitemaps, cerrado en 1.57); miniaturas de pestañas (persistentes desde 1.50), arrastrar, fijar y agrupar pestañas (1.52); escritorio por pestaña en la sesión; Deshacer tras ocultar; pausa con caducidad y técnicas por sitio; service workers locales, blob en apps, última página y recarga al reemplazar; confirmar descarga con tamaño; pantallas de Lectura y voz y Ajustes de medios en panel propio (`PanelMultimedia`); batería de comprobaciones estáticas en `pruebas/estatica/`; pausa y seguir de la voz, arranque desde lo visible y tablas (1.78.0).
