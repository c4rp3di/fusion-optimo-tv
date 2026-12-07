#!/usr/bin/env python3
"""Prueba la regla de los tipos «Otros archivos» y «Página» de Enlaces.kt fuera de Android.

Saca las listas de extensiones del propio código Kotlin y repite la lógica en Python.
Uso:  python3 pruebas/rastreo/probar_tipos.py   (desde la raíz del proyecto)
"""
import os, re, sys

RAIZ = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "java", "com", "optimo", "navegador")
src = open(os.path.join(RAIZ, "Enlaces.kt"), encoding="utf-8").read()


def conjunto(nombre):
    m = re.search(r"private val %s = setOf\(([^)]*)\)" % nombre, src)
    return set(re.findall(r'"([^"]+)"', m.group(1)))


LISTA, VIDEO, AUDIO = conjunto("LISTA"), conjunto("VIDEO"), conjunto("AUDIO")
COMPRIMIDO, DOCUMENTO, IMAGEN = conjunto("COMPRIMIDO"), conjunto("DOCUMENTO"), conjunto("IMAGEN")
EXT_PAGINA, EXT_SOPORTE = conjunto("EXT_PAGINA"), conjunto("EXT_SOPORTE")
fallos = 0


def ok(n, c, extra=""):
    global fallos
    print(("OK    " if c else "FALLA ") + n + ("" if c else "  " + str(extra)))
    if not c:
        fallos += 1


def extension(url):
    ruta = url.split("#")[0].split("?")[0]
    ultimo = ruta.rsplit("/", 1)[-1]
    i = ultimo.rfind(".")
    if i < 0 or i == len(ultimo) - 1:
        return ""
    return ultimo[i + 1:].lower()[:10]


def creible(e):
    return 2 <= len(e) <= 5 and any(c.isalpha() for c in e)


def tipo(url, otros):
    e = extension(url)
    if e == "torrent":
        return "TORRENT"
    for nombre, c in (("LISTA", LISTA), ("VIDEO", VIDEO), ("AUDIO", AUDIO), ("COMPRIMIDO", COMPRIMIDO), ("DOCUMENTO", DOCUMENTO), ("IMAGEN", IMAGEN)):
        if e in c:
            return nombre
    if otros and creible(e) and e not in EXT_PAGINA and e not in SOPORTE:
        return "OTRO"
    return None


SOPORTE = EXT_SOPORTE


def es_pagina(url):
    if len(url) > 400 or not url.lower().startswith(("http://", "https://")):
        return False
    e = extension(url)
    return e == "" or e in EXT_PAGINA


ok("listas de extensiones leídas", len(IMAGEN) > 3 and "css" in EXT_SOPORTE and "php" in EXT_PAGINA)
ok("sin «otros»: un .exe no cuenta", tipo("https://e.com/a/setup.exe", False) is None)
ok("con «otros»: un .exe sí", tipo("https://e.com/a/setup.exe", True) == "OTRO")
ok("con «otros»: apk, dmg, torrent-like", tipo("https://e.com/a.apk", True) == "OTRO" and tipo("https://e.com/a.dmg", True) == "OTRO")
ok("los tipos conocidos siguen ganando", tipo("https://e.com/a.mp4", True) == "VIDEO" and tipo("https://e.com/a.pdf", True) == "DOCUMENTO")
ok("CSS, JS, fuentes e iconos no son «otros»", all(tipo("https://e.com/x." + x, True) is None for x in ("css", "js", "mjs", "map", "woff2", "ttf", "ico")))
ok("una página .html o .php no es «otros»", tipo("https://e.com/x.html", True) is None and tipo("https://e.com/x.php", True) is None)
ok("«v1.2» no se toma por extensión", tipo("https://e.com/descargas/v1.2", True) is None)
ok("extensión muy larga no cuenta", tipo("https://e.com/x.abcdefgh", True) is None)
ok("sin extensión no es «otros»", tipo("https://e.com/articulo", True) is None)
ok("consulta y fragmento no engañan", tipo("https://e.com/a.zip?x=1.exe#y", True) == "COMPRIMIDO")
ok("es página: sin extensión y .php", es_pagina("https://e.com/blog/post") and es_pagina("https://e.com/x.php?id=3"))
ok("no es página: archivo, magnet y javascript", not es_pagina("https://e.com/a.zip") and not es_pagina("magnet:?xt=urn:btih:1") and not es_pagina("javascript:void(0)"))
ok("no es página: demasiado larga", not es_pagina("https://e.com/" + "a" * 500))

print()
print("TODO CORRECTO" if fallos == 0 else "%d FALLO(S)" % fallos)
sys.exit(1 if fallos else 0)
