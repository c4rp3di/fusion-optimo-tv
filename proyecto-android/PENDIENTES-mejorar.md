# Pendientes de mejorar — Optimo y Optimo Play

Estado a **1.99.2**. Aquí está lo que **falta por hacer o mejorar** (funciones, limpieza de código, rendimiento) y lo que se decidió **no hacer**. Las pruebas por hacer en el móvil están en `PENDIENTES-probar.md`.

## 1. Pendiente
### Optimo Play (el código de Play no está en este zip: sin verificar)
- Cerrar el servicio tras ~10 min en pausa o terminado; pausar el torrent a los 1–2 min en pausa y limitar la subida durante el streaming.
- `FLAG_KEEP_SCREEN_ON` solo con pista de vídeo y reproduciendo; Wi-Fi `WIFI_MODE_FULL` en vez de `FULL_HIGH_PERF`; refresco de la interfaz de 400 ms a 1 s con los controles ocultos.
- Enviar varios enlaces (rastreador) a Optimo Play.
- Prioridad del renderer (Optimo): hoy se mantiene mientras «Seguir sonando» esté activo, haya audio o no. Medir antes de tocarla.

### MainActivity (4.018 líneas) y calidad del código
- **Arranque y pausa en el hilo principal.** `onPause` captura la miniatura, cifra la sesión con el Keystore y guarda marcadores e historial de forma síncrona; `onCreate` hace ~20 inicializaciones y lee archivos; `aplicarRetencion()` se llama en `onCreate` y otra vez en `onStart`. Medir y mover lo que se pueda a un hilo (guardar solo si cambió).
- **Siguientes extracciones, una por versión:** seguridad SSL y http (~90 líneas), guardar/restaurar la sesión de pestañas (~100), audio y carátula (~340, líneas 382–724: el bloque con menos acoplamiento que queda). Después, trozos de `construirUi` (229), `aplicarVisibilidadWeb` (113) y `abrirCentro` (108).
- Quedan 16 `nuevoDialogo()` y 1 `ListView` en `MainActivity` por pasar a `Dialogos`/hojas propias. `nuevoDialogoNativo` se queda mientras lo usen las herramientas de desarrollo (decisión tomada).
- Estado de pantalla completa y de permisos pendientes (`vistaCompleta`, `callbackCompleta`, `pantallaCompleta`) a un objeto propio.
- Almacenamiento de pausas y técnicas por sitio sigue en `Ajustes`; moverlo a `ProteccionSitio.kt`. `ControlLocales.kt` mezcla archivos del dispositivo y marcadores locales: separarlos si crece.
- **API obsoleta:** `onBackPressed` y `startActivityForResult` (2 sitios). Con `targetSdk` 36 (Android 16) `onBackPressed` deja de llamarse y se rompería el «atrás» de la app; hoy, con 34, no. **Release sin R8** (`minifyEnabled false`): reduciría el APK. No hace falta `keep` por `@JavascriptInterface` (la app no usa `addJavascriptInterface`, a propósito: ninguna página puede llamar a la app; solo `addWebMessageListener` acotado a `*.optimo-local.invalid`) y no hay reflexión en el código; aun así, probar un release con R8 en el móvil antes de darlo por bueno.

### Scripts por sitio
- El toque automático solo toca elementos visibles y no tapados por otra capa (si algo los cubre, el toque caería en la capa); por texto (que contenga, sin mayúsculas) o por selector; no toca en la pestaña de inicio. Sondea una vez por segundo con la app en primer plano.
- Gestor completo desde 1.87.0: varios scripts por sitio, cabeceras, `@require` guardado, comandos de menú, actualización a mano con diferencias y `GM_xmlhttpRequest` solo a dominios de `@connect` (sin red local, sin cookies). Desde 1.88.0 también `GM_openInTab`, `GM_notification`, `GM_setClipboard`, `GM_download` y `@resource` (texto). Fuera: `GM_addValueChangeListener` y las imágenes binarias en `@resource`.
- Solo corre en la ventana principal (no en iframes) y no entra en las aplicaciones instaladas/locales.

### Lectura y voz
- **Voz con la pantalla apagada** y controles en la notificación: necesita un servicio propio. `ServicioSegundoPlano` está atado al audio de la página (sondea metadatos, pausa sus medios, se cierra a los ~60 s). Hasta entonces Android puede cortar la voz al dormir la app.
- Sin foco de audio: si suena un vídeo a la vez, se solapan (`AudioFocus` con «ducking»).
- El canal de la vista de lectura es la consola de la página: si una web sustituye `console.log`, deja de funcionar. Más robusto: `WebMessageListener`. Además esos mensajes quedan en la consola de las herramientas de desarrollo (filtrarlos en `agente.js`).
- En una lista anidada, el texto que va *después* de una sublista dentro del mismo `li` se lee antes que ella. Si algún motor da posiciones de palabra desfasadas, ajustarlas por motor.
- Ideas: lectura sin extraer a partir de `og:` cuando falla la heurística; ancho de escritorio (980 / 1024 / 1280); que el WebView anuncie «no móvil» también en `Sec-CH-UA-Mobile` (`WebSettingsCompat.setUserAgentMetadata`, androidx.webkit ≥ 1.9; hoy solo cambia el agente de usuario).

### Protección y privacidad
- **`BarraConfig` (`f_sup`/`f_inf`) y los ajustes de estadísticas no entran en la copia de seguridad** (la copia es una lista de claves en `Almacen.tiposCopia`; comprobado).
- Código de bloqueo y datos aún en `MainActivity` (pausa, muros, bloquear sitio, borrados, retención): moverlo a `Proteccion`/`LimpiezaDatos`/`Muros` detrás de `AnfitrionProteccion`.
- Centro de privacidad: datos por sitio con tamaño de almacenamiento (localStorage, IndexedDB) y búsqueda por nombre; permisos por origen y no solo por sitio; estadísticas separando anuncios de rastreadores y contador por página; registro de lo bloqueado por página y exportar estadísticas.
- «Ocultar en todos los sitios» (selector global; hoy las reglas son por sitio); marcar en la página la capa elegida antes de ocultarla; «Ver sin protección» por pestaña y no por sitio.
- Las técnicas de bloqueo por sitio solo se ven en el Centro de privacidad (no en el panel global ni en «Reglas de este sitio»). Las pausas con caducidad no se reanudan con la app cerrada (se comprueban al abrirla).
- Certificados: mostrar la cadena completa y la huella de la clave pública (SPKI), que sobrevive a renovaciones.
- **Descargas `blob:` en todas las webs (1.78.1):** el script `GUION_WEB` engancha `URL.createObjectURL`, `revokeObjectURL` y `a.click()` al inicio de **todos** los documentos y marcos de las pestañas normales, y el puente `optimoDescarga` está abierto a cualquier origen (lo protegen la confirmación y un token de un solo uso que solo conoce el marco que anunció la descarga). Si una web detecta la función modificada o se rompe, valorar un interruptor en Ajustes o excluir sitios; la alternativa más acotada era activarlo por sitio al fallar (descartada a favor de la confirmación). Los blobs recordados cuentan memoria hasta 128 MB por blob (máx. 4).
- Detección de sonido: no ve WebRTC puro ni `AudioWorklet` sin `connect` al destino; posible falso positivo con ruido casi inaudible (umbral 3/128).

### Rastreador y enlaces
- Opcionales: paginación inteligente y duplicados por nombre y tamaño. Reglas de ocultación en el rastreo (necesitaría Jsoup o un evaluador de selectores propio; en un WebView oculto saldría gratis). Fase 3: sitios con JavaScript con WebView oculto. Rastreo en segundo plano con servicio.
- Feeds de `<link rel="alternate">` del `<head>`; sitemaps de otro dominio sin «Seguir a otros sitios»; «Otros archivos» no mira el tipo MIME; tamaño por HEAD solo a mano y sin cookies/referer; con orden por tamaño los grupos no se ordenan por tamaño total.
- «+N nuevos» no se guarda en las tarjetas de «Listas de enlaces»; no hay «Descargar» de varios enlaces marcados; solo un rastreo pendiente a la vez, y al continuar los contadores empiezan de cero. Los perfiles de filtro no entran en la copia (van cifrados con la clave del dispositivo).
- Miniaturas de imágenes: se cargan por lotes de 30 y sin cookies. «Ver ahora» no se actualiza solo.

### Descargas, vídeo y archivos
- Guardar vídeo: HLS cifrado AES-128 (`javax.crypto`), `#EXT-X-BYTERANGE` (hoy da error), pista de audio por idioma, subtítulos, reanudar una descarga interrumpida; con varios periodos en un `.mpd` solo baja el más largo; solo una descarga por trozos a la vez.
- Descargas: pausar/reanudar (exigiría descargador propio), renombrar y mostrar la carpeta exacta, 
- Visor de PDF: zoom con nitidez, buscar texto, imprimir/compartir; abrir `.docx`/`.odt`; guardar página capturando el DOM completo.
- Aplicaciones web: registro de apps en la copia (descartado de momento, ver bloque 3); `window.opener` para inicios de sesión con ventana emergente; modo oscuro y ajustes de sitio propios dentro de la ventana; excluir sus orígenes de «Borrar cookies y datos de sitios»; límite de 20 MB configurable.
- Marcadores: arrastrar para reordenar, exportar/importar una carpeta, enlaces rotos o duplicados, favicon real; guardar el `.html` local en la copia de marcadores y que ☆ salga marcada al reabrir.
- Gestor de pestañas: el arrastre solo va en «Sin agrupar», orden «Apertura», sin filtro y fuera de la cuadrícula (sin autodesplazamiento); las privadas no se pueden agrupar; «Cerrar pestañas de inicio sobrantes».

### Herramientas de desarrollo y auditoría
- Opción B: conectar al protocolo real de Chrome (CDP) por el socket local del WebView; primero comprobar si Android deja a la app conectarse a su propio socket. Hojas CSS de otro dominio (CORS) descargadas desde la app.
- Auditoría v3: auditar al terminar de cargar con aviso; historial por sitio; «auditar sin bloqueo»; peso de terceros sin `Timing-Allow-Origin`; hallazgos de `Cache-Control` y `font-display`.
- Buscadores del menú y universal: abren el panel pero no resaltan la fila; índice manual (`BuscadorMenu.INDICE`); recorren las listas en cada pulsación (valdría un tope con decenas de miles de entradas); no buscan dentro del contenido de páginas guardadas.

## 2. Decidido no hacer (con motivo)
- **Reproducir YouTube dentro de Play:** flujos firmados y cambiantes, contra sus condiciones de uso. **Sondeo de longitud de medios minúsculos:** una petición extra por recurso.
- **Rastreador:** sin dependencias (sin Jsoup), segundo hilo descartado, solo con la app abierta, mismo dominio por defecto; Mega: se recogen enlaces, no su contenido (va cifrado). DNS rebinding cerrado en 1.85.10 con `ClienteSeguro` (por probar en el móvil, ver el bloque 1); sin cubrir `Listas.kt` y `VisorArchivos.kt`, que nunca pasaron por `RedSegura`, ni lo que cargan las páginas en el WebView.
- **Herramientas de desarrollo** con diálogos nativos: se quedan como están.
- **Auditoría externa 1.70.7:** no se aplica lo de cookies de terceros de PWA (muchas apps lo necesitan; valorar interruptor por app), CORS abierto de apps locales (id aleatorio inadivinable), listas con redirecciones (URL elegida por el usuario), ejecutores de BlobApp (una hebra por ventana) ni quitar el cleartext global (deliberado).
- **Aplicaciones locales:** iconos SVG (Android no los rasteriza sin librería) y registro de aplicaciones en la copia (sus datos viven en el WebView del móvil).
- **Sitios bloqueados:** sin excepciones para sitios de Internet y sin página «Sitio bloqueado por ti» (a propósito). «Guardar en el dispositivo» sale en todos los enlaces http(s) y solo se convierte a «raw» el de GitHub.
- **Anfitriones:** no se unifican los métodos repetidos en 3 anfitriones (`pestana`, `cerradas`, `activar`, `reglasDe`, `nuevoDialogo`, `abrirCentro`): ahorran poco y añaden interfaces.
- **Límites de la auditoría que no se arreglan desde Optimo:** fingerprinting, WebRTC con VPN, datos locales en texto plano y firma del APK (clave de Fusion). El aviso del WebView mide días desde la última actualización instalada, no si hay una versión nueva.
