# Pruebas del descargador de Optimo (con el móvil)

1. En el ordenador: `python3 pruebas/descargas/servidor_pruebas.py` (puerto 8765; cambia con `PUERTO=9000`).
2. En el móvil, en la misma Wi-Fi, abre en Optimo `http://IP-DEL-ORDENADOR:8765/` (se permite http en la red local).
3. Toca cada enlace y comprueba lo que dice debajo. La página muestra el sha256 de cada archivo: en el ordenador, `sha256sum` del archivo
   descargado (Descargas del móvil) debe empezar igual. Es la prueba clave tras pausar, reanudar o cortar la red.

Casos: zip con tipo mal declarado (Abrir), 60/40 MB lentos (pausar, reanudar, cancelar, cola de 3, notificaciones), corte a mitad (reanuda solo),
servidor sin rangos, archivo que cambia, `Referer` obligatorio, 503 con reintentos, 404 y redirecciones.
`python3 pruebas/descargas/probar_servidor.py` comprueba que el propio servidor se comporta como dice (no necesita el móvil).
