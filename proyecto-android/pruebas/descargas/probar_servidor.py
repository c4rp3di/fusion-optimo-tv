"""Comprueba que el servidor de pruebas sirve rangos, ETag, redirecciones, 403/404/503 y cortes como se espera."""
import os, sys, threading, urllib.request, urllib.error, http.client
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
os.environ["PUERTO"] = "8799"
import servidor_pruebas as sp
sp.PUERTO = 8799
srv = sp.Servidor(("127.0.0.1", 8799), sp.Manejador)
threading.Thread(target=srv.serve_forever, daemon=True).start()
fallos = []
def ok(n, c, extra=""):
    print(("OK    " if c else "FALLA ") + n, "" if c else extra)
    if not c: fallos.append(n)
def pedir(ruta, cab=None, metodo="GET"):
    c = http.client.HTTPConnection("127.0.0.1", 8799, timeout=20)
    c.request(metodo, ruta, headers=cab or {})
    r = c.getresponse(); cuerpo = r.read() if metodo != "HEAD" else b""
    return r, cuerpo, c
r, b, _ = pedir("/f/zip-ok.zip"); ok("200 entero", r.status == 200 and len(b) == 12 * 1024 * 1024 and r.getheader("Content-Type") == "application/zip")
dat = sp.archivo("zip-ok.zip", 12)[0]
r, b, _ = pedir("/f/zip-ok.zip", {"Range": "bytes=1000-1999"}); ok("206 con Content-Range", r.status == 206 and b == dat[1000:2000] and r.getheader("Content-Range") == "bytes 1000-1999/%d" % len(dat))
r, b, _ = pedir("/f/zip-ok.zip", {"Range": "bytes=%d-" % (len(dat) - 10)}); ok("206 hasta el final", r.status == 206 and b == dat[-10:])
r, b, _ = pedir("/f/zip-ok.zip", {"Range": "bytes=%d-" % (len(dat) + 5)}); ok("416 fuera de rango", r.status == 416)
et = pedir("/f/zip-ok.zip", metodo="HEAD")[0].getheader("ETag")
r, b, _ = pedir("/f/zip-ok.zip", {"Range": "bytes=10-", "If-Range": et}); ok("If-Range igual → 206", r.status == 206)
r, b, _ = pedir("/f/zip-ok.zip", {"Range": "bytes=10-", "If-Range": '"otro"'}); ok("If-Range distinto → 200 entero", r.status == 200 and len(b) == len(dat))
r, b, _ = pedir("/f/sin-rango.bin", {"Range": "bytes=10-"}); ok("sin-rango ignora Range", r.status == 200)
r, b, _ = pedir("/f/necesita-referer.bin"); ok("sin Referer → 403", r.status == 403)
r, b, _ = pedir("/f/necesita-referer.bin", {"Referer": "http://x:8799/"}); ok("con Referer → 200", r.status == 200)
codigos = [pedir("/f/error503.bin")[0].status for _ in range(3)]; ok("503, 503, 200", codigos == [503, 503, 200], codigos)
r, b, _ = pedir("/f/no-existe.bin"); ok("404", r.status == 404)
r, b, _ = pedir("/redirige/3/zip-ok.zip"); ok("redirección (302 con Location)", r.status == 302 and r.getheader("Location") == "/redirige/2/zip-ok.zip")
e1 = pedir("/f/cambia.bin", metodo="HEAD")[0].getheader("ETag"); e2 = pedir("/f/cambia.bin", metodo="HEAD")[0].getheader("ETag"); ok("cambia.bin cambia de ETag", e1 != e2)
# corte a mitad (solo la primera vez)
c = http.client.HTTPConnection("127.0.0.1", 8799, timeout=20); c.request("GET", "/f/corta-conexion.bin"); r = c.getresponse()
try:
    got = r.read(); cortada = len(got) < 30 * 1024 * 1024
except http.client.IncompleteRead as e:
    cortada = True
ok("corta-conexion: la primera vez se corta", cortada)
r, b, _ = pedir("/f/corta-conexion.bin", {"Range": "bytes=15000000-"}); ok("corta-conexion: la segunda reanuda por rango", r.status == 206 and len(b) == 30 * 1024 * 1024 - 15000000)
r, b, _ = pedir("/"); ok("índice con todos los casos", r.status == 200 and b"zip-octet.zip" in b and b"sha256" in b)
print("RESULTADO:", "TODO OK" if not fallos else "FALLOS: %s" % fallos); sys.exit(1 if fallos else 0)
