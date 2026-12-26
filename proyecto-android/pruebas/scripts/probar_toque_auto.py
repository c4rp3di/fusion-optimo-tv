"""Prueba de assets/anuncios/toque_auto.js (la búsqueda del elemento del «Toque automático») en Chromium con Playwright,
y del patrón que sugiere «Bloquear URL» (réplica en Python de DevFormato.patronUrl).

Lo que no se puede probar aquí: el MotionEvent real al WebView (ToqueAuto.kt). Aquí se comprueba que el punto devuelto cae sobre el
elemento: con page.touchscreen.tap, un toque de verdad (isTrusted), el aviso con «solo acepta toques reales» se cierra.
Uso, desde la raíz del proyecto:  python3 pruebas/scripts/probar_toque_auto.py
"""
import json, pathlib, sys
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
PLANTILLA = (RAIZ / "app/src/main/assets/anuncios/toque_auto.js").read_text(encoding="utf-8")
URL = "https://ejemplo.test/"
fallos = []

def ok(nombre, cond, extra=""):
    print(("OK   " if cond else "FALLO ") + nombre + (" " + str(extra) if (extra and not cond) else ""))
    if not cond:
        fallos.append(nombre)

def buscar(reglas):
    return PLANTILLA.replace("__REGLAS__", json.dumps(reglas))

def pagina(cuerpo):
    return "<!doctype html><body style='margin:0'>" + cuerpo + "</body>"

def servir(html):
    def f(route):
        route.fulfill(status=200, content_type="text/html; charset=utf-8", body=html)
    return f

# --- patrón sugerido por «Bloquear URL» (misma lógica que DevFormato.patronUrl / pareceHash)
def parece_hash(t):
    if len(t) < 6 or not any(c.isdigit() for c in t):
        return False
    if all(c in "0123456789abcdef" for c in t):
        return len(t) >= 8
    return any(c.isupper() for c in t) and any(c.islower() for c in t)

def patron_url(url):
    seg = urlparse(url).path.rstrip("/").split("/")[-1]
    if not seg:
        return urlparse(url).hostname or ""
    nombre = seg.rsplit(".", 1)[0] if "." in seg else seg
    for i in range(1, len(nombre)):
        if nombre[i] in "-_." and parece_hash(nombre[i + 1:]):
            return nombre[: i + 1]
    return nombre

casos_patron = {
    "https://static3.songsterr.com/assets/ConstraintsModal-lpai5NADDAqLGxNW.js": "ConstraintsModal-",
    "https://static3.songsterr.com/assets/ConstraintsModal-1a48b7b304.css": "ConstraintsModal-",
    "https://static3.songsterr.com/assets/referenceToneAudio-D0hqAc-Cscr_JAVD.js": "referenceToneAudio-",
    "https://static3.songsterr.com/assets/split-BFpT4JKLwg5nRaQ5.js": "split-",
    "https://www.songsterr.com/favicon.ico": "favicon",
    "https://ejemplo.test/js/vendor-react-abc123.js": "vendor-react-abc123",
    "https://ejemplo.test/js/mi-script-cargador.js": "mi-script-cargador",
    "https://ejemplo.test/": "ejemplo.test",
}
for u, esperado in casos_patron.items():
    ok("patrón sugerido para " + u.split("/")[-1], patron_url(u) == esperado, patron_url(u))

with sync_playwright() as pw:
    b = pw.chromium.launch()

    def abrir(html, ancho=360, alto=640):
        ctx = b.new_context(has_touch=True, viewport={"width": ancho, "height": alto})
        pg = ctx.new_page()
        pg.route("**/*", servir(html))
        pg.goto(URL)
        return ctx, pg

    def correr(pg, reglas):
        r = pg.evaluate(buscar(reglas))
        return json.loads(r) if r else None

    base = ("<div id='m' style='position:fixed;left:-60px;top:100px;width:300px;background:#333'>Usar Síntesis"
            "<p>O <a id='l' href='' style='display:inline-block;width:200px'>continuar con pausas de sincronización</a></p></div>")

    # 1. Por texto, con el aviso saliéndose por la izquierda: el punto cae en la parte visible, sobre el enlace.
    ctx, pg = abrir(pagina(base))
    o = correr(pg, [{"t": "Continuar  con PAUSAS de sincronización", "s": ""}])
    ok("encuentra por texto (sin mayúsculas ni espacios dobles)", o is not None)
    if o:
        ok("el punto está dentro de la pantalla", 0 <= o["x"] <= 360 and 0 <= o["y"] <= 640, o)
        ok("el punto cae sobre el enlace", pg.evaluate("(p)=>document.elementFromPoint(p[0],p[1]).id", [o["x"], o["y"]]) == "l")
        ok("devuelve el tamaño de lo visible (W, H)", o["W"] == 360 and o["H"] == 640, o)
    ctx.close()

    # 2. El más interior: coincide el texto del <p> y del <a>, se toca el <a>.
    ctx, pg = abrir(pagina(base))
    o = correr(pg, [{"t": "pausas de sincronización", "s": "p, a"}])
    ok("prefiere el elemento más interior", o is not None and pg.evaluate("(p)=>document.elementFromPoint(p[0],p[1]).tagName", [o["x"], o["y"]]) == "A", o)
    ctx.close()

    # 3. Toque real: un aviso que solo acepta toques de verdad (isTrusted) se cierra al tocar en el punto devuelto.
    html = pagina(base + "<script>l.addEventListener('click',function(e){e.preventDefault(); if(e.isTrusted) m.remove();});</script>")
    ctx, pg = abrir(html)
    o = correr(pg, [{"t": "pausas de sincronización", "s": ""}])
    ok("(control) un clic simulado no lo cierra", (pg.evaluate("document.getElementById('l').click()"), pg.query_selector("#m") is not None)[1])
    if o:
        pg.touchscreen.tap(o["x"], o["y"])
        pg.wait_for_timeout(300)
        ok("un toque real en el punto devuelto lo cierra", pg.query_selector("#m") is None)
    ctx.close()

    # 4. Tapado por una capa: no se toca (el toque caería en la capa, no en el elemento).
    ctx, pg = abrir(pagina(base.replace("</div>", "<div style='position:absolute;inset:0'></div></div>")))
    ok("tapado por una capa: no devuelve nada", correr(pg, [{"t": "pausas de sincronización", "s": ""}]) is None)
    ctx.close()

    # 5. Ocultos o sin tamaño: se ignoran.
    for nombre, estilo in [("display:none", "display:none"), ("visibility:hidden", "visibility:hidden"), ("opacity:0", "opacity:0"), ("pointer-events:none", "pointer-events:none"), ("sin tamaño", "width:0;height:0;overflow:hidden;padding:0;display:block")]:
        ctx, pg = abrir(pagina("<a href='#' style='%s'>Cerrar aviso</a>" % estilo))
        ok("ignora " + nombre, correr(pg, [{"t": "cerrar aviso", "s": ""}]) is None)
        ctx.close()

    # 6. Fuera de la pantalla (hay que hacer scroll): no se toca.
    ctx, pg = abrir(pagina("<div style='height:2000px'></div><button>Aceptar todo</button>"))
    ok("fuera de la pantalla: nada", correr(pg, [{"t": "aceptar todo", "s": ""}]) is None)
    pg.evaluate("window.scrollTo(0, 3000)")
    ok("tras hacer scroll, sí", correr(pg, [{"t": "aceptar todo", "s": ""}]) is not None)
    ctx.close()

    # 7. Por selector, con y sin texto; selector inválido no rompe; varias reglas (gana la primera que encuentra).
    html = pagina("<button id='a' class='cerrar'>Uno</button><button id='b' class='cerrar'>Dos</button>")
    ctx, pg = abrir(html)
    o = correr(pg, [{"t": "", "s": "#b"}])
    ok("por selector", o is not None and pg.evaluate("(p)=>document.elementFromPoint(p[0],p[1]).id", [o["x"], o["y"]]) == "b")
    o = correr(pg, [{"t": "dos", "s": ".cerrar"}])
    ok("selector y texto a la vez", o is not None and pg.evaluate("(p)=>document.elementFromPoint(p[0],p[1]).id", [o["x"], o["y"]]) == "b")
    ok("selector inválido: no falla, devuelve nada", correr(pg, [{"t": "", "s": "###"}]) is None)
    o = correr(pg, [{"t": "", "s": "###"}, {"t": "uno", "s": ""}])
    ok("una regla mala no impide las demás", o is not None and o["i"] == 1, o)
    ok("sin coincidencias: nada", correr(pg, [{"t": "no existe", "s": ""}]) is None)
    ctx.close()

    # 8. Texto por aria-label / value (botones sin texto visible).
    ctx, pg = abrir(pagina("<button aria-label='Cerrar' style='width:30px;height:30px'></button><input type='button' value='Aceptar' style='width:80px;height:30px'>"))
    ok("por aria-label", correr(pg, [{"t": "cerrar", "s": ""}]) is not None)
    ok("por value de un input", correr(pg, [{"t": "aceptar", "s": ""}]) is not None)
    ctx.close()

    # 9. Aviso de la página (toque_senal.js): una señal sin datos cuando cambia algo, con espera para no saturar.
    SENAL = (RAIZ / "app/src/main/assets/anuncios/toque_senal.js").read_text(encoding="utf-8")
    CANAL = "window.__cuenta=0;window.__datos=[];window.__optimoToque={postMessage:function(m){window.__cuenta++;window.__datos.push(m);}};"

    def abrir_senal(html, con_canal=True):
        ctx = b.new_context()
        pg = ctx.new_page()
        pg.route("**/*", servir(html))
        if con_canal:
            pg.add_init_script(CANAL)
        pg.add_init_script(SENAL)
        pg.goto(URL)
        return ctx, pg

    ctx, pg = abrir_senal(pagina("<p>hola</p>"))
    pg.wait_for_timeout(300)
    n0 = pg.evaluate("window.__cuenta")
    ok("avisa al cargar la página", n0 >= 1, n0)
    pg.evaluate("setTimeout(function(){var d=document.createElement('div');d.id='aviso';document.body.appendChild(d);},50)")
    pg.wait_for_timeout(400)
    ok("avisa cuando aparece un elemento", pg.evaluate("window.__cuenta") > n0, pg.evaluate("window.__cuenta"))
    ok("la señal no lleva datos de la página", all(d == "1" for d in pg.evaluate("window.__datos")), pg.evaluate("window.__datos"))
    n1 = pg.evaluate("window.__cuenta")
    pg.evaluate("for(var i=0;i<500;i++){var e=document.createElement('i');document.body.appendChild(e);}")
    pg.wait_for_timeout(500)
    ok("500 cambios seguidos: pocas señales (agrupadas)", pg.evaluate("window.__cuenta") - n1 <= 3, pg.evaluate("window.__cuenta") - n1)
    pg.evaluate("document.getElementById('aviso').style.display='none'")
    n2 = pg.evaluate("window.__cuenta")
    pg.wait_for_timeout(300)
    ok("avisa también al cambiar un atributo (visible/oculto)", pg.evaluate("window.__cuenta") > n2)
    ctx.close()

    ctx, pg = abrir_senal(pagina("<p>hola</p>"), con_canal=False)
    pg.wait_for_timeout(200)
    ok("sin canal (sitio sin reglas) no hace nada ni falla", pg.evaluate("typeof window.__optimoToque") == "undefined")
    ctx.close()

    html_if = pagina("<iframe id='f' srcdoc='<p>dentro</p>'></iframe>")
    ctx, pg = abrir_senal(html_if)
    pg.wait_for_timeout(300)
    en_marco = pg.frames[1].evaluate("window.__cuenta") if len(pg.frames) > 1 else None
    ok("no avisa desde iframes", en_marco in (None, 0), en_marco)
    ctx.close()

    b.close()

print("\n%d fallos" % len(fallos) if fallos else "\nTodo OK")
sys.exit(1 if fallos else 0)
