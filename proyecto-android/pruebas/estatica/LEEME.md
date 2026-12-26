# Comprobaciones estáticas del Kotlin

Sin compilador a mano, `verificar.py` revisa lo que más falla al mover código entre archivos:

- paréntesis, llaves y corchetes equilibrados;
- líneas sueltas en la columna 0 (restos de recortes);
- todo `this@MainActivity.X` apunta a un miembro que existe;
- ningún `override fun` con nombre calificado (daño típico de una sustitución);
- cada objeto anfitrión implementa toda su interfaz (propia más heredada o delegada) y no sobrescribe de más;
- `comun` se declara antes que los objetos que lo delegan;
- en cada archivo nuevo: clases sin resolver y miembros de `MainActivity` que cita.

Uso, desde la raíz del proyecto:

    python3 pruebas/estatica/verificar.py app/src/main/java/com/optimo/navegador ControlCopia.kt

(los archivos nuevos al final son opcionales). No sustituye a compilar.
