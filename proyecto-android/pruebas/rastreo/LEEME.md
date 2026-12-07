# Pruebas del rastreador

`probar_fuentes.py` prueba `Sitemaps.kt` y `FuentesEnlaces.kt` sin Android: saca las expresiones regulares del propio código Kotlin
y repite la lógica en Python con sitemaps, índices, imágenes y vídeo, `srcset`, `og:*`, JSON-LD, RSS y Atom.

    python3 pruebas/rastreo/probar_fuentes.py

No prueba la descarga ni el motor (`Rastreador.kt`): eso solo se ve en el móvil.
