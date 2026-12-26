#!/usr/bin/env python3
"""
Servidor de pruebas para el descargador de Optimo. Se ejecuta en el ordenador (python3 servidor_pruebas.py) y se abre desde el móvil
(http://IP-DEL-ORDENADOR:8765/). Optimo permite http en la red local. Cada enlace de la página prueba un caso distinto.
Los archivos son bytes pseudoaleatorios fijos: la página muestra su sha256 para comprobar que el archivo descargado está entero
(sobre todo tras pausar, cortar la red o reanudar).
"""
import hashlib, http.server, os, random, re, socket, socketserver, sys, threading, time

PUERTO = int(os.environ.get("PUERTO", "8765"))
MB = 1024 * 1024


def contenido(nombre, tam):
    """Bytes pseudoaleatorios siempre iguales para el mismo nombre (rápido; sin randbytes se usa un flujo de sha256)."""
    rnd = random.Random(nombre)
    if hasattr(rnd, "randbytes"):
        return rnd.randbytes(tam)
    trozos, n = [], 0
    while n < tam:
        t = hashlib.sha256(("%s-%d" % (nombre, n)).encode()).digest() * 2048
        trozos.append(t); n += len(t)
    return b"".join(trozos)[:tam]


ARCHIVOS = {}
def archivo(nombre, tam_mb):
    if nombre not in ARCHIVOS:
        datos = contenido(nombre, tam_mb * MB)
        ARCHIVOS[nombre] = (datos, hashlib.sha256(datos).hexdigest(), '"%s"' % hashlib.md5(datos).hexdigest()[:16])
    return ARCHIVOS[nombre]


# nombre -> (tamaño MB, tipo declarado, comportamiento)
CASOS = {
    "zip-octet.zip": (12, "application/octet-stream", "Un zip servido como octet-stream: al abrirlo debe ofrecer las apps de zip (tipo por la extensión)."),
    "zip-ok.zip": (12, "application/zip", "Un zip con el tipo correcto."),
    "zip-xcomp.zip": (12, "application/x-zip-compressed", "Un zip con tipo x-zip-compressed (se trata como application/zip)."),
    "grande-lento.bin": (60, "application/octet-stream", "60 MB a ~1 MB/s: para pausar, reanudar, cancelar, cola y notificación con progreso."),
    "grande-lento2.bin": (40, "application/octet-stream", "Otro lento, para probar varias a la vez y la cola (máximo 3 simultáneas)."),
    "grande-lento3.bin": (40, "application/octet-stream", "Otro lento más."),
    "grande-lento4.bin": (40, "application/octet-stream", "Un cuarto: debe quedar «En cola» hasta que acabe una de las tres."),
    "corta-conexion.bin": (30, "application/octet-stream", "El servidor corta la conexión a mitad la primera vez: debe reanudar solo y el sha256 coincidir."),
    "sin-rango.bin": (20, "application/octet-stream", "El servidor ignora Range: al reanudar debe empezar de cero sin corromper el archivo."),
    "cambia.bin": (20, "application/octet-stream", "El ETag cambia en cada petición: al reanudar debe detectar el cambio y empezar de nuevo."),
    "necesita-referer.bin": (2, "application/octet-stream", "Da 403 si no llega el Referer de esta página (el gestor de Android no lo mandaba)."),
    "error503.bin": (2, "application/octet-stream", "Falla con 503 las dos primeras veces y luego funciona: debe reintentar solo."),
    "no-existe.bin": (1, "application/octet-stream", "Da 404: debe fallar con «No encontrado» y la notificación de fallo."),
}
contadores = {}


class Manejador(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *a):
        print("%s %s" % (self.address_string(), fmt % a))

    def responder(self, codigo, cuerpo=b"", tipo="text/plain; charset=utf-8", extra=None):
        self.send_response(codigo)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(cuerpo)))
        for k, v in (extra or {}).items():
            self.send_header(k, v)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(cuerpo)

    def do_GET(self):
        ruta = self.path.split("?")[0]
        if ruta in ("/", "/index.html"):
            return self.indice()
        m = re.match(r"^/redirige/(\d+)/(.+)$", ruta)
        if m:
            n, destino = int(m.group(1)), m.group(2)
            loc = "/f/" + destino if n <= 1 else "/redirige/%d/%s" % (n - 1, destino)
            return self.responder(302, b"", extra={"Location": loc})
        if ruta.startswith("/f/"):
            return self.servir(ruta[3:])
        self.responder(404, b"no existe")

    def do_HEAD(self):
        self.do_GET()

    def indice(self):
        filas = []
        for nombre, (mb, tipo, texto) in CASOS.items():
            if nombre == "no-existe.bin":
                sha = "-"
            else:
                sha = archivo(nombre, mb)[1][:16]
            filas.append('<li><a href="/f/%s">%s</a> (%d MB, sha256 %s…)<br><small>%s</small></li>' % (nombre, nombre, mb, sha, texto))
        filas.append('<li><a href="/redirige/3/zip-octet.zip">redirige/3/zip-octet.zip</a><br><small>Tres redirecciones antes del archivo.</small></li>')
        html = "<html><meta name=viewport content='width=device-width'><body><h3>Pruebas de descargas de Optimo</h3><ul>%s</ul></body></html>" % "".join(filas)
        self.responder(200, html.encode("utf-8"), "text/html; charset=utf-8")

    def servir(self, nombre):
        if nombre not in CASOS:
            return self.responder(404, b"no existe")
        mb, tipo, _ = CASOS[nombre]
        clave = nombre + self.client_address[0]
        contadores[clave] = contadores.get(clave, 0) + 1
        veces = contadores[clave]
        if nombre == "no-existe.bin":
            return self.responder(404, b"no existe")
        if nombre == "necesita-referer.bin" and ("%s" % self.headers.get("Referer", "")).find(str(PUERTO)) < 0:
            return self.responder(403, b"falta el Referer")
        if nombre == "error503.bin" and veces <= 2:
            return self.responder(503, b"ocupado", extra={"Retry-After": "1"})
        datos, sha, etag = archivo(nombre, mb)
        if nombre == "cambia.bin":
            etag = '"%s-%d"' % (etag.strip('"'), veces)
        total = len(datos)
        inicio, fin, codigo = 0, total - 1, 200
        rango = self.headers.get("Range")
        if rango and nombre != "sin-rango.bin":
            si = self.headers.get("If-Range")
            if si and si != etag:
                rango = None          # el archivo cambió: se manda entero
            else:
                m = re.match(r"bytes=(\d+)-(\d*)", rango)
                if m:
                    inicio = int(m.group(1))
                    fin = int(m.group(2)) if m.group(2) else total - 1
                    if inicio >= total:
                        return self.responder(416, b"", extra={"Content-Range": "bytes */%d" % total})
                    codigo = 206
        cuerpo_len = fin - inicio + 1
        self.send_response(codigo)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(cuerpo_len))
        self.send_header("Accept-Ranges", "none" if nombre == "sin-rango.bin" else "bytes")
        self.send_header("ETag", etag)
        self.send_header("Content-Disposition", 'attachment; filename="%s"' % nombre)
        if codigo == 206:
            self.send_header("Content-Range", "bytes %d-%d/%d" % (inicio, fin, total))
        self.end_headers()
        if self.command == "HEAD":
            return
        velocidad = 1 * MB if "lento" in nombre else (4 * MB if nombre == "corta-conexion.bin" else 0)
        trozo = 64 * 1024
        enviados = 0
        try:
            while enviados < cuerpo_len:
                n = min(trozo, cuerpo_len - enviados)
                self.wfile.write(datos[inicio + enviados: inicio + enviados + n])
                enviados += n
                if nombre == "corta-conexion.bin" and veces == 1 and inicio == 0 and enviados >= cuerpo_len // 2:
                    self.wfile.flush()
                    self.close_connection = True
                    try:
                        self.connection.shutdown(socket.SHUT_RDWR)   # corte a mitad
                    except OSError:
                        pass
                    return
                if velocidad:
                    time.sleep(n / velocidad)
        except (BrokenPipeError, ConnectionResetError):
            pass


class Servidor(socketserver.ThreadingMixIn, http.server.HTTPServer):
    daemon_threads = True


if __name__ == "__main__":
    print("Sirviendo en el puerto %d. Desde el móvil: http://<IP del ordenador>:%d/" % (PUERTO, PUERTO))
    Servidor(("0.0.0.0", PUERTO), Manejador).serve_forever()
