"""El script de anonimato (GUION de Anonimato.kt) con la pausa del sitio: con proxy, WebRTC sigue desactivado aunque se pause; sin proxy, la pausa lo apaga todo.
Uso (desde la raíz del proyecto): python3 pruebas/scripts/probar_webrtc_pausa.py"""
import json, sys
from playwright.sync_api import sync_playwright

s = open('app/src/main/java/com/optimo/navegador/Anonimato.kt', encoding='utf-8').read()
g = s[s.index('private const val GUION = """') + len('private const val GUION = """'):]
g = g[:g.index('"""')]

def arma(pausa, nivel, webrtc, proxy):
    return (g.replace('__PAUSA__', json.dumps(pausa)).replace('__NIVEL__', str(nivel)).replace('__SEMILLA__', '1')
             .replace('__WEBRTC__', webrtc).replace('__PROXY__', proxy).replace('__TZ__', '""').replace('__LANG__', '""'))

# nombre, sitios pausados, nivel, sinWebrtc, proxy, ¿RTC debe faltar?, ¿getBattery debe faltar?
casos = [
    ("sin pausa, con proxy: sin RTC y sin batería", ["otro.com"], 1, 'true', 'true', True, True),
    ("pausado, con proxy: sin RTC; lo demás sigue apagado", ["127.0.0.1"], 1, 'true', 'true', True, False),
    ("pausado, sin proxy: todo apagado, RTC existe", ["127.0.0.1"], 1, 'false', 'false', False, False),
    ("pausado, sin proxy, nivel 2: todo apagado", ["127.0.0.1"], 2, 'true', 'false', False, False),
]
ok = True
with sync_playwright() as p:
    b = p.chromium.launch()
    for nombre, pausa, nivel, web, prox, sinrtc, sinbat in casos:
        c = b.new_context(); pg = c.new_page()
        pg.route("**/*", lambda r: r.fulfill(status=200, content_type="text/html", body="<html></html>"))
        pg.add_init_script(arma(pausa, nivel, web, prox))
        pg.goto("http://127.0.0.1:9/")
        rtc = pg.evaluate("typeof RTCPeerConnection"); bat = pg.evaluate("typeof navigator.getBattery")
        bien = (rtc == 'undefined') == sinrtc and ((bat == 'undefined') == sinbat or (bat == 'undefined' and not sinbat))
        print("OK   " if bien else "FALLA", nombre, "| RTC:", rtc, "| getBattery:", bat)
        ok &= bien
    b.close()
print("RESULTADO:", "TODO OK" if ok else "FALLOS")
sys.exit(0 if ok else 1)
