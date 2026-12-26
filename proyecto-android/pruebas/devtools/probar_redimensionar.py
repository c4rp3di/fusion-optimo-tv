"""Prueba en Chromium el redimensionado con asas: tamaño, escala, mover, proporción, ajuste fino y que los hijos respeten los cambios."""
import json, os, sys
from playwright.sync_api import sync_playwright

RAIZ = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'assets')
leer = lambda r: open(os.path.join(RAIZ, r), encoding='utf-8').read()
selector = leer('comun/selector_estable.js').strip()
agente = leer('devtools/agente.js').replace('__NONCE__', 'abc123').replace('/*__SELECTOR_ESTABLE__*/null', selector)

IMG = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='400' height='100'%3E%3Crect width='400' height='100' fill='green'/%3E%3C/svg%3E"
HTML = """<html><body style="margin:0">
<div id="panel" style="position:absolute;left:40px;top:40px;width:300px;height:200px;padding:10px;background:#cde;border:2px solid #357">
  <div id="ancho" style="width:500px;height:40px;background:#fc9">hijo con ancho fijo</div>
  <img id="img" width="400" height="100" src="%s">
  <div id="abs" style="position:absolute;right:0;bottom:0;width:50px;height:20px;background:red"></div>
</div>
<div style="position:absolute;left:40px;top:300px;display:flex;width:520px;gap:8px">
  <div id="fi" style="width:120px;height:50px;min-width:120px;background:#9c9">flex</div><div style="flex:1;background:#eee">otro</div>
</div></body></html>""" % IMG

VW, VH = 600, 400
fallos = []
def ok(nombre, cond, extra=''):
    print(('OK    ' if cond else 'FALLA ') + nombre, '' if cond else extra)
    if not cond: fallos.append(nombre)
cl = lambda v, a, b: max(a, min(b, v))

with sync_playwright() as p:
    b = p.chromium.launch(); pg = b.new_page(viewport={'width': VW, 'height': VH}); pg.set_content(HTML)
    pg.evaluate(agente)
    q = lambda expr: json.loads(pg.evaluate("window.__optimoDev." + expr))
    qs = lambda expr: pg.evaluate("window.__optimoDev." + expr)
    rect = lambda sel: pg.evaluate("(()=>{var r=document.querySelector('%s').getBoundingClientRect();return {l:r.left,t:r.top,r:r.right,b:r.bottom,w:r.width,h:r.height}})()" % sel)

    def asa(tipo, sel):
        r = rect(sel)
        x0, x1, y0, y1 = cl(r['l'], 0, VW), cl(r['r'], 0, VW), cl(r['t'], 0, VH), cl(r['b'], 0, VH)
        cx, cy = cl((x0 + x1) / 2, 18, VW - 18), cl((y0 + y1) / 2, 18, VH - 18)
        L, R, T, B = cl(r['l'], 18, VW - 18), cl(r['r'], 18, VW - 18), cl(r['t'], 18, VH - 18), cl(r['b'], 18, VH - 18)
        return {'n': (cx, T), 's': (cx, B), 'e': (R, cy), 'w': (L, cy), 'ne': (R, T), 'nw': (L, T), 'se': (R, B), 'sw': (L, B), 'mv': (cx, cy)}[tipo]
    def arrastrar(tipo, sel, dx, dy):
        x, y = asa(tipo, sel)
        pg.mouse.move(x, y); pg.mouse.down(); pg.mouse.move(x + dx / 2, y + dy / 2); pg.mouse.move(x + dx, y + dy); pg.mouse.up()
        pg.wait_for_timeout(60)
    near = lambda a, b, tol=1.5: abs(a - b) <= tol

    i = q('idPorSelector("#panel")')['id']
    ok('redimStart', qs('redimStart(%d)' % i) == 'ok')
    pg.wait_for_timeout(120)
    ok('redimEstado activo', q('redimEstado()')['activo'])
    ok('el overlay no sale en el árbol (data-optimo-dev)', pg.evaluate("document.querySelector('[data-optimo-dev=rz]')!==null"))
    r0 = rect('#panel')

    # --- modo tamaño: esquina sureste
    arrastrar('se', '#panel', 100, 50)
    r = rect('#panel')
    ok('se: ancho +100 y alto +50', near(r['w'], r0['w'] + 100) and near(r['h'], r0['h'] + 50), (r0, r))
    ok('se: la esquina noroeste no se mueve', near(r['l'], r0['l']) and near(r['t'], r0['t']), r)
    pa = rect('#panel'); ha = rect('#ancho'); hi = rect('#img')
    ok('el hijo de ancho fijo respeta la caja (no sale de ella)', ha['r'] <= pa['r'] + 0.5, (ha, pa))
    ok('la imagen respeta la caja y mantiene su proporción', hi['r'] <= pa['r'] + 0.5 and near(hi['w'] / hi['h'], 4, 0.05), hi)
    ab = rect('#abs')
    ok('el hijo absoluto sigue pegado a la esquina de su caja', near(ab['r'], pa['r'] - 2) and near(ab['b'], pa['b'] - 2), (ab, pa))
    g = q('guardable(%d)' % i)
    ok('guardable: width, height y box-sizing', all(k in g['css'] for k in ['width:', 'height:', 'box-sizing:border-box']), g['css'])
    ok('guardable: atajos de los hijos', 'max-width:100%' in g['css'] and len(g['extras']) == 3, g['extras'])

    # --- esquina noroeste: el borde contrario se queda quieto
    r1 = rect('#panel')
    arrastrar('nw', '#panel', 20, 20)
    r = rect('#panel')
    ok('nw: el borde derecho e inferior no se mueven', near(r['r'], r1['r']) and near(r['b'], r1['b']), (r1, r))
    ok('nw: el ancho baja 20', near(r['w'], r1['w'] - 20), r)

    # --- mover
    r1 = rect('#panel')
    arrastrar('mv', '#panel', 30, 10)
    r = rect('#panel')
    ok('mv: se desplaza sin cambiar de tamaño', near(r['l'], r1['l'] + 30) and near(r['t'], r1['t'] + 10) and near(r['w'], r1['w']) and near(r['h'], r1['h']), (r1, r))
    ha2 = rect('#ancho')
    ok('mv: los hijos se van con su contenedor', near(ha2['l'] - r['l'], ha['l'] - pa['l'], 1.5), (ha, ha2, pa, r))
    g = q('guardable(%d)' % i)
    ok('guardable incluye translate', 'translate:' in g['css'], g['css'])

    # --- proporción
    qs('redimOpts(%s)' % json.dumps(json.dumps({'prop': True})))
    r1 = rect('#panel')
    arrastrar('se', '#panel', 40, 0)
    r = rect('#panel')
    ok('proporción: el alto sigue al ancho', near(r['w'] / r['h'], r1['w'] / r1['h'], 0.02), (r1, r))
    qs('redimOpts(%s)' % json.dumps(json.dumps({'prop': False})))

    # --- ajuste fino
    r1 = rect('#panel')
    qs('redimNudge(5, 0, 0, 0)'); qs('redimNudge(0, 0, 10, 0)')
    r = rect('#panel')
    ok('nudge mueve 5 y ensancha 10', near(r['l'], r1['l'] + 5) and near(r['w'], r1['w'] + 10), (r1, r))

    # --- hijos desactivados / activados
    qs('redimOpts(%s)' % json.dumps(json.dumps({'hijos': False})))
    ok('hijos off: se quitan los atajos', len(q('guardable(%d)' % i)['extras']) == 0)
    qs('redimOpts(%s)' % json.dumps(json.dumps({'hijos': True})))
    ok('hijos on: vuelven', len(q('guardable(%d)' % i)['extras']) == 3)

    # --- desbordamiento
    qs('redimOpts(%s)' % json.dumps(json.dumps({'overflow': 'auto'})))
    ok('overflow auto aplicado', pg.evaluate("getComputedStyle(document.querySelector('#panel')).overflow") == 'auto')

    # --- modo escala: los hijos siguen exactamente
    qs('redimOpts(%s)' % json.dumps(json.dumps({'modo': 'esc'})))
    r1 = rect('#panel'); h1 = rect('#ancho')
    arrastrar('se', '#panel', r1['w'] * 0.5, r1['h'] * 0.5)
    r = rect('#panel'); h2 = rect('#ancho')
    ok('esc: la caja crece un 50 %', near(r['w'] / r1['w'], 1.5, 0.02), (r1, r))
    ok('esc: el hijo escala con la misma proporción', near(h2['w'] / h1['w'], r['w'] / r1['w'], 0.02), (h1, h2))
    ok('esc: la esquina noroeste no se mueve', near(r['l'], r1['l']) and near(r['t'], r1['t']), (r1, r))

    # --- mínimos de la página (flex item con min-width)
    j = q('idPorSelector("#fi")')['id']
    qs('redimStart(%d)' % j)
    pg.wait_for_timeout(100)
    qs('redimOpts(%s)' % json.dumps(json.dumps({'modo': 'tam', 'hijos': False})))
    qs('redimNudge(0, 0, -80, 0)')
    ok('un min-width de la página no impide reducir', near(rect('#fi')['w'], 40, 1.5), rect('#fi'))
    ok('en un padre flex el elemento no se vuelve a estirar', pg.evaluate("getComputedStyle(document.querySelector('#fi')).flexGrow") == '0')

    # --- deshacer y parar
    qs('redimStart(%d)' % i); pg.wait_for_timeout(100)
    qs('deshacerEstilos(%d)' % i)
    r = rect('#panel')
    ok('deshacer devuelve el panel a su sitio y tamaño', near(r['l'], r0['l']) and near(r['t'], r0['t']) and near(r['w'], r0['w']) and near(r['h'], r0['h']), (r0, r))
    ok('deshacer quita los atajos', len(q('guardable(%d)' % i)['extras']) == 0)
    qs('redimStop()')
    ok('redimStop quita el overlay', pg.evaluate("document.querySelector('[data-optimo-dev=rz]')===null") and not q('redimEstado()')['activo'])
    ok('redimStart con <body> da error', 'No se puede' in qs('redimStart(%d)' % q('idPorSelector("body")')['id']))
    b.close()

# --- otros tipos de elemento: en línea, imagen, fijo, con transform propio y en rejilla
with sync_playwright() as p2:
    b2 = p2.chromium.launch(); pg = b2.new_page(viewport={'width': 600, 'height': 450})
    IMG2 = "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='200' height='100'%3E%3Crect width='200' height='100' fill='green'/%3E%3C/svg%3E"
    pg.set_content("""<html><body style="margin:0;height:900px">
<p style="position:absolute;left:20px;top:20px;margin:0">texto <span id="sp" style="background:#fd8">en línea</span> fin</p>
<img id="im" src="%s" style="position:absolute;left:20px;top:80px">
<div id="fx" style="position:fixed;right:20px;top:20px;width:120px;height:60px;background:#9cf">fijo</div>
<div id="cen" style="position:absolute;left:300px;top:200px;width:100px;height:60px;background:#f9c;transform:translate(-50%%,-50%%) rotate(0deg)">centrado</div>
<div style="position:absolute;left:20px;top:250px;display:grid;grid-template-columns:150px 150px;gap:6px"><div id="gr" style="background:#bdf;height:50px">grid</div><div style="background:#eee">b</div></div>
</body></html>""" % IMG2)
    pg.evaluate(agente)
    qq = lambda e: pg.evaluate("window.__optimoDev." + e)
    rc = lambda s: pg.evaluate("(()=>{var r=document.querySelector('%s').getBoundingClientRect();return [r.left,r.top,r.width,r.height]})()" % s)
    for nombre, sel in [('en línea', '#sp'), ('imagen', '#im'), ('fijo', '#fx'), ('con transform propio', '#cen'), ('en rejilla', '#gr')]:
        i2 = json.loads(qq("idPorSelector('%s')" % sel))['id']; qq("redimStart(%d)" % i2); pg.wait_for_timeout(80)
        a = rc(sel); qq("redimNudge(10,5,0,0)"); m = rc(sel); qq("redimNudge(0,0,40,20)"); z = rc(sel)
        ok(nombre + ': mover', abs(m[0] - a[0] - 10) < 1.5 and abs(m[1] - a[1] - 5) < 1.5, (a, m))
        ok(nombre + ': cambiar tamaño sin mover la esquina', abs(z[2] - m[2] - 40) < 1.5 and abs(z[3] - m[3] - 20) < 1.5 and abs(z[0] - m[0]) < 1.5 and abs(z[1] - m[1]) < 1.5, (m, z))
        qq("deshacerEstilos(%d)" % i2); r2 = rc(sel)
        ok(nombre + ': deshacer', all(abs(r2[k] - a[k]) < 1.5 for k in range(4)), (a, r2)); qq("redimStop()")
    b2.close()

print('RESULTADO:', 'TODO OK' if not fallos else 'FALLOS: %s' % fallos)
sys.exit(1 if fallos else 0)
