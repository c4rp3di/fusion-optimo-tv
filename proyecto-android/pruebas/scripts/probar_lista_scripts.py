"""Pestaña Script (1.84.0): la expresión VistaScripts.EXPR lista los scripts de la página (de archivo, en línea y dinámicos)."""
import re, json, sys
from pathlib import Path
from playwright.sync_api import sync_playwright

raiz = Path(__file__).resolve().parents[2]
kt = (raiz / "app/src/main/java/com/optimo/navegador/VistaScripts.kt").read_text(encoding="utf-8")
m = re.search(r'const val EXPR = (.*?)\n\n?\s*\}\n\}', kt, re.S)
trozos = re.findall(r'"((?:[^"\\]|\\.)*)"', m.group(1))
expr = "".join(t.encode().decode("unicode_escape") if False else t.replace('\\"', '"').replace("\\\\", "\\") for t in trozos)
ok = True
def check(c, msg):
    global ok
    print(("OK   " if c else "FALLO ") + msg)
    ok = ok and c

with sync_playwright() as p:
    b = p.chromium.launch()
    pg = b.new_page()
    pg.route("**/*", lambda r: r.fulfill(
        status=200, content_type="application/javascript" if r.request.url.endswith(".js") else "text/html; charset=utf-8",
        body="window.__x=(window.__x||0)+1;" if r.request.url.endswith(".js") else
        "<html><head><script src='/a.js' async></script><script type='module'>window.__m=1</script></head><body><script>window.__i=1;</script>"
        "<script>var s=document.createElement('script');s.src='/dinamico.js';document.head.appendChild(s);s.onload=function(){s.remove();window.__listo=1};</script></body></html>"))
    pg.goto("http://sitio.test/")
    pg.wait_for_function("window.__listo===1")
    r = json.loads(pg.evaluate(expr))
    l = r["l"]
    urls = [x["u"] for x in l if x["u"]]
    check(r["u"] == "http://sitio.test/", "devuelve la URL de la página")
    check("http://sitio.test/a.js" in urls, "script de archivo listado")
    check(any(x["u"].endswith("a.js") and x["a"] == 1 for x in l), "marca async")
    check(any(x["u"] == "" and x["m"] == 1 for x in l), "módulo en línea detectado")
    check(any(x["u"] == "" and x["n"] > 10 for x in l), "script en línea con su tamaño")
    check(any(x["u"].endswith("dinamico.js") and x.get("x") == 1 for x in l), "script dinámico ya retirado del documento (por performance)")
    check(len(urls) == len(set(urls)), "sin duplicados")
    b.close()
print("Todo OK" if ok else "HAY FALLOS")
sys.exit(0 if ok else 1)
