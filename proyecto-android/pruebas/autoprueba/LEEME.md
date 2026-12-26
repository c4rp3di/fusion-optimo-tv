# Autoprueba de Optimo

`Autoprueba-Optimo.html` es una página que, con un botón, hace sola las pruebas que una página puede ver desde dentro del navegador y genera un informe para copiar.

## Cómo usarla
1. Súbela a una dirección **https** (por ejemplo, GitHub Pages del repositorio). Como archivo local se saltan las pruebas de red y de enlaces.
2. Ábrela en Optimo. Indica, si quieres, qué ajustes tienes activados (región, huella, proxy…): con eso cada prueba dice OK o FALLO; sin eso solo informa.
3. Pulsa «Iniciar batería de pruebas». La página se recarga una vez (para probar los enlaces limpios) y al terminar sale el informe. «Copiar informe» y pégalo en el chat.
4. Para comparar (p. ej. sin Tor y con Tor), pon un nombre a cada ejecución y repite: el informe añade las diferencias con la anterior.
5. Scripts de usuario: instala el script que sale al final de la página (solo para ese sitio) y abre la página en una pestaña NUEVA.

## Qué prueba
Hora e idioma (coherencia y región elegida), huella digital (GPC/DNT, batería, red, núcleos, canvas, WebGL, dispositivos, WebRTC), salida a internet (Tor, país, fugas por WebRTC, .onion), emergentes, rastreadores, anuncios genéricos, cookies propias y de terceros, almacenamiento, voz, scripts de usuario (GM_info, GM_setValue, red permitida y no permitida) y enlaces limpios.

## Qué no puede probar (sigue siendo a mano)
Menús, candado, barras, diálogos, certificados, OptimoTor/Orbot, gestos y arrastres.

## Prueba de la propia página
`python3 pruebas/autoprueba/probar_autoprueba.py` (Chromium con Playwright, sin móvil): comprueba la batería, el informe, la comparación, la fase 2 y las expectativas contra un entorno que imita a Optimo.
