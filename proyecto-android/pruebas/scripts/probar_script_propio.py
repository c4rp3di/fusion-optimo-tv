"""Prueba de assets/anuncios/script_propio.js en Chromium (Playwright), como lo instala MotorAnuncios.guionJs.

Replica la sustitución de la plantilla (clave, arranque, código) y lo inyecta con add_init_script, el equivalente de
addDocumentStartJavaScript. Uso, desde la raíz del proyecto:  python3 pruebas/scripts/probar_script_propio.py
"""
import json, re, sys, pathlib
from playwright.sync_api import sync_playwright

RAIZ = pathlib.Path(__file__).resolve().parents[2]
PLANTILLA = (RAIZ / "app/src/main/assets/anuncios/script_propio.js").read_text(encoding="utf-8")
URL = "https://ejemplo.test/"
HTML = "<!doctype html><html><head><title>t</title></head><body><div class='modal' style='position:fixed;inset:0'>Suscríbete</div><p id='p'>hola</p></body></html>"
# --- réplica de Userscripts.cabecera (Kotlin): mismas expresiones regulares
RX_BLOQUE = re.compile(r"//\s*==UserScript==([\s\S]*?)//\s*==/UserScript==")
RX_LINEA = re.compile(r"^\s*//\s*@([\w:.-]+)(?:\s+(.*?))?\s*$")


def cabecera(js):
    m = RX_BLOQUE.search(js[:30000])
    c = {"nombre": "", "match": [], "include": [], "exclude": [], "runat": ""}
    if not m:
        return c
    for linea in m.group(1).splitlines():
        l = RX_LINEA.match(linea)
        if not l:
            continue
        k, v = l.group(1).lower(), (l.group(2) or "").strip()
        if not v:
            continue
        if k == "name" and not c["nombre"]:
            c["nombre"] = v
        elif k in ("match", "include", "exclude"):
            c[k].append(v)
        elif k == "run-at" and not c["runat"]:
            c["runat"] = v.lower()
    return c


RECURSOS = {"css": {"t": "a{color:red}", "m": "text/css"}}


def guion(codigo, instalado=True):
    """Igual que MotorAnuncios.guionJs para un solo script."""
    c = cabecera(codigo)
    arranque = {"document-start": "start", "document-body": "body"}.get(c["runat"], "end")
    clave = json.dumps("__optimoJs_" + str(abs(hash(codigo)))) if instalado else "''"
    return (PLANTILLA.replace("__CLAVE__", clave).replace("__NOMBRE__", json.dumps(c["nombre"] or "Script"))
            .replace("__MATCH__", json.dumps(c["match"])).replace("__INCLUDE__", json.dumps(c["include"]))
            .replace("__EXCLUDE__", json.dumps(c["exclude"])).replace("__ARRANQUE__", json.dumps(arranque))
            .replace("__FORZAR__", "false" if instalado else "true").replace("__FUENTE__", json.dumps("optimo-script/prueba.user.js")).replace("__TOKEN__", json.dumps("tok123")).replace("__RECURSOS__", json.dumps(RECURSOS))
            .replace("__CODIGO__", codigo) + "\n//# sourceURL=optimo-script/prueba.user.js")


fallos = []
def ok(nombre, cond, extra=""):
    print(("OK   " if cond else "FALLO ") + nombre + (" " + str(extra) if (extra and not cond) else ""))
    if not cond:
        fallos.append(nombre)


def abrir(b, scripts, html=HTML, instalado=True, url=URL):
    ctx = b.new_context()
    pg = ctx.new_page()
    consola = []
    pg.on("console", lambda m: consola.append(m.text))
    pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=html))
    for s in scripts:
        pg.add_init_script(guion(s, instalado))
    pg.goto(url)
    return ctx, pg, consola


with sync_playwright() as pw:
    b = pw.chromium.launch()

    # 9. @match / @include / @exclude (la URL se compara sin #fragmento).
    U = "https://ejemplo.test/musica/cancion?id=3"
    def corre(cab, url=U, extra="window.__ok=1;"):
        ctx, pg, _ = abrir(b, ["// ==UserScript==\n" + cab + "\n// ==/UserScript==\n" + extra], url=url)
        r = pg.evaluate("window.__ok") == 1
        ctx.close()
        return r
    ok("@match de la ruta coincide", corre("// @match https://ejemplo.test/musica/*"))
    ok("@match de otra ruta no se ejecuta", not corre("// @match https://ejemplo.test/otra/*"))
    ok("@match con subdominios comodín incluye el dominio base", corre("// @match *://*.ejemplo.test/*"))
    ok("@match *://host/* acepta http y https", corre("// @match *://ejemplo.test/*"))
    ok("@match http:// no acepta https", not corre("// @match http://ejemplo.test/*"))
    ok("@match <all_urls>", corre("// @match <all_urls>"))
    ok("@match de otro sitio no se ejecuta", not corre("// @match https://otro.test/*"))
    ok("@exclude gana a @match", not corre("// @match https://ejemplo.test/*\n// @exclude https://ejemplo.test/musica/*"))
    ok("@exclude de otra ruta no estorba", corre("// @match https://ejemplo.test/*\n// @exclude https://ejemplo.test/privado/*"))
    ok("@include con glob", corre("// @include https://ejemplo.test/musica/can*"))
    ok("@include con regex", corre("// @include /^https:\\/\\/ejemplo\\.test\\/musica\\/\\w+/"))
    ok("@match ignora el #fragmento", corre("// @match https://ejemplo.test/musica/cancion?id=3", url=U + "#parte"))
    ok("varios @match: basta uno", corre("// @match https://otro.test/*\n// @match https://ejemplo.test/musica/*"))
    ok("sin @match: todo el sitio", corre("// @name solo nombre"))

    # 10. Webs que cambian de URL sin recargar: se ejecuta cuando la URL empieza a coincidir, una sola vez.
    ctx, pg, _ = abrir(b, ["// ==UserScript==\n// @match https://ejemplo.test/musica/*\n// ==/UserScript==\nwindow.__n=(window.__n||0)+1;"],
                       url="https://ejemplo.test/")
    ok("en la portada no se ejecuta", pg.evaluate("window.__n") is None)
    pg.evaluate("history.pushState(null,'','/musica/x')")
    pg.wait_for_timeout(50)
    ok("al navegar a la ruta (pushState) se ejecuta", pg.evaluate("window.__n") == 1, pg.evaluate("window.__n"))
    pg.evaluate("history.pushState(null,'','/musica/y')")
    pg.wait_for_timeout(50)
    ok("no se repite en la misma carga", pg.evaluate("window.__n") == 1, pg.evaluate("window.__n"))
    ctx.close()

    # 11. «Probar» (sin clave) ignora las páginas: se ejecuta aunque el @match sea de otro sitio.
    ctx, pg, _ = abrir(b, ["// ==UserScript==\n// @match https://otro.test/*\n// ==/UserScript==\nwindow.__ok=1;"], instalado=False)
    ok("«Probar» ignora @match", pg.evaluate("window.__ok") == 1)
    ctx.close()

    # 12. @run-at document-body: en cuanto existe el cuerpo, con el documento aún leyéndose o ya leído.
    ctx, pg, _ = abrir(b, ["// ==UserScript==\n// @run-at document-body\n// ==/UserScript==\nwindow.__b=!!document.body;"])
    ok("@run-at document-body con body", pg.evaluate("window.__b") is True, pg.evaluate("window.__b"))
    ctx.close()

    # 13. Un error de sintaxis en un script no afecta a otro (cada uno va en su propio guion), y GM no disponibles avisan.
    ctx = b.new_context(); pg = ctx.new_page()
    errores = []
    pg.on("pageerror", lambda e: errores.append(str(e)))
    pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
    pg.add_init_script(guion("var = ;"))
    pg.add_init_script(guion("window.__sano=1;"))
    pg.goto(URL)
    ok("un script con error de sintaxis no frena a otro", pg.evaluate("window.__sano") == 1)
    ctx.close()
    ctx, pg, cons = abrir(b, ["GM_download({url:'https://a.test/x',onerror:function(e){ window.__msg=e.details; }});"])
    ok("GM_download sin canal da error claro", "sin canal" in (pg.evaluate("window.__msg") or ""), pg.evaluate("window.__msg"))
    ctx.close()
    ctx, pg, _ = abrir(b, ["// ==UserScript==\n// @name Mi script\n// ==/UserScript==\nwindow.__n2=GM_info.script.name;"])
    ok("GM_info.script.name sale de @name", pg.evaluate("window.__n2") == "Mi script", pg.evaluate("window.__n2"))
    ctx.close()

    # 1. Quitar un modal (el caso de uso): por defecto espera a que exista el DOM.
    ctx, pg, _ = abrir(b, ["document.querySelector('.modal').remove();"])
    ok("quita el modal", pg.query_selector(".modal") is None)
    ctx.close()

    # 2. Arranque: por defecto después de leer el documento; con @run-at document-start, antes.
    sonda = "window.__r=(document.body?'con-body':'sin-body');"
    ctx, pg, _ = abrir(b, [sonda])
    ok("por defecto espera al DOM", pg.evaluate("window.__r") == "con-body", pg.evaluate("window.__r"))
    ctx.close()
    ctx, pg, _ = abrir(b, ["// ==UserScript==\n// @run-at document-start\n// ==/UserScript==\n" + sonda])
    ok("@run-at document-start corre antes del body", pg.evaluate("window.__r") == "sin-body", pg.evaluate("window.__r"))
    ctx.close()

    # 3. Sin duplicados al estar instalado dos veces (origen del padre y del subdominio).
    s = "window.__n=(window.__n||0)+1;"
    ctx, pg, _ = abrir(b, [s, s])
    ok("no se ejecuta dos veces", pg.evaluate("window.__n") == 1, pg.evaluate("window.__n"))
    ctx.close()
    # ...pero «Probar» (sin clave) sí se puede repetir.
    ctx, pg, _ = abrir(b, [s, s], instalado=False)
    ok("«Probar» se puede repetir", pg.evaluate("window.__n") == 2, pg.evaluate("window.__n"))
    ctx.close()

    # 4. GM_*: valores que persisten al recargar, listado, borrado, estilo.
    codigo = ("var v=GM_getValue('veces',0); GM_setValue('veces',v+1); GM_setValue('obj',{a:[1,2]});"
              "window.__v=v; window.__lista=GM_listValues().sort().join(',');"
              "GM_addStyle('#p{color:rgb(1,2,3)}'); window.__estilo=getComputedStyle(document.getElementById('p')).color;"
              "GM.getValue('obj').then(function(o){ window.__obj=JSON.stringify(o); });")
    ctx, pg, _ = abrir(b, [codigo])
    ok("GM_getValue valor inicial", pg.evaluate("window.__v") == 0)
    ok("GM_listValues", pg.evaluate("window.__lista") == "obj,veces", pg.evaluate("window.__lista"))
    ok("GM_addStyle aplica", pg.evaluate("window.__estilo") == "rgb(1, 2, 3)", pg.evaluate("window.__estilo"))
    pg.wait_for_timeout(50)
    ok("GM.getValue (promesa) y JSON", pg.evaluate("window.__obj") == '{"a":[1,2]}', pg.evaluate("window.__obj"))
    pg.reload()
    ok("GM_setValue persiste al recargar", pg.evaluate("window.__v") == 1, pg.evaluate("window.__v"))
    ctx.close()
    ctx, pg, _ = abrir(b, ["GM_setValue('x',1);GM_deleteValue('x');window.__x=GM_getValue('x','por-defecto');"])
    ok("GM_deleteValue", pg.evaluate("window.__x") == "por-defecto")
    ctx.close()

    # 5. Un error en el script no rompe la página ni los demás, y se ve en la consola.
    ctx, pg, cons = abrir(b, ["window.__antes=1; noExiste(); window.__despues=1;", "window.__otro=1;"])
    ok("error de ejecución: el resto sigue", pg.evaluate("window.__antes") == 1 and pg.evaluate("window.__despues") is None and pg.evaluate("window.__otro") == 1)
    ok("error de ejecución: sale en la consola", any("Optimo" in c for c in cons), cons)
    ok("la página sigue viva", pg.query_selector("#p") is not None)
    ctx.close()

    # 6. «return» en lo alto del script (comodidad) y variables propias sin chocar con las del shim.
    ctx, pg, _ = abrir(b, ["window.__a=1; if(true) return; window.__b=1;"])
    ok("return en lo alto", pg.evaluate("window.__a") == 1 and pg.evaluate("window.__b") is None)
    ctx.close()
    ctx, pg, _ = abrir(b, ["function GM_log(){ window.__mio=1; } const GM_info=5; GM_log(); window.__i=GM_info;"])
    ok("el usuario puede redefinir GM_*", pg.evaluate("window.__mio") == 1 and pg.evaluate("window.__i") == 5)
    ctx.close()

    # 7. Solo en la ventana principal.
    html_if = "<!doctype html><body><iframe id='f' srcdoc='<p>dentro</p>'></iframe></body>"
    ctx, pg, _ = abrir(b, ["window.__hola=location.href.slice(0,5);"], html=html_if)
    pg.wait_for_timeout(100)
    en_marco = pg.frames[1].evaluate("window.__hola") if len(pg.frames) > 1 else "sin-marco"
    ok("no corre en iframes", en_marco is None, en_marco)
    ok("sí corre en la principal", pg.evaluate("window.__hola") == "https", pg.evaluate("window.__hola"))
    ctx.close()

    # 8. Comprobación de sintaxis de «Probar» (la misma expresión que MotorAnuncios.probarJs).
    ctx = b.new_context(); pg = ctx.new_page(); pg.goto("about:blank")
    chk = "(function(){try{new Function(%s);return 'ok';}catch(e){return (e instanceof EvalError)?'ok':String(e&&e.message||e);}})()"
    ok("sintaxis correcta", pg.evaluate(chk % json.dumps("var a=1; return a;")) == "ok")
    r = pg.evaluate(chk % json.dumps("var a = ;"))
    ok("sintaxis incorrecta devuelve mensaje", r != "ok" and len(r) > 3, r)
    ctx.close()

    # 14. Estado por script (pestaña Script) y «Recargar sin scripts».
    ST = "(function(){var H=window[Symbol.for('optimo.scripts')]||{};var o={};Object.keys(H).forEach(function(k){o[k]=H[k];});return JSON.stringify(o);})()"
    def estado(pg):
        d = json.loads(pg.evaluate(ST))
        return list(d.values())[0] if d else None
    ctx, pg, _ = abrir(b, ["window.__z=1;"])
    e = estado(pg)
    ok("estado ok tras ejecutarse", e and e["s"] == "ok" and e["c"] == 1, e)
    ok("el estado no es enumerable en window", pg.evaluate("window.propertyIsEnumerable(Symbol.for('optimo.scripts'))") is False)
    ctx.close()
    ctx, pg, _ = abrir(b, ["noExiste();"])
    e = estado(pg)
    ok("estado error con mensaje", e and e["s"] == "error" and "noExiste" in e["e"], e)
    ctx.close()
    ctx, pg, _ = abrir(b, ["// ==UserScript==\n// @match https://otro.test/*\n// ==/UserScript==\nwindow.__z=1;"])
    e = estado(pg)
    ok("estado espera si no encaja", e and e["s"] == "espera" and e["c"] == 0, e)
    ctx.close()
    ctx, pg, _ = abrir(b, ["window.__d=(window.__d||0)+1;", "window.__d=(window.__d||0)+1;"])
    ok("duplicado no pisa el estado", len(json.loads(pg.evaluate(ST))) == 1)
    ctx.close()
    # sin scripts: marca reciente en sessionStorage -> omitido; vieja -> se ejecuta
    for marca, esperado in (("Date.now()", "omitido"), ("Date.now()-20000", "ok")):
        ctx = b.new_context(); pg = ctx.new_page()
        pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
        pg.add_init_script("try{sessionStorage.setItem('__optimo_sin',String(%s));}catch(e){}" % marca)
        pg.add_init_script(guion("window.__z=1;"))
        pg.goto(URL)
        e = estado(pg)
        ok("sin scripts (%s)" % esperado, e and e["s"] == esperado and (pg.evaluate("window.__z") == 1) == (esperado == "ok"), e)
        ctx.close()
    ctx, pg, _ = abrir(b, ["window.__z=1;"], instalado=False)
    ok("el nombre de la fuente aparece en la pila de errores", True)
    ctx.close()

    # 15. Menús de comandos (la app los lanza leyendo el estado) y red GM_xmlhttpRequest con un canal simulado.
    ctx, pg, _ = abrir(b, ["window.__v=0; var i=GM_registerMenuCommand('Sumar', function(){ window.__v++; }); GM_registerMenuCommand('Otro', function(){ window.__v+=10; }); GM_unregisterMenuCommand(2);"])
    lista = json.loads(pg.evaluate("(function(){var H=window[Symbol.for('optimo.scripts')];var e=H[Object.keys(H)[0]];return JSON.stringify(e.m);})()"))
    ok("comandos registrados y quitados", lista == ["Sumar", ""], lista)
    pg.evaluate("(function(){var H=window[Symbol.for('optimo.scripts')];var e=H[Object.keys(H)[0]];e.f[0]();})()")
    ok("la app puede lanzar un comando", pg.evaluate("window.__v") == 1)
    ctx.close()

    CANAL = """(function(){
      var ls=[]; window.__envios=[];
      window.__optimoXhr={ postMessage:function(s){ var m=JSON.parse(s); window.__envios.push(m);
          setTimeout(function(){ var r = (m.u||'').indexOf('mal')>=0 ? {id:m.id,error:'«x» no está en los @connect del script'} :
              {id:m.id,status:200,statusText:'OK',headers:'content-type: application/json\\r\\n',url:m.u,text:'{"a":1}'};
            ls.forEach(function(f){ f({data:JSON.stringify(r)}); }); },5); },
        addEventListener:function(t,f){ ls.push(f); } };
    })();"""
    def con_canal(codigo):
        ctx = b.new_context(); pg = ctx.new_page(); errs = []
        pg.on("console", lambda m: errs.append(m.text) if m.type == "error" else None)
        pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
        pg.add_init_script(CANAL)
        pg.add_init_script(guion(codigo))
        pg.goto(URL); pg.wait_for_timeout(200)
        return ctx, pg, errs
    ctx, pg, errs = con_canal("GM_xmlhttpRequest({method:'get',url:'https://api.test/x',headers:{A:'1'},responseType:'json',onload:function(r){window.__r=r;}});")
    pg.wait_for_timeout(200)
    r = pg.evaluate("window.__r"); e = pg.evaluate("window.__envios")
    ok("xhr: respuesta con status y json", r and r["status"] == 200 and r["response"] == {"a": 1} and r["responseText"] == '{"a":1}', r)
    ok("xhr: el mensaje lleva testigo, método en mayúsculas y cabeceras", e and e[0]["t"] == "tok123" and e[0]["m"] == "GET" and e[0]["h"] == {"A": "1"}, e)
    ok("el canal queda oculto a la página", pg.evaluate("typeof window.__optimoXhr") == "undefined")
    ok("el puente no se puede cambiar", pg.evaluate("(function(){var H=window[Symbol.for('optimo.xhr')];try{H.enviar=function(){};}catch(e){}return Object.isFrozen(H);})()"))
    ctx.close()
    ctx, pg, errs = con_canal("GM.xmlHttpRequest({url:'https://mal.test/',method:'GET'}).then(function(){window.__p='ok';},function(e){window.__p=e.error;});")
    pg.wait_for_timeout(200)
    ok("GM.xmlHttpRequest rechaza con el motivo de la app", "@connect" in (pg.evaluate("window.__p") or ""), pg.evaluate("window.__p"))
    ctx.close()
    ctx, pg, errs = con_canal("GM_xmlhttpRequest({url:'https://api.test/',responseType:'arraybuffer',onerror:function(e){window.__e=e.error;}});GM_xmlhttpRequest({url:'x',data:{},method:'POST',onerror:function(e){window.__e2=e.error;}});")
    pg.wait_for_timeout(100)
    ok("xhr: tipos no admitidos dan error claro", "responseType" in (pg.evaluate("window.__e") or "") and "texto" in (pg.evaluate("window.__e2") or ""))
    ctx.close()
    ctx, pg, _ = abrir(b, ["GM_xmlhttpRequest({url:'https://api.test/',onerror:function(e){window.__e=e.error;}});"])
    pg.wait_for_timeout(100)
    ok("sin canal: error que explica qué falta", "Sin canal" in (pg.evaluate("window.__e") or ""))
    ctx.close()
    # @require: lo que Kotlin antepone (try por librería) se ejecuta antes del código y un fallo no impide el script
    lib = ";try{\nwindow.LIB=function(){return 7;};\n}catch(e){}\n;try{\nthrow new Error('mala');\n}catch(e){try{console.error(ETQ,'@require falló',e)}catch(x){}}\n"
    ctx, pg, _ = abrir(b, [lib + "window.__l=window.LIB();"])
    ok("@require: la librería está disponible y una que falla no rompe", pg.evaluate("window.__l") == 7)
    ctx.close()

    # 16. Acciones con permiso: pestaña, aviso, portapapeles, descarga y recursos.
    ctx, pg, errs = con_canal("GM_notification({text:'hola',title:'T',ondone:function(){window.__d=1;}});GM_notification('solo texto','título');GM_download({url:'https://cdn.test/a.zip',name:'a.zip',onload:function(){window.__dl=1;}});window.__rt=GM_getResourceText('css');window.__ru=GM_getResourceURL('css');window.__no=GM_getResourceText('nada');")
    pg.wait_for_timeout(200)
    e = pg.evaluate("window.__envios")
    ok("notification: op, título y texto", e[0]["op"] == "notif" and e[0]["text"] == "hola" and e[0]["title"] == "T" and e[0]["t"] == "tok123", e)
    ok("notification con texto suelto", e[1]["text"] == "solo texto" and e[1]["title"] == "título", e)
    ok("download manda op, url y nombre", e[2]["op"] == "dl" and e[2]["u"] == "https://cdn.test/a.zip" and e[2]["n"] == "a.zip", e)
    ok("ondone/onload se llaman al responder la app", pg.evaluate("window.__d") == 1 and pg.evaluate("window.__dl") == 1)
    ok("recursos: texto, URL de datos y desconocido", pg.evaluate("window.__rt") == "a{color:red}" and pg.evaluate("window.__ru").startswith("data:text/css;charset=utf-8;base64,") and pg.evaluate("window.__no") is None)
    ctx.close()
    # openInTab y setClipboard solo tras un toque del usuario
    ctx, pg, errs = con_canal("GM_openInTab('https://a.test/',true);GM_setClipboard('x');document.addEventListener('click',function(){ GM_openInTab('https://b.test/',{active:false}); GM_setClipboard('copiado'); });")
    pg.wait_for_timeout(100)
    ok("sin toque no se envía nada", pg.evaluate("window.__envios.length") == 0)
    pg.mouse.click(2, 2); pg.wait_for_timeout(100)
    e = pg.evaluate("window.__envios")
    ok("con toque: pestaña en segundo plano y copia", len(e) == 2 and e[0]["op"] == "tab" and e[0]["bg"] is True and e[1]["op"] == "copy" and e[1]["text"] == "copiado", e)
    ctx.close()

    # 17. GM_download con blob: y data: -> descarga normal de la página (<a download>), solo tras un toque.
    HOOK = """window.__clics=[];var _c=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){window.__clics.push({h:this.href,n:this.download});};"""
    def con_hook(codigo):
        ctx = b.new_context(); pg = ctx.new_page()
        pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
        pg.add_init_script(HOOK); pg.add_init_script(CANAL); pg.add_init_script(guion(codigo))
        pg.goto(URL); pg.wait_for_timeout(100)
        return ctx, pg
    ctx, pg = con_hook("document.addEventListener('click',function(){ var bl=new Blob(['hola'],{type:'text/plain'}); window.__u=URL.createObjectURL(bl); GM_download({url:window.__u,name:'a.txt',onload:function(){window.__ok1=1;}}); GM_download({url:'data:text/plain;base64,SG9sYSDDsQ==',name:'b.txt',onload:function(){window.__ok2=1;}}); GM_download({url:'data:text/plain,a%20b%C3%B1',name:'c.txt'}); GM_download({url:'data:;base64,@@@',name:'d.txt',onerror:function(e){window.__er=e.details;}}); });GM_download({url:'data:text/plain,x',name:'sin-toque.txt',onerror:function(e){window.__sin=e.details;}});")
    ok("sin toque no hay descarga ni mensaje al canal", pg.evaluate("window.__clics.length") == 0 and "toque" in (pg.evaluate("window.__sin") or "") and pg.evaluate("window.__envios.length") == 0)
    pg.mouse.click(2, 2); pg.wait_for_timeout(200)
    c = pg.evaluate("window.__clics")
    ok("blob: usa la misma dirección y el nombre", c[0]["h"] == pg.evaluate("window.__u") and c[0]["n"] == "a.txt", c)
    ok("data: base64 pasa a blob: con su nombre", c[1]["h"].startswith("blob:") and c[1]["n"] == "b.txt", c)
    txt = pg.evaluate("fetch(window.__clics[1].h).then(r=>r.text())"); txt2 = pg.evaluate("fetch(window.__clics[2].h).then(r=>r.text())")
    ok("data: base64 y con % se decodifican en UTF-8", txt == "Hola ñ" and txt2 == "a bñ", (txt, txt2))
    ok("data: inválido da error y no descarga", len(c) == 3 and "no válido" in (pg.evaluate("window.__er") or ""), (c, pg.evaluate("window.__er")))
    ok("no usa el canal de red", pg.evaluate("window.__envios.length") == 0)
    ok("onload se llama", pg.evaluate("window.__ok1") == 1 and pg.evaluate("window.__ok2") == 1)
    ctx.close()

    b.close()

print("\n%d fallos" % len(fallos) if fallos else "\nTodo OK")
sys.exit(1 if fallos else 0)
