"""Prueba la Autoprueba de Optimo en Chromium (Playwright), sin móvil.

Comprueba que la batería termina sin errores, que el informe se genera, que la segunda fase (enlaces limpios tras recargar) funciona,
que las expectativas dan OK/FALLO cuando el entorno imita a Optimo (región Japón, huella estricta, sin WebRTC...) y que el script
de usuario generado produce lo que la página espera.
Uso: python3 pruebas/autoprueba/probar_autoprueba.py
"""
import http.server, threading, os, sys, re, json
from urllib.parse import urlparse, parse_qs, urlencode
from playwright.sync_api import sync_playwright

AQUI = os.path.dirname(os.path.abspath(__file__))
fallos = []
FUERA = re.compile(r"^https?://(?!127\.0\.0\.1).*")
CON_CONSULTA = re.compile(r"^http://127\.0\.0\.1.*\?.*")

def comprobar(nombre, cond, extra=""):
    print(("OK   " if cond else "FALLA"), nombre, "" if cond else extra)
    if not cond:
        fallos.append(nombre)

class H(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *a, **k):
        super().__init__(*a, directory=AQUI, **k)
    def log_message(self, *a):
        pass

srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), H)
puerto = srv.server_address[1]
threading.Thread(target=srv.serve_forever, daemon=True).start()
URL = f"http://127.0.0.1:{puerto}/Autoprueba-Optimo.html"

# Imita lo que hace Optimo con huella estricta
SIMULA_ESTRICTA = """
(function(){
  function d(o,n,v){try{Object.defineProperty(o,n,{get:function(){return v;},configurable:true});}catch(e){}}
  d(Navigator.prototype,'globalPrivacyControl',true); d(Navigator.prototype,'doNotTrack','1');
  d(Navigator.prototype,'hardwareConcurrency',8); d(Navigator.prototype,'deviceMemory',8); d(Navigator.prototype,'connection',undefined);
  try{Object.defineProperty(Navigator.prototype,'getBattery',{value:undefined,configurable:true,writable:true});}catch(e){}
  try{Object.defineProperty(window,'RTCPeerConnection',{value:undefined,configurable:true,writable:true});}catch(e){}
  var oGI=CanvasRenderingContext2D.prototype.getImageData;
  CanvasRenderingContext2D.prototype.getImageData=function(){var im=oGI.apply(this,arguments);for(var i=0;i<im.data.length;i+=40){im.data[i]^=1;}return im;};
  MediaDevices.prototype.enumerateDevices=function(){return Promise.resolve([]);};
})();
"""

def limpia(route):
    u = urlparse(route.request.url)
    q = parse_qs(u.query, keep_blank_values=True)
    malo = lambda k: k.startswith("utm_") or k in ("fbclid", "gclid")
    if any(malo(k) for k in q):
        nq = {k: v[0] for k, v in q.items() if not malo(k)}
        route.fulfill(status=302, headers={"Location": u._replace(query=urlencode(nq)).geturl()})
    else:
        route.continue_()

def esperar_fin(page, ms=120000):
    page.wait_for_function("window.__autoprueba && window.__autoprueba.texto && window.__autoprueba.nuevo", timeout=ms)
    return page.evaluate("window.__autoprueba")

def lanzar(page):
    page.evaluate("window.__autoprueba=null")
    page.click("#iniciar")

with sync_playwright() as p:
    nav = p.chromium.launch()

    # 1. Entorno normal: debe terminar sin errores de código
    ctx = nav.new_context(locale="es-ES", timezone_id="Europe/Madrid")
    pg = ctx.new_page()
    errores = []
    pg.on("pageerror", lambda e: errores.append(str(e)))
    pg.route(FUERA, lambda r: r.abort())
    pg.route(CON_CONSULTA, limpia)
    GPT = open(os.path.join(AQUI, "..", "..", "app", "src", "main", "assets", "anuncios", "gpt.js"), encoding="utf-8").read()
    pg.route(re.compile(r"^https://securepubads\.g\.doubleclick\.net/tag/js/gpt\.js.*"),
             lambda r: r.fulfill(status=200, content_type="application/javascript", body=GPT))
    pg.goto(URL)
    pg.select_option("#esp_limpiar", "si")
    pg.select_option("#esp_prot", "activa")
    pg.select_option("#esp_emerg", "bloqueadas")
    pg.fill("#etiqueta", "prueba 1")
    lanzar(pg)
    r = esperar_fin(pg)
    res = r["res"]
    comprobar("termina y genera informe", "INFORME AUTOPRUEBA OPTIMO" in r["texto"])
    comprobar("sin errores de JavaScript en la página", not errores, str(errores))
    comprobar("todas las filas tienen estado final", all(v["e"] in ("ok", "fallo", "aviso", "info") for v in res.values()),
              str({k: v["e"] for k, v in res.items() if v["e"] not in ("ok", "fallo", "aviso", "info")}))
    comprobar("fase 2: enlaces limpios OK con redirección que limpia", res.get("enl_utm", {}).get("e") == "ok", str(res.get("enl_utm")))
    comprobar("el GPT sustituto de Optimo cuenta como protegido, no como real", res["blo_rastr"]["e"] == "ok" and "sustituido por el de Optimo" in res["blo_rastr"]["d"], str(res["blo_rastr"]))
    comprobar("window.open: termina con un veredicto y menciona el gesto", res["blo_open"]["e"] in ("ok", "fallo", "info") and "gesto" in res["blo_open"]["d"], str(res["blo_open"]))
    comprobar("voz: sin speechSynthesis no es aviso ni fallo", res["voz_sint"]["e"] in ("info", "ok", "aviso"), str(res["voz_sint"]))
    comprobar("coherencia de región OK", res["reg_coh"]["e"] == "ok", str(res["reg_coh"]))
    comprobar("script de usuario sin instalar → aviso, no fallo", res["us_script"]["e"] == "aviso", str(res["us_script"]))
    comprobar("la URL se limpia tras la fase 2", "utm_source" not in pg.url and "autoprueba" not in pg.url, pg.url)
    comprobar("el informe indica el nombre de la ejecución", "Ejecución: prueba 1" in r["texto"])

    # botón «Abrir ventana» con toque: debe abrir una ventana visible que carga (no la cierra al instante)
    with ctx.expect_page() as nueva:
        pg.click("#t_open")
    vent = nueva.value
    vent.wait_for_load_state()
    pg.wait_for_timeout(3000)
    comprobar("prueba con toque: la ventana se queda abierta y avisa de que cargó",
              not vent.is_closed() and "cargó" in pg.inner_text("#t_res") and "Ventana de prueba" in vent.inner_text("body"),
              pg.inner_text("#t_res"))
    vent.close()
    lanzar(pg)
    r2 = esperar_fin(pg)
    comprobar("segunda ejecución compara con la anterior", "Diferencias con la ejecución anterior (prueba 1" in r2["texto"], r2["texto"][-400:])

    # sin limpieza: sin expectativa → aviso; esperada → fallo
    pg.unroute(CON_CONSULTA)
    pg.select_option("#esp_limpiar", "?")
    lanzar(pg)
    r3 = esperar_fin(pg)
    comprobar("sin limpieza y sin expectativa → aviso", r3["res"]["enl_utm"]["e"] == "aviso", str(r3["res"]["enl_utm"]))
    pg.select_option("#esp_limpiar", "si")
    lanzar(pg)
    r4 = esperar_fin(pg)
    comprobar("sin limpieza y esperada → fallo", r4["res"]["enl_utm"]["e"] == "fallo", str(r4["res"]["enl_utm"]))
    ctx.close()

    # 2. Entorno que imita Optimo: Japón + huella estricta + Tor
    ctx = nav.new_context(locale="ja-JP", timezone_id="Asia/Tokyo")
    ctx.add_init_script(SIMULA_ESTRICTA)
    pg = ctx.new_page()
    pg.route(FUERA, lambda r: r.abort())
    pg.route(CON_CONSULTA, limpia)
    pg.goto(URL)
    pg.select_option("#esp_region", "Asia/Tokyo|ja-JP")
    pg.select_option("#esp_huella", "2")
    pg.select_option("#esp_proxy", "tor")
    lanzar(pg)
    r = esperar_fin(pg)
    for id_ in ("reg_coh", "reg_esp", "hue_gpc", "hue_bat", "hue_con", "hue_hw", "hue_canvas", "hue_dev", "hue_rtc"):
        comprobar("estricta+Japón: " + id_ + " OK", r["res"][id_]["e"] == "ok", str(r["res"][id_]))
    pg.select_option("#esp_region", "Europe/Berlin|de-DE")
    lanzar(pg)
    r = esperar_fin(pg)
    comprobar("región distinta a la elegida → fallo", r["res"]["reg_esp"]["e"] == "fallo", str(r["res"]["reg_esp"]))
    ctx.close()

    # 3. Sin protección pero se dice «estricta» → debe fallar
    ctx = nav.new_context(locale="es-ES", timezone_id="Europe/Madrid")
    pg = ctx.new_page()
    pg.route(FUERA, lambda r: r.abort())
    pg.route(CON_CONSULTA, limpia)
    pg.goto(URL)
    pg.select_option("#esp_huella", "2")
    lanzar(pg)
    r = esperar_fin(pg)
    comprobar("estricta esperada sin protección → canvas fallo", r["res"]["hue_canvas"]["e"] == "fallo", str(r["res"]["hue_canvas"]))
    comprobar("estricta esperada sin protección → GPC fallo", r["res"]["hue_gpc"]["e"] == "fallo", str(r["res"]["hue_gpc"]))
    ctx.close()

    # 3b. La ventana hija de la prueba de emergentes avisa por BroadcastChannel
    ctx = nav.new_context(locale="es-ES")
    a = ctx.new_page(); b = ctx.new_page()
    a.route(FUERA, lambda r: r.abort()); b.route(FUERA, lambda r: r.abort())
    a.goto(URL)
    a.evaluate("window.__v=false;var c=new BroadcastChannel('autoprueba');c.onmessage=function(e){if(e.data==='popup-vivo')window.__v=true;};0;")
    b.goto(URL + "?autoprueba_popup=1")
    a.wait_for_function("window.__v===true", timeout=5000)
    comprobar("la ventana hija avisa de que cargó", True)
    ctx.close()

    # 4. El script de usuario generado, con GM_* simulados
    ctx = nav.new_context(locale="es-ES")
    pg = ctx.new_page()
    pg.route(FUERA, lambda r: r.abort())
    pg.goto(URL)
    script = pg.evaluate("window.__autopruebaScript")
    comprobar("el script generado tiene @match con este sitio", f"@match        http://127.0.0.1:{puerto}/*" in script, script[:300])
    comprobar("el script generado declara @connect y @grant", "@connect      example.com" in script and "@grant        GM_xmlhttpRequest" in script)
    sim = """
    window.GM_info={script:{name:'Autoprueba de Optimo'}};
    var _v={};window.GM_setValue=function(k,v){_v[k]=v;};window.GM_getValue=function(k){return _v[k];};
    window.GM_xmlhttpRequest=function(o){setTimeout(function(){
      if(o.url.indexOf('example.com')>=0)o.onload({status:200});else o.onerror({error:'host no permitido en @connect'});},50);};
    """
    pg.evaluate(sim + script.split("// ==/UserScript==")[1])
    pg.wait_for_timeout(600)
    dato = json.loads(pg.evaluate("document.documentElement.getAttribute('data-optimo-autoprueba')"))
    estados = {x[0]: x[1] for x in dato["r"]}
    comprobar("script simulado: termina", dato["fin"] is True, str(dato))
    comprobar("script simulado: info, valores y red OK", estados.get("us_info") == "ok" and estados.get("us_valores") == "ok" and estados.get("us_red_ok") == "ok", str(estados))
    comprobar("script simulado: red no permitida bloqueada", estados.get("us_red_no") == "ok", str(estados))
    lanzar(pg)
    r = esperar_fin(pg, 60000)
    comprobar("la batería recoge los resultados del script", r["res"]["us_script"]["e"] == "ok" and r["res"]["us_red_no"]["e"] == "ok",
              str({k: v for k, v in r["res"].items() if k.startswith("us_")}))
    ctx.close()
    nav.close()

srv.shutdown()
print()
print("RESULTADO:", "TODO OK" if not fallos else f"{len(fallos)} fallos: {fallos}")
sys.exit(1 if fallos else 0)
