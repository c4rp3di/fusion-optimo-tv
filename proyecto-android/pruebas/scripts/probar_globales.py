"""Scripts globales (1.93.0): la plantilla recibe como @exclude los sitios excluidos (expresión regular del sitio y sus subdominios, como MotorAnuncios.excluirSitio).
Comprueba que un script global corre en cualquier sitio salvo en los excluidos y sus subdominios, y no en dominios parecidos.
Uso, desde la raíz del proyecto:  python3 pruebas/scripts/probar_globales.py
"""
import json, sys, pathlib
from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
PLANTILLA = (RAIZ / "app/src/main/assets/anuncios/script_propio.js").read_text(encoding="utf-8")
CODIGO = "// ==UserScript==\n// @name Global de prueba\n// @match *://*/*\n// ==/UserScript==\nwindow.__corrio = (window.__corrio||0) + 1;"
EXCLUIDOS = ["mibanco.com", "pagos.example.org"]
HTML = "<!doctype html><html><head><title>t</title></head><body><p>hola</p></body></html>"


def guion(excluidos):
    exc = ["/^https?:\\/\\/(?:[^\\/]+\\.)?" + s.replace(".", "\\.") + "(?::\\d+)?\\//i" for s in excluidos]  # = MotorAnuncios.excluirSitio
    return (PLANTILLA.replace("__CLAVE__", json.dumps("__optimoJs_global")).replace("__NOMBRE__", json.dumps("Global de prueba"))
            .replace("__MATCH__", json.dumps(["*://*/*"])).replace("__INCLUDE__", "[]").replace("__EXCLUDE__", json.dumps(exc))
            .replace("__ARRANQUE__", json.dumps("end")).replace("__FORZAR__", "false")
            .replace("__FUENTE__", json.dumps("optimo-script/global.user.js")).replace("__TOKEN__", json.dumps("tok"))
            .replace("__RECURSOS__", "{}").replace("__CODIGO__", CODIGO) + "\n//# sourceURL=optimo-script/global.user.js")


fallos = []
def ok(n, c, extra=""):
    print(("OK   " if c else "FALLO ") + n + (" " + str(extra) if (extra and not c) else ""))
    if not c: fallos.append(n)


def corre(b, url, excluidos):
    ctx = b.new_context(); pg = ctx.new_page()
    pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
    pg.add_init_script(guion(excluidos))
    pg.goto(url); pg.wait_for_timeout(150)
    v = pg.evaluate("window.__corrio||0"); ctx.close(); return v


with sync_playwright() as p:
    b = p.chromium.launch()
    for url, espera, quien in [
        ("https://ejemplo.test/", 1, "sitio cualquiera"),
        ("https://otro.test/ruta?x=1", 1, "otro sitio"),
        ("http://ejemplo.test/", 1, "http también"),
        ("https://mibanco.com/", 0, "sitio excluido"),
        ("https://www.mibanco.com/cuenta", 0, "www del excluido"),
        ("https://acceso.mibanco.com/", 0, "subdominio del excluido"),
        ("https://pagos.example.org/", 0, "segundo excluido"),
        ("https://example.org/", 1, "su dominio padre sí corre"),
        ("https://mibanco.com.malo.test/", 1, "dominio que solo empieza igual sí corre"),
        ("https://notmibanco.com/", 1, "dominio que acaba parecido sí corre"),
    ]:
        v = corre(b, url, EXCLUIDOS)
        ok(quien + " (" + url + ")", v == espera, v)
    ok("sin exclusiones corre en el banco", corre(b, "https://mibanco.com/", []) == 1)
    b.close()
print("\n" + ("Todo OK" if not fallos else "FALLAN: " + ", ".join(fallos)))
sys.exit(1 if fallos else 0)
