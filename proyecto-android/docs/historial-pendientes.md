# Pendientes de Optimo y Optimo Play

Estado (1.9.2, 1.10.0, 1.11.0, 1.11.7 y 1.16.0 aplican: oferta en YouTube y Wi-Fi/cierre en pausa del servicio): Optimo 1.7.2 y Optimo Play 0.2.1 entregados. Revisado contra 1.12.7: lo marcado HECHO está aplicado; el resto sigue pendiente.

## 1. Oferta de «Reproducir en Optimo Play» (Optimo) — HECHO (verificado en 1.12.2)
`ReproductorExterno.esDetectable` ya descarta youtube.com, youtu.be, youtube-nocookie.com y googlevideo.com y las rutas de interfaz `/s/...`, y un manifiesto `.m3u8`/`.mpd`
manda sobre un `.mp3`/`.mp4` suelto (`MainActivity`, shouldInterceptRequest). Sin hacer, a propósito: sondeo de longitud de medios minúsculos (exigiría una petición extra por recurso).
Reproducir YouTube dentro de Play: descartado (flujos firmados, cambiantes y contra sus condiciones de uso).

## 2. Eficiencia y batería (revisión estática, sin medir)
### Optimo Play (prioridad alta)
1. Cerrar el servicio tras ~10 min en pausa o terminado.
2. Pausar el torrent a los 1–2 min de pausa y limitar la subida durante el streaming (hoy sigue descargando y subiendo hasta cerrar).
3. `FLAG_KEEP_SCREEN_ON` solo con pista de vídeo y reproduciendo (hoy también con solo audio).
4. Wi-Fi: `WIFI_MODE_FULL` en vez de `FULL_HIGH_PERF` (obsoleto).
5. Refresco de la interfaz de 400 ms a 1 s con los controles ocultos.
### Optimo
1. Wi-Fi `WIFI_MODE_FULL` — HECHO (`ServicioSegundoPlano.tomarBloqueos`).
2. Soltar CPU/Wi-Fi tras una pausa — HECHO en 1.12.5: el servicio se cierra a los ~60 s en pausa (`MAX_CICLOS_EN_PAUSA` = 15 × 4 s).
3. Scripts de vigilancia de anuncios — HECHO: `skip_yt.js` (2 s en segundo plano) y `skip_generico.js` (2 s, y 4 s tras un rato sin anuncios).
4. Prioridad del renderer — parcial: `aplicarFondo` la mantiene mientras «Seguir sonando» esté activado, haya o no audio en ese momento. Medir antes de tocarla.
### Medir
`adb shell dumpsys batterystats` y la pantalla de batería; 30 min con pantalla apagada en cada app.

## 3. Con el logcat por wifi (cuando se pueda)
Solo si el segundo plano de YouTube vuelve a fallar en algún dispositivo: `adb logcat | grep -i -E "chromium|optimo|AudioManager"`.

## 4. Herramientas de desarrollo (Optimo 1.8.0)
Estado: implementadas y fusionadas con 1.7.5; el JS se probó en Chromium con Playwright, **el Kotlin no se ha compilado ni probado en dispositivo**.
- Compilar en Fusion y corregir lo que salga; probar en el móvil: consola, «🎯 Elegir», edición de atributos, Red (fetch/XHR) y Almacén.
- Experimento opcional («opción B»): conectar la app al protocolo real de Chrome (CDP) por el socket local del WebView para tener red con cuerpos
  de todo tipo, estilos exactos, puntos de ruptura y consola nativa. Primero hay que comprobar en el móvil si Android deja a la app conectarse
  a su propio socket de depuración; iría como ajuste desactivado por defecto.
- Hojas CSS de otro dominio (CORS): se podrían descargar desde la app para leer sus reglas en la pestaña Estilos.

## 5. Rastreador de enlaces («scrapper»)
Idea: buscar en una página o sitio enlaces de cierto tipo (magnet, Mega, `.torrent`, por extensión de archivo o expresión propia), con rastreo recursivo y profundidad configurable.
Punto de anclaje ya hecho en 1.12.8: `ProcesadorPagina` / `PaginasGuardadas.procesadores` (páginas que el usuario guarda a propósito; hilo de fondo).

### Fase 1 — extraer y listar — HECHO en 1.13.0 (pendiente de probar en el móvil)
- Quedan fuera de la 1.13.0: selección múltiple, búsqueda por texto dentro de la lista, enviar varios a Optimo Play, enlaces de páginas guardadas sin abrirlas.
- Fuente: la página abierta o una página guardada. Script en el WebView: `a[href]` + búsqueda por expresión regular en el texto (los enlaces de Mega suelen venir escritos como texto).
- Tipos (con filtros y contador por tipo): magnet, Mega, `.torrent`, listas `.m3u/.m3u8`, vídeo, audio, archivos comprimidos, PDF… más lista de extensiones o expresión propia. Reutilizar `ReproductorExterno.esMedio/esMagnet/esMega`.
- Lista: cada fila con dos líneas, **nombre** arriba y debajo «tipo · dominio · tamaño si lo hay» (el enlace recortado, se copia completo; origen de la página cuando haya rastreo). Búsqueda por texto, selección múltiple, copiar, compartir, exportar a archivo (selector del sistema), enviar magnets/Mega a Optimo Play.
- De dónde sale el nombre (se indica de cuál): magnets → `dn=` (y `xl=` para el tamaño); archivos con extensión → final de la URL decodificado; **Mega → el enlace no trae nombre** (el contenido va cifrado y no se puede consultar sin su SDK): texto del enlace, título cercano, fila o título de la página, marcado como «nombre sacado de la página»; otros → texto del enlace, `title`, `aria-label` o título de la página. Texto cercano limitado a pocas palabras.
- Deduplicar (magnets por infohash, URL normalizada).

### Fase 2 — rastreo recursivo — HECHO en 1.14.0 (pendiente de probar en el móvil)
- Decidido: sin dependencias (sin Jsoup) y sin reglas de ocultación de elementos en el rastreo HTTP; profundidad editable sin tope fijo, frenada por topes de páginas/tiempo; dominios bloqueados excluidos.
- Componente nuevo («rastreador»): cola, deduplicación de URL, profundidad 1–3, tope de páginas y de tiempo, pausa entre peticiones (concurrencia baja), cancelación; por defecto solo el mismo dominio; `robots.txt` opcional.
- Descarga directa por HTTP + análisis del HTML (ligera; comparte las cookies del navegador). Falla en sitios con JavaScript o Cloudflare/captcha.

### Mejora a considerar — reglas de ocultación en el rastreo
- Excluir también los enlaces que están dentro de elementos que las reglas de ocultación del usuario esconderían. Exige evaluar selectores CSS sobre el HTML: en HTTP necesitaría una librería (Jsoup, ~400 KB) o un evaluador propio de selectores simples; en la fase 3 (WebView oculto) saldría gratis.

### Fase 3 — sitios con JavaScript
- WebView oculto como alternativa (más memoria y batería), seguir dominios externos y opciones avanzadas.

### Límites conocidos
- Mega: se recogen los enlaces, no su contenido. Enlaces acortados o con anuncios: resolverlos exige seguir redirecciones y a veces captchas, sin garantías.
- Rastreo largo = batería y datos; con la pantalla apagada haría falta un servicio en primer plano (decisión pendiente: de momento solo con la app abierta).

### Decisiones pendientes
- Decididas: solo con la app abierta; mismo dominio por defecto y configurable; resultados primero a la vista y copiables, con opción de guardar lista.

## 6. Óptimo Inspector (auditoría de páginas) — v1 y v2 HECHAS en 1.15.0 (Kotlin sin compilar)
Pestaña «Auditoría» del panel de DevTools; ver README 1.15.0. Pendiente:
- **Compilar y probar en el móvil**: la pestaña, «Ver en Elementos» (salta a Elementos y abre el camino hasta el nodo), «Ocultar siempre», «Bloquear dominio» y «Modo lectura». Comprobar que `long-animation-frame` existe en el WebView del dispositivo (si no, solo hay TBT total).
- Contrastar las cifras con Lighthouse/PageSpeed en una misma página (los umbrales son los de Google, pero la medición es real, no simulada).
- Idea (v3): auditar automáticamente al terminar de cargar (opcional) con aviso si hay algo grave; historial por sitio para comparar antes/después de bloquear un dominio; «auditar sin bloqueo» en una carga (hoy lo bloqueado no entra en los tiempos).
- Idea: peso de terceros sin `Timing-Allow-Origin` (hoy desconocido) midiéndolo desde `shouldInterceptRequest`, solo si compensa la petición extra.
- Idea: hallazgos de caché (`Cache-Control`) y de fuentes (`font-display`), que hoy no se miden.

## Apuntado en 1.17.0 (no hecho)

- **Técnicas de bloqueo por sitio:** poder apagar solo algunas técnicas (scripts sustitutos, vídeo vacío de VAST, «de juguete», rutas, ocultar huecos, saltar anuncios) en un sitio concreto, sin pausar todo el bloqueo. Hoy se eligen en Ajustes y valen para todas las webs. Requiere pasar el sitio de la página a varios puntos del motor (`MotorAnuncios.interceptar`, los scripts de página con guarda como la de la pausa) y una pantalla «Técnicas en este sitio». Las excepciones por dominio (1.17.0) cubren el caso de dejar pasar un dominio concreto.

## Apuntado en 1.18.0 (por comprobar en el móvil)

- **Compilar y probar:** certificados (`Certificados.kt`) y retención/borrado por rango del historial.
- **Probar con un router o NAS de la red local con certificado autofirmado:** aviso con huella, «Solo esta sesión», «Recordar», candado ⚠, panel del certificado, revocar desde Ajustes y comprobar que **vuelve a preguntar** (depende de `clearSslPreferences()`).
- **Comprobar en un móvil con Android 8-9** que la huella se obtiene (usa la clave interna `x509-certificate` del `Bundle` de `SslCertificate.saveState`). Si falla, ahí no se podrá autorizar ningún certificado.
- **Comprobar** que `WebView.getCertificate()` devuelve datos en tu WebView y no está marcado como obsoleto en las versiones recientes de Android.
- **Idea:** mostrar la cadena completa de certificados (hoy solo el del servidor) y la huella de la clave pública (SPKI), que sobrevive a renovaciones del certificado en un mismo equipo.
- **Idea (no hecho a propósito):** excepciones para sitios de Internet. Hoy siguen bloqueados sin opción de saltarlos.

## Apuntado en 1.19.0

- **Probar:** bloquear desde el candado una emergente de anuncios, una página normal con historial y la única pestaña abierta; desbloquear desde el candado y desde «Mis dominios bloqueados».
- **Idea (no hecho a propósito):** página «Sitio bloqueado por ti · Desbloquear» al abrir a propósito un dominio bloqueado.

## Apuntado en 1.20.0

- **Probar:** cada ajuste por sitio en una web real (emergentes en los tres modos con un sitio de anuncios, cookies de terceros con un inicio de sesión que las necesite, imágenes, suspensión) y «Ajustes por sitio» (ver, restablecer).
- **Comprobar** que `setAcceptThirdPartyCookies` por navegación se respeta al saltar de un sitio a otro dentro de la misma pestaña.
- **Idea (no hecho):** audio al cambiar de pestaña por sitio, y mostrar en «Ajustes por sitio» también las reglas y los permisos.

## Apuntado en 1.21.0

- **Probar:** «Al abrir Optimo» en los dos modos con varias pestañas abiertas; abrir un enlace desde otra app con «pantalla de inicio» (no debe quedar una pestaña de inicio de más) y con el guardado de pestañas apagado.

## Apuntado en 1.22.0

- **Probar:** abrir un `.html` desde el gestor de archivos y desde Descargas, con y sin `<script`; un archivo de más de 20 MB; un archivo que no sea HTML; con la app ya abierta y cerrada.
- **Probar** que Optimo aparece en «Abrir con» en tu gestor de archivos (algunos envían `application/octet-stream` y no lo ofrecerían).
- **Idea:** abrir `.mhtml`/`.mht`, PDF y archivos con su carpeta de recursos (necesitaría que el usuario elija la carpeta).

## Apuntado en 1.23.0

- **Probar:** ☆ en un `.html` local y abrirlo desde marcadores y desde la pantalla de inicio; quitar la ☆ y volver a ponerla; marcador con y sin JavaScript; borrar el marcador desde el gestor (comprobar que se libera el archivo); cerrar y reabrir Optimo.
- **Idea:** guardar el archivo dentro de la copia de seguridad de marcadores, y permitir cambiar el permiso de JavaScript de un marcador ya guardado.

## Apuntado en 1.24.0 (aplicación web local)

- **Probar:** abrir `Fusion-25-compila.html` como aplicación web, crear un proyecto, cerrar y reabrir (debe seguir ahí), abrir otra versión con el mismo espacio (debe ver los mismos proyectos), guardar con ☆ y abrir desde marcadores y desde la pantalla de inicio.
- **Probar descargas blob:** exportar un ZIP desde el editor (nombre correcto en Descargas, tamaño correcto, uno grande ≥ 100 MB), y dos descargas seguidas. En Android 8-9 pide el permiso de almacenamiento.
- **Comprobar** que `shouldInterceptRequest` se llama para `*.optimo-local.invalid` sin resolver DNS (si falla, aparecería «no se puede encontrar el servidor»), que `addWebMessageListener` acepta la regla `https://*.optimo-local.invalid`, y que los orígenes con `.invalid` no activan Safe Browsing ni bloqueos.
- **Memoria:** con los ~400 MB de proyectos, mirar si el WebView se reinicia (`onRenderProcessGone`) al abrir o al guardar; si pasa, el arreglo está en el editor (guardar solo el proyecto cambiado y cargar los proyectos bajo demanda).
- **Idea:** excluir los orígenes de aplicaciones web de «Borrar cookies y datos de sitios» (WebStorage.deleteAllData no lo permite; habría que borrar origen por origen), subir el límite de 20 MB con un ajuste, y servir archivos de la misma carpeta si el usuario elige la carpeta.

## Apuntado en 1.24.1

- **Probar:** renombrar y mover un marcador de `.html` local (con ☆ larga y desde el gestor), con y sin «aplicación web»; el menú ⋮ en un archivo local y en una aplicación web.
- **Idea:** evitar duplicados al marcar dos veces el mismo `.html` abierto en momentos distintos (hoy cada ☆ guarda otra copia).

## Apuntado en 1.25.0 (siguientes fases del centro de privacidad)
- Código de bloqueo y datos aún dentro de `MainActivity` (pausa, muros, bloquear sitio, borrados, retención, copia): moverlo a `Proteccion`/`LimpiezaDatos`/`CopiaSeguridad`/`Muros` detrás de `AnfitrionProteccion`.
- Centro de privacidad con **datos por sitio** (lista con cookies, permisos, reglas y ajustes de cada sitio y «borrar todo de este sitio») y **datos globales** (tamaño de cada cosa). Android no permite listar el almacenamiento de otros sitios: partir de historial, permisos, ajustes y reglas.
- Barra inferior configurable con el mismo sistema (`BarraConfig` está pensado para generalizarse).
- Incluir `BarraConfig` y los ajustes de estadísticas en la copia de seguridad.
- Estadísticas: separar anuncios de rastreadores si las listas lo permiten; contador por página por categoría.
- Sin compilar en este entorno (sin SDK): revisar errores de compilación en la primera ejecución del pipeline.

## Apuntado en 1.26.0
- Pasar `nuevoDialogo()` (confirmar, escribir texto, elegir) y `mostrarLista` (historial, descargas…) al diseño de hojas.
- Pantallas todavía en lista simple que merecen diseño propio: Marcadores, Historial, Descargas, Páginas guardadas, Listas de enlaces, Reglas de usuario, Ajustes por sitio, Ajustes de medios, Lectura y voz, Pantalla de inicio.
- Aligerar `MainActivity` al crear cada categoría: lo siguiente con más peso es privacidad y datos (borrados, retención, copia, cookies por sitio).
- Panel lateral: gesto de deslizar para cerrar y, en horizontal, panel más estrecho.

## Apuntado en 1.27.0
- Pasar el resto de `nuevoDialogo()` (unos 50) a `Dialogos.confirmar` / `Dialogos.elegir` y a hojas propias (escribir texto, edición de reglas).
- Pantallas aún en lista simple con diseño propio pendiente: Marcadores, Historial (lista), Descargas, Páginas guardadas, Listas de enlaces, Reglas de usuario, Ajustes de medios, Lectura y voz, Pantalla de inicio.
- Datos por sitio: contar el almacenamiento (localStorage, IndexedDB) cuando el sitio esté abierto y mostrar su tamaño en la lista; búsqueda por nombre.
- Copia de seguridad: incluir `BarraConfig` y las estadísticas.
- Siguiente categoría a aligerar de `MainActivity`: Protección (pausa, muros, bloquear sitio, dominios propios, listas y técnicas).

## Apuntado en 1.28.0
- Quedan unos 35 usos de `nuevoDialogo()` (confirmaciones y mensajes sueltos) por pasar a `Dialogos.confirmar` / hojas propias.
- Pantallas con diseño propio pendiente: Reglas de usuario, Dominios propios, Ajustes de medios, Lectura y voz, Pantalla de inicio (con vista previa), Descargas (propias, si se deja el gestor del sistema).
- Guardados: arrastrar para reordenar marcadores, exportar/importar una carpeta, detectar enlaces rotos o duplicados, favicon real.
- Protección: pausa temporal del bloqueo en todos los sitios (1 h), registro de lo bloqueado por página, exportar estadísticas.

## Apuntado en 1.29.0
- **Miniaturas de pestañas** en el gestor (vista de cuadrícula): guardar una miniatura de cada pestaña al salir de ella. Hacerlo cuando se acaben los menús y confirmaciones nativos.
- Flujo de ocultar con un toque: hoja con alcance (siempre en este sitio / solo esta vez / todos los sitios), «Ver y editar el selector» y bloquear el origen desde la propia hoja.
- Quedan unos 30 usos de `nuevoDialogo()` por pasar a hojas; Reglas de usuario, Dominios propios, Ajustes de medios y Lectura y voz con diseño propio.
- `BarraConfig` y las estadísticas de bloqueo aún no entran en la copia de seguridad.
- ~~Gestor de pestañas: arrastrar para reordenar, fijar pestañas, grupos con nombre y color.~~ — hecho en 1.52.0.

## Apuntado en 1.30.0
- **Miniaturas de pestañas** (ya apuntado): ahora que los menús y confirmaciones son propios, es el siguiente paso.
- Pasar la lista de enlaces encontrados (`mostrarEnlaces`, con `ListView`) y las herramientas de desarrollo (`PanelDev`, `VistaAuditoria`) a paneles propios; después `nuevoDialogoNativo` desaparece.
- Flujo de ocultar con un toque: hoja de alcance (siempre / solo esta vez / todos los sitios) y «Ver y editar el selector».
- Ajustes de «Pantalla completa» y atajos de gestos en un panel propio, si hacen falta.

## Apuntado en 1.31.0
- El flujo de elegir elementos (`ofrecerReglas`, `mostrarElemento`, `mostrarApariencia`, `mostrarMuros`, `quitarMuros`, ~250 líneas) sigue en `MainActivity`: sacarlo a `ElementosPagina.kt` con la hoja de alcance (siempre / solo esta vez / todos los sitios) y «Ver y editar el selector».
- Las herramientas de desarrollo se quedan como están (decisión del usuario).

## Apuntado en 1.32.0
- «Ocultar en todos los sitios» (mismo selector en cualquier página): hoy las reglas de ocultar son por sitio y los scripts de inicio se instalan por origen; haría falta un guion global de reglas.
- Deshacer inmediato tras ocultar (botón «Deshacer» en el aviso) en lugar de remitir a Reglas.
- Miniaturas de pestañas (ya apuntado).
- Quedan en `MainActivity` los flujos de capas (`mostrarMuros`, `quitarMuros`) y `editarCss`; candidatos a `CapasPagina.kt`.

## Apuntado en 1.32.2 (modo lectura y escritorio)

- **Probar en el móvil:** lectura en una web sin `viewport` y en modo escritorio (letra legible, cerrar y recuperar el zoom); artículo con `<span>`; foro con texto en `div`; escritorio en una web responsive (debe pasar a diseño de escritorio) y alternar el interruptor con una regla de sitio.
- **Idea (necesita probar en el móvil):** que el WebView también anuncie «no móvil» en las pistas de cliente (`Sec-CH-UA-Mobile`, `navigator.userAgentData.mobile`) con `WebSettingsCompat.setUserAgentMetadata` (androidx.webkit ≥ 1.9). Hoy solo cambia el agente de usuario.
- ~~Guardar la elección de escritorio de cada pestaña en la sesión.~~ — hecho en 1.52.0.
- **Idea:** ajuste del ancho de escritorio (980 / 1024 / 1280) y lectura sin extraer a partir de `og:` cuando falla la heurística.

## Apuntado en 1.33.0
- Miniaturas: si en algún móvil `WebView.draw` sale en blanco, cambiar a `PixelCopy` sobre la ventana (API 26+) para la pestaña activa.
- ~~Miniaturas persistentes entre sesiones~~ — hecho en 1.50.0.
- Miniaturas también en la lista (vista pequeña a la izquierda) como ajuste opcional.
- Candidatos a salir de `MainActivity`: capas (`mostrarMuros`, `quitarMuros`) y `editarCss` (`CapasPagina.kt`).

## Apuntado en 1.34.0
- «Probar sin guardar» en el editor de CSS de un elemento (ahora solo está en el CSS propio del sitio).
- Marcar visualmente en la página la capa elegida antes de ocultarla (hoy solo se ve la lista).
- `MainActivity` sigue con ~5.200 líneas: lo más pesado que queda es la creación de WebView y sus clientes (`ClienteWeb`, `ClienteChrome`), descargas y el reproductor multimedia.

## Apuntado en 1.35.0
- **Probar:** Deshacer tras ocultar (el elemento reaparece y la regla desaparece de Reglas); ☆ dos veces en el mismo `.html` abierto desde el gestor (no debe crear una segunda copia en «locales») y quitar uno de dos marcadores que comparten copia; lista de enlaces con teclado abierto, selección larga y «Acciones».
- **Pendiente:** enviar varios enlaces a Optimo Play (ver README 1.35.0). Hecho: búsqueda en la lista y selección múltiple de la fase 1 del rastreador.
- **Idea:** que ☆ salga marcada al abrir de nuevo un `.html` ya marcado (hoy solo se evita la copia duplicada al pulsar, no se detecta al abrir).

## Apuntado en 1.38.0
- Descargas: incluir las descargas de archivos blob/data (aplicaciones web locales) en la lista; hoy solo entran las del gestor de descargas del sistema.
- Descargas: pausar y reanudar exigiría un descargador propio (hoy solo cancelar y reintentar).
- Descargas: cambiar el nombre de un archivo ya descargado y mostrar la carpeta exacta del archivo.
- (Hecho en 1.60.0) Confirmar antes de descargar muestra el tamaño cuando el servidor lo da.

## Apuntado en 1.39.0
- Descargas de aplicaciones web: el tamaño que se muestra es el de bytes escritos; mostrar progreso de las descargas blob grandes en la lista (hoy solo el aviso al terminar).
- Mover `abrirDescargas`, `anfitrionDescargas` y `abrirCarpetaDescargas` (≈40 líneas) a `ControlDescargas.kt` cuando haya una interfaz común con `nuevaPestana` y `copiar`.
- Reproductor multimedia y creación de WebView (`ClienteWeb`, `ClienteChrome`) siguen en `MainActivity`.

## Apuntado en 1.40.0
- Enviar varios enlaces a Optimo Play (necesita el código de Play).
- Rastreador: la etiqueta «+N nuevos» solo aparece en los resultados de un nuevo rastreo; las tarjetas de «Listas de enlaces» no la guardan.
- Rastreador: «Descargar» los enlaces marcados no está (no hay descargas de varios archivos desde la lista); se exporta o comparte la lista.
- Rastreo en segundo plano con servicio (hoy solo con la app abierta).


## Apuntado en 1.47.0
- Quedan en `MainActivity` las dos clases más grandes: `ClienteWeb` (~280 líneas, 34 miembros de la actividad) y `ClienteChrome` (~220 líneas, 28 miembros). Sacarlas exige una interfaz con unos 50 métodos y mover el estado de pantalla completa y selector de archivos. Hacerlo primero con `ClienteChrome`.
- `anfitrionMultimedia` y los ajustes de segundo plano (~60 líneas) podrían pasar a `ControlMedios.kt`.

## Apuntado en 1.48.0
- Rastreador, siguiente tanda acordada: perfiles de filtro (incluir/excluir rutas, tamaño) y reanudar un rastreo interrumpido; luego tamaño real con HEAD, paginación inteligente, segundo hilo y detección de duplicados.
- Sitemaps: no se leen los que declara un dominio distinto del de partida salvo con «Seguir a otros sitios».
- Feeds: solo se descubren al rastrear una página que ya sea un feed; no se buscan los de `<link rel="alternate">` del `<head>`.

## Apuntado en 1.49.0
- Miniaturas de las imágenes en los resultados (acordado: cuadrícula de 3 columnas, solo al abrir el grupo, interruptor desactivado por defecto, caché en memoria de pocos MB, 2 descargas a la vez, tope de tamaño, referer de la página de origen, respetando el bloqueador).
- Después: perfiles de filtro, reanudar un rastreo, tamaño por HEAD, paginación inteligente, segundo hilo y duplicados.
- «Otros archivos» no mira el tipo MIME: una dirección sin extensión que sirve un archivo no se detecta.


## Apuntado en 1.52.0
- Gestor de pestañas: el arrastre solo funciona en «Sin agrupar», orden «Apertura» sin invertir, sin filtro ni búsqueda y fuera de la cuadrícula; no hay desplazamiento automático al arrastrar cerca del borde (en listas largas, «Mover al principio/al final» del menú). Pendiente si hace falta: arrastre en cuadrícula, arrastrar entre grupos, y color del grupo visible en la cuadrícula (hoy solo en el texto).
- Las pestañas privadas no se pueden agrupar (no se guardan en la sesión).

## Apuntado en 1.53.0
- Miniaturas: se cargan por lotes de 30 del grupo abierto, no solo las filas visibles; no se envían cookies (webs que exigen sesión mostrarán el marcador).
- Siguiente, en este orden: perfiles de filtro, reanudar un rastreo, tamaño por HEAD, paginación inteligente, segundo hilo y duplicados.

## Apuntado en 1.53.1
- «Ver ahora» no se actualiza solo: es una copia del momento; para ver más hay que volver a pedirla.

## Apuntado en 1.54.0
- Los filtros de ruta se comparan con la dirección completa (incluido el dominio); no hay comodines `*`, solo texto o /regex/.
- Los perfiles no entran en la copia de ajustes (van cifrados con la clave del dispositivo).
- Siguiente: reanudar un rastreo interrumpido; luego HEAD, paginación inteligente, segundo hilo y duplicados.

## Apuntado en 1.55.0
- Solo hay un rastreo pendiente a la vez. Las direcciones vistas se limitan a 80.000 al guardar.
- Al continuar, el contador de páginas y el reloj empiezan de cero (los enlaces y la cola se conservan).
- Siguiente: tamaño real por HEAD, paginación inteligente, segundo hilo y duplicados.

## Apuntado en 1.56.0
- Los tamaños se consultan a mano desde los resultados, no durante el rastreo (sería una petición más por archivo). Las miniaturas no esperan al tamaño.
- No se ordena todavía por tamaño. Sitios que piden cookies o referer para HEAD pueden quedar sin tamaño.
- Siguiente: paginación inteligente, segundo hilo y detección de duplicados.

## Apuntado en 1.57.0
- Con orden por tamaño los grupos salen en el orden en que aparece su primer elemento, no por el tamaño total del grupo.
- Rastreador cerrado de momento (acordado): quedan opcionales paginación inteligente, segundo hilo (descartado) y duplicados por nombre y tamaño.

## Apuntado en 1.57.1
- DNS rebinding en el rastreador: habría que conectar a la IP ya resuelta (complica HTTPS/SNI). Sin hacer: el riesgo son peticiones a ciegas.

## Apuntado en 1.57.2
- El Centro de privacidad no distingue el origen concreto de cada permiso (solo el sitio); si hace falta revocar uno solo, habría que listarlos por origen.

## Apuntado en 1.58.0
- Siguiente (1.59.0): pausa con caducidad (15 min, 1 h, 24 h, hasta reanudar) y técnicas de bloqueo por sitio; mover entonces el almacenamiento de `Ajustes` a `ProteccionSitio.kt` y que el motor, el Centro de privacidad y «personalizar sitio» pregunten allí.

## Apuntado en 1.59.0
- El almacenamiento de pausas y técnicas sigue en `Ajustes` (lo leen el motor y varias pantallas); `ProteccionSitio.kt` lleva la lógica y el temporizador. Moverlo del todo exigiría pasar `ProteccionSitio` a esas pantallas.
- Las pausas con caducidad no se reanudan con la app cerrada (no hay servicio): se comprueban al volver a abrirla. Mientras tanto no hay bloqueo en ese sitio si se visita; el bloqueo se aplica por la hora, no por el reloj de la app abierta.
- Las técnicas por sitio no se ven en el panel de bloqueo global ni en «Reglas de este sitio»; solo en el Centro de privacidad.

## Apuntado en 1.61.0
- Queda `ClienteWeb` (~280 líneas, 34 miembros de la actividad: navegación, SSL, errores, descargas, intents externos, escritorio, grupos…). Sacarlo exige una interfaz de unos 35 métodos; hacerlo dividiendo antes por temas (errores y SSL por un lado, navegación y carga por otro).
- El estado de pantalla completa (`vistaCompleta`, `callbackCompleta`, `pantallaCompleta`) y de permisos pendientes podría vivir en un objeto propio (`PermisosYPantallaCompleta`) en vez de en la actividad.

## Apuntado en 1.63.0 (aplicaciones instaladas)

- **Probar:** ver la lista «A probar» del README de la 1.63.0.
- **Idea:** incluir el registro de aplicaciones en la copia de seguridad (sin datos); que «Borrar todo» pueda incluir los perfiles de las aplicaciones; descargas `blob:` dentro de la ventana; inicio de sesión con ventanas emergentes (`window.opener`) a otro dominio; recordar la última página de cada aplicación; modo oscuro/ajustes de sitio propios dentro de la ventana; aligerar de MainActivity los archivos .html del dispositivo (~250 líneas) y los marcadores de .html (~165).

## Apuntado en 1.64.0 (aplicaciones locales)

- **Idea:** service workers en las aplicaciones locales (`ServiceWorkerController` con cliente que sirva del paquete); iconos SVG; instalar un `.html` directamente desde el aviso al abrirlo con Optimo y desde Guardados › Aplicaciones; recarga en caliente al reemplazar.

## Apuntado en 1.65.0

- **Hecho:** service workers locales, blob en apps, última página, recarga al reemplazar, borrar todo con apps, instalar .html guardados.
- **Queda:** iconos SVG; registro de apps en la copia de seguridad; aligerar de MainActivity los archivos .html del dispositivo (~250 líneas) y los marcadores de .html (~165) cuando se toquen.

## Apuntado en 1.66.0

- **Idea:** zoom con nitidez en el visor de PDF (renderizar a más resolución al hacer zoom), buscar texto/seleccionar en PDF (PdfRenderer no da texto), imprimir/compartir desde el visor, abrir también .docx/.odt con herramientas del sistema, guardar página sin pasar por MHTML capturando el DOM completo con recursos perezosos.

## Apuntado en 1.67.0
- El buscador del menú abre el panel que contiene el ajuste, no lo resalta ni se desplaza hasta él.
- Índice manual (`BuscadorMenu.INDICE`); mantenerlo al añadir ajustes.

## Apuntado en 1.68.0
- El buscador universal recorre las listas en cada pulsación (sin índice); si el historial llega a decenas de miles, valdría un tope o un hilo aparte.
- No busca dentro del contenido de las páginas guardadas ni de las listas de enlaces (solo nombre/origen).
- Los resultados de ajustes abren el panel, no resaltan la fila exacta.

## Apuntado en 1.69.0
- Los accesos de inicio de las aplicaciones instaladas (sección «Aplicaciones») no se editan con la pulsación larga; se gestionan en Menú › General › Aplicaciones instaladas.
- Con origen «marcadores» el límite de accesos corta por cantidad al copiar a la lista propia (los visibles).
- Varias pestañas de inicio abiertas siguen apareciendo cada una; si molestan, un «Cerrar pestañas de inicio sobrantes» en el menú ⋯ del gestor.

## Apuntado en 1.69.3
- Detección de sonido: si alguna página sigue sin mostrar el altavoz, mirar si reproduce con WebRTC puro (llamadas) o con `AudioWorklet` sin pasar por `connect` al destino; el detector solo ve medios HTML y Web Audio conectado al destino.
- Posible falso positivo: una página con Web Audio que emite ruido de fondo casi inaudible (umbral de 3/128). Ajustar el umbral si se ve.

## Apuntado en 1.69.4
- Con la vista previa fija, el título de la página y las fichas «Barra superior / inferior» siguen dentro del scroll (se van al bajar). Si se quiere cambiar de barra sin subir, se pueden fijar también.

## Apuntado en 1.70.0
- «Guardar en el dispositivo» sale en todos los enlaces http(s): en una página web normal guarda su HTML. Si molesta, limitarlo a enlaces con extensión de archivo.
- Solo se convierte a «raw» GitHub; otros visores (GitLab, Gitea, Bitbucket) se guardarían como página.

## Apuntado en 1.70.1
- Protección de red local sin DNS rebinding (nombre público → IP privada): haría falta resolver el nombre antes; no se hace.
- Límites de la auditoría que no se arreglan desde Optimo: fingerprinting, WebRTC con VPN, datos locales en texto plano, firma del APK (clave de Fusion).
- El aviso del WebView mide días desde la última actualización instalada, no si hay una versión más nueva disponible.

## Auditoría externa 1.70.7 (valorada en 1.70.8)

- No aplicado: cookies de terceros de PWA (muchas apps lo necesitan; valorar interruptor por app), CORS abierto de apps locales (id aleatorio inadivinable; riesgo mínimo), listas con redirecciones (URL elegida por el usuario; HttpURLConnection ya no baja de https a http), ejecutores de BlobApp (una hebra por ventana), cleartext global (deliberado).

## Apuntado en 1.71.0
- Siguiente extracción acordada: aplicaciones web locales y archivos del dispositivo (~260 líneas) a su propio archivo, una vez compilada esta versión. Después: copia de seguridad, seguridad (SSL y http), lectura y voz, y guardar/restaurar la sesión de pestañas.
- Otros métodos repetidos en 3 anfitriones (`pestana`, `cerradas`, `activar`, `reglasDe`, `nuevoDialogo`, `abrirCentro`) no se han unificado: ahorran poco y añadirían interfaces; hacerlo solo si aparecen más anfitriones que los usen.

## Apuntado en 1.72.0
- «Ver sin protección» es por sitio, no por pestaña; si se quiere solo la pestaña habría que guardar la pausa en la `Pestana` y consultarla en los mismos puntos.
- Las reglas propias se comprueban en el propio script (al ejecutarse), el resto al decidir; las cookies de terceros se aplican al recargar.
- Guardar vídeo: los manifiestos HLS/DASH no se pueden bajar como un archivo; haría falta un descargador de segmentos.

## Apuntado en 1.73.0
- Guardar vídeos por trozos: falta HLS cifrado AES-128 (descifrar con `javax.crypto`), HLS con `#EXT-X-BYTERANGE`, elegir la pista de audio por idioma, subtítulos, y reanudar una descarga interrumpida (ahora se empieza de nuevo).
- Con varios periodos en un `.mpd` solo se baja el más largo.
- Solo una descarga de vídeo por trozos a la vez.
- La unión de pistas se ha escrito sin poder probarla: si falla en un vídeo real, apuntar el formato (códecs de la lista) para ajustarla.

## Apuntado en 1.74.0
- Siguiente en la lista: copia de seguridad (~100 líneas), seguridad SSL y http (~90), lectura y voz (~80) y guardar/restaurar la sesión de pestañas (~100); uno por versión.
- `ControlLocales.kt` mezcla dos temas (archivos del dispositivo y marcadores de archivos locales); si crece, separar los marcadores locales.

## Apuntado en 1.75.0
- Siguientes extracciones: seguridad SSL y http (~90 líneas), lectura y voz (~80) y guardar/restaurar la sesión de pestañas (~100), una por versión.
- La batería de comprobaciones estáticas usada en cada extracción (equilibrio, líneas sueltas, `this@MainActivity`, anfitriones completos, clases sin resolver) podría guardarse en `pruebas/` como script reutilizable.

## Apuntado en 1.76.0
- Si la voz sigue sin sonar tras esta versión, el aviso dirá el motivo; si no sale ninguno, mirar `adb logcat | grep -i -E "tts|texttospeech|optimo"` (puede ser un motor de voz roto o la consola de la página sobrescrita).
- La voz no pide el foco de audio: si suena un vídeo a la vez, se solapan. Valorar `AudioFocus` con «ducking».
- La voz se detiene al cambiar de pestaña solo si la página navega; al pasar a otra pestaña sigue hablando (es lo que hace hoy).
- Siguientes extracciones: seguridad SSL y http (~90 líneas) y guardar/restaurar la sesión de pestañas (~100), una por versión. «Lectura y voz» ya está.

## Apuntado en 1.76.1
- Los mensajes `optimo-lectura:…` también quedan registrados en la consola de las herramientas de desarrollo (el agente los recoge antes de reenviarlos). Se podrían filtrar en `agente.js`.
- El canal de la vista de lectura es la consola de la página; si una web sustituye `console.log`, dejaría de funcionar. Alternativa más robusta: `WebMessageListener` (androidx.webkit) para estos mensajes.

## Apuntado en 1.77.0
- Sin pausa/reanudar de la voz: ⏹ para y al volver a pulsar empieza desde el principio. Con la posición guardada (bloque y palabra) se podría reanudar donde quedó.
- Arrancar la lectura desde lo que se ve en pantalla (el primer bloque visible) en lugar de desde el título; hoy hay que tocar una palabra una vez que lee.
- Controles de voz con la pantalla apagada (notificación): la voz sigue sin servicio propio.
- Los bloques sin texto (imágenes, tablas sin `p`) y el texto suelto fuera de bloques no se leen, como hasta ahora. Una tabla se lee celda a celda solo si sus celdas llevan `p`.
- Una lista anidada se lee en el orden del documento: el texto que va *después* de una sublista dentro del mismo `li` se lee antes que ella.
- Si algún motor da posiciones de palabra desfasadas, habrá que ajustarlas por motor (`onRangeStart` es de cada motor).

## Resuelto en 1.78.0 (de lo apuntado en 1.77.0)
- Pausa/reanudar de la voz, arranque desde lo visible y lectura de tablas.

## Sigue pendiente
- Voz con la pantalla apagada y controles en la notificación: necesita un servicio propio (ver README 1.78.0). Hasta entonces la voz puede cortarse cuando Android duerme la app.
- Lista anidada: el texto que va *después* de una sublista dentro del mismo `li` se lee antes que ella.
- Si algún motor da posiciones de palabra desfasadas, ajustar por motor.

