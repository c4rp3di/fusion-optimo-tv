"""Prueba del script de descargas blob: en webs normales (AppLocal.GUION_WEB). Simula el puente de la app con un objeto falso.
Uso: python3 probar_descarga_web.py app/src/main/java/com/optimo/navegador/AppLocal.kt"""
import sys, re, json, base64
from playwright.sync_api import sync_playwright
src = open(sys.argv[1], encoding="utf-8").read()
m = re.search(r'val GUION_WEB: String = """(.*?)"""', src, re.S)
GUION = m.group(1).replace("${NOMBRE_PUENTE}", "optimoDescarga")
PUENTE = "window.__msgs=[]; window.optimoDescarga={postMessage:function(x){window.__msgs.push(JSON.parse(x));},onmessage:null};"
fallos = []
def ok(c, t):
    print(("OK   " if c else "FALLO ") + t)
    if not c: fallos.append(t)
HTML = "<html><body><a id=a>x</a></body></html>"
with sync_playwright() as pw:
    b = pw.chromium.launch()
    ctx = b.new_context(accept_downloads=False)
    pg = ctx.new_page()
    pg.route("http://s.test/**", lambda r: r.fulfill(status=200, content_type="text/html", body=HTML))
    pg.add_init_script(PUENTE); pg.add_init_script(GUION)
    pg.goto("http://s.test/")
    ok(pg.evaluate("window.__optimoWeb===1"), "el script se instala una sola vez")
    # la web crea un blob, pulsa el enlace y lo revoca enseguida (lo que hacen muchas webs)
    pg.evaluate("""()=>{ const b=new Blob(['hola mundo ñ'],{type:'text/plain'}); const u=URL.createObjectURL(b);
        const a=document.createElement('a'); a.href=u; a.download='nota.txt'; document.body.appendChild(a); a.click(); URL.revokeObjectURL(u); window.__u=u; }""")
    pg.wait_for_timeout(200)
    pedir = [x for x in pg.evaluate("window.__msgs") if x.get("a") == "pedir"]
    # a.click() dispara el gancho de click() y el escuchador del documento: llegan dos avisos idénticos; la app los junta (removeAll por URL)
    ok(len(pedir) >= 1 and all(x == pedir[0] for x in pedir) and pedir[0]["u"].startswith("blob:") and pedir[0]["n"] == "nota.txt", "al pulsar el enlace avisa a la app (" + str(len(pedir)) + " avisos idénticos)")
    u = pg.evaluate("window.__u")
    # un mensaje sin 'go' y sin token no inicia nada
    pg.evaluate("window.optimoDescarga.onmessage({data:JSON.stringify({a:'x'})})"); pg.wait_for_timeout(100)
    ok(not [x for x in pg.evaluate("window.__msgs") if x.get("a") == "ini"], "un mensaje sin 'go' no inicia la transferencia")
    # la app confirma: el blob (ya revocado) se transfiere igualmente, porque el script lo recordó
    pg.evaluate("(u)=>window.optimoDescarga.onmessage({data:JSON.stringify({go:1,t:'T1',u:u,n:'nota.txt'})})", u); pg.wait_for_timeout(300)
    ini = [x for x in pg.evaluate("window.__msgs") if x.get("a") == "ini"]
    ok(len(ini) == 1 and ini[0]["t"] == "T1" and ini[0]["m"] == "text/plain" and ini[0]["s"] == len('hola mundo ñ'.encode()), "'ini' con token, tipo y tamaño: " + str(ini))
    pg.evaluate("window.optimoDescarga.onmessage({data:'ok'})"); pg.wait_for_timeout(300)
    dat = [x for x in pg.evaluate("window.__msgs") if x.get("a") == "dat"]
    ok(len(dat) == 1 and base64.b64decode(dat[0]["d"]).decode() == "hola mundo ñ" and dat[0]["t"] == "T1", "'dat' trae el contenido exacto")
    pg.evaluate("window.optimoDescarga.onmessage({data:'ok'})"); pg.wait_for_timeout(300)
    ok(any(x.get("a") == "fin" and x.get("t") == "T1" for x in pg.evaluate("window.__msgs")), "'fin' al terminar")
    # archivo grande: varios trozos
    pg.evaluate("""()=>{ window.__msgs=[]; const b=new Blob([new Uint8Array(2000000)]); window.__u2=URL.createObjectURL(b);
        const a=document.createElement('a'); a.href=window.__u2; a.download='g.bin'; document.body.appendChild(a); a.click(); }""")
    pg.wait_for_timeout(200); u2 = pg.evaluate("window.__u2")
    pg.evaluate("(u)=>window.optimoDescarga.onmessage({data:JSON.stringify({go:1,t:'T2',u:u,n:'g.bin'})})", u2); pg.wait_for_timeout(300)
    total = 0; trozos = 0
    for _ in range(6):
        pg.evaluate("window.optimoDescarga.onmessage({data:'ok'})"); pg.wait_for_timeout(250)
    msgs = pg.evaluate("window.__msgs")
    for x in msgs:
        if x.get("a") == "dat": trozos += 1; total += len(base64.b64decode(x["d"]))
    ok(total == 2000000 and trozos == 3 and any(x.get("a") == "fin" for x in msgs), f"2 MB en {trozos} trozos de 768 KB, {total} bytes, con 'fin'")
    # un blob que no es de la página y que no se recuerda -> 'err' (sin colgarse)
    pg.evaluate("window.__msgs=[]; window.optimoDescarga.onmessage({data:JSON.stringify({go:1,t:'T3',u:'blob:http://s.test/no-existe',n:'x'})})"); pg.wait_for_timeout(500)
    ok(any(x.get("a") == "err" and x.get("t") == "T3" for x in pg.evaluate("window.__msgs")), "blob inexistente: responde 'err'")
    # la API sigue funcionando para la web (createObjectURL devuelve blob: y revoke no falla)
    r = pg.evaluate("()=>{ const u=URL.createObjectURL(new Blob(['a'])); URL.revokeObjectURL(u); return u.startsWith('blob:'); }")
    ok(r, "URL.createObjectURL / revokeObjectURL siguen funcionando")
    b.close()
print("RESULTADO:", "TODO OK" if not fallos else str(len(fallos)) + " fallos")
sys.exit(1 if fallos else 0)
