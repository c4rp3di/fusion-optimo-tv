"""El agente de las herramientas (assets/devtools/agente.js) y la pestaña Script deben dar JSON correcto en webs con Prototype.js,
que redefine Array.prototype.toJSON y devuelve un texto en vez de la lista (fallo real: thepiratebay, el panel de Red cerraba la app).
Uso, desde la raíz del proyecto:  python3 pruebas/scripts/probar_agente_prototype.py"""
import json, pathlib, re, sys
from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
agente = (RAIZ / "app/src/main/assets/devtools/agente.js").read_text(encoding="utf-8").replace("__NONCE__", "abc123")
kt = (RAIZ / "app/src/main/java/com/optimo/navegador/VistaScripts.kt").read_text(encoding="utf-8")
m = re.search(r'const val EXPR = (.*?)\n\n?\s*\}\n\}', kt, re.S)
expr = "".join(t.replace('\\"', '"').replace("\\\\", "\\") for t in re.findall(r'"((?:[^"\\]|\\.)*)"', m.group(1)))
PROTOTYPE = ("Array.prototype.toJSON=function(){var r=[];for(var i=0;i<this.length;i++){var v=JSON.stringify(this[i]);"
             "if(v!==undefined)r.push(v)}return '['+r.join(', ')+']'};")
ok = True
def check(c, msg):
    global ok
    print(("OK   " if c else "FALLO ") + msg); ok = ok and c

with sync_playwright() as p:
    b = p.chromium.launch(); pg = b.new_page()
    pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html; charset=utf-8" if not r.request.url.endswith(".js") else "application/javascript",
                                          body="<html><body>hola<script src='/x.js'></script></body></html>" if not r.request.url.endswith(".js") else "window.__x=1"))
    pg.goto("http://sitio.test/")
    pg.evaluate(PROTOTYPE)
    check(pg.evaluate("typeof JSON.stringify([1])") == "string" and pg.evaluate("JSON.stringify({a:[1]})").count('"[') == 1, "la página simula Prototype (la lista sale como texto)")
    # la pestaña Script
    r = json.loads(pg.evaluate(expr))
    check(isinstance(r.get("l"), list) and len(r["l"]) >= 1, "pestaña Script: «l» es una lista real con Prototype")
    # el agente
    pg.evaluate(agente)
    pg.evaluate("fetch('/x.js').catch(function(){})")
    pg.wait_for_timeout(500)
    red = json.loads(pg.evaluate("window.__optimoDev.red(0)"))
    check(isinstance(red.get("e"), list), "agente.red(): «e» es una lista real con Prototype")
    cons = json.loads(pg.evaluate("window.__optimoDev.consola(0)"))
    check(isinstance(cons, list), "agente.consola() es una lista")
    check(pg.evaluate("typeof Array.prototype.toJSON") == "function", "el método de la página se restaura tras convertir")
    b.close()
print("Todo OK" if ok else "HAY FALLOS"); sys.exit(0 if ok else 1)
