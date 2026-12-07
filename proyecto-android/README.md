# Optimo

Navegador Android ligero sobre el WebView del sistema (motor Chromium). Paquete `com.optimo.navegador`,
pensado para compilarse desde Fusion. Una sola dependencia (androidx.webkit); el resto son APIs del sistema.

## Funciones
- Pestañas normales y privadas (la privada usa un perfil de WebView aislado, con cookies, almacenamiento y caché propios que se destruyen al cerrar la última pestaña privada; no guarda historial y bloquea capturas de pantalla).
- Omnibox con busqueda (DuckDuckGo, Google, Bing, Brave, Ecosia) y HTTPS primero con respaldo a http.
- Marcadores, historial, pagina de inicio con accesos directos, sesion restaurada al reabrir.
- Descargas (DownloadManager), buscar en la pagina, compartir, abrir enlaces de otras apps y "compartir con Optimo".
- Bloqueo de anuncios/rastreadores por dominio mas las listas descargables de AntiAds (OISD, HaGeZi, AdAway, EasyList... en `Listas.kt`, con cache compilada) reglas propias (mantener pulsado un anuncio: ocultar elemento por sitio o bloquear dominio; `ReglasUsuario.kt`) y tecnicas extra portadas de AntiAds (`MotorAnuncios.kt`, `assets/anuncios/`): anuncio de juguete (MP4 valido), VAST vacio, scripts sustitutos GPT/IMA/AdSense, CSS de huecos, YouTube (datos de anuncios y saltador); se activan una a una en Ajustes, versión de escritorio, modo oscuro de paginas (experimental).
- Permisos de camara, microfono y ubicacion con confirmacion; subida de archivos; pantalla completa de video.
- Certificados no válidos: bloqueados sin opción de saltarlos (solo equipos de la red local, y tras confirmar).
- Sitios sin HTTPS: nunca se abren por http sin confirmación; descargas sin cifrar bloqueadas; contenido mixto bloqueado.
- Datos locales cifrados (marcadores, historial, sesión y reglas) con AES-256-GCM y clave en el Keystore (`AlmacenSeguro.kt`).
- Botón ⛶ en el extremo derecho de la barra de direcciones: página a pantalla completa (sin barras de Optimo ni del sistema); se sale pulsando atrás dos veces.
- Marcadores con carpetas anidadas: botón 🔖 junto a ⛶ (tocar abre; mantener pulsado edita, mueve, renombra o elimina). Mantén pulsada ☆ para guardar la página eligiendo nombre y carpeta. Al eliminar una carpeta, su contenido pasa a la carpeta superior.
- ✕ dentro de la barra de direcciones (al escribir) para borrar el texto de golpe.
- Compatible con el autorrelleno de La Bóveda (selecciónala como servicio de autorrelleno de Android).
- Herramientas de desarrollo en el móvil (el «F12» sin PC): menú ⋮ › «Herramientas de desarrollo». Ver 1.8.0.

## Firma
El workflow de Fusion genera `apk-build/debug.keystore` la primera vez que compila en el repositorio de este
proyecto y lo conserva: firma propia, distinta de cualquier otra app, estable entre builds.

## Estructura
`app/src/main/java/com/optimo/navegador/`: `MainActivity.kt` (interfaz, pestañas, menus, clientes WebView),
`Omnibox.kt`, `Silenciador.kt` (silenciar pestañas), `AppsMedia.kt` (apps externas para multimedia/magnets), `AdBlock.kt`, `Paginas.kt` (logica pura), `Almacen.kt` (marcadores, historial, ajustes), `AlmacenSeguro.kt` (cifrado local), `Marcadores.kt` (marcadores y carpetas), `Modelo.kt`, `ServicioSegundoPlano.kt` (reproducción con la pantalla bloqueada), `PanelDev.kt` / `DevAgente.kt` / `DevDatos.kt` (herramientas de desarrollo).


## 1.6.0 — Integración con Optimo Play

Si está instalada la app **Optimo Play** (`com.optimo.play`), Optimo le entrega el contenido multimedia:
- Descargas de vídeo/audio/.torrent: pregunta «Reproducir en Optimo Play» o «Descargar».
- Enlaces `magnet:`: se abren directamente en el reproductor.
- Pulsación larga sobre un enlace de vídeo/magnet/.torrent: «Reproducir en Optimo Play».
- Menú principal: «▶ Reproducir vídeo de la página» cuando se ha visto un flujo m3u8/mpd/mp4 (se manda con Referer y User-Agent).
Sin Optimo Play instalada, todo funciona como en 1.5.0.

## 1.7.0 — Reproducción en segundo plano

Ajustes › «Reproducción en segundo plano…» (cada opción se puede desactivar por separado):
- **Seguir sonando con la pantalla bloqueada** (YouTube): script de inicio (`assets/anuncios/segundo_plano.js`) que mantiene la página «visible»
  y silencia `visibilitychange`/`pagehide`/`blur`, más un servicio en primer plano de tipo mediaPlayback (`ServicioSegundoPlano.kt`) con
  notificación (Pausa/Cerrar), MediaSession y bloqueos de CPU/Wi-Fi. Arranca en `onPause` si suena audio y se cierra al volver a la app.
- **Imagen en imagen**: con un vídeo a pantalla completa, Inicio/Recientes lo pasa a PiP (`onUserLeaveHint`).
- Acceso directo a los ajustes de batería de la app (en Xiaomi y similares hay que dejarla en «Sin restricciones»).
Permisos nuevos: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `POST_NOTIFICATIONS`, `WAKE_LOCK`.

## 1.7.1 — Descargas en tu gestor de archivos

Ajustes/menú › «Descargas» abre el gestor `com.carpe.gestorarchivos` en la carpeta Descargas (`GestorExterno.kt`), sin modificar el gestor:
usa un `ACTION_VIEW` con `content://com.android.externalstorage.documents/document/primary:Download`, que su `MainActivity` ya resuelve a una ruta.
Si el gestor no está instalado, se abre el gestor de descargas del sistema como antes.

## 1.7.2 — Segundo plano de YouTube más robusto

El síntoma en 1.7.1 era que el vídeo se paraba al instante al bloquear o cambiar de app: el script engañaba a la página, pero Chromium
marcaba el WebView como oculto y pausaba por su cuenta. Cambios (hipótesis, sin probar en dispositivo):
- `WebViewFondo.kt`: WebView que ignora el aviso de ventana oculta (`onWindowVisibilityChanged(GONE)`) solo mientras suena audio.
  Cuando el servicio se cierra, `ocultarAhora()` lo oculta de verdad. Prioridad del renderer «importante» aunque no esté visible.
- El servicio arranca si suena audio **o sonó hace menos de 2 s** (`AudioPlaybackCallback`), para no perder la carrera si la página se pausa al salir.
- `segundo_plano.js`: si la página pausa el vídeo en los 3 primeros segundos tras salir (sin pausa tuya desde la notificación), lo reanuda (máx. 3 veces).
- Sin cambios en la oferta de «Reproducir en Optimo Play» (queda para otra revisión).
Si sigue pausándose, hace falta un logcat con la pantalla bloqueada (`adb logcat | grep -i -E "chromium|optimo|AudioManager"`).

## 1.7.3 — Audio al cambiar de pestaña y carátula

- **Audio entre pestañas:** al abrir o cambiar de pestaña con audio sonando (se comprueba por JavaScript que haya un `video`/`audio` sonando, no en silencio),
  Optimo pregunta «Seguir sonando» / «Pausar» / «Siempre seguir». Ajustes › Reproducción en segundo plano › «Al cambiar de pestaña con audio»:
  preguntar (por defecto), seguir sonando o pausar.
  - La pestaña que sigue sonando conserva su WebView en pantalla (ver 1.7.4: en 1.7.3 se reducía a 1×1 px y transparente, y el vídeo se pausaba).
  - Solo una pestaña de fondo a la vez; si deja de sonar ~45 s se libera. Se marca con 🔊 en la lista de pestañas y al volver a ella recupera su tamaño.
  - La notificación y la pantalla de bloqueo controlan la pestaña que suena.
- **Carátula y datos:** el servicio pide cada ~12 s a la página su `navigator.mediaSession.metadata` (título, artista, miniaturas), con `og:image` o el póster del vídeo
  como respaldo. La imagen se descarga aparte (máx. 2 MB, reducida a ~512 px) y se pone en la sesión multimedia (pantalla de bloqueo, panel de control de Xiaomi)
  y como icono grande de la notificación. No se hace en pestañas privadas (se mantiene el título genérico). Si falla algo, queda la nota musical.
- Sin cambios en la oferta de «Reproducir en Optimo Play» (pendiente).

## 1.7.4 — Corrección del audio entre pestañas y diagnóstico

En 1.7.3 el aviso salía bien pero el vídeo se pausaba al cambiar de pestaña, y la carátula no aparecía.
- **Pestaña de fondo a tamaño completo:** ya no se reduce a 1×1 px ni se hace transparente (hipótesis: el cambio de tamaño/alfa hacía que la página o Chromium
  pausara el vídeo). Se queda como estaba, tapada por la pestaña nueva que se añade encima, que es lo más parecido al caso que sí funciona (salir de la app).
  Coste: la página de fondo sigue pintándose, algo más de batería mientras haya una pestaña sonando de fondo.
- **Carátula:** la primera petición de datos se hace ~0,8 s después de arrancar el servicio (antes ~4 s). La carátula solo aparece con el servicio en marcha
  (app fuera de pantalla con audio sonando); con la app abierta no hay servicio. Si el audio se pausaba por el fallo anterior, el servicio ni arrancaba.
- (El menú «Diagnóstico del audio» de esta versión se quitó en 1.11.5.)

## 1.7.5 — Carátula del vídeo que suena

En 1.7.4 la carátula ya llegaba al panel de control y a la pantalla de bloqueo, pero era la de otro vídeo: YouTube navega sin recargar la página y su
`og:image` se queda con el primer vídeo cargado (y `mediaSession` no daba imagen).
- **YouTube:** la imagen sale ahora del identificador del vídeo de la URL actual (`v=`, `/shorts/`, `/embed/`, `/live/`, `youtu.be/`): primero `maxresdefault.jpg`
  (16:9 sin barras) y, si no existe, `hqdefault.jpg`. Si la página sí da `mediaSession.metadata.artwork`, manda esa imagen (con `hqdefault` de respaldo).
- **Otras webs:** `mediaSession` › póster del vídeo › `og:image`. En YouTube ya no se usa `og:image`.
- Si ninguna imagen sirve, se quita la anterior (mejor ninguna que la de otro vídeo).
- El título de respaldo (`document.title`) se limpia: sin « - YouTube» ni el contador «(3)».
- Los datos se consultan cada ~8 s (antes ~12 s) para que el cambio de canción se note antes.

## 1.8.0 — Herramientas de desarrollo (el «F12» del móvil)

Menú ⋮ › «Herramientas de desarrollo» abre un panel acoplado **debajo de la página** (la página sigue visible y se puede usar arriba).
⬍ alterna entre mitad y casi pantalla completa; ✕ o atrás lo cierra. Pestañas:
- **Consola**: errores y avisos de la página y del navegador (fallos de carga, CSP, contenido mixto, con archivo:línea), `console.*` con objetos
  legibles, y una línea para ejecutar JavaScript en la página (con historial ↑; muestra el resultado y espera promesas). Filtro por nivel y texto.
- **Elementos**: árbol DOM por niveles; «🎯 Elegir» (tocas un elemento de la página y se localiza en el árbol); el elemento elegido se resalta en la página.
  Detalle (selector CSS, atributos, caja, HTML), Estilos (en línea, reglas aplicadas, calculados con filtro) y edición en vivo: atributos, HTML,
  texto, estilo en línea, eliminar, y CSS inyectado.
- **Red**: fetch, XHR, WebSocket y recursos (scripts, CSS, imágenes, fuentes, documentos) con estado, tamaño y tiempo; cabeceras de petición y
  respuesta y cuerpo (texto/JSON) de fetch/XHR; peticiones **bloqueadas por Optimo** (⛔) y errores HTTP; copiar URL o cURL.
- **Almacén**: cookies (incluidas las HttpOnly, que JS no ve), localStorage y sessionStorage (ver, editar, borrar, añadir), IndexedDB, Cache Storage
  y service workers (solo lectura).
- **Info**: tiempos de carga, memoria, viewport, nodos, versión de WebView; **código fuente** de la página y de sus scripts/hojas de estilo.

Cómo funciona: un agente JS (`assets/devtools/agente.js`) vive en la página y la app le **pregunta** con `evaluateJavascript` (no hay
`addJavascriptInterface`, así que ninguna página puede llamar a la app). Lo que el agente no puede ver lo aporta la app: mensajes del WebView
(`onConsoleMessage`), bloqueos (`shouldInterceptRequest`), errores HTTP/red y cookies (`CookieManager`).
- Ajustes › «Herramientas de desarrollo: captura desde el inicio» (desactivado por defecto): inyecta el agente al inicio de cada documento para
  capturar consola y red desde el primer momento. Desactivado, el agente se inyecta al abrir el panel (la consola nativa y los bloqueos sí se
  registran siempre; fetch/XHR anteriores a abrir el panel no se ven, y los recursos sí por Resource Timing).
- Los datos viven solo en memoria de la pestaña (nada se guarda en disco) y el agente solo actúa en el documento principal, no en iframes.

Límites conocidos (frente al F12 de PC):
- Sin puntos de ruptura ni depurador paso a paso, ni pestañas de rendimiento/memoria detalladas.
- Reglas CSS de hojas de **otro dominio** sin CORS no se pueden leer desde JS (se avisa en Estilos); el shadow DOM y los iframes no se expanden.
- Cuerpo de respuesta solo para fetch/XHR de tipo texto, JSON o HTML (hasta 20 000 caracteres); no para imágenes ni scripts cargados por etiqueta.
- Peticiones de Web Workers o service workers no aparecen en Red.
- En páginas con CSP que prohíbe `eval`, el resultado de la consola se muestra como JSON sin formato.
- **No se ha podido compilar ni probar en dispositivo** (no hay SDK de Android en el entorno de desarrollo): el agente JS sí se probó con Node, el
  código Kotlin está revisado a mano. Si Fusion da errores de compilación o algo no se comporta, pasa el log y se corrige.

## 1.9.0 — Silenciar pestañas, pantalla de inicio editable y apps externas para multimedia

> 1.9.0: Optimo Play y las demás apps externas se lanzan con `FLAG_ACTIVITY_NEW_TASK` (tarea propia en Recientes, Optimo no se tapa).

**Silenciar pestañas** (`Silenciador.kt`, `assets/audio/silenciar.js`)
- Altavoz 🔊/🔇 en la barra de direcciones (junto a 🔖): aparece solo si la pestaña suena o está silenciada; tocar alterna.
- El candado ahora es un botón: «Silenciar esta pestaña / Activar el sonido», copiar dirección y compartir.
- Lista de pestañas: altavoz en cada fila que suena o está silenciada.
- El WebView no tiene «mute» propio: el script (inyectado al inicio de documento y en iframes) fuerza `muted` en `<video>`/`<audio>` (la página sigue viendo su
  valor, y se respeta si ya estaba en mute al quitar el silencio) y pasa Web Audio por un GainNode a 0. El estado se aplica en vivo y a las páginas siguientes de la pestaña.
- Límites: el silencio es por pestaña y no se guarda al cerrar la app; audio que no pasa por la página (p. ej. el vídeo nativo a pantalla completa de algunos sitios) puede escaparse.

**Pantalla de inicio editable** — Ajustes › «Pantalla de inicio…» (o el enlace «⚙ Personalizar» al pie de la propia pantalla)
- Colores: Automático, Claro, Oscuro, Negro (AMOLED), Océano, Bosque, Atardecer, Papel o Personalizado (fondo, texto, acento e iconos en #RRGGBB).
- Quitar los accesos/marcadores, o elegir su origen: marcadores recientes, lista propia (añadir/quitar, también la página actual) o los predeterminados; 4, 8 o 12 accesos; iconos redondos o cuadrados.
- Mostrar/ocultar el buscador, cambiar o quitar el título y el subtítulo, y «Restablecer el aspecto original».

**Vídeo, audio, torrents y magnets** — Ajustes › «Enlaces multimedia y magnets…» (`AppsMedia.kt`)
- Al tocar un enlace a vídeo/audio/m3u8/mpd/torrent, al descargarlo o al pulsar un magnet, Optimo pregunta: abrir en el navegador (como antes) u otra app
  (Optimo Play primero, luego las apps del dispositivo que lo admitan; los navegadores no se listan). Casilla «Recordar mi elección».
- Ajuste independiente para vídeo/audio/torrents (preguntar · en el navegador · siempre en la app X) y para magnets (preguntar · automático como antes · siempre en la app X).
  Si la app fija se desinstala, vuelve a preguntar. Si no hay ninguna otra app, no pregunta y funciona como antes.
- Pulsación larga en un enlace multimedia o magnet: «Abrir con otra app…»; menú ⋮ › «Reproducir vídeo de la página en otra app…».
- Manifiesto: nuevas `<queries>` (visibilidad de paquetes) para encontrar esas apps.
- Por defecto ambos ajustes están en «preguntar».

**No se ha podido compilar ni probar en dispositivo** (sin SDK de Android aquí): el script de silencio se probó con Node y simulaciones del navegador,
y las llaves/paréntesis de todo el Kotlin se comprobaron con un analizador propio; la compilación real queda para Fusion.

## 1.9.1 — Ventanas emergentes y redirecciones

Ajustes › «Ventanas emergentes y redirecciones…» (probado el caso de páginas de torrents, que secuestran cualquier toque para abrir anuncios):
- **Bloquear las de anuncios (por defecto):** una pestaña abierta por una página nace oculta; si su primera dirección es un dominio de las listas de bloqueo se cierra sin
  mostrarse y se vuelve a la pestaña de origen (si no, aparece en ≤1,5 s). Además, solo se permite una emergente por toque y una cada 4 s, y ninguna sin toque.
- **Estricto:** solo si el toque fue sobre un enlace y la pestaña va al mismo sitio que ese enlace (un enlace que abre otro sitio = toque secuestrado). Puede romper algún inicio de sesión.
- **Permitir todas:** como antes.
- **Redirecciones automáticas:** se bloquea que la propia pestaña navegue a un dominio de anuncios, o a otro sitio sin que hayas tocado nada en 5 s. Los redirects HTTP
  (acortadores, inicio de sesión) y los enlaces que tocas pasan.
- **Excepciones por sitio:** menú ⋮ › «Emergentes y redirecciones en este sitio» (y gestión en Ajustes).
- El menú ⋮ muestra cuántas se han bloqueado en la página. Límite: un anuncio de un dominio que no esté en ninguna lista y se abra con un toque en un enlace real no se puede distinguir de uno legítimo.

## Pendientes
Ver PENDIENTES-Optimo.md (oferta de Play en Optimo, eficiencia y batería).

## 1.9.2 — Ajustes de eficiencia y falsa oferta de vídeo

- «Reproducir vídeo de la página en otra app…» ya no se ofrece con recursos de `youtube.com`, `youtu.be`, `youtube-nocookie.com` ni `googlevideo.com`, ni con rutas de interfaz `/s/...` (`ReproductorExterno.esDetectable`).
- Servicio de segundo plano: bloqueo Wi-Fi `WIFI_MODE_FULL` (antes `FULL_LOW_LATENCY`/`FULL_HIGH_PERF`) y cierre tras ~80 s en pausa (antes ~5 min).
- Sin compilar ni probar en dispositivo (igual que 1.9.1). Siguen pendientes: sondeo de tamaño de medios, espaciar scripts de vigilancia y prioridad del renderer.

## 1.10.0 — Privacidad y datos

Ajustes › «Privacidad y datos…» (sustituye a «Borrar historial, caché y cookies»):
- **Qué se guarda:** «Guardar historial» y «Guardar pestañas abiertas al cerrar» se pueden desactivar (al desactivarlos se ofrece borrar lo ya guardado; las pestañas privadas nunca guardan nada).
- **Borrar por categoría:** historial, caché (muestra su tamaño), cookies y datos de sitios, o todo a la vez (también los permisos concedidos). Marcadores y reglas se conservan.
- **Permisos por sitio:** al pedir cámara, micrófono o ubicación aparece un tercer botón «Siempre en este sitio» (no en pestañas privadas). Esos permisos se listan en «Permisos concedidos a sitios» y se pueden revocar uno a uno. Si Android aún no ha concedido el permiso a Optimo, se sigue pidiendo como antes.
- **Por sitio:** menú ⋮ › «Privacidad de este sitio…»: revocar permisos, ver cuántas reglas de ocultar tiene y borrar sus cookies y almacenamiento local sin tocar los demás sitios (cookies del sitio y de su dominio base; es una limpieza «mejor esfuerzo»).
- Sin gestión cookie a cookie (de momento; ya se pueden borrar todas de golpe).
- **No se ha podido compilar ni probar en dispositivo.** Revisado a mano (llaves y paréntesis). Si Fusion da errores, pasa el log.
- Próximo: exportar e importar la configuración (cifrada con contraseña propia; la clave del Keystore no sale del móvil).

## 1.11.0 — Personalizar sitios y modo lectura

**Menú ⋮ › «Personalizar este sitio…»** (solo páginas http/https):
- **Elegir un elemento (tocar):** toca cualquier parte de la página; se resalta en naranja y puedes *ocultarlo*, *cambiar su apariencia* (ampliar/reducir, texto más grande, fondo oscuro/claro, quitar fondos, ancho completo, semitransparente, soltar barras fijas, quitar sombras y bordes, o CSS propio) y moverte entre el elemento, su contenedor (▲) y uno más pequeño (▼).
- **CSS propio de este sitio:** editor de CSS que se guarda y se aplica en cada visita (dominio y subdominios). El límite es 20 000 caracteres.
- **Reglas de este sitio:** ver y borrar las reglas (ocultar y estilos) de ese sitio. En Ajustes › «Reglas de sitios y anuncios» están todas, con los dominios bloqueados.
- Las reglas se aplican con hojas de estilo construibles (no las bloquea la CSP de las páginas) y **ya no dependen de tener activado el bloqueo de anuncios**.
- «Bloquear un anuncio (tocar)» y la pulsación larga siguen igual.

**Menú ⋮ › «Modo lectura»:** extrae el artículo (texto, títulos, listas, citas, imágenes) y lo muestra limpio sobre la página, en una vista aislada del CSS del sitio. Barra superior: ✕ salir, A− / A+ tamaño, Aa tipo de letra (serif/sans), ↕ interlineado, ◐ fondo (claro, sepia, oscuro, negro) y 🔊 lectura en voz alta (síntesis de voz de Android; usa el idioma de la página si el sistema lo tiene). Tus preferencias se recuerdan. Atrás también sale. Si la página no parece un artículo, avisa.
- La extracción es heurística (sin librerías): bien en blogs y noticias; puede fallar en webs muy raras o aplicaciones.
- La voz sigue mientras la app esté viva en segundo plano, pero no hay servicio ni controles de notificación para ella.

**Pruebas:** los tres scripts (lectura, elegir elemento, CSS con CSP estricta) se probaron en Chromium con Playwright sobre páginas de ejemplo. El Kotlin **no se ha compilado ni probado en dispositivo**: revisado a mano (llaves y paréntesis). Si Fusion da errores, pasa el log.

**1.11.1:** corrige un error de compilación en `Lectura.kt` (tipo nulo al leer el script de lectura).

## 1.11.2 — Voz del modo lectura

- **Causa probable de que 🔊 no hablara:** el manifiesto no declaraba la consulta `android.intent.action.TTS_SERVICE`; desde Android 11 sin ella la app no ve el motor de voz instalado y la síntesis no arranca. Añadida en `<queries>`.
- Si la voz sigue sin arrancar, ahora avisa con un mensaje (antes fallaba en silencio).
- Nuevo **Ajustes › Lectura y voz…**: velocidad y tono de la voz, «Probar la voz», acceso a los ajustes de voz de Android (motor e idioma), y el aspecto por defecto del modo lectura (tamaño, fondo —incluido «automático»—, tipo de letra e interlineado).
- Sin compilar ni probar en dispositivo.

## 1.11.3 — Quitar capa que tapa la página

- Menú ⋮ › **«Quitar capa que tapa la página»**: busca capas a pantalla completa (muros del tipo «desactiva tu bloqueador», modales, iframes fijos, también en Shadow DOM cerrado) y las lista. Puedes ocultarlas **solo ahora** o **siempre en este sitio** (queda como regla de ocultar) y desbloquea el desplazamiento si la página lo bloqueó (`overflow:hidden`). Lo guardado aparece en «Reglas de este sitio».
- El selector de elementos de «Personalizar este sitio» ya no falla cuando lo que se toca es `html`/`body` pero hay elementos encima (usa la pila de elementos del punto).
- Límite: si la página genera nombres de clase aleatorios en cada carga, la regla guardada puede no volver a coincidir; entonces hay que repetir «Solo ahora».
- Probado en Chromium con muros simulados (capa fija que se recrea, Shadow DOM cerrado, iframe fijo); sin probar en la web real ni en dispositivo, y sin compilar el Kotlin.

## 1.11.4 — «Quitar capa» también detecta avisos dentro de la página

- Algunos avisos «Adblocker detectado» no son una capa fija sino una tarjeta dentro del flujo de la página (caso de clksz.com). «Quitar capa que tapa la página» ahora también los busca por su texto («adblock», «bloqueador de anuncios»…), elige la tarjeta más ajustada y la marca por defecto si tiene botones o enlaces. Un párrafo que solo menciona el tema no se marca.
- Se evita listar dos veces la misma capa.
- Probado en Chromium con una tarjeta simulada como la de la captura; en la web real y en el móvil, sin probar.

## 1.11.5 — Posición y duración en la sesión multimedia; se quita el diagnóstico

- La pantalla de bloqueo y el panel de control muestran ahora la **barra de progreso** (posición y duración) de lo que suena. Se leen del `<video>`/`<audio>` de la página (el que está reproduciendo, o el primero) y la barra avanza sola entre actualizaciones.
- Se puede **arrastrar la barra** para buscar: Optimo coloca `currentTime` del vídeo de la página. En directos o cuando la duración es desconocida no hay barra de búsqueda.
- Se elimina el diagnóstico del audio (menú, registro `__optimoLog` en `segundo_plano.js` y `ServicioSegundoPlano.diag`).
- Probado el JS con un DOM simulado; el Kotlin, sin compilar con el SDK y sin probar en el móvil.

## 1.11.6 — Pausar el bloqueo en un sitio

- Menú ⋮ › **«Bloqueo de anuncios en este sitio: activo (pausar)»**: pausa o reanuda el bloqueo solo en ese dominio (y sus subdominios) y recarga la pestaña. En un sitio pausado no se bloquean peticiones ni actúan los scripts de página de Óptimo (ocultar huecos, saltar anuncios, datos de anuncios de YouTube). El bloqueo normal sigue en el resto de sitios.
- Tus **reglas propias** (ocultar elementos, estilos) se siguen aplicando en un sitio pausado.
- Ajustes › Privacidad y datos › **«Sitios con el bloqueo de anuncios pausado»**: lista para reanudar cada uno.
- El menú muestra la opción aunque el bloqueo global esté desactivado solo si el sitio está pausado (para poder reanudarlo).
- Límite: en la primera petición tras un cambio de dirección dentro de una pestaña puede usarse todavía el sitio anterior para decidir; recargar lo corrige.
- Probada la lógica de los scripts en Chromium; Kotlin sin compilar con el SDK ni probado en el móvil.

## 1.11.7 — Menos trabajo de fondo en los scripts de saltar anuncios

- `skip_yt.js` y `skip_generico.js` pasan de `setInterval` fijo a una cadencia **adaptable**: 500 ms (YouTube) / 1 s (resto) con la app delante; **2 s en segundo plano** (usan el indicador `__optimoBg` que ya pone Optimo al salir); y se espacian hasta 1,5 s (YouTube) / 4 s (resto) cuando llevan un rato sin encontrar anuncios, volviendo a la cadencia normal al haber cambios en la página o un anuncio.
- Menos CPU y menos despertares en pestañas abiertas mucho tiempo y en reproducción con la pantalla apagada.
- **No se toca la prioridad del renderer** (`RENDERER_PRIORITY_IMPORTANT`): bajarla sin probarla en un móvil podría cortar el audio de fondo, y la ganancia esperada es pequeña. Queda como pendiente a medir.
- Ya aplicado antes: Wi-Fi `WIFI_MODE_FULL` y cierre del servicio a los ~80 s en pausa (1.9.2).
- JS probado en Chromium; sin medir consumo real (falta la comparación de batería con `dumpsys batterystats`).

## 1.12.0 — DevTools: guardar lo que haces como regla del sitio

- **Elementos › ✎ Editar** (menú de edición del elemento seleccionado):
  - **★ Eliminar y recordar en este sitio…**: guarda una regla de *ocultar* con un selector corto y estable (id o clases; posicional si no hay otra forma) y muestra **a cuántos elementos afecta** antes de guardar. También hay un botón «Recordar en el sitio» en el diálogo de «Eliminar elemento». Se oculta con CSS, no quitándolo del DOM, para no romper los scripts de la página.
  - **★ Guardar estilo en este sitio…**: escribes las propiedades (p. ej. `color: red;`) y se guarda como regla de estilo (con `!important`).
  - **Inyectar CSS en la página…**: tras aplicarlo pregunta si guardarlo como **CSS propio del sitio**.
  - **Copiar XPath** y **Duplicar elemento** (nuevos).
- Lo guardado es lo mismo que «Personalizar este sitio»: aparece en «Reglas de este sitio» y se aplica en cada visita. Editar texto, HTML o atributos **no** se guarda (las páginas repintan esos nodos): siguen siendo temporales.
- **Info:** ahora muestra el contenido principal (LCP) y los saltos de diseño (CLS), y el botón **«Diagnóstico»** copia un informe para compartir: datos de la página, errores y avisos de la consola y peticiones bloqueadas o fallidas. No incluye cookies, cabeceras, cuerpos ni parámetros de las URL.
- **Pestañas privadas:** no se guardan reglas ni pausas de bloqueo desde ellas (se guardarían en disco con el nombre del sitio). Nota: «Bloquear un anuncio (tocar)» y la pulsación larga siguen guardando reglas también en privadas, como antes.
- Agente (`agente.js`): nuevas funciones `selGuardar`, `xpath` y `duplicar`; observadores de LCP y CLS. Probadas en Chromium (selector, XPath, duplicado, métricas). El Kotlin del panel, sin compilar con el SDK ni probado en el móvil.
- No incluido todavía: modo sencillo y Óptimo Inspector (auditoría), inspector CSS de reglas aplicadas con casillas, red avanzada y HAR (ver `Optimo-DevTools-plan.md`, entregas 1.13 y 1.14).

## 1.12.1 — DevTools: diagnóstico sin fugas, pausa del agente y mejoras del selector

- **Diagnóstico sin fugas.** El botón «Diagnóstico» de la pestaña Info copiaba la URL de la página completa (con `?consulta` y `#fragmento`, donde suelen ir tokens) y el título, y los mensajes de consola sin tocar, aunque decía no incluir parámetros. Ahora la URL de la página y las de red salen **sin credenciales (`usuario:clave@`, `token@`), sin consulta y sin fragmento**; el título y los mensajes de consola pasan por una redacción de secretos (Bearer/Basic, JWT, `password:`/`token=`…, cadenas largas con aspecto de clave y parámetros sensibles de URL) y salen como `[redactado]`. El informe ya no se arrastra de una página o pestaña anterior.
- **Pausa del agente.** Al cerrar el panel (y si «captura desde el inicio» está desactivada) el agente de la pestaña deja de registrar consola y red y deja pasar todo; se reanuda al abrir el panel. Solo afecta a la pestaña donde se cerró.
- **Selector de elementos:** el resaltado en la página muestra ahora una etiqueta con el tipo y las **dimensiones** (`<button#btn.caja> 120×40`), y una barra de **jerarquía** bajo el árbol (`html › body › div.caja › p`).
- **XPath:** ahora funciona con elementos SVG/MathML (`*[local-name()="circle"]`) y con ids que contienen comillas, que antes no se resolvían.
- Probado en Chromium: XPath (HTML, SVG, comillas), pausa/reanudación, etiqueta y regresión de consola, red, DOM, edición y selección táctil; los patrones de redacción, con `java.util.regex`. El Kotlin, sin compilar con el SDK ni probado en el móvil.
- Se mantiene todo lo de 1.12.0 (guardar reglas, duplicar, LCP/CLS).

## 1.12.2 — DevTools: estilo rápido, sin teclear

Pensado para el móvil: cambiar el aspecto de un elemento y guardarlo como regla del sitio **sin escribir nada**.
- **🎨 Estilo rápido** (Elementos › Editar › «🎨 Estilo rápido», o el botón 🎨 de la pantalla Estilos): una pantalla dentro del panel, con la página
  visible arriba, donde cada ajuste es un toque y se ve en vivo: color del texto y del fondo (paleta), letra más grande/pequeña (±2 px), negrita,
  alineación, margen y relleno (±8 px o ninguno), opacidad, ancho/alto, quitar la fijación de una barra (`position: static`), bordes, esquinas y sombra.
  Los ajustes relativos se calculan sobre el valor real del elemento y se acumulan (A+ dos veces = +4 px).
- **💾 Guardar** guarda como regla del sitio (la misma de «Reglas de este sitio») **solo lo que tú cambiaste**: el agente anota los cambios de estilo
  hechos desde el inspector (no el `style` que ya traía la página). Antes de guardar se muestra la regla, el selector estable y a cuántos elementos afecta.
- **↶ Deshacer** devuelve el elemento a como estaba (si no tenía `style`, se quita el atributo).
- «★ Guardar estilo en este sitio…» ya no pide escribir la propiedad: guarda los cambios hechos con Estilo rápido (o con «Añadir estilo en línea»,
  que sigue existiendo para quien quiera escribir) y, si aún no hay cambios, abre Estilo rápido.
- Probado en Chromium: ajustes acumulativos, mínimo 0, solo se registra lo cambiado, la regla guardada reproduce el aspecto sin estilos en línea,
  deshacer con y sin `style` previo. El Kotlin, sin compilar con el SDK ni probado en el móvil.


## 1.12.3 — Centro de privacidad por sitio (ampliado)

Sobre lo que ya existía en «Privacidad de este sitio…» (revocar permisos, borrar cookies y almacenamiento del sitio), sin servicios ni sondeos nuevos:
- **Permisos temporales.** En los avisos de cámara, micrófono y ubicación, «Recordar…» ofrece **1 hora, 24 horas o siempre**. Los temporales caducan solos (se descartan al consultarlos, sin temporizadores) y se ven con su tiempo restante en la privacidad del sitio. Cerrar el aviso sin elegir deniega.
- **Cookies del sitio una a una:** lista de nombres (el valor no se muestra) y borrado individual, sin cerrar el resto de la sesión.
- **Almacenamiento de la página abierta:** cuenta de localStorage, sessionStorage, IndexedDB y Cache Storage, con borrado de cada uno. Solo de la página abierta: Android no deja listar el de otros sitios.
- **Rastreadores bloqueados** de la página, por dominio (últimos 500 bloqueos registrados).
- **🛡 Acceso desde el candado** de la barra de direcciones.
- Límites: la caché HTTP de WebView es global (no se puede borrar por sitio) y el borrado de una cookie concreta es aproximado (dominio y ruta). Pestañas privadas: no aplica (su perfil se destruye al cerrar).
- El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.12.4 — Gestor de pestañas básico

Todo dentro de la lista de pestañas (botón de pestañas), sin servicios ni tareas periódicas:
- **Buscar**: campo en la parte superior que filtra por título o dirección mientras escribes (varias palabras = todas deben coincidir).
- **Selección múltiple**: «☑ Seleccionar» marca pestañas con un toque; «Todas» marca las que se ven con el filtro (buscar «youtube» + Todas + Cerrar) y «Cerrar (n)» las cierra de golpe.
- **↩ Cerradas**: las últimas 10 pestañas normales cerradas se pueden reabrir desde la lista de pestañas o desde el menú ⋮ («Reabrir pestaña cerrada»). Solo se guardan **en memoria** (nunca en disco), no se anotan las pestañas privadas ni las emergentes bloqueadas, no se anota nada con «Guardar historial» desactivado y la lista se vacía al borrar el historial o los datos.
- Mientras se selecciona se ocultan 🔊/✕ de cada fila para evitar cierres accidentales.
- Pendiente de una entrega aparte (más delicada): suspender pestañas inactivas, agrupar por categorías. La memoria por pestaña no se puede medir con fiabilidad en WebView, así que no se ofrece.
- El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.12.5 — Suspender pestañas inactivas y ajuste fino de segundo plano

- **Suspender pestañas inactivas** (Ajustes › Segundo plano › «Suspender pestañas inactivas»: desactivado / 15 min / 30 min / 1 h; **desactivado por defecto**). Se destruye el WebView de la pestaña y se conserva su historial, su posición de scroll y los datos de formulario que guarda Chromium (`saveState`, solo en memoria); al volver a ella se restaura con `restoreState` y, si no se pudiera, se recarga su dirección. En la lista de pestañas aparece con 💤.
  - **Nunca se suspende:** la pestaña activa, la que sigue sonando, la que se lee en voz alta, las privadas, la página de inicio, las que están cargando ni las que tienen **audio sonando, texto escrito sin enviar** (formularios y campos editables) o **un vídeo largo empezado** (se comprueba en la página justo antes de suspender).
  - **Sin temporizadores:** solo se revisa al cambiar de pestaña, al ocultar la app y cuando el sistema avisa de poca memoria (entonces basta con 2 min sin usar la pestaña).
  - Límites: se pierde el estado que solo vive en el JavaScript de la página (una aplicación web abierta, un chat en tiempo real) y la posición de un vídeo; por eso el ajuste es opcional.
- **Servicio de segundo plano:** el servicio se cierra tras ~1 min en pausa (antes ~80 s) y se corrige el comentario obsoleto de «5 min».
- **`skip_generico.js`:** en segundo plano pasa de 2 s fijos a 4 s cuando lleva rato sin encontrar botones de «saltar anuncio».
- Probado en Chromium: la comprobación previa a suspender (vacía, formulario limpio/sucio, textarea, casilla, campo editable con y sin texto, campo oculto, vídeo largo empezado). El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.12.6 — Copia de seguridad y borrar datos al salir

- **Copia de seguridad** (Ajustes › «Copia de seguridad…»), siempre con una acción manual y con el selector de archivos del sistema (sin permisos nuevos):
  - **Exportar:** un archivo `.json` con marcadores y carpetas, reglas de sitios y anuncios (ocultar, estilos, dominios) y ajustes. **No incluye** historial, cookies, sesión, permisos de sitios, apps elegidas para multimedia ni «borrar al salir». El archivo va **sin cifrar**: se avisa antes de exportar.
  - **Importar:** pide confirmación mostrando lo que contiene. Marcadores y reglas se **añaden** a los existentes (carpetas con el mismo nombre se reutilizan; las URL y reglas repetidas se saltan; no se borra nada). Los ajustes de la copia sustituyen a los actuales. Para aplicarlo todo conviene reiniciar Optimo.
  - **Seguridad de la importación:** tamaño máximo 5 MB; solo se aceptan ajustes de una lista cerrada, con su tipo; solo marcadores `http(s)`; límites de cantidad y longitud. Una copia manipulada no puede escribir otras claves, conceder permisos ni dejar ajustes con un tipo erróneo.
- **Borrar datos al salir** (Ajustes › Privacidad y datos): tres opciones independientes, desactivadas por defecto: cookies y datos de sitios, historial y caché.
  - Se ejecuta al cerrar Optimo (atrás hasta salir). Si el proceso muere antes (quitarla de recientes en algunos móviles, o Android que la cierra con ella en segundo plano), queda una marca y la limpieza se hace **al abrirla de nuevo**, antes de cargar nada; la marca solo se quita cuando el borrado de cookies termina. Consecuencia: si Android cierra Optimo por falta de memoria con la opción activada, también se cerrarán tus sesiones.
  - Sin excepciones por sitio: Android no permite listar las cookies de otros sitios ni conservar solo algunas con sus atributos.
- El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.12.7 — Ajustes por sitio y ahorro de datos

- **Ajustes por sitio** (⋮ › «Personalizar este sitio…», no disponible en pestañas privadas porque se guardan en disco con el nombre del sitio):
  - **Versión de escritorio en este sitio:** se abre siempre en escritorio, sin tocar el interruptor de la pestaña.
  - **Modo oscuro en este sitio:** según ajustes / siempre / nunca; manda sobre «Oscurecer páginas web».
  - **Bloqueo de anuncios en este sitio:** atajo a la pausa por sitio que ya existía.
  - Las reglas valen también para los subdominios (una regla de `example.com` vale para `m.example.com`) y entran en la copia de seguridad. Se aplican **al empezar a navegar** (escrita, enlace o redirección); sin temporizadores. En un enlace tocado, Android puede aplicar el cambio de versión de escritorio a partir de la carga siguiente: si no lo notas, recarga.
- **Ahorro de datos** (Ajustes › «Ahorro de datos (sin imágenes)»: desactivado / siempre / solo con datos móviles; desactivado por defecto): no carga las imágenes que vienen de la red (`blockNetworkImage`). «Solo con datos móviles» se decide en cada navegación según si la conexión es de datos limitados (también cuenta un Wi-Fi marcado como de uso medido). En el menú ⋮ aparece «Cargar imágenes en esta página» para cargarlas solo esa vez. El vídeo ya no se reproduce solo: el WebView exige un toque (valor por defecto).
- **Oferta «Reproducir en Optimo Play» en YouTube:** ya estaba resuelta desde 1.12.2 (se verificó en el código); `PENDIENTES-Optimo.md` se actualizó con el estado real de cada punto.
- El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.12.8 — Guardar página para leer sin conexión (y punto de anclaje para procesadores)

- **Guardar:** ⋮ › «Guardar página para leer sin conexión» (solo pestañas normales, con la página ya cargada). Se guarda el **MHTML** de la página (con sus imágenes y estilos, `saveWebArchive`) y una **instantánea del DOM ya renderizado** en HTML (máx. 3 MB). Límites: 100 páginas y 25 MB por página.
- **Ver y gestionar:** ⋮ › «Páginas guardadas (N)…» (también en Ajustes › Privacidad y datos, con el tamaño total): abrir sin conexión, abrir la dirección original, eliminar o borrar todas.
- **Visor sin conexión:** una pestaña aparte (candado 📄) sin red, **sin JavaScript** y sin almacenamiento; es la única que puede leer archivos locales (`allowFileAccess`), el resto del navegador sigue sin hacerlo. Un enlace tocado dentro del visor se abre en una pestaña normal. No se guarda en la sesión, no entra en el historial, no se suspende y el ahorro de datos no le afecta.
- **Dónde y cómo se guarda:** los archivos van en `noBackupFilesDir/paginas` (privado de la app y fuera de cualquier copia de seguridad de Android); el índice (títulos y direcciones) va cifrado como el resto. **Los archivos de página no van cifrados** (un MHTML tiene que leerse como archivo): si guardas una página con sesión iniciada, su contenido queda en el almacenamiento privado de Optimo. Las pestañas privadas no permiten guardar. Las páginas guardadas no entran en la copia de seguridad ni las toca «borrar al salir»: solo se borran desde su lista.
- **Punto de anclaje (`PaginasGuardadas.kt`):** `ProcesadorPagina` es una interfaz para engancharse a las páginas guardadas, pensada para un futuro «scrapper». Basta con añadir una implementación a `PaginasGuardadas.procesadores` (p. ej. en `MainActivity.onCreate`, junto a `PaginasGuardadas.iniciar`). Recibe `alGuardar(pagina, mht, html)` con los metadatos (`id`, título, URL, fecha) y los dos archivos, y `alEliminar(pagina)`. Contrato: se llama en un **hilo de fondo**, uno por uno y con cada excepción aislada; solo con páginas que el usuario guardó a propósito (nunca navegación normal ni pestañas privadas); los archivos pueden borrarse en cualquier momento, así que hay que leerlos o copiarlos al recibirlos.
- Pendiente de comprobar en el móvil: que el visor muestra bien el MHTML cargado desde `file://` (lo normal en Chromium; si no, el plan B sería servirlo con `WebViewAssetLoader`, que ya está en las dependencias). El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.12.9 — Enlaces de Mega y listas .m3u en «Abrir con…»

- **Enlaces de Mega** (`mega.nz`, `mega.io`, `mega.co.nz`: `/file/…`, `/folder/…`, `/embed/…` y el formato antiguo `#!…`/`#F!…`) y **listas `.m3u`** (las `.m3u8` ya estaban) se tratan como los vídeos: al tocarlos, Optimo pregunta si abrirlos en Optimo Play, en otra app (p. ej. la de Mega), en el navegador o copiar el enlace, con «Recordar mi elección». Se ajusta en Ajustes › «Enlaces multimedia, magnets y Mega…» (comparte modo y app con los enlaces multimedia).
- Si ya estás navegando por Mega, sus enlaces no preguntan (son de su propia web). Con el modo «navegador» se abren como siempre.
- Pulsación larga en un enlace de Mega: «Reproducir en Optimo Play» y «Abrir con otra app…». Si la página abierta es un enlace de Mega, el menú ⋮ ofrece «Abrir este enlace de Mega en otra app…».
- A Optimo Play se le entrega el mismo `Intent` que a los magnets (`ACTION_VIEW` con la dirección, sin tipo ni cabeceras: no se le pasa la página de origen). **Suponiendo que su `PlayerActivity` ya sabe resolver esas direcciones**; si no es así, hay que revisar en Optimo Play cómo lee el `Intent`.
- `PENDIENTES-Optimo.md`: se añade el plan del rastreador de enlaces (fases, forma de la lista, límites y decisiones abiertas).
- El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.13.1 — Rastreador de enlaces: elegir tipos antes de buscar (sobre 1.13.0, fase 1 de la página abierta)

- Menú ⋮ › **«Buscar enlaces en la página…»**: extrae los enlaces de la página abierta (también de una guardada sin conexión) con `assets/enlaces/extraer.js` (`a[href]` + búsqueda por expresión regular de magnets y enlaces de Mega escritos como texto) y los clasifica: **Magnet, Mega, Nube** (MediaFire, Drive, Dropbox…), **Torrent, Lista** (.m3u/.m3u8), **Vídeo, Audio, Comprimido, Documento, Imagen** y **Propio** (filtro escrito por ti: extensiones, trozos de dirección o `/regex/`). Solo mira la página abierta; nada de rastreo ni red extra.
- Al pulsar «Buscar enlaces…» se abre primero una lista con casillas para **elegir qué tipos buscar** (se recuerda; imágenes desactivadas por defecto) y un botón «Filtro propio…». Si no hay resultados se avisa con un diálogo que permite cambiar los tipos.
- Cada fila: **nombre** arriba y «tipo · dominio · tamaño» debajo. Magnets: nombre y tamaño del propio enlace (`dn`, `xl`). Archivos: el final de la dirección. **Mega no trae nombre** (va cifrado): se toma del texto del enlace, texto/encabezado cercano o título de la página, y la fila lo indica («nombre: texto cercano»).
- Duplicados fuera (magnets por infohash). Tope de 5000 enlaces por página.
- **Mismo dominio por defecto**: los archivos de otros sitios se ocultan (se avisa cuántos) hasta activar «Incluir archivos de otros sitios» en «Más». Magnets, Mega y nubes se muestran siempre, porque casi siempre están en otro sitio.
- Tocar una fila: copiar enlace o nombre, abrir con otra app / Optimo Play (magnet, Mega, listas, vídeo, audio, torrent), abrir en pestaña nueva, compartir. «Filtrar» por tipo. «Más»: copiar todos (con o sin nombres), **exportar a .txt o .csv** (selector del sistema; el CSV lleva tipo, nombre, origen del nombre, tamaño, enlace y página), **guardar la lista para después**, filtro propio.
- **Listas guardadas** (máx. 30 de hasta 2000 enlaces), cifradas con Keystore como marcadores y reglas. Menú ⋮ y Ajustes › Privacidad. No se pueden guardar desde pestañas privadas.
- Copia de seguridad: se añaden `enlaces_propio` y `enlaces_otros` (las listas guardadas no van en la copia).
- El Kotlin, sin compilar con el SDK ni probado en el móvil; el JS sí se probó en Chromium.

## 1.14.0 — Rastreador de enlaces, fase 2: seguir enlaces (rastreo)

- Menú ⋮ › **«Rastrear este sitio…»**: ventana de ajustes y botón «▶ Empezar el rastreo». Desde la página abierta sigue sus enlaces **por anchura** (primero todo lo de un salto, luego dos…) y reúne los enlaces encontrados en una sola lista, que se maneja igual que la de la fase 1 (filtrar, copiar, exportar, guardar, abrir con otra app). Cada fila indica la página donde se encontró («· en sitio.com/ruta»), y el CSV la lleva en su columna de página.
- **Profundidad editable**: 1–50 saltos o 0 = sin límite. La profundidad no es el freno real: lo son los topes, siempre activos y editables: **máximo de páginas** (200 por defecto, hasta 2000), **tiempo máximo** (10 min, hasta 120), **pausa entre páginas** (600 ms) y 5000 enlaces. Una sola petición cada vez.
- Solo lee el **HTML descargado** (HttpURLConnection, sin WebView ni JavaScript, sin dependencias): los sitios que construyen sus enlaces con JavaScript o piden captcha/Cloudflare darán poco o nada (eso sería la fase 3). Páginas de hasta 2 MB; las redirecciones se siguen a mano y cada salto vuelve a pasar por el bloqueo y el alcance.
- **Mismo dominio por defecto**; «Seguir también otros sitios» lo amplía. Los enlaces a archivos no se descargan, se listan. No se siguen enlaces tipo cerrar sesión/borrar/darse de baja ni más de 40 variantes de una misma ruta (calendarios, filtros infinitos).
- **Dominios bloqueados**: lo que bloquean el bloqueador de anuncios y sus listas (incluidos los dominios bloqueados a mano) no se visita ni aparece en los resultados.
- **robots.txt** respetado por defecto (grupo `*`, regla más larga gana; se puede desactivar). **Cookies**: no se envían salvo que lo actives («Enviar mis cookies»), y nunca desde una pestaña privada.
- Mientras corre: ventana con páginas leídas, enlaces, saltos y cola; «Parar y ver» (entrega lo encontrado hasta ahora) o «Descartar». Si la app pasa a segundo plano se detiene sola y el resultado queda en ⋮ › «Ver el último rastreo». No se guarda nada en disco salvo que guardes la lista.
- Copia de seguridad: se añaden los ajustes `rastro_*`.
- «Buscar enlaces en la página…» y «Rastrear…» comparten la ventana de tipos (casillas + filtro propio). La versión de «Acerca de» sigue escrita a mano en el código (pendiente leerla de `BuildConfig`).
- No se aplican las reglas de ocultación de elementos (exigirían interpretar el HTML con selectores CSS; ver PENDIENTES).
- El Kotlin, sin compilar con el SDK ni probado en el móvil.

## 1.15.0 — Óptimo Inspector: auditoría automática de la página (pestaña «Auditoría» en las DevTools)

- Nueva pestaña **Auditoría** en el panel de DevTools (última a la derecha). Se rellena sola al abrirla y al terminar de cargar la página; «Auditar de nuevo» repite la medición y «Copiar informe» lo deja en el portapapeles (sin parámetros de URL y con los valores que parecen secretos tapados; también se añade al «Diagnóstico» de la pestaña Info).
- **Velocidad**: LCP, FCP, TTFB, CLS y TBT con semáforo (umbrales de Google: LCP 2,5/4 s, FCP 1,8/3 s, TTFB 0,8/1,8 s, CLS 0,1/0,25, TBT 200/600 ms) más el tiempo de carga. Si el LCP es lento indica en qué fase se pierde (servidor, descubrimiento tardío, descarga o pintado). El CLS se calcula por ventanas de sesión, como Chrome (el número de la pestaña Info es la suma de todos los saltos y puede ser mayor).
- **Imágenes**: pesadas (200 KB / 1 MB), mucho más grandes de lo que se muestran, imagen principal con `loading="lazy"`, imágenes lejanas que se cargan ya y formato antiguo (PNG/JPEG pesados).
- **Scripts**: tareas largas con el script responsable (`long-animation-frame`, si el WebView lo admite), TBT y exceso de JavaScript.
- **Saltos de diseño**: qué elemento se movió, cuánto aportó y la causa probable (imagen sin `width`/`height`, contenido incrustado, cambio de tamaño, empujado por contenido anterior).
- **Conexiones y recursos innecesarios**: recursos que bloquean el pintado, terceros por dominio (peticiones, peso, la petición más lenta), exceso de dominios, HTTP/1.1, texto sin comprimir, descargas repetidas, redirecciones, páginas con muchos elementos. Peso por tipo y listas de los recursos más pesados y más lentos.
- **Acciones sobre los hallazgos** (la web no es tuya, así que las recomendaciones son cosas que puedes hacer): «Ver en Elementos», «Ocultar siempre» (regla del sitio, con confirmación), «Bloquear dominio» (regla de usuario en todas las páginas, con aviso si es un CDN) y «Abrir en modo lectura» cuando la página pesa mucho. Muestra además lo que Optimo ya ha bloqueado en esa página.
- Límites: lo que Optimo bloquea no cuenta en tiempos ni en peso; de los dominios que no envían `Timing-Allow-Origin` el navegador no da tamaño (se avisa); no se mide INP (necesita interacción); una sola carga, sin simulación de red. Los observadores usan `buffered`, así que recogen también lo anterior a abrir el panel; solo los recursos pueden faltar si el panel se abre tarde en una página con más de ~250 (se avisa).
- Hecho: la lógica va en `assets/devtools/agente.js` (`auditar()`) y `VistaAuditoria.kt` solo la pinta. El JS se probó en Chromium con Playwright (imágenes pesadas, CSS lento, script largo, salto de diseño, terceros, duplicados; con el agente al inicio y inyectado tarde). **El Kotlin no se ha compilado ni probado en el móvil.**

## 1.16.0 — DevTools: modo sencillo

- **Nueva pestaña «Resumen»** (`VistaResumen.kt`): dice en lenguaje llano qué le pasa a la página abierta. Muestra un veredicto (todo en orden / hay cosas que revisar / problemas importantes), cuatro cifras (errores en la página, archivos que no cargaron, bloqueadas por Óptimo, tiempo de carga) y tarjetas explicadas sin tecnicismos:
  - errores internos de la página (con los tres más repetidos) → «Ver los errores»;
  - archivos que no se pudieron cargar, con el motivo en palabras (no existe, acceso denegado, fallo del servidor, sin respuesta) → «Ver la lista»;
  - peticiones bloqueadas por Óptimo y de qué sitios; si además algo falla, avisa de que puede ser por el bloqueo y ofrece **«Pausar el bloqueo en este sitio»**;
  - «La página es lenta» (más de 5 s) con peso y terceros, y hasta tres hallazgos de la Auditoría.
- **Dos modos**, con el botón «Modo: sencillo ⇄ / profesional ⇄»:
  - *Sencillo*: pestañas Resumen, Errores (la consola) y Red; el panel se abre en el Resumen.
  - *Profesional* (por defecto, como hasta ahora): todas las pestañas, con el Resumen al final.
  - Desde el Resumen, los botones que llevan a pestañas que el modo sencillo no tiene (p. ej. la auditoría completa) pasan antes al profesional.
- No mide nada por su cuenta: reúne lo que ya captura el panel (consola, red, bloqueos) y las métricas de la Auditoría. Como el resto del panel, solo cuenta lo ocurrido desde que se abrió, salvo con «captura desde el inicio»; el Resumen lo dice y ofrece activarla.
- «Copiar informe» usa el mismo diagnóstico de la pestaña Info (sin cookies, cabeceras, cuerpos ni parámetros de las URL).
- **«Acerca de» lee la versión del sistema** (`PackageManager`, la de `build.gradle`) en vez de tenerla escrita a mano.
- Ajuste nuevo: `devSencillo` (se recuerda el modo elegido).
- Kotlin sin compilar aquí (revisado a mano: llaves, paréntesis, tipos y nulos); sin cambios de JavaScript.

## 1.17.0 — Permitir dominios bloqueados (por sitio o en todos)

- **Excepciones de bloqueo:** un dominio permitido pasa tal cual en la red: ni se bloquea ni se sustituye por un script/vídeo vacío, y gana a las listas, a los bloqueos propios y a las técnicas de red. Incluye sus subdominios. Se aplica **por sitio** (solo en las páginas de ese sitio y sus subdominios) o **en todos los sitios**.
- **Dónde se activa** (en cada caso pregunta «En este sitio» / «En todos los sitios» / «Cancelar», y avisa de que puede volver a traer anuncios o rastreadores):
  - **Resumen** › tarjeta «Óptimo bloqueó N peticiones» › **«Revisar bloqueos»**: lista de dominios bloqueados en la página, toca uno.
  - **Red** › toca una petición bloqueada › botón **«Permitir»**.
  - **Auditoría** › «Lo que Optimo ya bloqueó en esta página»: toca un dominio.
- **Dónde se gestionan:** en «Reglas de sitios y anuncios» (Ajustes) y en «Reglas de este sitio» (menú ⋮ › Personalizar este sitio), donde aparecen como «Permitir dominio en sitio» y se pueden marcar y borrar como el resto. Entran también en la copia de seguridad.
- Hay que **recargar la página** para ver el efecto. Las pestañas privadas no guardan excepciones (se escribirían en disco con el nombre del sitio).
- **Límite:** solo actúa sobre peticiones de red. Ocultar huecos, saltar anuncios y el resto de técnicas dentro de la página siguen activos; para apagar técnicas concretas en un sitio, ver `PENDIENTES-Optimo.md`.
- Kotlin sin compilar aquí (revisado a mano: llaves, paréntesis, tipos y nulos); sin cambios de JavaScript.

## 1.18.0 — Certificados atados a su huella y retención del historial

**Certificados (`Certificados.kt`, `MainActivity.kt`)**
- **Excepciones atadas al certificado.** Seguir con un certificado no válido (solo equipos de la red local; en Internet sigue bloqueado sin opción de saltarlo) crea una autorización que guarda el **sitio (host:puerto), la huella SHA-256 del certificado exacto y los motivos del fallo**. Otro certificado en el mismo equipo, o un motivo nuevo, vuelven a preguntar. Si el equipo presenta un certificado distinto del que autorizaste, el aviso lo dice expresamente (puede ser otro dispositivo en la red).
- **Duración limitada.** «Solo esta sesión» (solo en memoria) o «Recordar 30 días» (24 horas si el certificado está caducado o aún no vale). En pestañas privadas solo existe «esta sesión», y se olvida al cerrar la última privada.
- **Motivos diferenciados:** autofirmado, entidad no reconocida, nombre incorrecto, caducado, aún no válido. El WebView suele avisar solo de «fecha no válida»; caducado o aún no válido se decide mirando las fechas del certificado.
- **Revocar:** Ajustes › Privacidad y datos › «Excepciones de certificado (N)…»: detalle con huella completa, «Revocar», «Copiar huella» y «Revocar todas». «Borrar todo» también las revoca. No entran en la copia de seguridad. Al revocar, vencer o cerrar Optimo se llama a `WebView.clearSslPreferences()`: el WebView recuerda en memoria los certificados con los que se continuó y, si no, seguiría dejando pasar.
- **Candado honesto:** una página cifrada con certificado no válido autorizado muestra ⚠ en vez de 🔒.
- **Panel del certificado:** candado › «Certificado de la conexión…»: emitido para/por, validez, huella SHA-256 (copiable) y la autorización vigente si la hay. Si el WebView no da certificado (caché, página guardada) lo dice, no inventa datos.
- Sin huella (API 26-28 usa una clave interna del `Bundle`; si falla) no se ofrece continuar: no se puede atar la autorización a un certificado.

**Historial (`Almacen.kt`, `MainActivity.kt`)**
- **Conservar historial:** Ajustes › Privacidad y datos: siempre, 7, 30 o 90 días. Lo anterior se borra al abrir Optimo y al volver a ella; al elegir un plazo avisa de cuántas páginas se borrarán. Las entradas sin fecha se conservan. Entra en la copia de seguridad (`historial_dias`).
- **Borrar por rango:** última hora, hoy, últimos 7 o 30 días, o todo (con recuento y confirmación). Disponible en Privacidad y datos y en el botón «Borrar…» de la lista de historial (sustituye a «Borrar todo»). El historial guarda una sola entrada por dirección (la última visita), así que el rango se aplica a la última visita.
- Kotlin sin compilar ni probar en dispositivo (revisado a mano: llaves, paréntesis, tipos y nulos). Sin cambios de JavaScript.

## 1.19.0 — Bloquear un sitio desde el candado y «Mis dominios bloqueados»

- **Candado › «🚫 Bloquear este sitio…»** (y «✅ Desbloquear este sitio…» si ya está bloqueado). Ofrece bloquear el propio sitio o un dominio padre (hasta dos etiquetas; no se ofrecen sufijos del tipo `co.uk`). Se añade a los dominios que bloqueas a mano (los mismos de «mantener pulsado un anuncio» y de la Auditoría) y gana a las listas. Después se sale de la página (cierra la emergente, vuelve atrás, cierra la pestaña o va al inicio). No disponible en pestañas privadas (no se guardan reglas).
- **Listas de bloqueo › «Mis dominios bloqueados (N)…»**: lista de tus dominios; tocar uno lo desbloquea (con confirmación), «Añadir dominio…» a mano (acepta una URL) y «Desbloquear todos…». Usa los mismos datos que «Reglas de sitios y anuncios», sin duplicarlos; también entran en la copia de seguridad.
- **Alcance, sin cambios:** el bloqueo actúa sobre recursos que cargan otras páginas y sobre emergentes y redirecciones automáticas; la página principal no se bloquea al abrirla a propósito. Necesita «Bloquear anuncios» activado (y «Bloquear redirecciones» para las automáticas).
- Kotlin sin compilar ni probar en dispositivo (revisado a mano). Sin cambios de JavaScript.

## 1.20.0 — Más ajustes por sitio y pantalla «Ajustes por sitio»

En ⋮ › **Personalizar este sitio…** (ya tenía versión de escritorio, modo oscuro, pausa del bloqueo, CSS y reglas) ahora también, siempre con «según ajustes» por defecto y recordado por sitio (el subdominio hereda del dominio; si hay reglas de ambos manda la más específica):
- **Ventanas emergentes en este sitio:** según ajustes, recomendado, estricto o permitir todas. Antes solo se podía permitir un sitio. «Permitir todas» incluye las redirecciones automáticas; «recomendado» y «estricto» las bloquean aunque el ajuste general de redirecciones esté apagado. El atajo del menú ⋮ («Emergentes y redirecciones en este sitio») escribe el mismo valor, y los sitios permitidos de antes se conservan.
- **Cookies de terceros en este sitio:** según ajustes, permitir o bloquear (útil para un inicio de sesión o un contenido incrustado sin abrirlas en todas partes). Se aplica al empezar a navegar; al cambiarlo la página se recarga.
- **Imágenes en este sitio:** según el ahorro de datos, cargar siempre o sin imágenes.
- **No suspender este sitio por inactividad** (aparece si la suspensión de pestañas está activada).

**Ajustes › Ajustes por sitio (N)…:** lista de los sitios con algo personalizado; al tocar uno se ve qué tiene (escritorio, modo oscuro, emergentes, cookies, imágenes, suspensión, pausa del bloqueo) y se puede restablecer, o restablecer todos. No toca permisos, reglas ni CSS. Las claves nuevas entran en la copia de seguridad.

Kotlin sin compilar ni probar en dispositivo (revisado a mano: llaves, paréntesis, tipos y nulos). Sin cambios de JavaScript.

## 1.21.0 — Qué se muestra al abrir Optimo

- **Ajustes › «Al abrir Optimo»:** «Última pestaña» (continúa donde lo dejaste, con las demás pestañas abiertas; es lo que hacía hasta ahora) o «Pantalla de inicio» (se abre una pestaña de inicio nueva y las pestañas guardadas quedan abiertas detrás).
- Elegir «Última pestaña» activa «Guardar pestañas abiertas al cerrar» si estaba apagado (sin guardarlas no hay nada que continuar). Con el guardado apagado, Optimo siempre abre la pantalla de inicio, como antes.
- No añade la pestaña de inicio si Optimo se abre con un enlace desde otra app, ni cuando Android restaura la app por sí solo. Si la pestaña activa guardada ya era la de inicio, no se duplica.
- Entra en la copia de seguridad (`arranque`). Kotlin sin compilar ni probar en dispositivo (revisado a mano). Sin cambios de JavaScript.

## 1.22.0 — Abrir .html del dispositivo con Optimo

- **Optimo aparece en «Abrir con»** para archivos `.html` y `.xhtml` (gestor de archivos, descargas, adjuntos…): filtro `VIEW` con `content` y `file` y tipos `text/html` y `application/xhtml+xml`.
- El archivo se copia a la caché (máximo 20 MB, se borra lo de más de 12 horas) y se abre en el **visor sin red** que ya usan las páginas guardadas: sin internet (ni imágenes ni formularios), sin almacenamiento, sin historial ni sesión; los enlaces tocados se abren en una pestaña normal y los enlaces a otros archivos locales se ignoran.
- **JavaScript:** si el archivo contiene `<script`, pregunta al abrirlo («Con JavaScript» / «Sin JavaScript» / «Cancelar»). Con JavaScript sigue sin red ni almacenamiento. Optimo no expone ningún puente de la app a las páginas.
- **Limitación:** las imágenes, estilos y otros archivos de la misma carpeta no se cargan, porque Android solo da acceso al archivo elegido. Un `.html` suelto se ve bien; una página guardada con su carpeta de recursos, no.
- El candado muestra 📄 y el panel «Archivo de este dispositivo (sin conexión)».
- Si el gestor de archivos envía otro tipo (por ejemplo `application/octet-stream`), Android no ofrecerá Optimo para ese archivo. Kotlin sin compilar ni probar en dispositivo (revisado a mano). Sin cambios de JavaScript.

## 1.23.0 — Marcadores de archivos .html del dispositivo

- **☆ en un archivo local:** al guardar como marcador un `.html` abierto desde el dispositivo, Optimo hace una **copia permanente** del archivo (en el almacenamiento privado de la app; hasta 200 MB en total) y el marcador queda como `optimo://local/<id>.html` (con `#js` si habías permitido su JavaScript). Funciona la ☆ normal y la pulsación larga (nombre y carpeta).
- **Abrirlo:** tocar el marcador (en el gestor de marcadores o en los accesos de la pantalla de inicio) copia el archivo a la caché y lo muestra en el mismo visor sin red de la 1.22.0, con la decisión de JavaScript que guardaste. En el gestor aparece como «Archivo del dispositivo (sin conexión)».
- **Quitarlo:** quitar el marcador (☆ o «Eliminar» en el gestor) borra su copia. Al arrancar, Optimo borra las copias sin marcador de más de un día.
- **Límites:** los marcadores de archivo van en la copia de seguridad como dirección, no con el archivo: restaurados en otro móvil avisan de que el archivo no está. Siguen sin cargarse los recursos de la misma carpeta (imágenes, estilos).
- Kotlin sin compilar ni probar en dispositivo (revisado a mano). Sin cambios de JavaScript.

## 1.23.1 — Los marcadores de archivos locales también salen en la pantalla de inicio

- La pantalla de inicio solo pintaba accesos con dirección `http://` o `https://`, y descartaba los marcadores de archivo local (`optimo://local/…`). Ahora los incluye; al tocarlos se abren en el visor sin red. Sin otros cambios. Kotlin sin compilar ni probar en dispositivo.

## 1.23.2 — Endurecimiento tras auditoría

- **Datos locales (`AlmacenSeguro.kt`):** si un archivo cifrado existe pero no se puede descifrar (p. ej. el Keystore falla al arrancar), se guarda una copia `.corrupto` y no se le escribe encima en esa ejecución (antes, el siguiente guardado lo sobrescribía vacío). Se reintenta al reabrir; si se descifra, la copia se borra. Si el fallo se repite en el siguiente arranque (clave perdida de verdad) se permite volver a guardar.
- **Enlaces `intent:` (`abrirExternoSistema`):** se quitan las banderas de concesión de permisos de URI y se rechazan los que apunten a datos `file:`/`content:`. Los enlaces normales a apps no cambian; abrir `.html` locales tampoco (va por `procesarIntent`).
- **Visor sin red:** `allowFileAccessFromFileURLs` y `allowUniversalAccessFromFileURLs` a `false` de forma explícita (ya eran el valor por defecto).
- Kotlin sin compilar ni probar en dispositivo (revisado a mano).

## 1.24.0 — Archivos .html locales como «aplicación web»

Un .html del dispositivo que contiene JavaScript ofrece ahora tres opciones: **Aplicación web** (almacenamiento y red, como en otro navegador), «Con JavaScript, sin red ni almacenamiento» y «Sin JavaScript» (las dos últimas, el visor sin red de 1.22.0, sin cambios).

**Aplicación web** (`AppLocal.kt`, `MainActivity.abrirLocalApp`)
- Pide confirmación por archivo («Ábrelo solo si confías en él») y un **espacio de datos**, sugerido a partir del nombre sin números de versión (`Fusion-25-compila.html` → `fusion-compila`). Los archivos con el mismo espacio comparten datos, así que una versión nueva de la misma aplicación ve los proyectos de la anterior.
- El archivo no se abre con `file://` sino como `https://app-<espacio>.optimo-local.invalid/<nombre>.html`, servido desde `shouldInterceptRequest` solo a la pestaña que lo abrió. `.invalid` es un dominio reservado que nunca resuelve: si la intercepción fallara, no saldría ninguna petición a un servidor real. Al ser un origen https, la página es un contexto seguro y funcionan **IndexedDB, localStorage, red (fetch/XHR) y el resto de APIs web**; el almacenamiento persiste entre aperturas.
- Se comporta como una web normal (permisos con confirmación, contenido mixto bloqueado, avisos de certificado de los destinos), salvo: sin bloqueador de anuncios en la propia página, sin historial, sin guardar en la sesión, sin suspensión por inactividad y sin «Guardar para leer sin conexión». Si la página navega a otra web, la pestaña vuelve a ser normal.
- **☆**: el marcador recuerda el espacio (`optimo://local/<id>.html#app=<espacio>`); abrirlo no vuelve a preguntar.
- Candado y barra de direcciones: 📄 y `file:///<nombre>`.
- **Borrar datos:** «Borrar cookies y datos de sitios», «Borrar todo» y el borrado al salir también borran los datos de las aplicaciones web locales (se avisa en el primero).

**Descargas blob:** `<a download>` con `URL.createObjectURL` (exportar ZIP, copias de seguridad…) ya no falla en estas aplicaciones. Un script de inicio recuerda los últimos blobs y el nombre del `download`; al saltar la descarga, Optimo ejecuta en la página un script que pasa el blob a trozos de 768 KB, con confirmación de cada uno, y los escribe en **Descargas** (MediaStore en Android 10+; carpeta pública antes, con permiso). Una a la vez; flujo controlado para no llenar la memoria.
- **Único puente de la app hacia páginas:** `WebMessageListener` «optimoDescarga», restringido por regla de origen a `https://*.optimo-local.invalid`, con un token aleatorio por descarga (la página no puede iniciar escrituras por su cuenta) y validando el origen de cada mensaje. Las webs normales no lo ven, y siguen sin `addJavascriptInterface`.
- Solo en aplicaciones web locales: en webs normales las descargas blob: siguen sin admitirse.

Límites: los archivos de la misma carpeta (imágenes, estilos) siguen sin cargarse (404), y el HTML sigue limitado a 20 MB al abrirlo (los datos grandes van en IndexedDB, no en el HTML). El **uso de memoria depende de la propia aplicación** (p. ej. un editor que carga o reescribe todos los proyectos a la vez); Optimo no lo puede arreglar. Android puede liberar el almacenamiento web si falta espacio en el dispositivo: conviene exportar copias.
Kotlin sin compilar ni probar en dispositivo (revisado a mano).

## 1.24.1 — Marcadores de archivos locales: edición y revisión de choques

- **Editar un marcador de archivo local** («URL no válida» al cambiarle el nombre): el diálogo validaba su dirección `optimo://local/…` como si fuera web. Ahora la dirección se muestra como «Archivo del dispositivo (sin conexión / aplicación web)», no se edita ni se valida, y el nombre y la carpeta se cambian con normalidad. Afectaba también a la pulsación larga en ☆.
- **Menú ⋮ en archivos locales:** ya no ofrece «Compartir página» (solo habría compartido `file:///nombre` o la dirección interna de la aplicación web) ni, en una aplicación web local, «Buscar enlaces en la página», «Rastrear este sitio», «Bloqueo de anuncios en este sitio», «Privacidad de este sitio» ni «Emergentes y redirecciones en este sitio», que actuarían sobre una dirección interna que no es un sitio real.
- **Pestañas privadas:** un marcador de aplicación web local no se abre en una pestaña privada (guarda datos en el perfil normal); se avisa.
- **Enlace interno `optimo://local/…`:** solo se admite desde la pantalla de inicio, no desde una web cualquiera.
- **Copia de seguridad:** al importar marcadores se descartan los de archivos locales (el archivo no viaja con la copia, quedarían muertos); corrige lo dicho en la 1.23.0.
- Kotlin sin compilar ni probar en dispositivo (revisado a mano).

## 1.25.0 — Escudo de protección, barra configurable y centro de protección

- **Escudo en la barra de direcciones** (dibujado a mano, `VistaEscudo`): refleja el estado de la página activa — activo (con contador de bloqueos), tachado en ámbar si has pausado el sitio, tachado en gris si el bloqueo está apagado, y atenuado en inicio, archivos locales y apps web. Al tocarlo abre el **panel del escudo** (`PanelProteccion.kt`): interruptor de protección del sitio, cifras de la página, dominios más bloqueados (tocar para permitir), emergentes / cookies de terceros / imágenes por sitio, quitar capa que tapa, bloquear un anuncio, bloquear el sitio, y enlaces a datos del sitio, personalizar, conexión y centro de protección. En pestañas privadas solo se ofrece lo que no guarda nada.
- **Barra de direcciones configurable** (Ajustes › Barra de direcciones, `BarraConfig.kt` + `AjustesBarra.kt`): mostrar u ocultar cada botón (candado, escudo, altavoz, marcadores, pantalla completa), orden (lo que va antes del campo de dirección queda a su izquierda), tamaño de cada uno, separación, alto y contador del escudo, con vista previa y cambios al momento. «Pantalla completa» también está en el menú ⋮ por si se oculta su botón.
- **Centro de protección** (`CentroProteccion`, en `PanelProteccion.kt`): un único sitio para el bloqueo global y los datos. Se abre desde el escudo (⚙), desde el **icono de escudo al pie de la pantalla de inicio** (se puede quitar en Ajustes › Pantalla de inicio) y desde Ajustes. Reúne estadísticas, listas, técnicas, reglas, dominios propios, sitios pausados, ajustes por sitio, emergentes y redirecciones, cookies de terceros, HTTPS primero, certificados, permisos, privacidad y datos, y copia de seguridad.
- **Estadísticas de bloqueo** (`EstadisticasBloqueo` en `Proteccion.kt`): por día y categoría (anuncios y rastreadores, scripts y vídeos sustituidos, emergentes, redirecciones), con dominios y sitios más bloqueados. Solo en el dispositivo, cifradas, hasta 90 días; no cuentan las pestañas privadas; se pueden desactivar y borrar, y «Borrar todo» también las borra. `MotorAnuncios.interceptar` acepta un parámetro opcional con el motivo del bloqueo.
- **Menú ⋮ y Ajustes más cortos**: las entradas de bloqueo del menú (pausar, emergentes, quitar capa, bloquear anuncio, privacidad del sitio) y de Ajustes (bloqueo, emergentes, listas, técnicas, reglas, por sitio, HTTPS primero, cookies de terceros, privacidad y datos) pasan a una sola entrada «🛡 Protección y privacidad…». No se pierde ninguna función.
- Nuevos: `Hoja.kt` (hoja inferior reutilizable con filas, interruptores, cifras y gráfico), `Proteccion.kt` (estado, icono, estadísticas e interfaz `AnfitrionProteccion`).

## 1.26.0 — Menú lateral y listas con el diseño de las hojas

- **Menú lateral** (`MenuLateral.kt`) en lugar del menú ⋮ y de la lista de Ajustes: sale por la derecha con la página actual (y su escudo, tocable), una cuadrícula de accesos rápidos (nueva, privada, marcadores, historial, descargas, compartir/inicio) y seis categorías que se abren dentro del mismo panel con «‹» para volver (el botón atrás también vuelve):
  🛡 Protección y privacidad (abre el centro de protección) · 📄 Esta página · 🔖 Marcadores y datos · 🎬 Multimedia · 🎨 Aspecto · ⚙ General.
- **Todas las listas nativas** (`opciones()`, unas 46 pantallas) se dibujan ahora como hojas inferiores con el mismo estilo, así que ya no queda ninguna lista del sistema; los diálogos de confirmar, escribir y elegir (`nuevoDialogo()`) siguen siendo nativos y son el siguiente paso.
- `Hoja` gana modo lateral, tarjetas de categoría, accesos rápidos, barra de título con «‹» y filas con icono. Animación de entrada y salida del panel en `res/anim`.
- `MainActivity` solo conserva `ejecutarMenu()` y el objeto `anfitrionMenu`; los textos y el orden del menú viven en `MenuLateral.kt` (interfaz `AnfitrionMenu` + enum `AccionMenu`).

## 1.27.0 — Privacidad y datos como categoría propia, con datos por sitio

- **Nueva categoría 🔒 Privacidad y datos** en el menú lateral, separada de 🛡 Protección (que queda solo para el bloqueo). «Marcadores y datos» pasa a llamarse **Marcadores y guardados**.
- **Centro de privacidad** (`CentroPrivacidad.kt`), organizado por temas en lugar de una lista plana:
  - **Resumen:** cifras (páginas del historial, sitios con cookies, caché) y secciones Navegación, Sitios web, Guardado en el dispositivo, Conexión segura, Borrar al salir y Limpieza total.
  - **Historial:** guardar, conservar (7/30/90 días o siempre) y borrar por rango con el número de páginas de cada rango a la vista.
  - **Datos por sitio (nuevo):** lista de sitios (abiertos, del historial, con permisos, ajustes o reglas) con filtros Todos / Con cookies / Con permisos / Con ajustes. Cada sitio muestra cookies, permisos (revocables uno a uno), cookies una a una, almacenamiento de la página abierta, protección y ajustes propios (anuncios, emergentes, cookies de terceros, imágenes), reglas, historial del sitio y «Borrar todo de este sitio». Abajo, acciones para todos los sitios.
  - **Excepciones de certificado** con detalle, copiar huella y revocar.
  - «Ajustes por sitio», «Permisos concedidos» y «Excepciones de certificado» desaparecen como pantallas sueltas: están dentro de Datos por sitio y del Resumen. No se pierde ninguna función.
- **Código movido fuera de `MainActivity` (–509 líneas):** `LimpiezaDatos.kt` (borrados, caché, cookies, borrado al salir, retención, certificados; sin interfaz) y las utilidades `dominioBase`, `tamanoDir`, `formatoTamano`, `etiquetaPermiso`, `textoRestante` como funciones de paquete.
- **`Dialogos.kt`:** confirmar y elegir con el diseño de las hojas (los usa el centro de privacidad). `Hoja` gana chips, encabezado y párrafo.

## 1.28.0 — Guardados, Protección en el panel y hojas para escribir

- **Guardados** (`Guardados.kt`): un solo panel con pestañas Marcadores · Historial · Páginas guardadas · Listas de enlaces · Descargas (esta última abre tu gestor de archivos). Sustituye al gestor de marcadores, a la lista del historial y a las listas de páginas y enlaces, conservando todo lo anterior (carpetas anidadas, abrir, abrir en pestaña nueva, editar, mover, eliminar, renombrar y mover carpetas, borrar por rango, borrar todo) y añadiendo:
  - **Búsqueda** en cada pestaña (en marcadores busca en todas las carpetas).
  - **Selección múltiple** (mantén pulsado) en marcadores e historial: abrir en pestañas, mover, añadir a marcadores o eliminar de una vez.
  - **Orden** de marcadores: como los guardaste, A–Z o más recientes.
  - **Abrir una carpeta entera** en pestañas (pide confirmación si son más de 8).
  - **Copiar dirección y compartir** desde cualquier marcador o página del historial; **copiar todos los enlaces** de una lista.
  - **Historial** agrupado por días, con «añadir a marcadores», «borrar todo lo de este sitio» y acceso a las pestañas cerradas recientes y a los ajustes del historial.
  - Círculo con la inicial y un color propio por sitio.
- **Protección** (`CentroProteccion`) pasa a ser una página del panel lateral con el interruptor general y las estadísticas arriba, **acciones de la página abierta** (bloqueo del sitio, emergentes, ver lo bloqueado en la página, quitar capa, bloquear un anuncio) y debajo reglas y listas, emergentes y rastreo. Nuevo: lista de los 50 dominios y de los 50 sitios con más bloqueos.
- **Hojas para escribir** (`Dialogos.texto`): todos los diálogos de texto (nombre de carpeta, colores de inicio, filtros de enlaces, rastreo, número…) usan ahora la hoja inferior; el formulario de marcador (nombre, dirección, carpeta) también, con selector de carpeta en árbol. `Dialogos.acciones` para menús de elementos.
- `Hoja` gana campo de texto, zonas rellenables (la búsqueda filtra sin repintar), filas de lista con selección y pulsación larga, barra de acciones y tarjeta de estado.
- `MainActivity` baja a 5.824 líneas (–366 en esta versión).

## 1.29.0 — Gestor de pestañas, Aspecto y su interfaz en el panel lateral

- **Gestor de pestañas** (`GestorPestanas.kt`), pensado para muchas pestañas: filtros (Todas, Sonando, Dormidas, Privadas, Duplicadas) con su cuenta, búsqueda, lista **agrupada por sitio** (plegable, con «Cerrar grupo») o plana, y vista de **cuadrícula**. Cada fila muestra sitio, tiempo desde el último uso y si suena, está dormida o es privada. Mantén pulsado para elegir varias: marcar, dormir, cerrar, elegir todas. Menú por pestaña: silenciar, marcadores, copiar, compartir, dormir, cerrar las demás del sitio. «Cerrar repetidas», «Cerrar las dormidas» y «Cerrar todas» en «⋯». Conserva nueva, privada y pestañas cerradas.
- **Aspecto** (`Aspecto.kt`), ahora un panel con lo que más se usa arriba:
  - **Ocultar un elemento** a un toque (y como primer botón de los accesos rápidos del menú), más «Quitar capa», «Oscuro aquí» y «Ocultos (N)» del sitio.
  - **Texto y zoom:** deslizador del tamaño del texto con vista previa, para «Solo este sitio» (gana al general) o «Todos los sitios», con «Restablecer»; zoom con los dedos forzado.
  - **Visibilidad:** oscurecer páginas, **alto contraste** y **reducir animaciones** (nuevos), ahorro de datos.
  - **Accesos rápidos del menú** editables (hasta 8, 14 posibles, en el orden que quieras).
- **Barra de direcciones y Pantalla de inicio dentro del mismo panel** (adiós a los diálogos): la pantalla de inicio tiene **vista previa en vivo**, selector de colores, título, subtítulo, buscador, accesos propios, escudo y enlace al pie.
- Nuevos ajustes (incluidos en la copia de seguridad): tamaño del texto general y por sitio, zoom forzado, alto contraste, reducir animaciones y accesos del menú. El tamaño por sitio cuenta como ajuste propio (se ve en Datos por sitio y se restablece con él).
- `MainActivity` baja a unas 5.600 líneas.

## 1.30.0 — Ajustes en el panel lateral y sin diálogos nativos

- **Ajustes y pantallas de gestión, en el panel lateral** (no en la hoja inferior): el panel del escudo, las listas de opciones (`opciones()`), las listas de casillas y de elección de los antiguos diálogos, y las pantallas nuevas de abajo. La hoja inferior queda solo para avisos breves: confirmar, escribir un texto y elegir una acción de un elemento.
- **Ya no queda ningún `AlertDialog` propio** salvo dos: la lista de enlaces encontrados (lleva un `ListView` con adaptador) y las herramientas de desarrollo. `nuevoDialogo()` devuelve ahora `DialogoHoja`, un sustituto con los mismos métodos que se dibuja con el diseño de las hojas (listas y casillas en el panel lateral; confirmar y escribir en hoja inferior).
- **Bloqueo** (`PanelBloqueo.kt`): listas de bloqueo con interruptores por lista, «Aplicar cambios y actualizar», listas propias, actualizar solo con Wi-Fi; técnicas contra anuncios con interruptores que se aplican al momento; **reglas** con búsqueda, agrupadas en ocultar elementos, estilos y dominios permitidos, y quitar con confirmación; dominios bloqueados a mano con añadir, desbloquear uno o todos.
- **Multimedia** (`PanelMultimedia.kt`): enlaces multimedia y magnets, reproducción en segundo plano y suspensión de pestañas, y lectura y voz (voz, tono, tamaño, fondo, tipo de letra e interlineado) con listas de elección en lugar de ciclar valores.
- `MainActivity` baja a unas 5.400 líneas.

## 1.31.0 — Personalizar este sitio como panel

- **Personalizar este sitio** (`PersonalizarSitio.kt`) sale de `MainActivity` y pasa a ser un panel lateral. Cada ajuste se elige directamente, sin ciclar valores a ciegas:
  - **Ver la página:** versión de escritorio (interruptor), modo oscuro (Auto · Siempre · Nunca), imágenes (Según ajustes · Siempre · Nunca) y tamaño del texto del sitio con deslizador y «Usar el tamaño general».
  - **Qué se permite:** bloqueo de anuncios, ventanas emergentes (Ajustes · Normal · Estricto · Todas), cookies de terceros (Ajustes · Permitir · Bloquear) y no suspender por inactividad.
  - **Elementos:** ocultar o cambiar un elemento tocándolo, quitar capa, las reglas del sitio (con las tres primeras para quitarlas ahí mismo) y CSS propio (con su número de líneas).
  - **Resumen arriba:** insignias con los ajustes propios, las reglas y si hay CSS propio.
  - **Cambios pendientes:** los ajustes que necesitan recargar ya no recargan la página a cada toque; se acumulan en un único aviso «Recargar».
  - **Pie:** datos del sitio y «Restablecer ajustes de este sitio» (conserva reglas, CSS y permisos).
- `Hoja` gana control segmentado, insignias y aviso de cambios pendientes.

## 1.32.0 — Elegir un elemento de la página, rediseñado

- **Selector de elementos** (`ElementosPagina.kt`) sale de `MainActivity` (–126 líneas). Al tocar un elemento, la página **sigue a la vista** con el elemento resaltado en naranja y una hoja pequeña —que se coloca **arriba si el elemento está en la mitad baja** para no taparlo— muestra qué es (etiqueta, tamaño y el principio de su texto) y avisa si el selector coincide con varios elementos o con ninguno.
- Opciones en orden de uso: **Ocultar siempre en el sitio**, **Ocultar solo ahora** (nuevo, hasta recargar), **Cambiar su apariencia…**, **Bloquear su origen** (si es un recurso de otro dominio) y **Ver y editar el selector** (nuevo: se puede retocar a mano y comprueba cuántos elementos coincide).
- **Más grande / Más pequeño**: botones para subir al contenedor o bajar al elemento, con la hoja actualizándose en el sitio (antes había que repetir el toque).
- Al ocultar, el aviso dice dónde deshacerlo (Personalizar este sitio › Reglas). El flujo de tocar un anuncio (menú del escudo) usa la misma hoja.
- La lista de apariencias también se coloca arriba y apenas oscurece la página; cancelar siempre quita el resaltado.
- `Hoja` gana `atenuar` y `anclarArriba`; `Dialogos.elegirEnPagina`.

## 1.32.1 — Corrección de compilación

- Quitado un resto en `MainActivity.kt` (un comentario y un `)` sueltos que quedaron al sacar la lista de apariencias a `ElementosPagina`) que impedía compilar con «Expecting member declaration».

## 1.32.2 — Modo lectura y versión de escritorio

Revisión de estas dos funciones. Los fallos del modo lectura se reprodujeron en Chromium emulando un móvil (`pruebas/lectura/`); los cambios de Kotlin no se han compilado ni probado en el móvil.

- **Modo lectura, letra diminuta:** la vista se maquetaba al ancho de la página (980 px sin `viewport`, 1280 en escritorio) y se encogía a ~0,4×, de modo que la letra de 19 px salía de unos 8 px. Ahora, al abrir la lectura se fuerza `width=device-width, initial-scale=1` en todas las etiquetas `viewport` (o se añade una) y al cerrarla se restauran.
- **Modo lectura, texto partido:** un `<span>`, `<font>`, `<mark>`, `<small>`, etc. dentro de un párrafo o de un enlace se copiaba como un `<p>` anidado y la frase quedaba rota en bloques. Ahora las etiquetas en línea se aplanan.
- **Modo lectura, «Esta página no parece un artículo»:** las páginas cuyo texto está en un `<div>` separado con `<br>` (foros, blogs antiguos) no se detectaban. Los `div` con texto propio ya puntúan como candidatos.
- **Versión de escritorio, interruptor engañoso:** el menú mostraba solo la elección de la pestaña, no la regla del sitio, y con una regla de escritorio no se podía pasar a móvil (la siguiente navegación volvía a escritorio). Ahora `Pestana.escritorio` es `Boolean?` (null = según el sitio): el interruptor muestra lo que se usa de verdad y, si coincide con la regla, la pestaña vuelve a seguirla.
- **Versión de escritorio, ancho:** el WebView respeta el `viewport` de la web (Chrome con «Sitio para ordenador» no), así que muchas webs seguían maquetándose como móvil. Al hacerse visible la página (`onPageCommitVisible`) se fuerza `width=1280` (`ANCHO_ESCRITORIO`).
- **Versión de escritorio, agente de usuario:** se quita también `Version/4.0`, que el Chrome de escritorio no lleva y que algunas webs usan para detectar un WebView.
- Pendiente de probar en el móvil: que `onPageCommitVisible` llega antes del primer repintado sin parpadeo del diseño móvil, y qué ancho (980, 1024, 1280) da mejores resultados.

## 1.32.3 — Cerrar Optimo desde el menú

- **«Cerrar Optimo»** en el menú, justo debajo de «Cerrar todas las pestañas». Sale de la app de una vez, útil cuando se abre un enlace desde otra aplicación y ya no hace falta retroceder pestaña por pestaña.
- Qué hace: cierra las pestañas privadas, guarda la sesión (las demás pestañas se recuperan al volver a abrir Optimo si «Guardar pestañas abiertas» está activado), para el servicio de segundo plano (el audio de fondo termina), quita la app de recientes (`finishAndRemoveTask`) y, al terminar la actividad, se ejecuta «Al salir, borrar…».
- Si el guardado de pestañas está desactivado y hay más de una abierta, pide confirmación antes (se perderían).
- El Kotlin, sin compilar ni probar en el móvil.

## 1.33.0 — Miniaturas de pestañas

- **Miniaturas en la cuadrícula del gestor de pestañas** (`Miniaturas.kt`): cada ficha muestra la parte de arriba de la página tal como la dejaste, en lugar de la inicial de color. Las pestañas sin miniatura (nuevas, de inicio, privadas) siguen mostrando la inicial.
- Cuándo se toman: al salir de una pestaña (cambiar de pestaña, abrir otra) y, para la activa, al abrir el gestor. Las pestañas dormidas conservan la última miniatura.
- Privacidad: solo en memoria (máximo 16 MB, las más antiguas se descartan), **nunca se guardan en disco ni se toman de pestañas privadas**, se olvidan al cerrar la pestaña y se borran con el historial («Borrar todo», borrado al salir con historial).
- La ficha seleccionada o activa se marca con borde de acento.
- El Kotlin, sin compilar ni probar en el móvil. Por probar: que `WebView.draw` sobre un `Canvas` de software da imagen y no blanco en tu móvil, y el coste de la captura al cambiar de pestaña.

## 1.33.1 — Fichas del gestor de pestañas rediseñadas

- La miniatura ocupa toda la ficha; el **título y el sitio van encima, sobre un fondo semitransparente** en la parte de abajo, para ver más de la página.
- El **cierre es un botón pequeño redondo en la esquina superior derecha** de cada ficha (antes ocupaba una fila entera).
- La pestaña de **nueva pestaña** no lleva miniatura: es un panel con un «+» grande encuadrado y el texto «Nueva pestaña».
- Al elegir varias, cada ficha lleva arriba a la izquierda un círculo de selección (✓ en acento si está elegida); la ficha activa o elegida conserva el borde de acento. Sin miniatura (pestañas que aún no se han abandonado) se muestra la inicial de color a todo el tamaño de la ficha.
- El Kotlin, sin compilar ni probar en el móvil.

## 1.33.2 — Corrección de compilación

- Restauradas en `Hoja.kt` las funciones `rotulo`, `segmentos`, `insignias` y `avisoPendiente` (las usa «Personalizar este sitio»), que se borraron por error al reescribir la cuadrícula de pestañas en la 1.33.1.
- Comprobado que ya no hay ninguna función de `Hoja` usada y sin definir.

## 1.34.0 — Capas y editor de CSS fuera de MainActivity

- **Quitar la capa que tapa la página** (`CapasPagina.kt`) sale de `MainActivity` (–95 líneas) y se rehace como una hoja que deja la página a la vista (apenas la oscurece). Lista las capas detectadas con las más probables ya marcadas (☑/☐), un interruptor «Desbloquear el desplazamiento» y las acciones «Ocultar siempre en el sitio», «Solo ahora» y «Cancelar». Si no hay capa pero el desplazamiento está bloqueado, ofrece desbloquearlo siempre o solo ahora.
- **Editor de CSS** también en una hoja, con campo multilínea monoespaciado y teclado abierto: «Guardar», «Borrar el CSS» (si había algo guardado) y, nuevo, **«Probar sin guardar»** en el CSS propio del sitio, que lo aplica a la página abierta antes de guardarlo.
- `Hoja` gana `campoMultilinea`.
- Compilado y probado en el móvil.

## 1.34.1 — «Atrás» vuelve a la app de la que viene un enlace

- Una pestaña abierta desde otra aplicación (un enlace o «Compartir» con Optimo) queda marcada (`Pestana.deFuera`). Cuando ya no tiene historial, **«atrás» la cierra y devuelve a la app anterior** (`moveTaskToBack`), en vez de ir cerrando pestañas una a una. Mientras hay historial en la pestaña, «atrás» retrocede como siempre.
- La pestaña cerrada se puede recuperar en «Reabrir pestaña cerrada».
- La marca se pierde en cuanto cambias a otra pestaña (entonces «atrás» vuelve a ser el de siempre), y solo cuenta la última pestaña abierta desde fuera.
- Los archivos .html abiertos desde otra app no usan esto (se abren por otro camino).
- Compilado y probado en el móvil.

## 1.35.0 — Deshacer al ocultar, sin duplicar .html locales y lista de enlaces con búsqueda y selección

Compilada y probada en el móvil.

- **Deshacer al ocultar un elemento:** tras «Ocultar siempre en el sitio» sale un aviso sobre la barra inferior con el botón **Deshacer** (7 s; `AvisoConAccion.kt`). Deshacer quita la regla y recarga la página para que el elemento vuelva a verse (las hojas CSS inyectadas no se pueden retirar una a una). Antes el aviso solo remitía a «Personalizar este sitio › Reglas».
- **Sin duplicados al marcar un `.html` local:** al pulsar ☆ se busca una copia permanente con el mismo contenido (primero por tamaño y luego por huella SHA-256) y se reutiliza en vez de guardar otra. Si ese mismo marcador ya existe avisa «Ya estaba en marcadores». Si dos marcadores comparten copia (p. ej. uno con JavaScript y otro sin él), la copia solo se borra cuando se quita el último.
- **Lista de enlaces encontrados:**
  - **Búsqueda** por texto en el nombre, la dirección, el dominio o el tipo; el título muestra cuántos quedan.
  - **Selección múltiple:** pulsación larga en una fila o «☑ Seleccionar»; «Todos» marca o desmarca lo que se ve; «Acciones (N)» ofrece copiar (con o sin nombres), compartir, exportar a .txt o .csv y guardar como lista solo lo marcado.
  - «Más» ahora actúa sobre lo que se ve tras buscar.
- Sigue pendiente **enviar varios enlaces a Optimo Play**: no se sabe qué `Intent` de lista acepta (haría falta su código o generar una lista `.m3u`, que además exigiría un `FileProvider`).

## 1.35.1 — El aviso «Deshacer» se descarta deslizándolo

- El aviso con botón (`AvisoConAccion`) se puede quitar **arrastrándolo hacia un lado** (izquierda o derecha, a partir de un tercio de su ancho), sin esperar los 7 s. Si se suelta antes, vuelve a su sitio. Funciona también si el dedo empieza sobre el botón «Deshacer» (arrastrar no deshace; solo pulsar).
- Compilado y probado en el móvil.

## 1.36.0 — Gestos: cerrar paneles y plegar barras

Compilada y probada en el móvil: funciona como debe.

- **Paneles laterales** (menú, ajustes, escudo, listas…): se cierran **arrastrándolos hacia la derecha**, hacia el borde por el que entran (a partir del 30 % de su ancho; si se suelta antes, vuelven). No roban el gesto a las filas de chips (`HorizontalScrollView`) ni a los deslizadores (`SeekBar`), ni al desplazamiento vertical. Está en `Hoja.kt` (`RaizPanelLateral`).
- **Barras superior e inferior plegables** (`Plegables.kt`): la de arriba se pliega **arrastrándola hacia arriba** y la de abajo **hacia abajo** (hay que arrastrar al menos el 40 % de su alto; si no, vuelve). Su sitio lo ocupa una **tira fina** con una pastilla; **pulsarla o arrastrarla hacia dentro** despliega la barra. Así la página gana espacio sin ir a pantalla completa.
- El plegado no se guarda: al reiniciar Optimo las barras vuelven a verse. Una pestaña de inicio despliega las barras (hace falta la barra de direcciones). En pantalla completa de la página no se ve ni la tira.
- Los gestos se pueden apagar desde 1.37.0 (Ajustes › Aspecto › «Gestos de arrastre»).
- Probado: el gesto de las barras no choca con los botones ni con el campo de direcciones.

## 1.37.0 — Interruptor de gestos y hojas que se pliegan

Estado: 1.34.0 a 1.36.0 compiladas y probadas en el móvil (sin fallos). 1.37.0 compilada y probada: funciona.

- **Interruptor «Gestos de arrastre»** (Ajustes › Aspecto › Interfaz de Optimo; `Gestos` en `Plegables.kt`, preferencia `gestos_arrastre`, activado por defecto). Apagado, ni los paneles laterales, ni las barras, ni las hojas interceptan el arrastre. Las tiras que ya estuvieran plegadas se pueden desplegar igualmente tocándolas.
- **Hojas arriba y abajo con el mismo plegado que las barras** (`RaizHoja` en `Hoja.kt`):
  - Las hojas que **dejan ver la página** (ocultar un elemento y sus opciones, capas que tapan la página, elegir elemento: las que usan `atenuar` con poco oscurecimiento) se **pliegan a una tira fina** del mismo borde al arrastrarlas hacia fuera (la de abajo, hacia abajo; la anclada arriba, hacia arriba; hay que pasar el 40 % de su alto, si no vuelven). Plegadas, la página queda a la vista y **se puede tocar y desplazar** (la hoja no la bloquea); tocar la tira, o arrastrarla hacia dentro, despliega la hoja. «Atrás» la cierra igual que antes. Mientras está plegada no se puede escribir en campos de la página (la ventana de la hoja conserva el foco).
  - **Todas las demás hojas inferiores** (confirmar, elegir, acciones, escribir un nombre…) se **cierran** arrastrándolas hacia abajo (a partir del 30 % de su alto), igual que los paneles laterales hacia la derecha. Cerrar así cuenta como cancelar.
  - No roban el desplazamiento de su contenido: arrastran solo cuando la lista ya no puede desplazarse más en ese sentido, o si el dedo empieza en el **tirador** (en las hojas ancladas arriba, el tirador pasa al borde de abajo). Tampoco roban el gesto a las filas de chips ni a los deslizadores.
- Refactor: `hayArrastrableDentro` pasa a una función común de `Hoja.kt`.
- **A probar:** plegar y desplegar la hoja de «Ocultar» con el elemento arriba y abajo; tocar la página con la hoja plegada; que cerrar con «atrás» funcione plegada; arrastrar hojas con listas largas (que siga desplazando la lista); cerrar una confirmación arrastrándola y que cuente como cancelar (p. ej. al abrir un `.html` local, el archivo temporal se borra); que apagar el interruptor desactive los tres gestos.

## 1.37.1 — Plegar tocando el tirador y sin parpadeo al plegar

Sin compilar ni probar todavía.

- **Plegar también con un toque:** en las hojas que dejan ver la página, tocar el **tirador** las pliega, igual que tocar la tira las despliega. El tirador ahora es una zona táctil de 26 dp de alto (la pastilla va centrada dentro; antes solo medía 4 dp). En las hojas que no se pliegan, el toque no hace nada. En las ancladas arriba, el tirador sigue en el borde de abajo.
- **Parpadeo corregido** (`RaizHoja`): al terminar de arrastrar, la hoja se devolvía a su sitio un fotograma antes de que la tira estuviera maquetada, y se veía su marco (sobre todo hacia abajo). Ahora la raíz sigue fuera de pantalla y transparente hasta el primer dibujo con la tira ya colocada. Al **cerrar** arrastrando tampoco se devuelve a su sitio (se vería durante la animación de salida de la ventana); `Hoja.mostrar()` la restablece por si una hoja se vuelve a abrir.
- **A probar:** que no quede ningún destello al plegar hacia abajo y hacia arriba (con el elemento arriba y abajo), que tocar el tirador pliegue y la tira despliegue, que arrastrar desde el tirador siga funcionando y que cerrar confirmaciones arrastrando no deje destellos.

## 1.38.0 — Pantalla de Descargas

- **Descargas** (`PanelDescargas.kt`, `Descargas.kt`): panel lateral con lo descargado desde Optimo. El botón «Descargas» (menú, accesos rápidos y Guardados) abre este panel en lugar del gestor de archivos, que sigue accesible con «Abrir la carpeta Descargas».
  - **En curso**, arriba, con barra de progreso, «X de Y», velocidad (MB/s) y «Cancelar»; se actualiza cada segundo mientras haya algo descargándose y se detiene al cerrar el panel. Entiende «En cola», «Esperando Wi-Fi» y «Sin conexión».
  - **Filtros** por estado (Todas, En curso, Completadas, Fallidas) y por tipo (imágenes, vídeos, audio, documentos, apps, otros), búsqueda por nombre o sitio y lista **agrupada por días**, con icono y color por tipo.
  - **Menú por descarga:** abrir, abrir con…, compartir, mostrar en la carpeta, reintentar o descargar de nuevo, copiar el enlace, abrir la página de origen, quitar de la lista y borrar el archivo. Las fallidas dicen el motivo (sin espacio, acceso denegado, no encontrado, error de red…).
  - **Elegir varias** (pulsación larga): compartir, quitar de la lista o borrar los archivos.
- **Ajustes de descarga nuevos:** «Confirmar antes de descargar» (hoja con el sitio y el nombre editable), «Descargar solo con Wi-Fi» y «Recordar las descargas en esta lista». Entran en la copia de seguridad.
- **Privacidad:** las descargas de **pestañas privadas no se anotan**. La lista cifrada (hasta 300) se puede vaciar desde Privacidad y datos › Guardado en el dispositivo y se vacía con «Borrar todo» y con el borrado de datos de navegación; los archivos del dispositivo no se tocan.
- No hay pausar/reanudar: el gestor de descargas de Android no lo permite (se puede cancelar y reintentar).
- El Kotlin, sin compilar ni probar en el móvil.

## 1.39.0 — Descargas de aplicaciones web en la lista y código de descargas fuera de MainActivity

- **Los archivos que guardas desde una aplicación web local** (descargas `blob:`) **entran en la lista de Descargas**, con el origen «Aplicación web · nombre». Se pueden abrir, compartir, abrir con…, quitar de la lista y borrar; si el archivo ya no existe, aparece como «Archivo eliminado». Se aplica el ajuste «Recordar las descargas en esta lista».
  - Android 10 o superior: se guarda la dirección del archivo en MediaStore y se comprueba que siga ahí.
  - Android 8 y 9: se registra además en el gestor de descargas del sistema (`addCompletedDownload`) para poder abrirlo y compartirlo con seguridad.
- **`ControlDescargas.kt`**: las descargas normales (comprobación de http, confirmar y cambiar nombre, solo Wi-Fi, cookies del perfil normal o privado, permiso de almacenamiento, registro en la lista) y las de aplicaciones web (puente de la página, escritura por bloques, token) salen de `MainActivity` (–136 líneas). Mismo comportamiento que antes.
- `EscritorDescarga` expone el tipo, los bytes escritos y la ubicación del archivo; `GestorDescargas` trabaja ahora con el registro completo (normal o de aplicación web).
- El Kotlin, sin compilar ni probar en el móvil. Por probar: descargar un archivo desde una aplicación web local y comprobar que aparece, se abre y se comparte; y que una descarga normal sigue funcionando igual.

## 1.40.0 — Rastreador de enlaces rediseñado (interfaz en `RastreadorUI.kt`)

Sin compilar ni probar todavía. Misma apariencia que el resto de Optimo: paneles laterales y hojas inferiores de `Hoja`, sin estilos nuevos.

- **Interfaz fuera de `MainActivity`** (–343 líneas en `MainActivity`): `RastreadorUI.kt` lleva configurar, progreso, resultados y acciones; `MainActivity` solo conserva la búsqueda en la página abierta (JavaScript) y la exportación (resultado de actividad). El motor sigue en `Rastreador.kt`.
- **Configurar** (panel lateral): «Hasta dónde llegar» con tres opciones (esta página, esta sección —la carpeta de la dirección y sus subcarpetas— o todo el sitio; se recuerda en `rastro_alcance`, dentro de la copia de seguridad), tipos a buscar como chips, filtro propio, tope de páginas y tiempo a la vista, interruptores de robots.txt, otros sitios y cookies, y «Ajustes avanzados» (profundidad, páginas, minutos y pausa con − / +).
- **En marcha** (hoja inferior, la que se pliega): tiempo, página que lee, barra de progreso (páginas leídas sobre lo leído + lo que queda en cola, con el tope), enlaces / páginas / en cola, enlaces por tipo, repetidos y los 3 últimos encontrados. **Pausar y reanudar** (el tiempo en pausa no cuenta para el tope de minutos), **Descartar** y **Ver resultados**. Plegada (arrastrar hacia abajo o tocar el tirador) deja la página libre; «atrás» la pliega y, ya plegada, la quita (el rastreo sigue y se vuelve a ver desde el menú: «Rastrear este sitio…» o «Ver el último rastreo»). Si termina con la hoja plegada o cerrada, avisa con «Ver» en vez de abrir los resultados encima de lo que estés haciendo.
- **Resultados** (panel lateral): búsqueda, filtro por tipo con contadores, **agrupar por tipo, página de origen o sitio**, 150 filas cada vez («Mostrar más») para no cargar miles de vistas. Pulsar una fila abre su menú; pulsación larga o «Seleccionar» pasa a marcar varios y aparece la **hoja de acciones** abajo (Copiar, Compartir, Exportar, Guardar, Quitar) sin bloquear la lista y plegable.
- **Rastrear de nuevo** una lista guardada (Guardados › Listas de enlaces › menú de la lista): abre la configuración con su dirección y, al terminar, marca con **NUEVO** lo que no estaba en la lista y cuenta los nuevos.
- Motor: `pausar()/reanudar()`, contadores por tipo, repetidos y últimos hallazgos en `ProgresoRastreo`, `ConfigRastreo.prefijoRuta` y `soloPagina`.
- `Hoja`: `chipsMultiples`, `estaPlegada`, `plegarAhora()` y `sinBloquearDetras()` (hoja que deja tocar la página y la lista de detrás, también desplegada).
- Las cifras de «≤ N páginas · ≤ M min» son **topes**, no una estimación del sitio.
- **A probar:** rastrear con las tres opciones de alcance; pausar/reanudar; plegar y desplegar la hoja y seguir navegando; «atrás» (pliega, luego quita); que termine con la hoja plegada (aviso «Ver»); resultados con agrupación y filtros; marcar varios y cada acción de la hoja; «Rastrear de nuevo» desde una lista guardada.


## 1.41.0 — Cada gesto de arrastre, por separado

Compilada y probada (sobre 1.40.0).

- **Pantalla lateral «Gestos de arrastre»** (Ajustes › Aspecto › Interfaz de Optimo; la fila muestra cuántos hay activos, p. ej. 6/6). Sustituye al interruptor único. Seis interruptores:
  - **Paneles:** cerrar arrastrando hacia la derecha.
  - **Barras:** plegar la superior (hacia arriba) y la inferior (hacia abajo), cada una por su lado.
  - **Hojas:** plegar arrastrando las que dejan ver la página; plegar tocando el tirador; cerrar arrastrando hacia abajo las demás.
  - «Activar todos los gestos» los vuelve a encender.
- Un gesto apagado deja de interceptar los toques; los demás siguen igual. Las tiras ya plegadas se despliegan siempre tocándolas.
- `Gestos` (`Plegables.kt`) guarda una preferencia por gesto (`gesto_<id>`); si antes se había apagado el interruptor único (`gestos_arrastre`), ese valor es el de partida de todos hasta que se cambie alguno.
- **A probar:** apagar cada gesto y ver que solo desaparece ese; que el tirador pliegue con «Plegar hojas arrastrándolas» apagado y al revés; la hoja del rastreador (plegable) y las de confirmar/elegir (cerrar); el contador de la fila; «Activar todos»; «atrás» vuelve a Aspecto.

## 1.42.0 — Barra inferior personalizable, con el mismo catálogo que la superior

Sin compilar ni probar todavía (sobre 1.41.0).

- **Ajustes › Aspecto › «Barras superior e inferior»** (antes «Barra de direcciones»): selector de barra y, para la elegida, vista previa, filas, botones, anchos, separación y alto. Por defecto, las dos barras son las de siempre (arriba: candado, dirección, escudo, altavoz, marcadores, pantalla completa; abajo: atrás, adelante, recargar, marcar, pestañas, menú).
- **Un catálogo único de ~40 botones** para las dos barras, por grupos: *Navegación* (atrás, adelante, recargar/parar, inicio, subir al principio, bajar al final), *Pestañas y menú* (pestañas con contador, nueva, privada, cerrar esta, reabrir la última, menú), *Esta página* (candado, escudo, altavoz, marcar, compartir, copiar dirección, buscar, lectura, escritorio, oscurecer, ocultar elemento, quitar capa, guardar sin conexión, pantalla completa), *Guardados* (marcadores, historial, descargas, páginas guardadas), *Herramientas* (**desarrollo**, buscar enlaces, rastrear, reproducir el vídeo detectado) y *Optimo* (centro de protección, aspecto). Los genéricos ejecutan la misma acción que en el menú (`AccionMenu`); una pulsación larga dice qué botón es.
- Cada botón está en **una sola barra y fila**, o en ninguna. «＋ Añadir un botón» lista los que no están en la barra editada; si uno está en la otra, se mueve. «Mover» elige barra y fila (o fila nueva) y «Quitar» lo devuelve al catálogo. El **campo de dirección** solo va en la superior y no se quita; el **menú** se puede mover pero no quitar (para no quedarte sin él).
- **Hasta 3 filas por barra.** Cada barra tiene su propio alto de fila y separación; la barra entera se pliega con los gestos de siempre. Si la inferior se queda sin botones, no se ve.
- **Ancho de cada botón:** «reparto» (se reparte lo que sobra con el campo de dirección u otros en reparto; el símbolo conserva su tamaño por defecto) o fijo de 24 a 60 dp (el símbolo se escala). Los de la barra inferior por defecto son de reparto.
- **Los cambios persisten** (`optimo_barra`: `f_sup`/`f_inf` con filas «id:ancho», `alto_*`, `sep_*`). Quien tuviera la barra superior personalizada la conserva: sus botones visibles, orden y tamaños pasan a la fila de arriba y los ocultos quedan en el catálogo.
- Código: `BarraConfig` (catálogo, dos `Barra` con filas, `colocar/quitar/mover/tamano`), `MainActivity.aplicarBarra()` monta las dos barras (cada una es una columna de filas) y `vistaBoton`/`pulsarBoton`; `Aspecto.kt` con las pantallas `BARRA`, `ANADIR` y `MOVER`.
- Límites conocidos: los botones de ajuste (escritorio, oscurecer) no cambian de aspecto según su estado; el ancho en reparto de varios botones es igual para todos.
- **A probar:** arrancar sin tocar nada (barras como antes); añadir botones a la inferior y a la superior; mover entre barras y filas; filas nuevas (hasta 3); anchos reparto/fijo; alto y separación de cada barra; plegar la barra de varias filas; vaciar la inferior (desaparece) y recuperarla; que el menú no se pueda quitar; el botón de herramientas de desarrollo; subir/bajar; cerrar pestaña; «Restablecer las dos barras»; cerrar y abrir Optimo (persistencia) y actualizar desde 1.41.0 con la barra superior ya personalizada.

## 1.42.1 — Corrige la compilación de 1.42.0

Compilada y probada. La compilación de 1.42.0 fallaba (19 errores, todos en `AjustesBarra.kt`): el repositorio conservaba ese archivo de una versión antigua (la pantalla de la barra de direcciones, hoy en `Aspecto.kt`), que usaba funciones de `BarraConfig` que ya no existen. Aquí `AjustesBarra.kt` viene vacío para que sustituya al antiguo al copiar encima; se puede borrar del repositorio. Sin más cambios.

## 1.43.0 — Conservar un sitio frente a los borrados globales

Sin compilar ni probar por separado; va dentro de 1.44.0 (sobre 1.42.1).

- **Menú › Esta página › «Conservar este sitio»** (y, igual, en **Privacidad › Datos por sitio › el sitio**, sección «Conservar este sitio»): cuatro interruptores por sitio — **Historial**, **Sesión (cookies)**, **Datos locales** (localStorage, IndexedDB…; también el de una aplicación web local, que va por su cuenta) y **Permisos y ajustes**. Se guarda en `conservar_sitios` («host|bits»; entra en la copia de seguridad). No sale en pestañas privadas.
- Los borrados globales se saltan lo marcado: *Borrar todo*, *Borrar al salir* (cookies, historial), *Borrar cookies y datos de todos los sitios*, borrar el historial por rango o todo, la retención del historial por días, *Revocar todos los permisos* y *Restablecer los ajustes de todos los sitios*. Los recuentos de «se borrarán N páginas» ya descuentan las conservadas.
- Lo que borras a propósito en un sitio (su ficha, «Olvidar este sitio», quitar un permiso o una cookie) sí se borra. La caché no es por sitio y se borra siempre.
- Un sitio vale también para sus subdominios. Con cookies y datos locales, además, para todo su dominio base (comparten cookies): conservar `mail.example.com` protege las cookies de `example.com`.
- Privacidad › Sitios: fila «Sitios conservados», filtro «Conservados» y marca «🔒 conservado» en la lista.
- **Limitación de Android (importante):** `CookieManager`/`WebStorage` no permiten «borrar todo salvo estos sitios». Mientras haya algún sitio conservado con sesión o datos locales, el borrado global de cookies y almacenamiento se hace **sitio por sitio**, solo con los que Optimo conoce (pestañas abiertas, historial, permisos, ajustes y reglas). Cookies o datos de dominios que Optimo no conoce (p. ej. de terceros que no aparecen en el historial) **no se borran** en ese modo; las aplicaciones web locales sí se borran siempre que estén en Guardados › Aplicaciones (desde 1.44.0). Sin sitios conservados, el borrado vuelve a ser total, como antes.
- **A probar:** conservar un sitio y «Borrar todo»: su sesión, su historial y sus permisos siguen y los de otros sitios no; borrar al salir con el sitio conservado y sin él; borrar el historial por rango con un sitio conservado (el recuento cambia); la retención por días; conservar solo «Historial» y comprobar que las cookies sí se van; la fila del menú de «Esta página» y la de Privacidad (que cambien a la vez); una aplicación web local (p. ej. Fusion) con «Datos locales» marcado y «Borrar cookies y datos de todos los sitios»; «Olvidar este sitio» sobre un sitio conservado (sí borra); quitar todas las marcas y que el borrado vuelva a ser total.

## 1.44.0 — Guardados › Aplicaciones (aplicaciones web locales)

Sin compilar ni probar todavía (sobre 1.43.0).

- **Guardados › «Aplicaciones»**: lista de los .html abiertos como aplicación web (con datos propios), con su espacio de datos, la fecha de la última apertura y «🔒 datos conservados». Tocar una la abre; el menú (⋮ o pulsación larga) ofrece *Abrir*, *Conservar / No conservar sus datos*, *Borrar sus datos…* y *Quitar de la lista…*. También hay un botón «Aplicaciones web guardadas» (🧩) en el catálogo de las barras y la acción de menú `APPS_LOCALES`.
- **Registro persistente** (`optimo_apps`, en `AppLocal`: `anotar`, `registradas`, `actualizarCopia`, `olvidar`): se anota el espacio al abrir una aplicación. Solo conoce las que se abran desde esta versión; las anteriores aparecen al abrirlas de nuevo.
- **Copia guardada:** al abrir una aplicación desde el gestor de archivos se guarda una copia permanente (la misma de los marcadores de archivos locales, con el límite de 200 MB; si el contenido es idéntico se reutiliza) para poder abrirla desde Guardados. La copia ya no se borra como huérfana mientras la aplicación esté en la lista. Si Fusion u otra aplicación sube de versión dentro del mismo espacio, la lista guarda el último archivo.
- **Borrados globales:** las aplicaciones de la lista cuentan como sitios conocidos, así que «Borrar todo», borrar al salir y «Borrar cookies y datos de todos los sitios» también borran sus datos aunque estén cerradas, **salvo** las marcadas «Conservar sus datos» (el bit «Datos locales» de 1.43.0, que también se puede marcar desde Esta página). Sin sitios conservados el borrado sigue siendo total.
- «Quitar de la lista» borra la copia (salvo que un marcador la use), no los datos.
- **A probar:** abrir un .html como aplicación y ver que sale en Guardados › Aplicaciones; cerrarla y abrirla desde la lista; conservar sus datos y «Borrar todo» (siguen) y sin conservar (se van); «Borrar sus datos…» con la aplicación abierta (recargar); quitarla de la lista y reabrir Optimo (la copia ya no está); abrir una versión nueva del mismo archivo (mismo espacio) y comprobar que la lista conserva una sola fila; el botón 🧩 en una barra.

## 1.45.0 — Cómo se abren los .html del dispositivo, a tu gusto

Sin compilar ni probar todavía (sobre 1.44.0).

- **Menú › General:** dos filas nuevas, «Aplicaciones web guardadas» (abre Guardados › Aplicaciones) y «Archivos .html del dispositivo», que elige qué hacer con un .html que trae JavaScript en vez de preguntar cada vez: *Preguntar* (como antes), *Sin JavaScript*, *Con JavaScript, sin red ni almacenamiento* o *Aplicación web*. Se guarda (`html_local_modo`; entra en la copia de seguridad). Un .html sin `<script>` se sigue abriendo sin más.
- **Aplicación web automática solo si el archivo es del dispositivo.** Con ese modo, un archivo abierto desde el gestor de archivos (almacenamiento interno o tarjeta, vía el proveedor de documentos del sistema, fuera de la carpeta Descargas) se abre directamente como aplicación, con el espacio de datos que sale de su nombre (`Fusion-26-compila.html` → `fusion-compila`) y sin pedir confirmación. Si el archivo viene de **Descargas**, correo, mensajería, la nube, otro navegador o cualquier otro proveedor, se muestra la lista de siempre, con el título «viene de Descargas u otra app», y hay que elegir.
- **Por qué importa:** una aplicación web comparte datos con las de su mismo espacio; un archivo de fuera con un nombre parecido a una aplicación tuya podría leer sus datos si se abriera sin preguntar.
- **Limitación:** es una heurística. Android no dice de dónde vino un archivo: lo que descargaste con un navegador y luego mueves a otra carpeta cuenta como del dispositivo, y un archivo de un gestor que comparte por su propio proveedor (no el del sistema) cuenta como de fuera y pregunta. En la práctica, pregunta de más antes que de menos. Los modos 1 y 2 no distinguen origen (no dan red ni almacenamiento).
- **A probar:** el modo «Aplicación web» con un .html abierto desde el gestor del sistema (directo), el mismo archivo desde la carpeta Descargas o desde un correo (pregunta), los modos 1, 2 y «Preguntar», que el valor de la fila de General cambie, y que Fusion vuelva a salir en Guardados › Aplicaciones tras abrirlo.

## 1.45.1 — Descargas cuenta como del dispositivo

Sin compilar ni probar todavía (sobre 1.45.0).

- En el modo «Aplicación web» de Menú › General › «Archivos .html del dispositivo», los .html abiertos desde **Descargas** ya no preguntan: se abren directo como aplicación, igual que los del almacenamiento interno o la tarjeta (proveedores de documentos del sistema `externalstorage` y `downloads`). Siguen preguntando los que llegan de correo, mensajería, la nube, otros navegadores u otros proveedores (el título del aviso pasa a «viene de otra app»).
- (1.45.2: ahora es un ajuste, ver abajo.) Contrapartida aceptada: un .html descargado de internet a Descargas se trata como propio; si su nombre coincide con el de una aplicación tuya (mismo espacio de datos), compartiría sus datos. Si algún día molesta, basta devolver Descargas a «de fuera» en `origenDelDispositivo` (`MainActivity.kt`).
- **A probar:** un .html desde Descargas abierto con el modo «Aplicación web» (directo); uno recibido por correo o mensajería (pregunta).

## 1.45.2 — «Descargas cuenta como del dispositivo» se elige en Ajustes

Sin compilar ni probar todavía (sobre 1.45.1).

- **Menú › General** tiene, bajo «Archivos .html del dispositivo», el interruptor **«Descargas cuenta como del dispositivo»** (`html_descargas`, activado por defecto; entra en la copia de seguridad). Activado, los .html de Descargas se abren directo como aplicación en el modo «Aplicación web»; desactivado, preguntan como los de otras apps (el almacenamiento interno o la tarjeta fuera de Descargas sigue contando como del dispositivo). No hace falta recompilar para cambiarlo.
- **A probar:** con el interruptor activado, un .html de Descargas abre directo; desactivado, pregunta; un .html de otra carpeta abre directo en ambos casos.

## 1.46.0 — «Archivos .html y aplicaciones»: todo en una pantalla

Sin compilar ni probar todavía (sobre 1.45.2).

- **Menú › General › «Archivos .html y aplicaciones»** (una sola fila, con el modo elegido como valor) sustituye a las tres filas de 1.45.x («Aplicaciones web guardadas», «Archivos .html del dispositivo» y el interruptor de Descargas). Abre una pantalla del propio menú, con los mismos componentes de siempre (secciones, filas, interruptores y filas de lista), que se cierra con «‹» a General:
  - **Al abrir un .html con JavaScript:** las cuatro opciones (Preguntar siempre, Sin JavaScript, Con JavaScript sin red ni datos, Aplicación web) como lista de selección única (●/○); se cambia con un toque y no hace falta salir.
  - **Origen del archivo:** «Descargas cuenta como del dispositivo» (atenuado en el texto cuando el modo no es «Aplicación web») y una nota de que correo, mensajería, la nube y otros navegadores siempre preguntan.
  - **Aplicaciones web guardadas · n:** las tres más recientes (toque: abrir; pulsación larga: Guardados › Aplicaciones) con su espacio, fecha y «🔒 datos conservados», y «Ver todas, abrir y borrar datos» hacia Guardados › Aplicaciones.
  - **También:** acceso a Privacidad y datos por sitio.
- Se quitan la acción `HTML_LOCALES` y el diálogo de modo de 1.45.0; el ajuste sigue siendo `html_local_modo`/`html_descargas`.
- **A probar:** la fila de General y que su valor cambie; cada modo (un toque basta) y que un .html se comporte como el modo elegido; el interruptor de Descargas; que tocar una aplicación la abra; «Ver todas…» abre Guardados › Aplicaciones; «‹» vuelve a General.

## 1.46.1 — Descargas se reconoce mejor como «del dispositivo»

Sin compilar ni probar todavía.

- El origen de un .html se decide ahora también para el proveedor de medios (MediaStore, por ruta relativa) y para gestores de archivos (Archivos de Google, Samsung, MiXplorer…, por la ruta del enlace), que antes contaban siempre como «de fuera» aunque el archivo estuviera en Descargas. Los archivos de Optimo mismo cuentan como del dispositivo.
- Si aun así pregunta, el título del diálogo indica el proveedor (p. ej. `content://…`) para poder ampliar la lista.

## 1.46.2 — Reconoce «com.carpe.gestorarchivos»

Sin compilar ni probar todavía. El gestor de archivos del usuario (`content://com.carpe.gestorarchivos.fileprovider`) se añade a los gestores reconocidos (también cualquier proveedor cuyo nombre contenga «archivos»), de modo que Descargas cuenta como del dispositivo.

## 1.47.0 — Progreso de las descargas de aplicaciones web y más código fuera de MainActivity

- **Descargas de aplicaciones web con progreso:** mientras una aplicación web local guarda un archivo (`blob:`), la lista de Descargas lo muestra arriba con su barra de progreso, «X de Y» (la página dice el tamaño total) y «Cancelar». Cumple los filtros y la búsqueda; al terminar o cancelar la lista se actualiza sola y el archivo pasa a la lista normal.
- **Código fuera de `MainActivity`** (–254 líneas, de 5.155 a 4.901), con el mismo comportamiento:
  - `ControlDescargas.kt` incorpora la pantalla de Descargas (`abrirPanel`) y la apertura de la carpeta Descargas, que seguían en `MainActivity`.
  - Nuevo **`ControlMedios.kt`**: qué hacer con un vídeo, audio, torrent o magnet (navegador, Optimo Play u otra app; preguntar o recordar), el selector de aplicaciones, los ajustes de «Enlaces multimedia y magnets» y la entrega de enlaces externos al sistema (`mailto:`, `intent:`, `tel:`…) con sus restricciones de seguridad.
- El Kotlin, sin compilar ni probar en el móvil. Por probar: descargar un archivo grande desde una aplicación web y ver el progreso y «Cancelar»; abrir un vídeo o un magnet con «Preguntar cada vez» y con una app fija; un enlace `mailto:`.

## 1.48.0 — El rastreador lee sitemaps y busca en imágenes, vídeo y feeds

Sobre 1.47.0. Sin compilar ni probar en el móvil; los lectores de texto sí están probados fuera de Android (`pruebas/rastreo`).

- **Sitemaps** (`Sitemaps.kt`): al rastrear (alcance «esta sección» o «todo el sitio») lee los `Sitemap:` de `robots.txt` o, si no hay, `/sitemap.xml`; entiende índices de sitemaps, `.xml.gz`, CDATA y los sitemaps de imágenes y vídeo. Sus páginas entran en la cola como hojas (se leen, pero no se siguen sus enlaces, porque el sitemap ya las enumera) y respetan alcance, sección, dominios bloqueados, robots.txt y todos los topes. Los archivos que listan (pdf, imágenes, vídeo…) se clasifican como resultados. Hasta 30 archivos de sitemap y 20 000 direcciones por archivo, con pausa entre descargas.
- **Más fuentes dentro de la página** (`FuentesEnlaces.kt`): `img` (con `srcset`, quedándose con la versión mayor y no con todas las reducidas), `data-src`, `video` y `poster`, `audio`, `source`, `enclosure` y `media:content` de feeds, `og:video`, `og:audio`, `og:image`, `twitter:player:stream` y `contentUrl`/`embedUrl` de JSON-LD. En un feed RSS o Atom, sus entradas se siguen como páginas.
- **Dos interruptores** en el panel de configuración, con ajuste propio cada uno y dentro de la copia de seguridad: «Leer el sitemap del sitio» (`rastro_sitemap`, no sale en «esta página») y «Buscar en imágenes, vídeo y feeds» (`rastro_medios`). Ambos activados por defecto; apágalos para comparar.
- En la hoja de progreso aparece «N páginas añadidas desde el sitemap».
- Solo cambian `Rastreador.kt`, `RastreadorUI.kt` y `Almacen.kt`, más los dos ficheros nuevos; `MainActivity` no se toca.
- **A probar:** rastrear un sitio con sitemap (¿aparecen páginas que no estaban?), uno sin sitemap (que no se quede esperando), uno con índice de sitemaps, una galería con `srcset` y un blog con feed RSS; comparar con los interruptores apagados.

## 1.49.0 — «Todos» los tipos y resultados agrupados con grupos plegables

Sobre 1.48.0. Sin compilar ni probar en el móvil; la regla de los tipos nuevos sí está probada fuera de Android (`pruebas/rastreo/probar_tipos.py`).

- **Dos tipos nuevos** (`TipoEnlace.OTRO` y `TipoEnlace.PAGINA`, al final de la lista para no mover los bits ya guardados; la máscara de `enlaces_tipos` pasa a 13 bits y por defecto siguen apagados):
  - **Otros archivos**: cualquier archivo con extensión (de 2 a 5 caracteres y con alguna letra) que no encaje en los demás tipos. Quedan fuera CSS, JS, módulos, mapas de código, fuentes e iconos, y las páginas (`.html`, `.php`…).
  - **Página**: las páginas web enlazadas (sin extensión de archivo o `.html`, `.php`…). Las de otros sitios solo se ven con «Incluir archivos de otros sitios». Sirve también para las del sitemap y las de los feeds.
- **Chip «Todos»** en «Qué buscar»: marca o desmarca todos los tipos de golpe (no toca el filtro propio). Una nota explica los dos tipos nuevos.
- **Resultados agrupados por tipo, con cada grupo plegable.** Con más de 60 enlaces se agrupa por tipo desde el principio y los grupos empiezan plegados; con menos, desplegados. Tocar la cabecera pliega o despliega; cada grupo carga sus filas solo al abrirse, con su propio «Mostrar más» (150 cada vez). Al buscar, los grupos se abren para ver las coincidencias. La cabecera tiene menú (⋮ o pulsación larga): marcar todo el grupo, copiar, exportar o guardarlo como lista. Muestra cuántos hay marcados en cada grupo.
- La búsqueda en la página abierta también entiende los tipos nuevos.
- **A probar:** rastrear con «Todos» (¿salen archivos sueltos como .exe o .apk? ¿ningún .css/.js?), con solo «Página», y con muchos resultados (grupos plegados, abrir uno, «Mostrar más», marcar un grupo entero, exportar solo un grupo, buscar con grupos cerrados).


## 1.50.0 — Las miniaturas de las pestañas se conservan entre sesiones

Sin compilar ni probar todavía (sobre 1.49.0).

- Al cerrar y volver a abrir Optimo, la cuadrícula del gestor muestra las miniaturas de las pestañas restauradas, no solo la inicial de color.
- **Cómo:** la sesión guarda ahora también el identificador de cada pestaña (`ids` en `optimo_sesion`); al restaurar, la pestaña recupera su id y con él su miniatura, guardada en `files/miniaturas/<id>.m` (JPEG calidad 70, ~320 px, **cifrada** con la misma clave que el resto de datos locales, etiqueta «miniatura»). Una sesión de versión anterior (sin `ids`) se restaura como siempre, sin miniaturas hasta que se visiten.
- Solo pestañas normales (las privadas, las de aplicación web y las sin conexión no se guardan). La pestaña activa se captura al pausar la app, para que tampoco le falte.
- Solo se escriben las miniaturas nuevas o cambiadas, en un hilo aparte; al guardar la sesión se borran las de pestañas que ya no están. Se borran todas con «Borrar historial», al cerrar una pestaña y al desactivar «Recordar pestañas abiertas».
- **Sacado de `MainActivity`:** guardar, leer y borrar la sesión pasa a `SesionPestanas.kt` (nuevo); en `MainActivity` quedan tres funciones de pocas líneas y la creación de las pestañas restauradas.
- **A probar:** abrir varias pestañas, cerrar Optimo desde recientes, volver a abrir y mirar la cuadrícula (activa incluida); cerrar una pestaña y reabrir; «Borrar historial» vacía las miniaturas; con «Recordar pestañas» desactivado no queda nada.

## 1.51.0 — Gestor de pestañas: orden y barra completa

Sin compilar ni probar todavía (sobre 1.50.0).

- **Ordenar las pestañas:** nueva fila de chips bajo los filtros: **Apertura** (orden en que se abrieron, el de siempre), **Último uso** (la más reciente primero), **Nombre** (A→Z por título, con acentos) y **Sitio** (por dominio y luego título). Tocar el criterio ya elegido invierte el sentido (flecha ↑/↓). Se recuerda entre sesiones (`orden`, `orden_inverso` en `optimo_pestanas`) y funciona en lista, por sitio y cuadrícula; con «Por sitio», los grupos salen en el orden de su primera pestaña.
- **Barra de acciones completa:** «＋ Nueva», «🕶 Privada», «↩ Cerradas» y «✕ Cerrar todas» se ven a la vez, repartidas a partes iguales (el texto pasa a dos líneas si no cabe). «⋯» solo aparece si hay algo más que ofrecer (cerrar repetidas, cerrar dormidas). `Hoja.barraAcciones` gana el parámetro `repartir` (los demás usos no cambian).
- **A probar:** que las cuatro acciones quepan en tu móvil (también en horizontal) y que «Cerrar todas» pida confirmación; cada orden y su inversión en lista, por sitio y cuadrícula; que el orden persista al cerrar y reabrir el gestor.

## 1.52.0 — Gestor de pestañas: fijar, grupos con nombre y color, arrastrar; escritorio en la sesión

Sin compilar ni probar todavía (sobre 1.51.0). Cierra los pendientes de pestañas de `PENDIENTES-Optimo.md`.

- **Fijar pestañas:** «📌 Fijar» en el menú ⋮ de la pestaña o, con varias elegidas, en la segunda barra de la selección. Las fijadas van siempre delante (también con otros órdenes), no tienen ✕ en la fila ni en la ficha y los cierres en bloque no las tocan (**Cerrar todas**, también desde el menú principal; cerrar repetidas, dormidas, grupo o «las demás de este sitio»). Cerrarla desde su menú pide confirmación. Si todas están fijadas, «Cerrar todas» avisa en lugar de cerrar.
- **Grupos con nombre y color** (`GruposPestanas.kt`, nuevo): «📁 Agrupar…» (menú de la pestaña o selección) permite elegir un grupo existente o crear uno (nombre y uno de siete colores). Nueva vista **«Por grupo»** (junto a «Por sitio» y «Sin agrupar») con cabecera plegable, «Editar» (renombrar, cambiar el color, deshacer el grupo sin cerrar nada) y «Cerrar grupo». El color se ve en el círculo de la fila y en el texto (`🔴 nombre`). Los grupos sin pestañas desaparecen solos; las privadas no se agrupan. La vista elegida se recuerda (`vista`, que sustituye al antiguo `agrupar`).
- **Arrastrar para reordenar:** en «Sin agrupar», orden «Apertura» sin invertir, sin filtro ni búsqueda y en lista (no cuadrícula), cada fila lleva un asa «≡»; arrastrarla cambia el orden real de las pestañas (las fijadas no salen de su zona). Sin arrastre posible, el menú ⋮ ofrece «Mover al principio / al final». Sin desplazamiento automático en el borde.
- **Sesión:** además de las direcciones y los ids, ahora se guardan por pestaña si está fijada, su grupo y la versión de escritorio elegida a mano (antes se perdía al reiniciar); los grupos, cifrados (`grupos_c`). Sesiones antiguas se restauran como siempre.
- **Código:** la lógica de orden/fijado/grupos vive en `GruposPestanas.kt` y la de la sesión en `SesionPestanas.kt`; en `MainActivity` solo quedan dos líneas en el anfitrión del gestor, una condición en `cerrarTodas` y `e.aplicarA(p)` al restaurar.
- **A probar:** fijar y soltar (orden, sin ✕, «Cerrar todas» las respeta y también «Cerrar todas» del menú principal); crear grupo con nombre y color, añadir varias pestañas, renombrar, cambiar color, deshacer; cerrar y reabrir Optimo (fijadas, grupos y escritorio de cada pestaña); arrastrar con el asa; que «Mover al principio/final» respete las fijadas.

## 1.53.0 — Rastreador: miniaturas de imágenes (opcional)
- Nuevo archivo `MiniaturasEnlaces.kt`: rejilla de 3 columnas para el grupo «Imagen» de los resultados. Desactivado por defecto (`rastro_miniaturas`).
- Se activa en «Más › Miniaturas de imágenes» o en el menú del grupo Imagen. Solo se descargan al abrir el grupo, de 30 en 30 («Mostrar más»).
- Dos descargas a la vez, tope de 1,5 MB por imagen, reducidas a ~256 px, caché en memoria de 8 MB (nada en disco), referer de la página de origen y respetando el bloqueador de anuncios. SVG/AVIF u otros formatos que el móvil no lea muestran la extensión como marcador.
- Con selección activa, tocar marca la miniatura y mantener pulsado inicia la selección; sin selección, tocar abre el menú del enlace.
- Se liberan al cerrar el panel de resultados.

## 1.53.1 — Rastreador: el progreso vuelve a verse mientras rastrea
- El reloj de la hoja de progreso avanza cada segundo (antes solo al terminar cada página, y se quedaba en 00:00 mientras se leían los sitemaps o bajaba una página lenta).
- Se avisa del progreso al empezar a leer los sitemaps («Leyendo sitemaps…») y antes de bajar cada página (muestra la dirección en curso).
- La barra toma el mayor avance entre páginas y tiempo respecto a los topes.
- Nuevo botón **Ver ahora**: abre la lista de lo encontrado hasta el momento sin parar el rastreo (llega al acabar la página en curso). «Ver resultados» pasa a llamarse **Terminar** (para y muestra los resultados).

## 1.53.2 — «Ver ahora» abre al instante
- Antes la lista llegaba cuando el hilo de rastreo acababa la página en curso (podía tardar segundos). Ahora los resultados se guardan en un mapa sincronizado y «Ver ahora» hace la copia en el momento, sin esperar.

## 1.54.0 — Rastreador: filtros de ruta y tamaño, y perfiles
- Nueva pantalla **Filtros y perfiles** (en la configuración del rastreo, `FiltrosRastreo.kt`): **Seguir solo estas rutas** (la página de partida siempre se lee), **Evitar estas rutas** (ni se siguen ni se listan), **tamaño mínimo y máximo**. Las reglas son texto que debe aparecer en la dirección o `/regex/`, separadas por comas.
- El tamaño solo filtra los enlaces con tamaño conocido (hoy, magnets y poco más); los demás se conservan. Más adelante, con el tamaño real por HEAD, filtrará de verdad.
- **Perfiles**: guardan tipos, filtro propio, rutas y tamaño con un nombre (cifrados, hasta 30). Tocar uno lo aplica; ⋮ permite aplicar, sustituir por los filtros actuales o borrar.
- El motor aplica «seguir/evitar» en `seguir` (también a las páginas de los sitemaps) y «evitar»/tamaño en `anadirResultado`.

## 1.55.0 — Rastreador: continuar un rastreo interrumpido
- Nuevo `EstadoRastreo.kt`: el rastreo guarda cada ~15 s (y al pararse sin terminar) su cola, las direcciones vistas y los enlaces encontrados, **cifrado** en el dispositivo (`rastreo_estado.dat`) más un resumen pequeño. No se guarda en pestañas privadas.
- Si el rastreo termina del todo, se descarta o se agota la cola, el estado se borra. Si se para (Terminar, tope de páginas o de tiempo, cierre de la app), queda guardado.
- En la configuración del rastreo aparece **Rastreo sin terminar** (sitio, páginas, cola, enlaces, hace cuánto) con **Continuar** y **Descartar**. Continuar usa los mismos ajustes con que empezó y topes nuevos (páginas y tiempo desde cero), sin volver a leer los sitemaps.
- Empezar un rastreo nuevo sustituye al pendiente. «Borrar historial» (y el borrado al salir) también lo borra.
- La página que se estaba bajando al interrumpir se pierde (ya no está en la cola).

## 1.56.0 — Rastreador: tamaño real de los archivos (HEAD)
- Nuevo `MedidorTamanos.kt`. En los resultados, **Más › Consultar el tamaño de N archivos** pregunta al servidor el tamaño real de los enlaces que no lo traen (vídeo, audio, comprimidos, documentos, imágenes, torrents, listas, otros archivos y filtro propio) con una petición HEAD, o un GET de 1 byte (`Range`) si el servidor no admite HEAD. No descarga nada.
- Dos peticiones a la vez con una pausa corta, respetando el bloqueador, sin cookies y siguiendo hasta 3 redirecciones. Se ignoran las respuestas `text/html` (no son archivos). Se puede parar desde el mismo menú; el progreso sale en el subtítulo y los tamaños aparecen en cada fila a medida que llegan.
- **Más › Filtrar por tamaño…** (al menos 1/10/100 MB, menos de 1/10 MB). Los resultados parten del tamaño mínimo/máximo de «Filtros y perfiles»; los enlaces sin tamaño conocido se conservan siempre.
- Los tamaños consultados se guardan al guardar la lista y salen en la exportación CSV.

## 1.57.0 — Rastreador: ordenar por tamaño, nombre o tipo; total de tamaño
- **Más › Ordenar por…**: orden de hallazgo (el de siempre), tamaño (mayor o menor primero, con los de tamaño desconocido al final), nombre A-Z y tipo. Vale también dentro de cada grupo. No se recuerda: cada lista empieza en «orden de hallazgo».
- El subtítulo suma el tamaño de lo visible (o de lo marcado, si hay selección): «1,2 GB (120 de 340 con tamaño)».
- El menú de cada grupo ofrece **Consultar el tamaño de N archivos de este grupo** (solo ese grupo, no toda la lista).
- Solo cambia `RastreadorUI.kt`.

## 1.57.1 — Seguridad del rastreador: alcance en los sitemaps y red local
- Los sitemaps ahora comprueban el alcance del dominio en cada redirección (antes solo al empezar): un sitemap ya no puede llevar la descarga a otro dominio.
- Nuevo `RedSegura.kt`: el rastreador (páginas, sitemaps y robots.txt), las miniaturas y la consulta de tamaños no piden direcciones de la red local ni del propio móvil (localhost, 127.x, 10.x, 172.16-31.x, 192.168.x, 169.254.x, 100.64/10, IPv6 local y fc00::/7), ni nombres que resuelvan a ellas. Solo se permiten si el sitio de partida es también privado (rastrear un servidor de tu casa).
- Limitación conocida: se comprueba al resolver el nombre, antes de conectar; el DNS rebinding no queda cerrado del todo.

## 1.57.2 — Permisos por origen (puerto y protocolo)
- Los permisos recordados de cámara, micrófono y ubicación ya no se comparten entre `https://ejemplo.com` y `https://ejemplo.com:8443`, ni entre `https://localhost` y `http://localhost:3000`. La clave es el origen: `ejemplo.com` (https, puerto estándar: igual que antes, así que lo ya guardado sigue valiendo), `ejemplo.com:8443`, `http://localhost:3000`.
- El diálogo muestra el origen completo cuando no es el estándar.
- El Centro de privacidad sigue agrupando por sitio: ve y revoca los permisos de todos sus orígenes (revocar quita también los de otros puertos o protocolos). «Olvidar este sitio» también.
- `www.` sigue unido al dominio sin él (decisión de comodidad).

## 1.58.0 — La pausa del bloqueo por sitio sale de MainActivity (`ProteccionSitio.kt`)
- Sin cambios de comportamiento. Nuevo `ProteccionSitio.kt` (clase + interfaz `AnfitrionProteccion`): comprobar si el bloqueo está pausado en una página, pausar o reanudar con recarga de pestañas, y la lista «Bloqueo pausado en estos sitios». `MainActivity` solo conserva el anfitrión (reinstalar scripts, recargar pestañas, avisar, opciones, abrir el centro) y las llamadas.
- El almacenamiento (`bloqueo_pausado`) sigue en `Ajustes`, con las pausas actuales intactas. Lo leen aún el motor de anuncios, el Centro de privacidad y «personalizar sitio».
- Prepara la 1.59.0: pausa con caducidad y técnicas por sitio, que irán dentro de `ProteccionSitio.kt`.

## 1.58.1 — Corrige la compilación de 1.58.0
- La interfaz nueva de `ProteccionSitio.kt` se llamaba `AnfitrionProteccion`, igual que la del panel de protección (`Proteccion.kt`). Pasa a `AnfitrionProteccionSitio`. Sin más cambios.

## 1.59.0 — Pausa del bloqueo con caducidad y técnicas de bloqueo por sitio
- **Pausar durante un tiempo**: al pausar el bloqueo en un sitio (menú ⋮, panel de protección, Centro de privacidad o «personalizar sitio») se pregunta: 15 minutos, 1 hora, 24 horas o hasta que lo reanudes. Al caducar, el bloqueo se reanuda solo y las pestañas del sitio se recargan (aviso «Bloqueo reanudado en…»). Si la app estaba en segundo plano, se comprueba al volver a ella. La lista «Sitios con el bloqueo pausado» y los interruptores muestran el tiempo que queda.
- **Técnicas por sitio**: Centro de privacidad › el sitio › **Técnicas de bloqueo en este sitio**: cada una de las siete puede quedar como en Ajustes, activada solo ahí o quitada solo ahí (se hereda a los subdominios; manda el ajuste más específico). Afecta a las peticiones (rutas, VAST, juguete, sustitutos) y a los scripts de página (YouTube, saltar anuncios, CSS). Se recarga la página para aplicarlo.
- `ProteccionSitio.kt` reúne ahora el temporizador, los diálogos de duración y la lista; `Ajustes` guarda los datos (`bloqueo_pausado` admite «sitio|caducidad», compatible con lo guardado; `tecnicas_sitio` es nuevo). El motor de anuncios mira `tecnicaEn(id, sitio)`.
- «Restablecer ajustes del sitio» también quita sus técnicas propias.

## 1.59.1 — Gestor de pestañas: vuelve a verse el altavoz
- El 🔊 / 🔇 va ahora **al principio** de la línea de detalle de cada pestaña. Desde 1.52.0 llevaba delante «📌 fijada» y el grupo, y al recortarse la línea por el final el altavoz desaparecía.
- Al abrir el gestor se pregunta si suenan **todas** las pestañas con página viva (antes solo la actual, así que las de fondo nunca mostraban el altavoz). Las silenciadas muestran siempre «🔇 silenciada».

## 1.60.0 — «Confirmar antes de descargar» muestra el tamaño
- El diálogo de confirmar descarga añade el tamaño del archivo a la línea «De sitio · tipo · 12,3 MB». Sale gratis: el WebView ya entrega la longitud al empezar la descarga, así que no hace falta ninguna petición HEAD. Si el servidor no la da, no se muestra nada.

## 1.61.0 — `ClienteChrome` fuera de MainActivity

- **`ClienteChromeWeb.kt`**: el cliente de Chrome de cada página (consola, progreso y título, ventanas emergentes con sus límites y modos de bloqueo, selector de archivos, permisos de cámara, micrófono y ubicación —preguntando o recordando— y vídeo a pantalla completa) sale de `MainActivity` (–147 líneas, de 4.876 a 4.729). El código es el original; sus dependencias con la actividad pasan por la interfaz `AnfitrionChrome` (17 métodos), que implementa `MainActivity` con el estado de pantalla completa, el selector de archivos y los permisos pendientes, que siguen en la actividad porque los recoge `onActivityResult` y `onRequestPermissionsResult`.
- El Kotlin, sin compilar ni probar en el móvil. Por probar: una página con vídeo a pantalla completa (entrar y salir), subir un archivo, el permiso de cámara o micrófono (preguntar, permitir y recordar), la ubicación, una ventana emergente tocada a propósito y otra bloqueada, y cerrar una pestaña desde un `window.close()`.

## 1.62.0 — `ClienteWeb` fuera de MainActivity (`ClienteWebPagina.kt`)

- Sin cambios de comportamiento. El cliente web de cada página (navegaciones permitidas, enlaces a medios, emergentes, esquemas, interceptación de peticiones —aplicación web local, anuncios, detección de medios—, carga, errores de red y de certificado, y recreación de la pestaña si muere el proceso de render) pasa a `ClienteWebPagina.kt` (341 líneas). `MainActivity` pasa de 4.729 a 4.495 líneas.
- Sus dependencias con la actividad van por la interfaz `AnfitrionWeb` (27 métodos), que implementa `MainActivity` en `anfitrionWeb` con llamadas de una línea a lo que ya existía. El código del cliente es el mismo, solo con `g.` delante de lo que antes era de la actividad. `JS_VISTA_ESCRITORIO` y `ANCHO_ESCRITORIO` pasan al `companion` del cliente.
- Kotlin sin compilar ni probar en el móvil (aquí no se puede compilar): si falla la compilación, será por una firma de `AnfitrionWeb`.
- **A probar:** abrir enlaces normales y un enlace a vídeo (según el modo de medios), un enlace `target=_blank`, una emergente de anuncios, una página con error de red, un `http` (pregunta), la versión de escritorio, una aplicación web local, el aviso de certificado de un equipo de la red local y el historial al navegar.
- Prepara la versión con aplicaciones instaladas (PWA): la ventana independiente usa este mismo cliente.

## 1.63.0 — Aplicaciones instaladas (PWA)

- **Instalar una web como aplicación:** Menú › Esta página › «Instalar como aplicación» (siempre está), o el icono ⬇ de la barra de direcciones. La aplicación tiene su **propia ventana** (`VentanaApp`: otra tarea en Recientes, con su nombre e icono), su **icono en la pantalla de inicio del móvil** (acceso directo fijado) y **datos aislados desde el principio** (perfil de WebView `optimo_app_<id>`: cookies y almacenamiento propios; no ve la sesión de tus pestañas ni la de otras aplicaciones). Si el WebView no admite perfiles, la ventana lo avisa y los datos se comparten con Optimo.
- **Con manifiesto** (PWA): Optimo lo descarga él mismo (sin cookies, 256 KB máx.) y usa nombre, `start_url`, ámbito, color de tema e iconos. Se puede cambiar nombre y modo.
- **Sin manifiesto:** la hoja crea uno: nombre, icono (letra y color / el de la página —favicon o apple-touch-icon— / galería), «Esta página» o «Inicio del sitio» y modo de ventana. Se guarda en el móvil; la web no se entera.
- **Ventana:** «Independiente» (sin barras: el panel Recargar · Compartir · En Optimo · Información se despliega tirando del borde superior o con atrás cuando no hay historial) o «Con barra mínima». Barra de estado con el color de tema. Lo que queda fuera del ámbito se abre en Optimo si lo tocas; las redirecciones automáticas (inicio de sesión, pagos) se quedan dentro. Las ventanas emergentes de dentro del ámbito se cargan en la misma ventana. Cámara, micrófono y ubicación solo se conceden al propio sitio. Descargas `http(s)` por el gestor del sistema (con las cookies de la aplicación); las `blob:` no.
- **Avisos:** al terminar de cargar una página se mira el manifiesto. Solo las PWA con manifiesto válido (nombre, `start_url`, iconos, `display` standalone/fullscreen/minimal-ui, https) avisan solas, con icono en la barra y un cartel «Instalar · No volver a preguntar · ✕». ✕ = ahora no (el cartel vuelve en otra visita). «No volver a preguntar» se recuerda por sitio hasta revertirlo a mano: Menú › Esta página (interruptor «Volver a recibir avisos de este sitio», la instalación sigue disponible) o General › Aplicaciones instaladas › «Volver a avisar». Ajuste global: solo si es PWA / solo el icono / no avisar nunca.
- **General › Aplicaciones instaladas:** avisos, sitios rechazados y lista de aplicaciones con Abrir · Cambiar nombre · Añadir icono a la pantalla de inicio · Borrar sus datos · Desinstalar.
- **Pantalla de inicio de Optimo:** Aspecto › Pantalla de inicio › «Aplicaciones instaladas»: aparte (sección propia), junto a los accesos o no mostrarlas (ajuste `inicio_apps`, entra en la copia de seguridad igual que `pwa_aviso` y `pwa_rechazados`).
- **Archivos nuevos:** `AppsInstaladas.kt` (registro e iconos), `Pwa.kt` (detección), `InstalarApp.kt` (hoja, atajos y perfiles), `AvisoPwa.kt` (icono y cartel), `VentanaApp.kt`. `MainActivity` solo gana los ganchos (≈25 líneas): no se tocó su sesión, su perfil privado ni su limpieza al salir porque la ventana de una aplicación es otra actividad que no comparte nada con ella.
- **Límites conocidos:** el registro de aplicaciones no entra en la copia de seguridad (los datos están en el WebView del móvil); «Borrar todo» de Privacidad no toca los datos de las aplicaciones (se borran desde su lista); el inicio de sesión que usa ventanas emergentes con `window.opener` desde otro dominio no funciona dentro de la aplicación; en algunos móviles (Xiaomi…) hay que dar a Optimo el permiso «Acceso directo en pantalla de inicio»; sin él la aplicación sigue abriéndose desde el inicio de Optimo.
- Kotlin sin compilar ni probar en el móvil. **A probar:** instalar una PWA con manifiesto y una web sin manifiesto (las tres opciones de icono), el icono en la pantalla de inicio del móvil y que abre su propia tarea en Recientes, dos aplicaciones abiertas a la vez, que no comparten sesión entre sí ni con Optimo, el cartel y «No volver a preguntar» y su reversión, un enlace fuera de ámbito, subir un archivo, descargar, cámara/micrófono, vídeo a pantalla completa, atrás sin historial y desinstalar.

## 1.64.0 — Aplicaciones desde un .zip o un .html del dispositivo

- **General › Aplicaciones instaladas › «Instalar desde un archivo…»:** eliges un `.zip` (con `index.html`, manifiesto, iconos, JS, CSS…) o un `.html` suelto. Optimo lo descomprime en su almacenamiento privado (`pwa_paquetes/<id>/`) y abre la misma hoja de instalar: nombre, icono, modo de ventana.
- **Zip:** si el `index.html` está en una carpeta raíz dentro del zip, la detecta (hasta 4 niveles). Protegido contra rutas con `../`, máximo 150 MB y 8.000 archivos; ignora `__MACOSX`.
- **Manifiesto:** usa `manifest.webmanifest` / `manifest.json` / `site.webmanifest`, o el que enlaza el `index.html`: nombre, `start_url`, `theme_color` e iconos (rutas relativas dentro del zip). Si no hay manifiesto, el nombre sale del `<title>`, los iconos del `<link rel="icon">`, `favicon.png`… y puedes elegir letra y color o un icono de la galería. Los iconos SVG no se leen: se usa la letra o la galería.
- **Cómo funciona:** la ventana sirve los archivos desde `https://app-<id>.optimo-local.invalid/` (como las aplicaciones web de la 1.24.0): al ser https es un contexto seguro y funcionan las rutas relativas, `localStorage` e IndexedDB en el perfil aislado de la aplicación. Funciona sin conexión; si el JS usa internet, lo usa.
- **Gestión:** en la lista de aplicaciones, las locales añaden «Reemplazar archivos (.zip o .html)…» (conserva nombre, icono y datos); desinstalar borra también sus archivos. «En Optimo» y «Compartir» no aplican (no hay dirección real) y la ventana lo dice.
- **Límites:** los service workers no se interceptan (el WebView los pide por otra vía), así que una PWA que dependa de uno para funcionar sin conexión puede no hacerlo; las rutas absolutas (`/js/app.js`) sí funcionan, las que apuntan a otro dominio van a la red; las descargas `blob:` siguen sin funcionar; no hay recarga en caliente (para cambiar archivos, «Reemplazar»).
- Kotlin sin compilar ni probar en el móvil. **A probar:** un zip con carpeta raíz y otro con el index en la raíz, con y sin manifiesto, un `.html` suelto, que el icono de la hoja salga del zip, abrir la app sin conexión, que guarde datos entre aperturas, «Reemplazar archivos» y desinstalar.

## 1.65.0 — Pendientes de las aplicaciones instaladas

- **Service workers en aplicaciones locales:** el script del service worker y lo que pida salen del paquete, igual que la página (cliente de service workers del perfil de la aplicación). Requiere WebView con perfiles; si no, se ignora y la aplicación funciona sin ellos.
- **Descargas `blob:` en las ventanas de aplicación:** misma técnica que las aplicaciones web de Optimo (`guionDescarga` + `EscritorDescarga`, a Descargas, por trozos), con el puente solo en el origen de la propia aplicación y token de un solo uso por descarga. En Android 9 o anterior pide el permiso de almacenamiento y hay que volver a pulsar descargar.
- **Al abrir: página de inicio o última página:** por aplicación, en su menú de la lista (General › Aplicaciones instaladas). La última solo se recuerda si está dentro del ámbito.
- **Reemplazar archivos** ahora recarga la ventana abierta al volver a ella (no hace falta cerrarla).
- **«Borrar todo» vacía también las aplicaciones** (cookies y almacenamiento de cada perfil), con interruptor en General › Aplicaciones instaladas › Datos (activado por defecto; entra en la copia de seguridad como `pwa_borrar_todo`).
- **Archivos .html guardados como aplicación:** en esa misma pantalla aparece «Archivos .html guardados» (los de Guardados › Aplicaciones) con «Instalar como aplicación propia». Los datos del navegador de esa aplicación web no se mueven: la instalada empieza con perfil vacío.
- **No hecho, a propósito:** iconos SVG (Android no los rasteriza sin librería; se usa letra o galería); el registro de aplicaciones no va en la copia de seguridad porque sus datos y archivos no irían con él (reinstalar es lo fiable); aligerar más MainActivity (archivos .html del dispositivo, marcadores de .html) queda para cuando haya que tocar esas secciones, para no refactorizar sin poder compilar.
- Kotlin sin compilar. **A probar:** un zip con service worker (¿registra y funciona sin conexión?), descarga blob desde una web instalada y desde una local, «última página» tras cerrar y abrir, reemplazar archivos con la ventana abierta, «Borrar todo» con apps instaladas y a instalar un .html guardado.

## 1.65.1

- Corrección de compilación en `VentanaApp.kt`: el controlador de service workers del perfil usa el cliente de la plataforma (`android.webkit.ServiceWorkerClient`), no la variante de androidx.

## 1.65.2

- **Aplicaciones locales por http:** una aplicación en un .zip que habla con un receptor/dispositivo `http://` (p. ej. un cliente SDR, una cámara de la red) se bloquea si su origen es https (contenido mixto, y muchas lo comprueban ellas mismas). Ahora cada aplicación local puede servirse por **http**: al instalarla («Dirección de la aplicación») o después en su menú (General › Aplicaciones instaladas › «Dirección: …»). Con http no hay contexto seguro (sin service workers, cámara ni micrófono); cambiar de dirección cambia el origen, así que lo que la aplicación guardó con la anterior no se ve.

## 1.66.0 — Guardar página como… y visor de PDFs/textos

- **Menú › Esta página › «Guardar página como…»** (en páginas http/https):
  - **Página completa (.html):** un solo archivo con imágenes, estilos y fuentes dentro (data:), listo para abrir sin conexión.
  - **Carpeta comprimida (.zip):** `index.html` + `recursos/` con imágenes, CSS y fuentes por separado (para páginas con muchos archivos).
  - **PDF:** el diálogo de impresión de Android (elige «Guardar como PDF»; usa el motor del sistema).
  - Interruptor «Quitar los scripts» (activado por defecto; ajuste `exportar_sin_scripts`): la copia no ejecuta el código de la web.
  - Cómo: `saveWebArchive` (MHTML) → se lee y se reescriben `src`, `href`, `srcset`, `poster`, `url()` y `@import` hacia los recursos guardados (`ExportarPagina.kt`). Lo que la página cargó al guardar es lo que queda; lo no cargado (imágenes perezosas no vistas, vídeo) sigue apuntando a la red. Máx. 60 MB de página y 45 MB en el .html único (si no cabe, usa el .zip). Va a Descargas y se anota en la lista (salvo en pestañas privadas).
- **PDFs y textos en una pestaña** (`VisorArchivos.kt`): cuando una web «descarga» un PDF o un archivo de texto (txt, csv, json, xml, md, log, código…), Optimo lo baja a la caché con las cookies de la pestaña y lo abre en una pestaña nueva.
  - PDF: lo dibuja `PdfRenderer` de Android, página a página y solo las que se ven (carga perezosa; JPEG a ≈2× el ancho de la página). Sin librerías: Optimo no engorda.
  - Texto: texto plano (UTF-8; si no, ISO-8859-1) con ajuste de línea y modo oscuro.
  - Botón «Descargar» en la barra de la pestaña para guardar el archivo en Descargas.
  - Ajuste: Descargas › «Abrir PDFs y textos en una pestaña» (activado por defecto; `visor_archivos`). Límites: PDF 80 MB, texto 5 MB; si el archivo no es de verdad PDF/texto, o es mayor, se descarga como siempre. No se usa en pestañas privadas ni con http no autorizado.
  - La dirección de la pestaña es falsa (`visor.optimo-visor.invalid`), no entra en el historial y el visor solo guarda los últimos 12 archivos mientras Optimo está abierto (al restaurar la pestaña tras cerrar Optimo, avisa de que hay que volver a abrirlo).
- **MainActivity:** solo 2 ganchos (la acción del menú y el aviso al DownloadListener); el resto en archivos nuevos.
- Kotlin sin compilar. **A probar:** guardar una página sencilla y otra con muchas imágenes en .html y .zip (¿se ven sin conexión?), el PDF por impresión, abrir un enlace a un PDF (¿pestaña con páginas? ¿Descargar?), un .txt/.csv/.json, un PDF con contraseña (debe avisar) y con el ajuste desactivado (¿descarga como antes?).

## 1.67.0 — Buscador del menú

- Campo «Buscar en el menú» bajo los accesos rápidos de la raíz del menú. Escribes y salen, mientras tecleas, las opciones y ajustes que coinciden (sin distinguir mayúsculas ni acentos; todas las palabras deben aparecer), con su ruta («Aspecto», «Privacidad y datos»…).
- Tocar un resultado abre esa pantalla o acción (o la página interna del menú, como Aplicaciones instaladas).
- Se busca por título y por palabras alternativas (p. ej. «incógnito» → Pestaña privada, «pwa» → Instalar como aplicación).
- Se puede ocultar en Aspecto › Menú › «Buscador del menú».
- Lógica en `BuscadorMenu.kt` (índice y puntuación); MenuLateral solo pinta el campo y los resultados.
- El índice es manual: al añadir ajustes nuevos hay que añadir su entrada en `BuscadorMenu.INDICE`.

## 1.67.1 — Corrección de compilación

- `BuscadorMenu.kt`: el ayudante `e(...)` que construye las entradas del buscador del menú nombraba sus dos últimos parámetros `a` y `p`, pero las entradas que abren una página interna lo llamaban con `pagina = …`, y el compilador no encontraba ese parámetro («Cannot find a parameter with this name: pagina»). Ahora se llaman `accion` y `pagina`. Sin cambios de comportamiento.

## 1.68.0 — Buscador universal

- Un solo buscador para todo: **pestañas abiertas y cerradas, marcadores y carpetas, historial, descargas, páginas guardadas, listas de enlaces, reglas (ocultar, CSS, dominios, permisos) y ajustes**. Los resultados salen agrupados por tipo (5 por grupo; «Ver los N…» abre el grupo entero).
- Cada resultado es accionable: tocarlo hace lo principal (ir a la pestaña, abrir, reabrir, abrir el archivo…) y «⋮» (o pulsación larga) muestra el resto: abrir aquí / en pestaña nueva / en privada, copiar, compartir, editar marcador, cerrar pestaña, editar reglas del sitio, abrir la página de origen…
- Filtros rápidos: escribe `@pestañas`, `@cerradas`, `@marcadores`, `@historial`, `@descargas`, `@guardadas`, `@listas`, `@reglas` o `@ajustes` (basta el principio: `@mar`), o toca las fichas de debajo del campo. Con el campo vacío salen tus pestañas abiertas y las cerradas recientes.
- Se abre desde: botón nuevo **«Buscador universal»** del catálogo de las barras (Aspecto › Barras, grupo Optimo; por defecto no está en ninguna), acceso rápido «Buscar todo» (Aspecto › Accesos rápidos del menú) y, en el campo del menú, la primera fila «Buscar «…» en pestañas, marcadores, historial…».
- Los ajustes se siguen buscando con el índice de `BuscadorMenu.kt`; el resto, directamente de los datos (nada se copia ni se indexa en disco).
- Código en `BuscadorUniversal.kt`; MainActivity solo implementa `AnfitrionBuscador` y abre el panel.
- Incluye la corrección 1.67.1 (parámetros con nombre en `BuscadorMenu.e`).

## 1.69.0 — Accesos de inicio editables y «Nueva pestaña» siempre al final

**Accesos de la pantalla de inicio**
- Aspecto › Pantalla de inicio › Accesos directos: «Origen de los accesos» (marcadores recientes, lista propia o los de siempre) y, ahora siempre visible, **«Mis accesos»**. Al elegir «lista propia» sin tener ninguna, se parte de los accesos que se ven en ese momento (no hay que escribirlos de cero) y se abre la lista.
- En «Mis accesos»: añadir un acceso (dirección y nombre), añadir la página actual y, al tocar un acceso, un menú para **editar el nombre, editar la dirección, subir/bajar/mover al principio o al final, abrir en pestaña nueva y quitarlo**. Tras cada cambio el menú se vuelve a mostrar, para mover varias veces seguidas.
- **En la propia pantalla de inicio: mantener pulsado un acceso** abre ese mismo menú. Si los accesos venían de los marcadores, antes se pregunta y se copian a una lista propia; **los marcadores nunca se modifican**.
- Se usa pulsación larga y no doble pulsación: con doble pulsación, el primer toque ya abriría la web (es un enlace), y retrasar todos los toques para esperar el segundo haría el inicio más lento.
- Código nuevo en `AccesosInicio.kt` (lista efectiva y editor); MainActivity solo añade un gancho en el menú contextual y usa `AccesosInicio.efectivos`.

**Gestor de pestañas**
- Una pestaña que muestra la pantalla de inicio se llama ahora «Inicio» (con ⌂), y deja de dibujarse como tarjeta «+ Nueva pestaña»: antes, varias pestañas de inicio parecían entradas repetidas de «nueva pestaña».
- **«Nueva pestaña» es ahora una entrada fija y siempre la última**, en la cuadrícula (tarjeta con «+») y en las listas (fila «＋ Nueva pestaña»), también con la lista vacía o filtrada. Se oculta mientras se eligen pestañas.

## 1.69.1 — Una sola pantalla de inicio

- Solo puede haber **una** pestaña con la pantalla de inicio (y otra aparte para el modo privado). «Nueva pestaña» (menú, gestor, accesos rápidos y barras) y el botón de barra «Pantalla de inicio» **van a esa pestaña si ya existe o la abren en una pestaña nueva si no**; nunca se carga el inicio encima de la pestaña activa (antes la dejaba sin su página) ni se crean copias.
- Al restaurar una sesión de versiones anteriores con varios inicios repetidos, se conserva solo uno (el activo si lo es).
- Siguen abriendo una pestaña vacía normal: enlaces externos, cerrar la última pestaña y el arranque sin sesión.

## 1.69.2 — «Nueva pestaña» siempre presente y siempre la última

- La pantalla de inicio es ahora una entrada **permanente** de la lista de pestañas: si falta se crea (vacía, sin cargar nada hasta abrirla) y siempre se coloca **la última**, aunque se abran, cierren o muevan otras pestañas.
- En el gestor aparece como «Nueva pestaña» (tarjeta «+» en miniaturas, fila en lista), **sin ✕**, sin depender de filtros ni de la búsqueda y sin contarse en «Pestañas · N». Tocarla va a la pantalla de inicio; al abrir un sitio desde ella, esa pestaña pasa a ser del sitio y aparece una «Nueva pestaña» nueva al final.
- «Cerrar todas» deja la entrada «Nueva pestaña». Las pestañas privadas no tienen entrada fija: la de inicio privada se crea al pulsar «Privada».
- Sustituye a la fila extra «＋ Nueva pestaña» de la 1.69.0 (ahora es la propia pestaña de inicio).

## 1.69.3 — El altavoz sale en más páginas con sonido

- **Causa:** el altavoz de la barra solo salía en páginas como YouTube porque la detección de sonido solo miraba los `<video>` y `<audio>` que están en el documento principal. No veía los medios que no se añaden a la página (`new Audio().play()`), los de reproductores dentro de iframes, los de Shadow DOM ni el sonido de Web Audio (juegos, reproductores propios).
- **Detector nuevo** (`assets/audio/detectar.js`, instalado por `Silenciador` al empezar cada documento y cada iframe): registra los elementos que se ponen a reproducir, mide la señal que llega al altavoz en Web Audio y hace que los iframes avisen a la página principal mientras suena algo. Deja `window.__optimoSuena()`, que usan el altavoz de la barra, el gestor de pestañas, «audio al cambiar de pestaña» y la suspensión de pestañas. Si el WebView no admite scripts de inicio, se inyecta al empezar cada página.
- **Sondeo cada 4 s** de la página actual mientras la app está en primer plano: el altavoz también sale cuando el sonido empieza tarde (búfer, anuncio previo) y el sistema no avisa de ningún cambio.
- Silenciar una pestaña sigue funcionando igual: una pestaña silenciada no cuenta como sonando.
- Probado con un navegador simulado (`node pruebas/audio/detectar.test.js`): silencio, vídeo en la página, vídeo en silencio, `new Audio()` fuera de la página, Web Audio con señal y sin ella, aviso desde un iframe y pestaña silenciada.
- El Kotlin, sin compilar ni probar en el móvil. Por probar en páginas con sonido que no sean YouTube: un reproductor de música web, un vídeo incrustado (Vimeo, Dailymotion…), un juego con sonido y una página que reproduce con `new Audio()`.

## 1.69.4 — Vista previa de las barras fija arriba

- En Aspecto › Barras, la **vista previa de la barra se queda fija en la parte de arriba** del panel mientras se hace scroll por los botones, anchos y filas: los cambios se ven al instante aunque se esté muy abajo.
- Mecanismo nuevo y reutilizable en `Hoja`: `fijar(vista)` deja una vista fuera del scroll (la quita `limpiar()`, así cada página decide si la usa); al plegar la hoja inferior también se pliega. En la hoja inferior se descuenta su alto del máximo del scroll.

## 1.70.0 — Guardar un enlace en el dispositivo

- Pulsación larga sobre un enlace › **«Guardar en el dispositivo»** (junto a Abrir, Copiar y Compartir): descarga lo que hay detrás del enlace sin abrirlo, como ya se hacía con las imágenes. Respeta «Confirmar antes de descargar» (se puede cambiar el nombre), «Solo con Wi-Fi» y la lista de Descargas (salvo en privada).
- Los enlaces de archivos de **GitHub** (`github.com/usuario/repo/blob/rama/ruta`, que apuntan a una página que muestra el archivo) se guardan desde su dirección **raw**, así se obtiene el archivo y no la página (p. ej. `es_50k.txt`).
- Va por la descarga normal, así que no pasa por el visor de PDF/texto: se guarda siempre.
- Código en `EnlacesArchivo.kt`; en MainActivity solo se añade la entrada del menú.

## 1.70.1 — Endurecimiento tras la auditoría de seguridad

1. **Sin `X-Requested-With`:** el WebView mandaba a todas las webs la cabecera con el nombre del paquete (`com.optimo.navegador`), que delata la app y sirve para fingerprinting. Se quita en las pestañas y en las aplicaciones instaladas (`MotorWeb.sinCabeceraApp`; solo en WebView que lo admite).
2. **Red local protegida** (Menú › General › «Proteger tu red local», activado por defecto): una página de internet ya no puede pedir nada, desde dentro de la página (imágenes, fetch, iframes…), a direcciones privadas (192.168.x.x, 10.x, 172.16-31.x, 169.254.x.x, localhost, .local, 0.0.0.0, IPv6 locales) — así un sitio no puede tocar tu router, NAS o servicios locales. Navegar tú a esas direcciones sigue funcionando; una página que ya es local puede usar la red local; las aplicaciones instaladas no se ven afectadas (por ejemplo el receptor SDR). Límite: no detecta nombres de dominio públicos que apunten a una IP privada (DNS rebinding).
3. **Archivos de otras apps:** sin cambios de flujo (se abren como antes, con los ajustes de Menú › General › Archivos .html). Solo se rechazan, sin preguntar, las rutas `file://` que apuntan a los datos privados de Optimo. (La confirmación añadida en 1.70.1 se retiró en 1.70.2.)
4. **Apps locales:** la comprobación de ruta en `PaquetesLocales.servir` ahora exige el separador (antes una carpeta de nombre parecido habría pasado).
5. **Motor web (WebView):** nueva fila en Menú › General, antes de «Acerca de», con la versión del WebView y cuándo se actualizó por última vez; si lleva más de 60 días sin actualizarse se marca con «Actualizar». Al tocarla: buscar actualización en la tienda (o ficha de la app en el sistema).

## 1.70.2 — Se retira la confirmación al abrir .html de otras apps

- Revertido el diálogo de 1.70.1 («Otra aplicación quiere abrir…», «sin conexión a internet»): abrir un .html desde el gestor de archivos vuelve al comportamiento de siempre, con sus ajustes y su pregunta completa. Se conserva solo el rechazo silencioso de rutas `file://` hacia los datos privados de Optimo.

## 1.70.3 — Abrir .html de otras apps: como antes de la auditoría

- Abrir un .html desde el gestor de archivos u otra app vuelve exactamente al comportamiento anterior a la auditoría.
- Opcional: Protección › «Rechazar archivos con rutas privadas» (**desactivado por defecto**): si se activa, se rechazan los `file://` que apunten a los datos privados de Optimo (ajustes, sesión, bases de datos).

## 1.70.4 — Más endurecimiento (sin cambiar el funcionamiento)

- **Una web no puede llevarte sola a tu red local:** si una página de internet intenta navegar a un equipo local (192.168.x.x, 10.x, localhost, .lan…) con un script o con una redirección del servidor, se bloquea con aviso. Tocar tú un enlace o escribir la dirección sigue funcionando. Va con «Proteger tu red local» (Menú › General).
- **`data:` y `javascript:` como página principal solo con toque tuyo:** una web ya no puede redirigirte sola a un `data:text/html` falso. Los enlaces/bookmarklets que tocas siguen funcionando; páginas guardadas sin conexión y apps locales no se ven afectadas.
- **Detección de red local ampliada:** ahora también `.lan`, `.internal`, `home.arpa`, `0.x.x.x`, 100.64/10 (Tailscale/CGNAT), IPv6 locales completos y direcciones IPv4 escritas dentro de IPv6. Esto afecta también al «http» automático al teclear esas direcciones y al anclaje de certificados.
- **Historial sin credenciales:** `https://usuario:clave@sitio` se guarda como `https://sitio`.
- **Errores:** `ERR_ABORTED` se detecta por código de error (-3), no solo por texto.
- **Avisos de certificado:** si ya hay un aviso abierto en la pestaña, los errores que lleguen mientras tanto se cancelan en vez de apilar avisos.
- Nuevo `AnfitrionWeb.avisar` (mensaje breve).

## 1.70.5

- Corrige el error de compilación de 1.70.4 (`DialogoHoja` no tiene listener de cierre; el control de «un aviso a la vez» se libera en cada botón y al cancelar).

## 1.70.6

- Corrige el bucle de recarga en webs con certificado inválido: el favicon de la página de error volvía a provocar la carga de la página de error. Ahora, mostrando ya la página de error, los fallos de certificado de recursos sueltos solo se cancelan.
- Quitada la comprobación errorCode == -3 (no corresponde a ERR_ABORTED en Android); se mantiene la comprobación por texto.

## 1.70.7

- **Abrir .zip con Optimo:** Optimo aparece en «Abrir con» para archivos .zip (gestor de archivos, descargas…) y abre la hoja de «Instalar aplicación», igual que «Instalar desde un archivo» en Menú › Aplicaciones instaladas. Nada se instala sin pulsar Instalar. Un zip sin index.html da el aviso habitual.

## 1.70.8 — Tras la auditoría externa de 1.70.7

- **Permisos de cámara, micrófono y ubicación en aplicaciones:** ahora exigen el mismo origen exacto (esquema, host y puerto; «www» sigue equivaliendo). La navegación dentro de la aplicación no cambia.
- **Manifiestos e iconos de aplicaciones web:** no se piden direcciones de la red local si la página que los declara es de internet (también en cada redirección). Páginas de tu red local siguen funcionando.
- **Carátulas multimedia:** igual; las redirecciones se comprueban una a una. Un servidor multimedia de casa sigue mostrando su carátula.
- **YouTube:** `youtube-nocookie.com` se reconoce solo como dominio exacto o subdominio.
- **Almacenamiento cifrado:** si falla el renombrado del archivo temporal, ya no se sobrescribe el original a medias (reemplazo atómico, o se conserva lo anterior).
- Sin cambios a propósito: cookies de terceros de las apps, CORS de las apps locales, HTTP en claro, listas con redirecciones (ver PENDIENTES).

## 1.70.9 — Segunda auditoría

- **PWA, manifiestos e iconos:** el host de origen deja de ser una variable global compartida (condición de carrera entre análisis simultáneos) y se pasa como argumento a cada descarga.
- **Permisos de cámara, micrófono y ubicación en aplicaciones:** solo para la página que se está viendo, con origen exacto (sin equivalencia «www») y dentro del ámbito; un iframe de otro origen no recibe permisos. La navegación no cambia.
