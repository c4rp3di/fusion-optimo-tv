"""Prueba de las recetas del asistente (assets/anuncios/recetas/*.js) dentro de la plantilla script_propio.js, en Chromium.

Replica AsistenteScripts.kt/Recetas.rellenar (mismas marcas, textos con json.dumps = JSONObject.quote) y comprueba cada receta.
Uso, desde la raíz del proyecto:  python3 pruebas/scripts/probar_recetas.py
"""
import json, sys, pathlib
from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
PLANTILLA = (RAIZ / "app/src/main/assets/anuncios/script_propio.js").read_text(encoding="utf-8")
REC = RAIZ / "app/src/main/assets/anuncios/recetas"
URL = "https://ejemplo.test/"
HTML = """<!doctype html><html><body>
<div id=cont><button class=ok>Aceptar</button><button class=no>Rechazar</button></div>
<div class=modal>Suscríbete</div><p id=p>hola</p><input id=campo><a id=enlace href="/a">enlace</a></body></html>"""


def rellenar(nombre, v):
    s = (REC / (nombre + ".js")).read_text(encoding="utf-8")
    q = lambda k: json.dumps((v.get(k) or "").strip())
    s = s.replace("__SELECTOR__", q("selector")).replace("__TEXTO__", q("texto")).replace("__ATRIBUTO__", q("atributo"))
    s = s.replace("__VALOR__", json.dumps(v.get("valor") or ""))
    s = s.replace("__SEGUNDOS__", str(int(v.get("segundos", 30)))).replace("__MAX__", str(int(v.get("max", 3))))
    return s


def guion(codigo):
    return (PLANTILLA.replace("__CLAVE__", "''").replace("__NOMBRE__", '"receta"').replace("__MATCH__", "[]")
            .replace("__INCLUDE__", "[]").replace("__EXCLUDE__", "[]").replace("__ARRANQUE__", '"end"')
            .replace("__FORZAR__", "true").replace("__FUENTE__", '"optimo-script/receta.user.js"').replace("__TOKEN__", '"t"').replace("__RECURSOS__", "{}").replace("__CODIGO__", codigo))


fallos = []
def ok(n, c, extra=""):
    print(("OK   " if c else "FALLO ") + n + (" " + str(extra) if (extra and not c) else ""))
    if not c: fallos.append(n)


def abrir(b, codigo, html=HTML):
    ctx = b.new_context(); pg = ctx.new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.on("console", lambda m: errs.append(m.text) if m.type == "error" else None)
    pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=html))
    pg.add_init_script(guion(codigo))
    pg.goto(URL)
    return ctx, pg, errs


CLICK = "document.addEventListener('click',function(e){window.__c=(window.__c||[]);window.__c.push(e.target.className||e.target.id);},true);"
with sync_playwright() as pw:
    b = pw.chromium.launch()

    # tocar: por selector y texto, solo una vez por elemento, también con elementos que aparecen después
    ctx = b.new_context(); pg = ctx.new_page(); pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
    pg.add_init_script(CLICK)
    pg.add_init_script(guion(rellenar("tocar", {"selector": "button", "texto": "acept", "max": 3})))
    pg.goto(URL); pg.wait_for_timeout(400)
    ok("tocar: solo el que contiene el texto", pg.evaluate("window.__c") == ["ok"], pg.evaluate("window.__c"))
    pg.evaluate("var b=document.createElement('button');b.className='tarde';b.textContent='Aceptar todo';document.body.appendChild(b)")
    pg.wait_for_timeout(500)
    ok("tocar: lo que aparece después", pg.evaluate("window.__c") == ["ok", "tarde"], pg.evaluate("window.__c"))
    pg.wait_for_timeout(500)
    ok("tocar: no repite el mismo elemento", pg.evaluate("window.__c").count("ok") == 1)
    ctx.close()
    ctx = b.new_context(); pg = ctx.new_page(); pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
    pg.add_init_script(CLICK)
    pg.add_init_script(guion(rellenar("tocar", {"selector": "button", "texto": "", "max": 1})))
    pg.goto(URL); pg.wait_for_timeout(300)
    ok("tocar: respeta el máximo", len(pg.evaluate("window.__c")) == 1, pg.evaluate("window.__c"))
    ctx.close()

    # ocultar: aguanta que la página lo vuelva a dibujar
    ctx, pg, e = abrir(b, rellenar("ocultar", {"selector": ".modal"}))
    ok("ocultar: display none", pg.evaluate("getComputedStyle(document.querySelector('.modal')).display") == "none")
    pg.evaluate("document.body.insertAdjacentHTML('beforeend','<div class=modal id=m2>otra</div>')")
    ok("ocultar: también lo que se dibuja después", pg.evaluate("getComputedStyle(document.getElementById('m2')).display") == "none")
    ctx.close()

    # quitar: borra, con filtro de texto y lo que aparece después
    ctx, pg, e = abrir(b, rellenar("quitar", {"selector": ".modal", "texto": "suscr"}))
    ok("quitar: borra el que encaja", pg.query_selector(".modal") is None)
    pg.evaluate("document.body.insertAdjacentHTML('beforeend','<div class=modal>Suscríbete otra vez</div><div class=modal>Otro</div>')")
    pg.wait_for_timeout(400)
    ok("quitar: borra el que reaparece y respeta el filtro", pg.evaluate("[].map.call(document.querySelectorAll('.modal'),function(x){return x.textContent})") == ["Otro"])
    ctx.close()

    # texto y atributo se mantienen si la página los reescribe
    ctx, pg, e = abrir(b, rellenar("texto", {"selector": "#p", "valor": 'dice "adiós" \\ y </script>'}))
    ok("texto: cambia (con comillas y barras)", pg.evaluate("document.getElementById('p').textContent") == 'dice "adiós" \\ y </script>')
    pg.evaluate("document.getElementById('p').textContent='la página lo cambia'")
    pg.wait_for_timeout(400)
    ok("texto: lo mantiene", pg.evaluate("document.getElementById('p').textContent") == 'dice "adiós" \\ y </script>')
    ctx.close()
    ctx, pg, e = abrir(b, rellenar("atributo", {"selector": "#enlace", "atributo": "href", "valor": "https://otro.test/"}))
    ok("atributo: lo pone", pg.evaluate("document.getElementById('enlace').getAttribute('href')") == "https://otro.test/")
    pg.evaluate("document.getElementById('enlace').setAttribute('href','/x')")
    pg.wait_for_timeout(400)
    ok("atributo: lo mantiene", pg.evaluate("document.getElementById('enlace').getAttribute('href')") == "https://otro.test/")
    ctx.close()

    # repetir: cada segundo, con máximo
    ctx = b.new_context(); pg = ctx.new_page(); pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
    pg.add_init_script(CLICK)
    pg.add_init_script(guion(rellenar("repetir", {"selector": ".ok", "texto": "", "segundos": 1, "max": 2})))
    pg.goto(URL); pg.wait_for_timeout(3500)
    ok("repetir: para en el máximo", len(pg.evaluate("window.__c") or []) == 2, pg.evaluate("window.__c"))
    ctx.close()

    # rellenar: escribe, avisa con input/change y no pisa lo que escribe el usuario después
    ctx = b.new_context(); pg = ctx.new_page(); pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
    pg.add_init_script("document.addEventListener('input',function(e){window.__i=(window.__i||0)+1;},true);")
    pg.add_init_script(guion(rellenar("rellenar", {"selector": "#campo", "valor": "hola mundo"})))
    pg.goto(URL); pg.wait_for_timeout(300)
    ok("rellenar: pone el valor", pg.evaluate("document.getElementById('campo').value") == "hola mundo")
    ok("rellenar: lanza input", (pg.evaluate("window.__i") or 0) >= 1)
    pg.fill("#campo", "mío"); pg.evaluate("document.body.appendChild(document.createElement('i'))"); pg.wait_for_timeout(400)
    ok("rellenar: no pisa lo que escribes", pg.evaluate("document.getElementById('campo').value") == "mío")
    ctx.close()

    # selector inválido: no rompe nada
    ctx, pg, e = abrir(b, rellenar("quitar", {"selector": "###", "texto": ""}))
    ok("selector inválido no rompe la página", pg.query_selector("#p") is not None and not [x for x in e if "SyntaxError" in x], e)
    ctx.close()
    b.close()

print("\n%d fallos" % len(fallos) if fallos else "\nTodo OK")
sys.exit(1 if fallos else 0)
