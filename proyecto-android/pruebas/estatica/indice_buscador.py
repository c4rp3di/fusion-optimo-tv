"""Comprobaciones estáticas del buscador y de las barras. Uso, desde la raíz:  python3 pruebas/estatica/indice_buscador.py

1. Cada interruptor / selector / deslizador de las pantallas de ajustes tiene una entrada en el índice de BuscadorMenu
   (si se añade un ajuste y no se indexa, falla; así los ajustes nuevos no se quedan fuera del buscador).
2. Cada valor de AccionMenu tiene su rama en MainActivity.ejecutarMenu (el `when` es exhaustivo: si falta una, no compila).
3. Cada botón del catálogo de barras que lleva AccionMenu usa una que existe, y los ids no se repiten.
"""
import re, sys, pathlib, unicodedata

RAIZ = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else ".").resolve()
K = RAIZ / "app/src/main/java/com/optimo/navegador"
leer = lambda n: (K / n).read_text(encoding="utf-8")
fallos = []


def ok(nombre, lista):
    print(("OK   " if not lista else "FALLA ") + nombre + ("" if not lista else " " + str(lista)))
    if lista:
        fallos.append(nombre)


def n(t):
    return "".join(c for c in unicodedata.normalize("NFD", t.lower()) if unicodedata.category(c) != "Mn")


# 1. índice del buscador
src = leer("BuscadorMenu.kt")
entradas = [n(" ".join(m)) for m in re.findall(r'e\("([^"]+)",\s*[^,]+,\s*"[^"]*",\s*"([^"]*)"', src)]


def cubierto(t):
    w = [x for x in re.findall(r"[a-z0-9]+", n(t)) if len(x) > 3]
    if not w:
        return True
    for e in entradas:
        if sum(1 for x in w if x in e) >= max(1, (len(w) * 6 + 9) // 10):
            return True
    return False


FICHEROS = ["Aspecto.kt", "MenuLateral.kt", "PanelProteccion.kt", "CentroPrivacidad.kt", "PersonalizarSitio.kt", "PanelDescargas.kt",
            "Descargas.kt", "PanelMultimedia.kt", "ControlLectura.kt", "ControlLocales.kt", "ControlCopia.kt", "ToqueAuto.kt",
            "RastreadorUI.kt", "Anonimato.kt", "VigilanteTor.kt", "Plegables.kt", "GestorPestanas.kt"]
patron = re.compile(r'\b(?:interruptor|selector|deslizador|chips)\(\s*"([^"]{4,90})"')
sin = []
for f in FICHEROS:
    p = K / f
    if not p.exists():
        continue
    for m in patron.finditer(p.read_text(encoding="utf-8")):
        if not cubierto(m.group(1)):
            sin.append(f + ": " + m.group(1))
ok("ajustes sin entrada en el índice del buscador (%d entradas)" % len(entradas), sin)

# 2. ramas de ejecutarMenu
menu = leer("MenuLateral.kt")
enum = re.search(r"enum class AccionMenu\(.*?\) \{(.*?)\n\}", menu, re.S).group(1)
acciones = [re.sub(r"\(.*", "", x.strip()) for x in re.sub(r"\([^)]*\)", "", enum).split(",") if x.strip()]
main = leer("MainActivity.kt")
cuerpo = main[main.index("private fun ejecutarMenu(a: AccionMenu)"):]
cuerpo = cuerpo[: cuerpo.index("    // ----")]
ok("AccionMenu sin rama en ejecutarMenu (%d acciones)" % len(acciones), [a for a in acciones if "AccionMenu." + a + " ->" not in cuerpo])

# 3. catálogo de barras
barra = leer("BarraConfig.kt")
ids = re.findall(r'ElementoBarra\("(\w+)"', barra)
ok("ids repetidos en el catálogo de barras (%d botones)" % len(ids), sorted({i for i in ids if ids.count(i) > 1}))
ok("botones con una AccionMenu que no existe", sorted({a for a in re.findall(r"AccionMenu\.([A-Z_]+)", barra) if a not in acciones}))

print("\n" + ("Todo OK" if not fallos else "FALLAN: " + ", ".join(fallos)))
sys.exit(1 if fallos else 0)
