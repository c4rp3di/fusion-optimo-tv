"""
Modelo en Python de MotorDescargas.bajar() (mismos pasos: Range / If-Range, 200 vs 206, 416, comprobación de Content-Range, reintentos),
ejecutado contra el servidor de pruebas. Valida la LÓGICA de reanudación; no es el código de la app (que está en Kotlin).
"""
import hashlib, http.client, os, re, sys, tempfile, threading
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
os.environ["PUERTO"] = "8798"
import servidor_pruebas as sp
sp.PUERTO = 8798
srv = sp.Servidor(("127.0.0.1", 8798), sp.Manejador)
threading.Thread(target=srv.serve_forever, daemon=True).start()

class ErrorHttp(Exception):
    def __init__(self, c): self.codigo = c

class D:  # DescargaPropia
    total = -1; actual = 0; etag = None; modificado = None; intentos = 0

def abrir(ruta, rango, validador, referer=None):
    c = http.client.HTTPConnection("127.0.0.1", 8798, timeout=20)
    h = {"Accept-Encoding": "identity"}
    if rango: h["Range"] = rango
    if rango and validador: h["If-Range"] = validador
    if referer: h["Referer"] = referer
    c.request("GET", ruta, headers=h)
    return c, c.getresponse()

def bajar(d, ruta, parcial, corte_en=None, referer=None):
    for vuelta in range(2):
        desde = os.path.getsize(parcial) if os.path.exists(parcial) else 0
        if d.total > 0 and desde > d.total: os.remove(parcial); desde = 0
        if d.total > 0 and desde == d.total: d.actual = desde; return
        validador = (d.etag if d.etag and not d.etag.startswith("W/") else None) or d.modificado
        c, r = abrir(ruta, "bytes=%d-" % desde if desde > 0 else None, validador if desde > 0 else None, referer)
        try:
            cod = r.status
            if cod == 416 and desde > 0:
                os.remove(parcial); d.actual = 0; d.total = -1; d.etag = None; d.modificado = None; continue
            if cod not in (200, 206): raise ErrorHttp(cod)
            if cod == 200 and desde > 0: os.remove(parcial); desde = 0
            if cod == 206:
                m = re.match(r"bytes (\d+)-(\d+)/(\d+|\*)", r.getheader("Content-Range") or "")
                if not m or int(m.group(1)) != desde:
                    os.remove(parcial); d.actual = 0; continue
                d.total = int(m.group(3)) if m.group(3) != "*" else int(r.getheader("Content-Length")) + desde
            else:
                d.total = int(r.getheader("Content-Length", -1))
            d.etag = r.getheader("ETag"); d.modificado = r.getheader("Last-Modified")
            d.actual = desde
            with open(parcial, "ab" if desde > 0 else "wb") as f:
                while True:
                    b = r.read(65536)
                    if not b: break
                    f.write(b); d.actual += len(b)
                    if corte_en and d.actual >= corte_en: raise KeyboardInterrupt("pausa")
            if d.total >= 0 and d.actual != d.total: raise IOError("incompleta")
            return
        finally:
            c.close()
    raise IOError("no se pudo reanudar")

def descargar(nombre, mb, corte_en=None, referer=None):
    d = D(); d.intentos = 0
    parcial = os.path.join(tempfile.mkdtemp(), "x.part"); ruta = "/f/" + nombre
    pausado = False
    for intento in range(8):
        try:
            bajar(d, ruta, parcial, corte_en if (corte_en and not pausado) else None, referer)
            break
        except KeyboardInterrupt:
            pausado = True            # pausa del usuario: luego se reanuda
        except ErrorHttp as e:
            if e.codigo in (408, 429) or 500 <= e.codigo <= 599: d.intentos += 1; continue
            return ("http", e.codigo)
        except (IOError, http.client.IncompleteRead, ConnectionError):
            d.intentos += 1; continue
    else:
        return ("agotado", d.intentos)
    datos = open(parcial, "rb").read()
    return ("ok", hashlib.sha256(datos).hexdigest(), len(datos), d.intentos)

fallos = []
def ok(n, c, extra=""):
    print(("OK    " if c else "FALLA ") + n, "" if c else extra)
    if not c: fallos.append(n)
def esperado(nombre, mb): return sp.archivo(nombre, mb)[1]

r = descargar("zip-ok.zip", 12); ok("descarga normal: sha256 correcto", r[0] == "ok" and r[1] == esperado("zip-ok.zip", 12), r)
r = descargar("zip-ok.zip", 12, corte_en=5 * 1024 * 1024); ok("pausa a mitad y reanudar por rango: sha256 correcto", r[0] == "ok" and r[1] == esperado("zip-ok.zip", 12), r)
r = descargar("corta-conexion.bin", 30); ok("corte del servidor a mitad: reanuda solo (reintento) con sha256 correcto", r[0] == "ok" and r[1] == esperado("corta-conexion.bin", 30) and r[3] >= 1, r)
r = descargar("sin-rango.bin", 20, corte_en=6 * 1024 * 1024); ok("servidor sin rangos: empieza de cero y queda bien", r[0] == "ok" and r[1] == esperado("sin-rango.bin", 20) and r[2] == 20 * 1024 * 1024, r)
r = descargar("cambia.bin", 20, corte_en=6 * 1024 * 1024); ok("archivo que cambia (ETag distinto): If-Range → desde cero, tamaño exacto", r[0] == "ok" and r[2] == 20 * 1024 * 1024 and r[1] == esperado("cambia.bin", 20), r)
r = descargar("error503.bin", 2); ok("503 dos veces: reintenta y acaba bien", r[0] == "ok" and r[1] == esperado("error503.bin", 2) and r[3] == 2, r)
r = descargar("no-existe.bin", 1); ok("404: falla con código 404 (sin reintentar)", r == ("http", 404), r)
r = descargar("necesita-referer.bin", 2); ok("sin Referer: 403", r == ("http", 403), r)
r = descargar("necesita-referer.bin", 2, referer="http://127.0.0.1:8798/"); ok("con Referer: ok", r[0] == "ok" and r[1] == esperado("necesita-referer.bin", 2), r)
print("RESULTADO:", "TODO OK" if not fallos else "FALLOS: %s" % fallos); sys.exit(1 if fallos else 0)
