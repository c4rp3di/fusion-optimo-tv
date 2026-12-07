#!/usr/bin/env python3
"""Prueba Sitemaps.kt y FuentesEnlaces.kt fuera de Android.

Saca las expresiones regulares del propio código Kotlin (así se prueban las reales) y repite la lógica en Python.
Uso:  python3 pruebas/rastreo/probar_fuentes.py   (desde la raíz del proyecto)
"""
import os, re, sys

RAIZ = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "app", "src", "main", "java", "com", "optimo", "navegador")
OPC = {"IGNORE_CASE": re.I, "MULTILINE": re.M, "DOT_MATCHES_ALL": re.S}


def regex_de(fichero):
    src = open(os.path.join(RAIZ, fichero), encoding="utf-8").read()
    out = {}
    for m in re.finditer(r'private val (RE_\w+) = Regex\(\s*"((?:[^"\\]|\\.)*)"\s*(?:,\s*(.*?))?\)\s*\n', src, re.S):
        patron = m.group(2).replace('\\"', '"').replace("\\\\", "\\")
        flags = 0
        for k, v in OPC.items():
            if m.group(3) and k in m.group(3):
                flags |= v
        out[m.group(1)] = re.compile(patron, flags)
    return out


S = regex_de("Sitemaps.kt")
F = regex_de("FuentesEnlaces.kt")
fallos = 0


def ok(nombre, cond, extra=""):
    global fallos
    print(("OK    " if cond else "FALLA ") + nombre + (("  " + str(extra)) if not cond else ""))
    if not cond:
        fallos += 1


def entidades(s):
    return (s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", '"').replace("&apos;", "'"))


def direccion(s):
    u = entidades(s).strip()
    if len(u) > 2000:
        return None
    return u if u.lower().startswith(("http://", "https://")) else None


def enlaces_de_robots(texto):
    r = []
    for m in S["RE_SITEMAP_ROBOTS"].finditer(texto):
        u = direccion(m.group(1))
        if u and u not in r:
            r.append(u)
        if len(r) >= 10:
            break
    return r


def interpretar(xml, mx):
    paginas, sub, medios = [], [], []
    if S["RE_INDICE"].search(xml):
        for b in S["RE_BLOQUE_MAPA"].finditer(xml):
            loc = S["RE_LOC"].search(b.group(1))
            if not loc:
                continue
            u = direccion(loc.group(1))
            if u and len(sub) < mx:
                sub.append(u)
    else:
        for b in S["RE_BLOQUE_URL"].finditer(xml):
            c = b.group(1)
            loc = S["RE_LOC"].search(c)
            if loc:
                u = direccion(loc.group(1))
                if u and len(paginas) < mx:
                    paginas.append(u)
            for m in S["RE_MEDIO"].finditer(c):
                u = direccion(m.group(1))
                if u and len(medios) < mx:
                    medios.append(u)
    return paginas, sub, medios


def atributos(texto):
    m = {}
    for x in F["RE_ATRIBUTO"].finditer(texto):
        n = x.group(1).lower()
        v = x.group(2) or x.group(3) or x.group(4) or ""
        if n not in m:
            m[n] = v
    return m


def mejor_de_srcset(srcset):
    mejor, peso_m = None, -1.0
    for trozo in srcset.split(","):
        partes = re.split(r"\s+", trozo.strip())
        url = partes[0]
        if not url or url.startswith("data:"):
            continue
        peso = 1.0
        if len(partes) > 1:
            d = partes[1].lower()
            try:
                n = float(d[:-1])
                if d.endswith(("w", "x")):
                    peso = n
            except ValueError:
                pass
        if peso > peso_m:
            peso_m, mejor = peso, url
    return mejor


def sin_escapes(s):
    return s.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&")


def extraer(html):
    medios, paginas, vistos = [], [], set()

    def medio(u, texto):
        x = u.strip()
        if not x or x.startswith(("data:", "blob:", "#")):
            return
        if len(medios) < 600 and x not in vistos:
            vistos.add(x)
            medios.append((x, texto.strip()[:120]))

    for m in F["RE_ETIQUETA"].finditer(html):
        a = atributos(m.group(2))
        texto = a.get("alt") or a.get("title") or ""
        for k in ("src", "data-src", "data-original", "data-lazy-src", "poster", "url"):
            if k in a:
                medio(a[k], texto)
        for k in ("srcset", "data-srcset"):
            if k in a:
                mj = mejor_de_srcset(a[k])
                if mj:
                    medio(mj, texto)
    for m in F["RE_META"].finditer(html):
        a = atributos(m.group(1))
        clave = (a.get("property") or a.get("name") or "").lower()
        if "content" in a and clave in ("og:video", "og:video:url", "og:video:secure_url", "og:audio", "og:audio:url", "og:image", "og:image:url", "twitter:player:stream"):
            medio(a["content"], "")
    for m in F["RE_JSONLD"].finditer(html):
        medio(sin_escapes(m.group(1)), "")
    for m in F["RE_LINK_RSS"].finditer(html):
        paginas.append(m.group(1))
    for m in F["RE_LINK_ATOM"].finditer(html):
        a = atributos(m.group(1))
        if "href" not in a:
            continue
        rel = (a.get("rel") or "alternate").lower()
        if rel == "enclosure":
            medio(a["href"], a.get("title", ""))
        elif rel == "alternate" and "html" in (a.get("type") or "text/html").lower() and "<entry" in html.lower():
            paginas.append(a["href"])
    return medios, paginas


# ---------------------------------------------------------------- sitemaps
ok("regex de sitemaps cargadas", len(S) >= 7, list(S))
ok("regex de fuentes cargadas", len(F) >= 6, list(F))

robots = "User-agent: *\nDisallow: /x\nSitemap: https://e.com/sitemap.xml\nsitemap: https://e.com/otro.xml.gz # c\nSitemap: ftp://malo/x\n"
ok("robots: dos sitemaps válidos", enlaces_de_robots(robots) == ["https://e.com/sitemap.xml", "https://e.com/otro.xml.gz"], enlaces_de_robots(robots))

xml = """<?xml version="1.0"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:image="http://www.google.com/schemas/sitemap-image/1.1" xmlns:video="http://www.google.com/schemas/sitemap-video/1.1">
<url><loc>https://e.com/a?x=1&amp;y=2</loc><lastmod>2024-01-01</lastmod>
  <image:image><image:loc>https://cdn.e.com/a.jpg</image:loc></image:image>
  <image:image><image:loc><![CDATA[https://cdn.e.com/b.jpg]]></image:loc></image:image>
  <video:video><video:content_loc>https://cdn.e.com/v.mp4</video:content_loc><video:player_loc>https://e.com/player?id=3</video:player_loc></video:video>
</url>
<url>
 <loc>
   https://e.com/b
 </loc></url>
<url><loc>/relativa</loc></url>
</urlset>"""
p, s, m = interpretar(xml, 100)
ok("urlset: páginas con entidades y espacios", p == ["https://e.com/a?x=1&y=2", "https://e.com/b"], p)
ok("urlset: medios (imagen, CDATA, vídeo, player)", m == ["https://cdn.e.com/a.jpg", "https://cdn.e.com/b.jpg", "https://cdn.e.com/v.mp4", "https://e.com/player?id=3"], m)
ok("urlset: sin submapas", s == [])
ok("urlset: ignora direcciones relativas", "/relativa" not in p)

indice = """<sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
<sitemap><loc>https://e.com/s1.xml</loc></sitemap><sitemap><loc>https://e.com/s2.xml.gz</loc></sitemap></sitemapindex>"""
p, s, m = interpretar(indice, 100)
ok("índice: dos submapas y ninguna página", s == ["https://e.com/s1.xml", "https://e.com/s2.xml.gz"] and p == [], (p, s))

grande = "<urlset>" + "".join("<url><loc>https://e.com/p%d</loc></url>" % i for i in range(500)) + "</urlset>"
ok("tope de direcciones", len(interpretar(grande, 100)[0]) == 100)
ok("sitemap vacío o roto no falla", interpretar("", 10) == ([], [], []) and interpretar("<urlset><url><loc>", 10)[0] == [])

# ---------------------------------------------------------------- fuentes
html = """<html><head>
<meta property="og:video" content="https://cdn.e.com/clip.mp4">
<meta name="twitter:player:stream" content="https://cdn.e.com/live.m3u8">
<meta property="og:image" content="/img/portada.jpg">
<link rel="stylesheet" href="/x.css"><link rel="alternate" type="application/rss+xml" href="/feed.xml">
<script type="application/ld+json">{"@type":"VideoObject","contentUrl":"https:\\/\\/cdn.e.com\\/ld.mp4?a=1\\u0026b=2","embedUrl":"https://e.com/embed/9"}</script>
</head><body>
<img src="/a.jpg" alt="Foto A" srcset="/a-480.jpg 480w, /a-1600.jpg 1600w, /a-800.jpg 800w">
<img data-src='lazy.png' src="data:image/gif;base64,AAAA">
<picture><source srcset="/p.avif 1x, /p@2x.avif 2x" type="image/avif"><img src="/p.jpg"></picture>
<video poster="/poster.jpg" src="/v.mp4"><source src="/v.webm" type="video/webm"></video>
<audio controls><source src="/a.mp3"></audio>
<a href="/pagina">no es medio</a>
</body></html>"""
med, pag = extraer(html)
urls = [u for u, _ in med]
ok("og:video, player stream y og:image", "https://cdn.e.com/clip.mp4" in urls and "https://cdn.e.com/live.m3u8" in urls and "/img/portada.jpg" in urls, urls)
ok("JSON-LD contentUrl sin escapes", "https://cdn.e.com/ld.mp4?a=1&b=2" in urls, urls)
ok("JSON-LD embedUrl también", "https://e.com/embed/9" in urls)
ok("srcset: solo la mayor", "/a-1600.jpg" in urls and "/a-480.jpg" not in urls and "/a-800.jpg" not in urls, urls)
ok("srcset con 1x/2x: la 2x", "/p@2x.avif" in urls and "/p.avif" not in urls, urls)
ok("alt como texto", ("/a.jpg", "Foto A") in med, med)
ok("data: no entra, data-src sí", "lazy.png" in urls and not any(u.startswith("data:") for u in urls), urls)
ok("video: src, poster y source", "/v.mp4" in urls and "/poster.jpg" in urls and "/v.webm" in urls, urls)
ok("audio source", "/a.mp3" in urls)
ok("los <a> no cuentan", "/pagina" not in urls)
ok("hoja de estilo y feed del <head> no cuentan", "/x.css" not in urls and "/feed.xml" not in urls and pag == [], (urls, pag))

rss = """<?xml version="1.0"?><rss xmlns:media="http://search.yahoo.com/mrss/"><channel><title>Pod</title><link>https://pod.com/</link>
<item><title>Ep1</title><link>https://pod.com/ep1</link><enclosure url="https://cdn.pod.com/ep1.mp3" length="123" type="audio/mpeg"/>
<media:content url="https://cdn.pod.com/ep1.jpg" medium="image"/></item>
<item><link><![CDATA[https://pod.com/ep2]]></link><enclosure url="https://cdn.pod.com/ep2.mp3" type="audio/mpeg"/></item></channel></rss>"""
med, pag = extraer(rss)
urls = [u for u, _ in med]
ok("RSS: enclosures y media:content", urls == ["https://cdn.pod.com/ep1.mp3", "https://cdn.pod.com/ep1.jpg", "https://cdn.pod.com/ep2.mp3"], urls)
ok("RSS: entradas como páginas (con CDATA)", pag == ["https://pod.com/", "https://pod.com/ep1", "https://pod.com/ep2"], pag)

atom = """<feed xmlns="http://www.w3.org/2005/Atom"><link rel="self" href="https://b.com/atom"/><link href="https://b.com/"/>
<entry><link rel="alternate" type="text/html" href="https://b.com/e1"/><link rel="enclosure" href="https://b.com/e1.mp3" title="Audio 1"/></entry></feed>"""
med, pag = extraer(atom)
ok("Atom: enclosure con título", med == [("https://b.com/e1.mp3", "Audio 1")], med)
ok("Atom: páginas alternate, no self", pag == ["https://b.com/", "https://b.com/e1"], pag)

ok("página sin nada no falla", extraer("<html></html>") == ([], []) and extraer("") == ([], []))
ok("muchas imágenes: tope 600", len(extraer("".join('<img src="/i%d.jpg">' % i for i in range(1000)))[0]) == 600)

print()
print("TODO CORRECTO" if fallos == 0 else "%d FALLO(S)" % fallos)
sys.exit(1 if fallos else 0)
