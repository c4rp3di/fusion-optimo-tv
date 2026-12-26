"""Prueba del modo lectura con voz: bloques, palabra marcada y toque para seguir. Uso: python3 probar_voz.py app/src/main/assets/lectura/lectura.js"""
import sys, json
from playwright.sync_api import sync_playwright
JS = open(sys.argv[1], encoding="utf-8").read().strip()
L = "Esta es una frase de ejemplo bastante larga para el artículo, con comas, y más texto para llenar. "
HTML = ('<html lang="es"><head><meta charset=utf-8><meta name="viewport" content="width=device-width, initial-scale=1"></head><body><article>'
        '<h1>Título del artículo de prueba</h1>'
        '<p>' + L * 3 + '</p>'
        '<p>Texto con <strong>negrita a medias</strong>y pegado, y <a href="http://x.test/">un enlace</a> al final.</p>'
        '<blockquote><p>Cita dentro de un bloque de cita. ' + L + '</p></blockquote>'
        '<ul><li>Primer punto de la lista<ul><li>Subpunto anidado uno</li></ul></li><li>Segundo punto</li></ul>'
        '<p>Línea uno<br>línea dos tras salto.</p>'
        '<table><tr><th>Cabecera A</th><th>Cabecera B</th></tr><tr><td>Celda uno</td><td>Celda dos</td></tr></table>'
        + ('<p>' + L * 3 + '</p>') * 6 + '</article></body></html>')
fallos = []
def ok(c, m):
    print(("OK   " if c else "FALLO ") + m)
    if not c: fallos.append(m)
with sync_playwright() as pw:
    b = pw.chromium.launch()
    ctx = b.new_context(viewport={"width": 412, "height": 800}, is_mobile=True, has_touch=True, device_scale_factor=2.6)
    pg = ctx.new_page()
    msgs = []
    pg.on("console", lambda m: msgs.append(m.text))
    pg.route("http://s.test/**", lambda r: r.fulfill(status=200, content_type="text/html; charset=utf-8", body=HTML))
    pg.goto("http://s.test/a")
    r = pg.evaluate("(" + JS + ")({tam:19})")
    ok(r == "ok", "abre el modo lectura (" + str(r) + ")")
    d = json.loads(pg.evaluate("window.__optimoLectura.bloques()"))
    bl = d["bloques"]
    ok(d["lang"] == "es", "idioma es")
    ok(bl[0].startswith("Título del artículo"), "bloque 0 = título: " + bl[0][:30])
    todo = "\n".join(bl)
    ok(todo.count("Cita dentro de un bloque") == 1, "la cita no se lee dos veces")
    ok(todo.count("Subpunto anidado uno") == 1 and "Primer punto de la lista" in todo, "lista anidada: cada texto una vez")
    ok(any(x == "Línea uno línea dos tras salto." for x in bl), "<br> separa palabras: " + str([x for x in bl if "Línea" in x]))
    ok(any("negrita a medias" in x and "y pegado" in x for x in bl), "inline en un solo bloque")
    ok(all("  " not in x and x == x.strip() for x in bl), "sin espacios dobles ni en los bordes")
    # palabra marcada: el recuadro debe coincidir con el rango de la palabra
    i = next(k for k, x in enumerate(bl) if x.startswith("Texto con negrita"))
    ini = bl[i].index("negrita"); fin = ini + len("negrita")
    pg.evaluate("window.__optimoLectura.voz(true)")
    pg.evaluate(f"window.__optimoLectura.palabra({i},{ini},{fin})")
    info = pg.evaluate("""(a)=>{ const raiz=document.querySelector('[data-optimo=lectura]').shadowRoot;
        const p=[...raiz.querySelectorAll('.pal')].filter(x=>x.style.display!=='none');
        const bq=raiz.querySelector('.leyendo');
        const r=p[0].getBoundingClientRect();
        return {n:p.length, w:r.width, h:r.height, bloque:bq&&bq.textContent.slice(0,20)}; }""", None)
    ok(info["n"] == 1 and info["w"] > 20 and info["h"] > 10, "marca de 1 palabra con tamaño razonable " + str(info))
    ok(info["bloque"] and info["bloque"].startswith("Texto con"), "bloque resaltado")
    # la marca cae sobre la palabra: se pide el texto bajo su centro
    centro = pg.evaluate("""()=>{ const raiz=document.querySelector('[data-optimo=lectura]').shadowRoot;
        const p=[...raiz.querySelectorAll('.pal')].find(x=>x.style.display!=='none'); const r=p.getBoundingClientRect();
        const rg=document.createRange(); return [r.left+r.width/2, r.top+r.height/2]; }""")
    # palabra que cruza un <strong> (negrita a medias + y pegado)
    j = bl[i].index("a medias"); k2 = bl[i].index("pegado") + len("pegado")
    pg.evaluate(f"window.__optimoLectura.palabra({i},{j},{k2})")
    n2 = pg.evaluate("[...document.querySelector('[data-optimo=lectura]').shadowRoot.querySelectorAll('.pal')].filter(x=>x.style.display!=='none').length")
    ok(n2 >= 1, "una selección que cruza etiquetas también se marca")
    # tocar una palabra: se manda ir:<bloque>:<offset>
    msgs.clear()
    pos = pg.evaluate("""(i)=>{ const raiz=document.querySelector('[data-optimo=lectura]').shadowRoot;
        const art=raiz.querySelector('.art'); const bs=[...art.querySelectorAll('p')].filter(p=>p.textContent.startsWith('Esta es una frase'));
        const p=bs[0]; const tw=document.createTreeWalker(p,4); const n=tw.nextNode();
        const t=n.nodeValue; const o=t.indexOf('ejemplo'); const rg=document.createRange(); rg.setStart(n,o); rg.setEnd(n,o+7);
        const r=rg.getBoundingClientRect(); return [r.left+r.width/2, r.top+r.height/2]; }""", None)
    pg.mouse.click(pos[0], pos[1]); pg.wait_for_timeout(200)
    ir = [m for m in msgs if "optimo-lectura:ir:" in m]
    ok(len(ir) == 1, "el toque envía un mensaje 'ir': " + str(ir))
    if ir:
        bi = int(ir[0].split("optimo-lectura:ir:")[1].split(":")[0]); off = int(ir[0].split("optimo-lectura:ir:")[1].split(":")[1])
        ok(bl[bi][off:off + 7] == "ejemplo", "apunta a la palabra tocada: «" + bl[bi][off:off + 12] + "»")
    # sin voz activa, tocar no hace nada
    pg.evaluate("window.__optimoLectura.voz(false)")
    ok(pg.evaluate("document.querySelector('[data-optimo=lectura]').shadowRoot.querySelectorAll('.leyendo').length") == 0, "al parar se quitan las marcas")
    msgs.clear(); pg.mouse.click(pos[0], pos[1]); pg.wait_for_timeout(150)
    ok(not [m for m in msgs if "optimo-lectura:ir:" in m], "sin voz activa el toque no envía nada")
    # desplazamiento automático al cambiar de bloque lejano
    pg.evaluate("window.__optimoLectura.voz(true)")
    ultimo = len(bl) - 1
    pg.evaluate(f"window.__optimoLectura.bloque({ultimo})")
    vis = pg.evaluate("""()=>{ const e=document.querySelector('[data-optimo=lectura]').shadowRoot.querySelector('.leyendo'); const r=e.getBoundingClientRect(); return r.top>=0 && r.bottom<=innerHeight; }""")
    ok(vis, "el último bloque se desplaza a la vista")
    # ---- 1.78: estados del botón, pausa, inicio desde lo visible y tablas
    ok(all(any(c in x for x in bl) for c in ["Cabecera A", "Cabecera B", "Celda uno", "Celda dos"]), "las celdas de tabla se leen: " + str([x for x in bl if "Celda" in x or "Cabecera" in x]))
    def boton():
        return pg.evaluate("(()=>{const b=document.querySelector('[data-optimo=lectura]').shadowRoot.querySelector('.bar button:last-child'); return [b.textContent,b.title]})()")
    pg.evaluate("window.__optimoLectura.voz(false)")
    ok(boton()[0] == "🔊", "parada: 🔊 " + str(boton()))
    pg.evaluate("window.__optimoLectura.voz(1)")
    ok(boton()[0] == "⏸", "leyendo: ⏸ " + str(boton()))
    pg.evaluate(f"window.__optimoLectura.palabra({i},{ini},{fin})")
    pg.evaluate("window.__optimoLectura.voz(2)")
    marcas = pg.evaluate("[...document.querySelector('[data-optimo=lectura]').shadowRoot.querySelectorAll('.pal')].filter(x=>x.style.display!=='none').length")
    ok(boton()[0] == "▶" and marcas == 1, "en pausa: ▶ y la marca se conserva " + str(boton()) + " marcas=" + str(marcas))
    msgs.clear(); pg.mouse.click(pos[0], pos[1]); pg.wait_for_timeout(150)
    ok(len([m for m in msgs if "optimo-lectura:ir:" in m]) == 1, "en pausa también se puede tocar una palabra")
    pg.evaluate("window.__optimoLectura.voz(0)")
    marcas = pg.evaluate("[...document.querySelector('[data-optimo=lectura]').shadowRoot.querySelectorAll('.pal')].filter(x=>x.style.display!=='none').length")
    ok(boton()[0] == "🔊" and marcas == 0, "parada: se quitan las marcas")
    # inicio: arriba del todo -> título; desplazado -> primer bloque a la vista
    pg.evaluate("document.querySelector('[data-optimo=lectura]').shadowRoot.querySelector('.lect').scrollTop=0")
    ini0 = json.loads(pg.evaluate("window.__optimoLectura.bloques()"))["inicio"]
    ok(ini0 == [0, 0], "sin desplazar empieza por el título " + str(ini0))
    pg.evaluate("document.querySelector('[data-optimo=lectura]').shadowRoot.querySelector('.lect').scrollTop=1500")
    d2 = json.loads(pg.evaluate("window.__optimoLectura.bloques()"))
    bi, po = d2["inicio"]
    ok(bi > 0, "desplazado empieza en un bloque posterior: " + str(d2["inicio"]))
    # la palabra de inicio está realmente en pantalla (no por encima de la barra) y es la primera que se ve entera
    visible = pg.evaluate("""([bi,po])=>{ window.__optimoLectura.palabra(bi,po,po+1);
        const raiz=document.querySelector('[data-optimo=lectura]').shadowRoot;
        const p=[...raiz.querySelectorAll('.pal')].find(x=>x.style.display!=='none'); const r=p.getBoundingClientRect();
        window.__optimoLectura.voz(0); return [r.top, innerHeight]; }""", [bi, po])
    ok(58 <= visible[0] < visible[1], "la palabra de inicio está en pantalla: top=" + str(round(visible[0])))
    # al final del artículo sigue habiendo inicio válido
    pg.evaluate("document.querySelector('[data-optimo=lectura]').shadowRoot.querySelector('.lect').scrollTop=99999")
    bi3, po3 = json.loads(pg.evaluate("window.__optimoLectura.bloques()"))["inicio"]
    ok(0 <= bi3 < len(bl) and 0 <= po3 <= len(bl[bi3]), "al final del artículo el inicio es válido " + str([bi3, po3]))
    b.close()
print("RESULTADO:", "TODO OK" if not fallos else str(len(fallos)) + " fallos")
sys.exit(1 if fallos else 0)
