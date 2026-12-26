package com.optimo.navegador

/** Colores como cadenas "#RRGGBB" para las paginas internas. */
class Colores(
    val fondo: String,
    val texto: String,
    val superficie: String,
    val acento: String,
    val tenue: String
)

/** Paginas internas (inicio y error) generadas como HTML. Solo el selector de buscador del inicio usa JavaScript. */
object Paginas {

    fun esc(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;")

    private fun estilo(c: Colores): String =
        "*{box-sizing:border-box}" +
            "body{margin:0;padding:24px 20px;background:" + c.fondo + ";color:" + c.texto +
            ";font-family:sans-serif;text-align:center}" +
            "h1{font-size:34px;margin:56px 0 4px;letter-spacing:1px;color:" + c.acento + "}" +
            "p{color:" + c.tenue + ";margin:6px 0 22px}" +
            "form{max-width:520px;margin:0 auto 28px}" +
            "input{width:100%;padding:14px 18px;font-size:17px;border:0;border-radius:28px;" +
            "background:" + c.superficie + ";color:" + c.texto + ";outline:none}" +
            ".g{display:flex;flex-wrap:wrap;justify-content:center;max-width:520px;margin:0 auto}" +
            ".a{width:25%;min-width:76px;padding:10px 4px;text-decoration:none;color:" + c.texto + "}" +
            ".i{display:block;width:48px;height:48px;line-height:48px;margin:0 auto 6px;border-radius:50%;" +
            "background:" + c.superficie + ";color:" + c.acento + ";font-size:22px;font-weight:bold}" +
            ".t{display:block;font-size:12px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}" +
            "a.p{font-size:12px;color:" + c.tenue + ";text-decoration:none;opacity:.8}" +
            "a.e{position:fixed;bottom:20px;left:50%;margin-left:-26px;width:52px;height:52px;border-radius:50%;" +
            "background:" + c.superficie + ";display:flex;align-items:center;justify-content:center;opacity:.92}" +
            "a.b{display:inline-block;margin-top:8px;padding:12px 26px;border-radius:24px;" +
            "background:" + c.acento + ";color:" + c.fondo + ";text-decoration:none;font-weight:bold}"

    private fun cabecera(c: Colores, titulo: String): String =
        "<!doctype html><html lang=\"es\"><head><meta charset=\"utf-8\">" +
            "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
            "<title>" + esc(titulo) + "</title><style>" + estilo(c) + "</style></head><body>"

    /** Titulo de la pagina de error: el historial lo usa para no guardar paginas de error. */
    const val TITULO_ERROR = "No se pudo cargar la página"

    val ATAJOS_POR_DEFECTO: List<Pair<String, String>> = listOf(
        Pair("Wikipedia", "https://es.wikipedia.org/"),
        Pair("YouTube", "https://m.youtube.com/"),
        Pair("GitHub", "https://github.com/"),
        Pair("OpenStreetMap", "https://www.openstreetmap.org/")
    )

    // ---------------------------------------------------------------- pantalla de inicio editable

    /** Apariencia y contenido de la página de inicio (se guardan en Ajustes; ver «Pantalla de inicio…»). */
    class ConfigInicio(
        val titulo: String,
        val subtitulo: String,
        val buscador: Boolean,
        val accesos: Boolean,
        val maxAccesos: Int,
        val cuadrados: Boolean,
        val enlacePersonalizar: Boolean,
        val escudo: Boolean = true,
        /** Aplicaciones instaladas que se muestran, y si van en sección aparte (true) o mezcladas con los accesos (false). */
        val apps: List<AppInicio> = emptyList(),
        val appsAparte: Boolean = true
    )

    /** Una aplicación instalada en la pantalla de inicio: [icono] es una imagen data: ya lista. */
    class AppInicio(val id: String, val nombre: String, val icono: String)

    private fun fichaApp(a: AppInicio): String =
        "<a class=\"a\" href=\"optimo://app/" + esc(a.id) + "\"><span class=\"i\" style=\"background:url(" + esc(a.icono) +
            ") center/cover\"></span><span class=\"t\">" + esc(a.nombre) + "</span></a>"

    /** Tema de colores de la página de inicio. [colores] es null en «Automático» (sigue al sistema) y «Personalizado». */
    class TemaInicio(val id: String, val nombre: String, val colores: Colores?)

    val TEMAS_INICIO: List<TemaInicio> = listOf(
        TemaInicio("auto", "Automático (claro u oscuro según el sistema)", null),
        TemaInicio("claro", "Claro", Colores("#FFFFFF", "#202124", "#F1F3F4", "#00897B", "#5F6368")),
        TemaInicio("oscuro", "Oscuro", Colores("#121418", "#E8EAED", "#1E2229", "#00BFA5", "#9AA0A6")),
        TemaInicio("negro", "Negro (AMOLED)", Colores("#000000", "#F1F1F1", "#15171A", "#00BFA5", "#8E9399")),
        TemaInicio("oceano", "Océano", Colores("#0B1F33", "#E6F1FB", "#12304D", "#4FC3F7", "#8FB3CF")),
        TemaInicio("bosque", "Bosque", Colores("#10201A", "#E8F3EC", "#1A3328", "#7BD389", "#93B3A0")),
        TemaInicio("atardecer", "Atardecer", Colores("#2A1620", "#FBEAEF", "#3C2030", "#FF8A65", "#C9A3B0")),
        TemaInicio("papel", "Papel", Colores("#FAF4E8", "#3B3226", "#EFE6D2", "#B5651D", "#7C705D")),
        TemaInicio("personalizado", "Personalizado (eliges cada color)", null)
    )

    private val RE_HEX = Regex("^#[0-9A-Fa-f]{6}$")

    /** "#RRGGBB" válido o null. Acepta con o sin «#» y la forma corta de 3 cifras. Los colores van a CSS: solo pasan los válidos. */
    fun normalizarHex(texto: String): String? {
        var t = texto.trim()
        if (t.startsWith("#")) t = t.substring(1)
        if (t.length == 3 && t.all { it.isLetterOrDigit() }) t = "" + t[0] + t[0] + t[1] + t[1] + t[2] + t[2]
        val r = "#" + t.uppercase()
        return if (RE_HEX.matches(r)) r else null
    }

    /** Mezcla dos colores "#RRGGBB": 0 = a, 1 = b. Sirve para derivar el color atenuado del texto. */
    fun mezclar(a: String, b: String, t: Double): String {
        fun canal(s: String, i: Int): Int = s.substring(1 + 2 * i, 3 + 2 * i).toInt(16)
        val sb = StringBuilder("#")
        for (i in 0..2) {
            val v = Math.round(canal(a, i) * (1 - t) + canal(b, i) * t).toInt().coerceIn(0, 255)
            sb.append(String.format("%02X", v))
        }
        return sb.toString()
    }

    /** Colores a partir de los cuatro elegidos a mano; el atenuado sale de mezclar texto y fondo. */
    fun coloresPersonalizados(fondo: String, texto: String, acento: String, superficie: String): Colores =
        Colores(fondo, texto, superficie, acento, mezclar(texto, fondo, 0.4))

    /**
     * Caja de búsqueda con flecha para elegir otro buscador solo para esa búsqueda: no cambia el predeterminado.
     * La flecha nace oculta y la muestra el script, así que sin JavaScript queda la caja de siempre.
     */
    private fun formularioBusqueda(c: Colores, motor: Motor): String {
        val sb = StringBuilder()
        sb.append("<style>form{position:relative}#f{display:none;position:absolute;right:4px;top:50%;transform:translateY(-50%);")
        sb.append("width:44px;height:44px;border:0;border-radius:22px;background:transparent;color:").append(c.acento)
        sb.append(";font-size:22px}#m{position:absolute;right:0;top:100%;margin-top:6px;width:230px;max-width:100%;z-index:5;")
        sb.append("overflow:hidden;border-radius:18px;border:1px solid ").append(c.tenue).append(";background:").append(c.superficie)
        sb.append("}#m[hidden]{display:none}#m button{display:block;width:100%;height:46px;padding:0 18px;border:0;")
        sb.append("background:transparent;color:").append(c.texto).append(";font-size:16px;text-align:left}")
        sb.append("#m button[aria-checked=true]{color:").append(c.acento).append(";font-weight:bold}")
        sb.append("#m button[aria-checked=true]::after{content:'✓';float:right}</style>")
        sb.append("<form action=\"").append(esc(motor.accion())).append("\" method=\"get\">")
        sb.append("<input id=\"q\" type=\"search\" name=\"").append(esc(motor.parametro()))
        sb.append("\" placeholder=\"Buscar con ").append(esc(motor.nombre)).append("\" autocomplete=\"off\">")
        sb.append("<button type=\"button\" id=\"f\" aria-label=\"Elegir buscador\" aria-expanded=\"false\">▾</button>")
        sb.append("<div id=\"m\" hidden>")
        for (m in Omnibox.MOTORES) {
            sb.append("<button type=\"button\" role=\"menuitemradio\" aria-checked=\"").append(m.id == motor.id)
            sb.append("\" data-a=\"").append(esc(m.accion())).append("\" data-p=\"").append(esc(m.parametro()))
            sb.append("\" data-n=\"").append(esc(m.nombre)).append("\">").append(esc(m.nombre)).append("</button>")
        }
        sb.append("</div></form><script>").append(JS_SELECTOR).append("</script>")
        return sb.toString()
    }

    private const val JS_SELECTOR = """
(function(){
var q=document.getElementById('q'),f=document.getElementById('f'),m=document.getElementById('m'),fm=q.form;
var o=m.querySelectorAll('button'),def=m.querySelector('[aria-checked=true]');
function abrir(si){m.hidden=!si;f.setAttribute('aria-expanded',si);f.textContent=si?'▴':'▾';}
function elegir(b){
for(var i=0;i<o.length;i++)o[i].setAttribute('aria-checked',o[i]===b);
fm.action=b.getAttribute('data-a');q.name=b.getAttribute('data-p');
q.placeholder='Buscar con '+b.getAttribute('data-n');}
f.style.display='block';q.style.paddingRight='54px';
f.onclick=function(){abrir(m.hidden);};
for(var i=0;i<o.length;i++)o[i].onclick=function(){elegir(this);abrir(false);q.focus();};
document.addEventListener('click',function(e){if(e.target!==f&&!m.contains(e.target))abrir(false);});
window.addEventListener('pageshow',function(){if(def)elegir(def);abrir(false);});
})();
"""

    /** Pagina de nueva pestaña: buscador y accesos directos (marcadores, propios o predeterminados), todo opcional. */
    fun inicio(c: Colores, motor: Motor, atajos: List<Pair<String, String>>, cfg: ConfigInicio): String {
        val sb = StringBuilder()
        sb.append(cabecera(c, "Optimo"))
        if (cfg.cuadrados) sb.append("<style>.i{border-radius:14px}</style>")
        if (cfg.titulo.isNotBlank()) sb.append("<h1>").append(esc(cfg.titulo)).append("</h1>")
        else sb.append("<div style=\"height:40px\"></div>")
        if (cfg.subtitulo.isNotBlank()) sb.append("<p>").append(esc(cfg.subtitulo)).append("</p>")
        if (cfg.buscador) sb.append(formularioBusqueda(c, motor))
        if (cfg.apps.isNotEmpty() && cfg.appsAparte) {
            sb.append("<p style=\"margin:22px 0 0;font-size:12px;letter-spacing:.08em;opacity:.7\">APLICACIONES</p><div class=\"g\">")
            for (a in cfg.apps) sb.append(fichaApp(a))
            sb.append("</div>")
        }
        if (cfg.accesos || (cfg.apps.isNotEmpty() && !cfg.appsAparte)) {
            sb.append("<div class=\"g\">")
            if (!cfg.appsAparte) for (a in cfg.apps) sb.append(fichaApp(a))
            var n = 0
            if (cfg.accesos) for ((titulo, url) in atajos) {
                if (n >= cfg.maxAccesos) break
                // Solo direcciones web y marcadores de archivos locales (optimo://local/…, los abre MainActivity).
                if (!(url.startsWith("http://") || url.startsWith("https://") || url.startsWith("optimo://local/"))) continue
                val nombre = if (titulo.isNotBlank()) titulo.trim() else Omnibox.hostDe(url)
                val inicial = nombre.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
                sb.append("<a class=\"a\" href=\"").append(esc(url)).append("\">")
                sb.append("<span class=\"i\">").append(esc(inicial)).append("</span>")
                sb.append("<span class=\"t\">").append(esc(nombre)).append("</span></a>")
                n++
            }
            sb.append("</div>")
        }
        if (cfg.enlacePersonalizar) {
            sb.append("<p style=\"margin-top:36px\"><a class=\"p\" href=\"").append(URL_PERSONALIZAR)
            sb.append("\">⚙ Personalizar esta pantalla</a></p>")
        }
        if (cfg.escudo) {
            sb.append("<a class=\"e\" href=\"").append(URL_PROTECCION).append("\" aria-label=\"Protección y privacidad\">")
            sb.append("<svg viewBox=\"0 0 24 24\" width=\"26\" height=\"26\" fill=\"none\" stroke=\"").append(c.acento)
            sb.append("\" stroke-width=\"1.8\" stroke-linejoin=\"round\" stroke-linecap=\"round\">")
            sb.append("<path d=\"M12 2.5l7.5 3v5.5c0 5-3.3 8.8-7.5 10.5C7.8 19.8 4.5 16 4.5 11V5.5z\"/>")
            sb.append("<path d=\"M8.3 12l2.7 2.7 4.8-5.5\"/></svg></a>")
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    /** Enlace interno de la página de inicio que abre sus ajustes (lo recoge MainActivity). */
    const val URL_PERSONALIZAR = "optimo://personalizar"

    /** Icono de escudo de la página de inicio: abre el centro de protección y privacidad. */
    const val URL_PROTECCION = "optimo://proteccion"

    /** Pagina de error de carga con enlace para reintentar. */
    fun error(c: Colores, url: String, descripcion: String): String {
        val sb = StringBuilder()
        sb.append(cabecera(c, TITULO_ERROR))
        sb.append("<h1>No se pudo cargar</h1>")
        sb.append("<p>").append(esc(url)).append("</p>")
        sb.append("<p>").append(esc(descripcion)).append("</p>")
        sb.append("<p>Comprueba tu conexión o la dirección e inténtalo de nuevo.</p>")
        sb.append("<a class=\"b\" href=\"").append(esc(url)).append("\">Reintentar</a>")
        sb.append("</body></html>")
        return sb.toString()
    }
}

