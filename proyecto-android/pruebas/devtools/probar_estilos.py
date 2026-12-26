"""Prueba en Chromium el agente de desarrollo (propiedades, estilo rápido, atajos, selector compartido) y el selector de elementos de Personalizar."""
import json, os, sys
from playwright.sync_api import sync_playwright

RAIZ = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'assets')
leer = lambda r: open(os.path.join(RAIZ, r), encoding='utf-8').read()
selector = leer('comun/selector_estable.js').strip()
agente = leer('devtools/agente.js').replace('__NONCE__', 'abc123').replace('/*__SELECTOR_ESTABLE__*/null', selector)
elegir = leer('anuncios/elegir_elemento.js').strip()

HTML = """<html><head><style>
 .caja { color: rgb(10,20,30); margin: 8px; padding: 4px; width: 200px; }
 #x.caja { background-color: #eee; }
 @media (min-width: 1px) { .caja { border-radius: 6px; } }
</style></head><body>
 <div class="caja" id="x" style="opacity:.9">Hola <b>mundo</b></div>
 <p class="t">uno</p><p class="t">dos</p>
</body></html>"""

fallos = []
def ok(nombre, cond, extra=''):
    print(('OK    ' if cond else 'FALLA ') + nombre, extra if not cond else '')
    if not cond: fallos.append(nombre)

with sync_playwright() as p:
    b = p.chromium.launch(); pg = b.new_page(viewport={'width': 600, 'height': 400}); pg.set_content(HTML)
    pg.evaluate(agente)
    q = lambda expr: json.loads(pg.evaluate("window.__optimoDev." + expr))
    qs = lambda expr: pg.evaluate("window.__optimoDev." + expr)

    ident = q('idPorSelector("#x")'); i = ident['id']
    ok('idPorSelector encuentra el elemento', 'id' in ident)
    ok('idPorSelector con selector malo da error', 'err' in q('idPorSelector("##")'))

    pr = q('propiedades(%d)' % i)
    nombres = [e['p'] for e in pr['props']]
    ok('propiedades trae la de style en línea primero', nombres[0] == 'opacity', nombres[:3])
    ok('propiedades trae las de las reglas (color, width, background-color, border-radius)', all(n in nombres for n in ['color', 'width', 'background-color']) and any(n.startswith('border') and 'radius' in n for n in nombres), nombres)
    ok('margin y padding iguales se juntan en una sola propiedad', 'margin' in nombres and 'margin-top' not in nombres and 'padding' in nombres, nombres)
    ok('valor calculado, no el declarado', [e['v'] for e in pr['props'] if e['p'] == 'color'][0] == 'rgb(10, 20, 30)')

    ok('calculada da el valor actual', qs('calculada(%d, "color")' % i) == 'rgb(10, 20, 30)')
    ok('estiloAdd aplica en vivo con !important', qs('estiloAdd(%d, "color: red")' % i) == 'ok' and pg.evaluate("document.getElementById('x').style.getPropertyPriority('color')") == 'important')
    ok('estiloAdd con declaración inválida avisa', 'no es válida' in qs('estiloAdd(%d, "zzz: 1")' % i))
    ok('ajustarPx sube el tamaño', qs('ajustarPx(%d, "margin-top,margin-right,margin-bottom,margin-left", 8, 0)' % i) == 'ok')
    g = q('guardable(%d)' % i)
    ok('guardable guarda color y margen con !important', 'color:red!important' in g['css'] and 'margin-top:16px!important' in g['css'], g['css'])
    ok('el selector es el compartido (id estable)', g['sel'] == 'div#x', g['sel'])

    ok('extraAdd con descendientes', qs('extraAdd(%d, "§,§ *{background:#121212!important;color:#e8e8e8!important}")' % i) == 'ok')
    pinta = pg.evaluate("getComputedStyle(document.querySelector('#x b')).color")
    ok('el atajo afecta a los hijos en vivo', pinta == 'rgb(232, 232, 232)', pinta)
    ok('extraAdd no duplica', qs('extraAdd(%d, "§,§ *{background:#121212!important;color:#e8e8e8!important}")' % i) == 'ok' and len(q('guardable(%d)' % i)['extras']) == 1)
    g = q('guardable(%d)' % i)
    ok('guardable junta propiedades y atajos', 'margin-top:16px' in g['css'] and 'div#x,div#x *{background:#121212' in g['css'], g['css'])
    ok('el style de atajos no sale en el árbol', 'optimo_dev_extras' not in qs('hijos(0)'))

    ok('deshacerEstilos quita estilos y atajos', qs('deshacerEstilos(%d)' % i) == 'ok' and q('guardable(%d)' % i)['css'] == '' and pg.evaluate("getComputedStyle(document.querySelector('#x b')).color") != 'rgb(232, 232, 232)')

    # selector de «Personalizar este sitio»: mismo resultado que el inspector
    r = json.loads(pg.evaluate("(%s)(300,%d,0,(%s))" % (elegir, 20, selector)) or 'null')
    pg.evaluate("window.scrollTo(0,0)")
    caja = pg.evaluate("(()=>{var r=document.getElementById('x').getBoundingClientRect();return [r.left+5,r.top+5]})()")
    r = json.loads(pg.evaluate("(%s)(%f,%f,0,(%s))" % (elegir, caja[0], caja[1], selector)))
    ok('Personalizar y el inspector dan el mismo selector', r['sel'] == q('selGuardar(%d)' % i)['sel'] == 'div#x', (r['sel'], q('selGuardar(%d)' % i)['sel']))
    pt = pg.evaluate("(()=>{var e=document.querySelectorAll('p.t')[0];var r=e.getBoundingClientRect();return [r.left+3,r.top+3]})()")
    r = json.loads(pg.evaluate("(%s)(%f,%f,0,(%s))" % (elegir, pt[0], pt[1], selector)))
    ok('elementos repetidos: avisa de las coincidencias', r['n'] == 2, r)
    b.close()

print('RESULTADO:', 'TODO OK' if not fallos else 'FALLOS: %s' % fallos)
sys.exit(1 if fallos else 0)
