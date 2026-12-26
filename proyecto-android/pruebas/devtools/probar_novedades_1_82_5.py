"""1.82.5: ámbito «solo este / todos los parecidos», deshacer y rehacer por pasos, ancho en %, imán suave y copiar/pegar estilo."""
import json, os, sys
from playwright.sync_api import sync_playwright

RAIZ = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'assets')
leer = lambda r: open(os.path.join(RAIZ, r), encoding='utf-8').read()
selector = leer('comun/selector_estable.js').strip()
agente = leer('devtools/agente.js').replace('__NONCE__', 'abc123').replace('/*__SELECTOR_ESTABLE__*/null', selector)

HTML = """<html><body style="margin:0;height:900px">
<style>.t{color:rgb(1,2,3);font-size:16px}</style>
<p class="t" style="margin:0;position:absolute;left:20px;top:20px">uno</p>
<p class="t" style="margin:0;position:absolute;left:20px;top:60px">dos</p>
<div id="caja" style="position:absolute;left:100px;top:200px;width:200px;height:80px;background:#cde"></div>
<div id="vecino" style="position:absolute;left:420px;top:200px;width:100px;height:80px;background:#fdc"></div>
<div id="A" style="position:absolute;left:20px;top:320px;width:100px;height:50px;color:rgb(200,0,0);background-color:rgb(250,240,200);border:3px solid rgb(0,0,200);border-radius:9px;padding:7px;font-size:20px">A</div>
<div id="B" style="position:absolute;left:520px;top:320px;width:90px;height:40px">B</div>
</body></html>"""

VW, VH = 600, 400
fallos = []
def ok(nombre, cond, extra=''):
    print(('OK    ' if cond else 'FALLA ') + nombre, '' if cond else extra)
    if not cond: fallos.append(nombre)
cl = lambda v, a, b: max(a, min(b, v))
near = lambda a, b, tol=1.5: abs(a - b) <= tol

with sync_playwright() as p:
    b = p.chromium.launch(); pg = b.new_page(viewport={'width': VW, 'height': VH}); pg.set_content(HTML); pg.evaluate(agente)
    q = lambda e: json.loads(pg.evaluate("window.__optimoDev." + e))
    qs = lambda e: pg.evaluate("window.__optimoDev." + e)
    idde = lambda sel: q('idPorSelector("%s")' % sel)['id']
    cstyle = lambda sel, prop: pg.evaluate("getComputedStyle(document.querySelector('%s')).%s" % (sel, prop))
    rect = lambda sel: pg.evaluate("(()=>{var r=document.querySelector('%s').getBoundingClientRect();return {l:r.left,t:r.top,r:r.right,b:r.bottom,w:r.width,h:r.height}})()" % sel)
    opts = lambda **k: qs('redimOpts(%s)' % json.dumps(json.dumps(k)))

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

    # ---------------- ámbito
    p1 = idde('p.t')
    g = q('guardable(%d)' % p1)
    ok('ámbito: por defecto «todos» y avisa de los parecidos', g['ambito'] == 'todos' and g['parecidos'] == 2, g)
    qs('estiloAdd(%d, "color:red")' % p1)
    ok('todos: el cambio se ve también en el otro elemento parecido', cstyle('p.t:nth-of-type(2)', 'color') == 'rgb(255, 0, 0)', cstyle('p.t:nth-of-type(2)', 'color'))
    qs('ambitoSet(%d, "este")' % p1)
    g = q('guardable(%d)' % p1)
    ok('solo este: el otro vuelve a su aspecto', cstyle('p.t:nth-of-type(2)', 'color') == 'rgb(1, 2, 3)' and cstyle('p.t:nth-of-type(1)', 'color') == 'rgb(255, 0, 0)', cstyle('p.t:nth-of-type(2)', 'color'))
    ok('solo este: el selector es único y la regla lleva el cambio', g['n'] == 1 and g['sel'] != 'p.t' and 'color:red' in g['css'], g)
    qs('ambitoSet(%d, "todos")' % p1)
    ok('volver a todos', cstyle('p.t:nth-of-type(2)', 'color') == 'rgb(255, 0, 0)' and q('guardable(%d)' % p1)['n'] == 2)
    qs('olvidar(%d)' % p1)

    # ---------------- historial por pasos
    c = idde('#caja')
    qs('estiloAdd(%d, "background-color:red")' % c); qs('estiloAdd(%d, "opacity:0.5")' % c)
    ok('historial: dos pasos', q('histEstado(%d)' % c)['p'] == 2)
    ok('deshacer 1: vuelve la opacidad y queda el color', qs('deshacerPaso(%d)' % c) == 'ok' and cstyle('#caja', 'opacity') == '1' and cstyle('#caja', 'backgroundColor') == 'rgb(255, 0, 0)')
    ok('deshacer 2: vuelve el color original', qs('deshacerPaso(%d)' % c) == 'ok' and cstyle('#caja', 'backgroundColor') == 'rgb(204, 221, 238)')
    ok('deshacer sin pasos avisa', qs('deshacerPaso(%d)' % c) == 'nada')
    ok('rehacer 1 y 2', qs('rehacerPaso(%d)' % c) == 'ok' and cstyle('#caja', 'backgroundColor') == 'rgb(255, 0, 0)' and qs('rehacerPaso(%d)' % c) == 'ok' and cstyle('#caja', 'opacity') == '0.5')
    ok('rehacer sin pasos avisa', qs('rehacerPaso(%d)' % c) == 'nada')
    qs('deshacerPaso(%d)' % c); qs('estiloAdd(%d, "color:blue")' % c)
    ok('un cambio nuevo borra lo que se podía rehacer', q('histEstado(%d)' % c)['r'] == 0)
    g = q('guardable(%d)' % c)
    ok('los cambios guardables siguen el historial', 'opacity' not in g['css'] and 'color:blue' in g['css'], g['css'])
    qs('deshacerEstilos(%d)' % c)
    ok('«quitar todo» también se puede deshacer', cstyle('#caja', 'backgroundColor') == 'rgb(204, 221, 238)' and qs('deshacerPaso(%d)' % c) == 'ok' and cstyle('#caja', 'backgroundColor') == 'rgb(255, 0, 0)')
    qs('olvidar(%d)' % c)

    # ---------------- un arrastre es un solo paso
    qs('redimStart(%d)' % c); pg.wait_for_timeout(120)
    r0 = rect('#caja'); n0 = q('histEstado(%d)' % c)['p']
    arrastrar('se', '#caja', 30, 20)
    r1 = rect('#caja')
    ok('arrastre: cambia el tamaño', near(r1['w'], r0['w'] + 30) and near(r1['h'], r0['h'] + 20), (r0, r1))
    ok('arrastre: un único paso en el historial', q('histEstado(%d)' % c)['p'] == n0 + 1, q('histEstado(%d)' % c))
    qs('deshacerPaso(%d)' % c)
    r2 = rect('#caja')
    ok('deshacer el arrastre devuelve tamaño y posición', near(r2['w'], r0['w']) and near(r2['h'], r0['h']) and near(r2['l'], r0['l']) and near(r2['t'], r0['t']), (r0, r2))
    qs('rehacerPaso(%d)' % c)
    ok('rehacer el arrastre', near(rect('#caja')['w'], r0['w'] + 30))
    qs('deshacerPaso(%d)' % c)

    # ---------------- ancho en %
    opts(unidad='%')
    w0 = rect('#caja')['w']
    qs('redimNudge(0, 0, 50, 0)')
    r = rect('#caja')
    ok('% : el ancho pedido se consigue', near(r['w'], w0 + 50), (w0, r))
    g = q('guardable(%d)' % c)
    ok('% : lo guardable lleva el ancho en %', any(x.startswith('width:') and x.split('!')[0].endswith('%') for x in g['css'].replace('{', ';').replace('}', ';').split(';')), g['css'])
    opts(unidad='px')
    qs('redimNudge(0, 0, 10, 0)')
    ok('px: vuelve a píxeles', 'px' in pg.evaluate("document.querySelector('#caja').style.width"))
    qs('redimStop()'); qs('olvidar(%d)' % c); pg.evaluate("document.querySelector('#caja').removeAttribute('style'); document.querySelector('#caja').setAttribute('style','position:absolute;left:100px;top:200px;width:200px;height:80px;background:#cde')")

    # ---------------- imán suave
    qs('redimStart(%d)' % c); pg.wait_for_timeout(120)
    opts(iman=True)
    arrastrar('mv', '#caja', 117, 0)    # borde derecho a 417 → línea de «vecino» (420)
    ok('imán: a 3 px se pega a la línea', near(rect('#caja')['r'], 420, 0.6), rect('#caja'))
    qs('deshacerPaso(%d)' % c)
    arrastrar('mv', '#caja', 88, 0)     # a 30 px de cualquier línea
    ok('imán suave: de lejos no atrae', near(rect('#caja')['r'], 388, 0.6), rect('#caja'))
    qs('deshacerPaso(%d)' % c)
    opts(iman=False)
    arrastrar('mv', '#caja', 117, 0)
    ok('sin imán: queda donde lo dejas', near(rect('#caja')['r'], 417, 0.6), rect('#caja'))
    qs('deshacerPaso(%d)' % c)
    opts(iman=True)
    arrastrar('e', '#caja', 117, 0)     # al redimensionar por el borde derecho también se pega
    ok('imán al redimensionar un lado', near(rect('#caja')['r'], 420, 0.6), rect('#caja'))
    qs('redimStop()')

    # ---------------- copiar y pegar estilo
    A, B = idde('#A'), idde('#B')
    copia = qs('copiarEstilo(%d)' % A)
    ok('copiar: trae color, fondo, borde y esquinas', all(k in json.loads(copia)['props'] for k in ['color', 'background-color', 'border-top-color', 'border-top-left-radius', 'padding-top']))
    res = json.loads(pg.evaluate("window.__optimoDev.pegarEstilo(%d, %s, false)" % (B, json.dumps(copia))))
    ok('pegar: cambia varias propiedades', res.get('n', 0) >= 8, res)
    ok('pegar: color, fondo, borde, esquinas y relleno iguales',
       cstyle('#B', 'color') == 'rgb(200, 0, 0)' and cstyle('#B', 'backgroundColor') == 'rgb(250, 240, 200)' and cstyle('#B', 'borderTopWidth') == '3px'
       and cstyle('#B', 'borderTopLeftRadius') == '9px' and cstyle('#B', 'paddingTop') == '7px')
    ok('pegar sin tamaño: el ancho no cambia', cstyle('#B', 'width') == '90px', cstyle('#B', 'width'))
    res = json.loads(pg.evaluate("window.__optimoDev.pegarEstilo(%d, %s, false)" % (B, json.dumps(copia))))
    ok('pegar dos veces no repite', res.get('n') == 0, res)
    pg.evaluate("window.__optimoDev.pegarEstilo(%d, %s, true)" % (B, json.dumps(copia)))
    ok('pegar con tamaño: copia el ancho', cstyle('#B', 'width') == '100px', cstyle('#B', 'width'))
    qs('deshacerPaso(%d)' % B); qs('deshacerPaso(%d)' % B)
    ok('pegar se deshace de una vez', cstyle('#B', 'color') != 'rgb(200, 0, 0)' and cstyle('#B', 'width') == '90px')
    b.close()

print('RESULTADO:', 'TODO OK' if not fallos else 'FALLOS: %s' % fallos)
sys.exit(1 if fallos else 0)
