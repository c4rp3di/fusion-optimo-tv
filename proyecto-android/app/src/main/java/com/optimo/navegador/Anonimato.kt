package com.optimo.navegador

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.util.WeakHashMap
import java.util.concurrent.Executor

/**
 * Anonimato al navegar (1.90.0). Piezas independientes:
 *
 *  1. **Huella digital** ([Ajustes.anonHuella]): script de inicio de documento que reduce lo que la página puede medir para reconocerte.
 *     Estándar (1): «no me rastrees» (Sec-GPC / DNT), sin batería, tipo de red, memoria ni núcleos reales.
 *     Estricto (2): además ruido estable en canvas, WebGL y audio, sin referer entre sitios, sin lista de dispositivos multimedia y sin WebRTC.
 *  2. **Región** ([Ajustes.anonRegion]): zona horaria e idioma que anuncia el navegador (JS: Date, Intl, navigator.language; cabecera Accept-Language
 *     de la carga principal). Real, neutro (UTC y en-US) o el de un país.
 *  3. **Enlaces limpios** ([Ajustes.anonLimpiarUrl]): quita utm_*, fbclid, gclid… de los enlaces.
 *  4. **Proxy o Tor** ([Ajustes.anonProxy]): el WebView sale por el proxy ([ProxyController]) y TODA la red propia de Optimo (descargas, rastreador,
 *     miniaturas, scripts, listas, visor) también, porque pasa por [ClienteSeguro]. Falla cerrado: sin proxy disponible no se navega ni se
 *     descarga por la conexión directa. El nombre lo resuelve el proxy (sin DNS local), lo que también permite las direcciones .onion con Tor.
 *  5. «Ver sin protección» en un sitio (pausa de [ProteccionSitio]) apaga el script en ese sitio; con proxy configurado, WebRTC sigue desactivado (1.95.2).
 */
class Anonimato(private val ajustes: Ajustes) {

    private val semilla: Int = java.util.Random().nextInt()
    private val manejadores = WeakHashMap<WebView, ScriptHandler>()
    private val soportaInicio: Boolean by lazy {
        try { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) } catch (e: Throwable) { false }
    }

    companion object {
        const val PROXY_TOR_HTTP = "http://127.0.0.1:8118"
        const val PROXY_TOR_SOCKS = "socks5://127.0.0.1:9050"

        /** Regiones ofrecidas: nombre, zona horaria, idioma. «Real» no está en la lista (valor vacío). */
        val REGIONES = listOf(
            Triple("Neutro (UTC, inglés)", "UTC", "en-US"),
            Triple("Alemania", "Europe/Berlin", "de-DE"),
            Triple("Reino Unido", "Europe/London", "en-GB"),
            Triple("Países Bajos", "Europe/Amsterdam", "nl-NL"),
            Triple("Francia", "Europe/Paris", "fr-FR"),
            Triple("Suiza", "Europe/Zurich", "de-CH"),
            Triple("Suecia", "Europe/Stockholm", "sv-SE"),
            Triple("Estados Unidos (este)", "America/New_York", "en-US"),
            Triple("Canadá", "America/Toronto", "en-CA"),
            Triple("Japón", "Asia/Tokyo", "ja-JP")
        )

        // ---- estado de proxy compartido con la red propia (ClienteSeguro, RedSegura, descargas…)

        /** Hay un proxy configurado (válido o no): si es así, nada sale por la conexión directa. */
        @Volatile var configurado: Boolean = false

        /** El proxy de [java.net.Proxy] para la red propia; null si no hay o la dirección no es válida (con [configurado], se falla cerrado). */
        @Volatile var proxyJava: Proxy? = null

        /** El proxy es Tor (OptimoTor u Orbot): solo entonces se abren las direcciones .onion. */
        @Volatile var tor: Boolean = false

        /** El WebView ya aplicó el proxy (la configuración es asíncrona). */
        @Volatile private var webViewListo: Boolean = false

        /** El WebView no admite proxy: no se puede navegar con proxy configurado. */
        @Volatile var webViewSinProxy: Boolean = false

        private val pendientes = ArrayList<Runnable>()
        private val principal = Handler(Looper.getMainLooper())

        /** Optimo está esperando a que OptimoTor termine de conectar Tor: las páginas se retienen en vez de fallar. */
        @Volatile var torEnArranque: Boolean = false
            private set

        /** La dirección de proxy que se aplicó la última vez (ya resueltos los puertos de OptimoTor). */
        @Volatile var direccionAplicada: String = ""

        fun fijarTorEnArranque(v: Boolean) {
            torEnArranque = v
            if (!v && (webViewListo || !configurado)) vaciarPendientes()
        }

        /**
         * La dirección real a usar para la guardada: los dos ajustes de Tor son «direcciones tipo»; si OptimoTor está conectada y
         * eligió otros puertos (porque los habituales estaban ocupados o los cambió el usuario), se usan los suyos.
         */
        fun direccionEfectiva(guardada: String): String {
            val t = guardada.trim()
            if (OptimoTorControl.estado == OptimoTorControl.CONECTADO) {
                if (t == PROXY_TOR_SOCKS && OptimoTorControl.socks > 0) return "socks5://127.0.0.1:" + OptimoTorControl.socks
                if (t == PROXY_TOR_HTTP && OptimoTorControl.http > 0) return "http://127.0.0.1:" + OptimoTorControl.http
            }
            return t
        }

        /** ¿Se puede cargar una página ahora? Sin proxy configurado, siempre. */
        fun puedeNavegar(): Boolean = !configurado || (webViewListo && proxyJava != null && !torEnArranque)

        /** Ejecuta [r] (en el hilo principal) cuando el proxy del WebView esté aplicado; de inmediato si ya lo está o no hay proxy. */
        fun cuandoListo(r: Runnable) {
            synchronized(pendientes) {
                if (configurado && (!webViewListo || torEnArranque) && !webViewSinProxy) {
                    pendientes.add(r)
                    return
                }
            }
            principal.post(r)
        }

        private fun vaciarPendientes() {
            val l = synchronized(pendientes) { val c = ArrayList(pendientes); pendientes.clear(); c }
            for (r in l) principal.post(r)
        }

        /** La dirección del proxy como [Proxy]: http://equipo:puerto o socks5://equipo:puerto (sin esquema, http). */
        fun parsearProxy(dir: String): Proxy? {
            val t = dir.trim()
            if (t.isEmpty()) return null
            return try {
                val u = URI(if (t.contains("://")) t else "http://$t")
                val host = u.host ?: return null
                val puerto = u.port
                if (puerto !in 1..65535) return null
                val tipo = when ((u.scheme ?: "").lowercase()) {
                    "http", "https" -> Proxy.Type.HTTP
                    "socks", "socks5", "socks5h" -> Proxy.Type.SOCKS
                    else -> return null
                }
                Proxy(tipo, InetSocketAddress.createUnresolved(host, puerto))
            } catch (e: Exception) {
                null
            }
        }

        private fun esDeTor(dir: String): Boolean {
            val t = dir.trim().lowercase()
            if (t == PROXY_TOR_HTTP || t == PROXY_TOR_SOCKS) return true
            return t.endsWith(":9050") || t.endsWith(":9150") || t.endsWith(":8118")
        }

        private val PARAMETROS = hashSetOf(
            "fbclid", "gclid", "gclsrc", "gbraid", "wbraid", "dclid", "msclkid", "yclid", "twclid", "ttclid", "li_fat_id",
            "igshid", "mc_cid", "mc_eid", "_hsenc", "_hsmi", "mkt_tok", "vero_id", "oly_enc_id", "oly_anon_id",
            "fb_action_ids", "fb_action_types", "fb_source", "ref_src", "ref_url", "s_cid", "_ga", "_gl", "_openstat"
        )

        private fun esRastreador(nombre: String): Boolean = nombre.startsWith("utm_") || PARAMETROS.contains(nombre)

        /** La dirección sin parámetros de seguimiento, o null si no tenía ninguno (o no es una dirección con consulta). */
        fun limpiarUrl(url: String): String? {
            val q = url.indexOf('?')
            if (q < 0) return null
            val almohadilla = url.indexOf('#')
            if (almohadilla in 0 until q) return null
            val fin = if (almohadilla < 0) url.length else almohadilla
            val consulta = url.substring(q + 1, fin)
            if (consulta.isEmpty()) return null
            val trozos = consulta.split('&')
            val quedan = trozos.filter { t -> !esRastreador(t.substringBefore('=').lowercase()) }
            if (quedan.size == trozos.size) return null
            val sb = StringBuilder(url.substring(0, q))
            if (quedan.isNotEmpty()) sb.append('?').append(quedan.joinToString("&"))
            sb.append(url.substring(fin))
            return sb.toString()
        }

        /**
         * ¿La red por la que sale Optimo es una VPN (p. ej. la de Orbot)? Entonces el tráfico va por ella aunque el proxy de
         * Optimo esté desactivado: el sistema lo decide, no la app.
         */
        fun hayVpn(ctx: Context): Boolean = try {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val red = cm.activeNetwork
            red != null && cm.getNetworkCapabilities(red)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        } catch (e: Throwable) {
            false
        }

        /** ¿Es [host] una dirección .onion? */
        fun esOnion(host: String): Boolean = host.lowercase().trimEnd('.').endsWith(".onion")

        /** Nombre corto del proxy para las pantallas de ajustes. */
        fun nombreProxy(p: String): String = when (p) {
            "" -> "desactivado"
            PROXY_TOR_HTTP -> "Tor (HTTP)"
            PROXY_TOR_SOCKS -> "Tor (SOCKS)"
            else -> p
        }

        /** «zona|idioma» → par; null si el texto no tiene esa forma. */
        fun partesRegion(r: String): Pair<String, String>? {
            val i = r.indexOf('|')
            if (i <= 0 || i == r.length - 1) return null
            return Pair(r.substring(0, i).trim(), r.substring(i + 1).trim())
        }

        fun nombreRegion(r: String): String {
            if (r.isEmpty()) return "real"
            val p = partesRegion(r) ?: return "real"
            return REGIONES.firstOrNull { it.second == p.first && it.third == p.second }?.first ?: (p.first + " · " + p.second)
        }

        /**
         * Consulta la IP y el país con los que sales a internet, por la misma red que usa Optimo (con proxy, el proxy). Hilo de fondo.
         * Devuelve «IP · país», más «Tor: sí/no» si se pudo saber. Lanza si no hay conexión.
         */
        fun comprobarIp(): String {
            val a = leerJson("https://ipwho.is/")
            val ip = a.optString("ip")
            val pais = a.optString("country")
            val sb = StringBuilder()
            sb.append(if (ip.isEmpty()) "No se pudo leer la dirección" else ip)
            if (pais.isNotEmpty()) sb.append(" · ").append(pais)
            try {
                val t = leerJson("https://check.torproject.org/api/ip")
                sb.append("\nSales por Tor: ").append(if (t.optBoolean("IsTor")) "sí" else "no")
            } catch (e: Exception) {
                // Sin la comprobación de Tor: solo IP y país.
            }
            return sb.toString()
        }

        private fun leerJson(url: String): JSONObject {
            val c = ClienteSeguro.abrir(url, RedSegura.hostDe(url))
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 20000
                c.setRequestProperty("Accept", "application/json")
                if (c.responseCode != 200) throw java.io.IOException("HTTP " + c.responseCode)
                val texto = c.inputStream.use { it.readBytes().take(20000).toByteArray().toString(Charsets.UTF_8) }
                return JSONObject(texto)
            } finally {
                c.disconnect()
            }
        }
    }

    /** Cabeceras extra de la carga principal de una página: «Global Privacy Control» y el idioma elegido. */
    fun cabeceras(): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        if (ajustes.anonHuella > 0) m["Sec-GPC"] = "1"
        val r = partesRegion(ajustes.anonRegion)
        if (r != null) {
            val base = r.second.substringBefore('-')
            m["Accept-Language"] = if (base == r.second) r.second else r.second + "," + base + ";q=0.9"
        }
        return m
    }

    /**
     * Aplica (o quita) el proxy: el de la red propia (inmediato) y el del WebView (asíncrono). Devuelve false si la dirección no vale o este
     * WebView no admite proxy; con proxy configurado eso significa que no se navega (falla cerrado).
     */
    fun aplicarProxy(): Boolean {
        val guardada = ajustes.anonProxy.trim()
        val dir = direccionEfectiva(guardada)
        direccionAplicada = dir
        configurado = dir.isNotEmpty()
        proxyJava = parsearProxy(dir)
        tor = configurado && esDeTor(guardada)
        webViewSinProxy = false
        val ejecutor = Executor { r -> r.run() }
        try {
            if (!configurado) {
                webViewListo = false
                if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                    ProxyController.getInstance().clearProxyOverride(ejecutor, Runnable { })
                }
                vaciarPendientes()
                return true
            }
            if (proxyJava == null) {
                webViewListo = false
                return false
            }
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                webViewListo = false
                webViewSinProxy = true
                return false
            }
            webViewListo = false
            ProxyController.getInstance().setProxyOverride(
                ProxyConfig.Builder().addProxyRule(dir).build(), ejecutor,
                Runnable { webViewListo = true; vaciarPendientes() }
            )
            return true
        } catch (e: Throwable) {
            webViewListo = false
            webViewSinProxy = true
            return false
        }
    }

    /** (Re)instala el script en [web]; llamar al crear la pestaña y al cambiar ajustes o pausas. */
    fun instalar(web: WebView) {
        manejadores.remove(web)?.let { try { it.remove() } catch (e: Exception) { } }
        if (!soportaInicio) return
        val nivel = ajustes.anonHuella.coerceIn(0, 2)
        val region = partesRegion(ajustes.anonRegion)
        val sinWebrtc = configurado || nivel >= 2
        if (nivel == 0 && !sinWebrtc && region == null) return
        val pausados = JSONArray()
        for (h in ajustes.sitiosPausados()) pausados.put(h.lowercase().removePrefix("www."))
        val js = GUION
            .replace("__PAUSA__", pausados.toString())
            .replace("__NIVEL__", nivel.toString())
            .replace("__SEMILLA__", semilla.toString())
            .replace("__WEBRTC__", if (sinWebrtc) "true" else "false")
            .replace("__PROXY__", if (configurado) "true" else "false")
            .replace("__TZ__", JSONObject.quote(region?.first ?: ""))
            .replace("__LANG__", JSONObject.quote(region?.second ?: ""))
        try {
            manejadores[web] = WebViewCompat.addDocumentStartJavaScript(web, js, setOf("*"))
        } catch (e: Exception) { }
    }
}

private const val GUION = """(function(){
var PAUSA=__PAUSA__,NIVEL=__NIVEL__,SEMILLA=__SEMILLA__,SIN_WEBRTC=__WEBRTC__,TZ=__TZ__,LANG=__LANG__,PROXY=__PROXY__,PAUSADO=false;
try{var h=(location.hostname||'').toLowerCase().replace(/^www\./,'');
for(var i=0;i<PAUSA.length;i++){if(h===PAUSA[i]||h.endsWith('.'+PAUSA[i])){PAUSADO=true;break;}}}catch(e){}
// «Ver sin protección» apaga el script en ese sitio, salvo WebRTC con proxy: sin él la página vería tu IP real aunque salgas por Tor.
if(PAUSADO&&!PROXY)return;
function def(o,n,get){try{Object.defineProperty(o,n,{get:get,configurable:true,enumerable:true});}catch(e){}}
function rng(s){return function(){s|=0;s=s+0x6D2B79F5|0;var t=Math.imul(s^s>>>15,1|s);t=t+Math.imul(t^t>>>7,61|t)^t;return((t^t>>>14)>>>0)/4294967296;};}
try{
if(SIN_WEBRTC){['RTCPeerConnection','webkitRTCPeerConnection','RTCSessionDescription','RTCIceCandidate'].forEach(function(n){
try{Object.defineProperty(window,n,{value:undefined,configurable:true,writable:true});}catch(e){}});}
}catch(e){}
if(PAUSADO)return;
var N=Navigator.prototype;
try{
if(LANG){
var LL=[LANG],b=LANG.split('-')[0];if(b!==LANG)LL.push(b);
def(N,'language',function(){return LANG;});
def(N,'languages',function(){return Object.freeze(LL.slice());});
}
}catch(e){}
try{
if(!LANG&&!TZ)throw 0;
var OD=Date,DTF=Intl.DateTimeFormat;
function conLocale(a){if(LANG&&a[0]===undefined)a[0]=LANG;return a;}
['DateTimeFormat','NumberFormat','Collator','PluralRules','RelativeTimeFormat','ListFormat','DisplayNames'].forEach(function(n){
var O=Intl[n];if(!O||(!LANG&&n!=='DateTimeFormat'))return;
try{Intl[n]=new Proxy(O,{
construct:function(t,a,nt){a=Array.prototype.slice.call(a);conLocale(a);
if(n==='DateTimeFormat'&&TZ){a[1]=Object.assign({timeZone:TZ},a[1]||{});}
return Reflect.construct(t,a,nt);},
apply:function(t,th,a){a=Array.prototype.slice.call(a);conLocale(a);
if(n==='DateTimeFormat'&&TZ){a[1]=Object.assign({timeZone:TZ},a[1]||{});}
return Reflect.apply(t,th,a);}});}catch(e){}});
var DP=OD.prototype;
['toLocaleString','toLocaleDateString','toLocaleTimeString'].forEach(function(n){
var o=DP[n];
DP[n]=function(l,op){if(l===undefined&&LANG)l=LANG;if(TZ){op=Object.assign({timeZone:TZ},op||{});}return o.call(this,l,op);};});
if(TZ){
var fmt=new DTF('en-US',{timeZone:TZ,hourCycle:'h23',year:'numeric',month:'numeric',day:'numeric',hour:'numeric',minute:'numeric',second:'numeric'});
var fnm=new DTF('en-US',{timeZone:TZ,timeZoneName:'long'});
function off(t){var o={};fmt.formatToParts(new OD(t)).forEach(function(x){o[x.type]=x.value;});
var u=OD.UTC(+o.year,+o.month-1,+o.day,(+o.hour)%24,+o.minute,+o.second);
return Math.round((u-Math.floor(t/1000)*1000)/60000);}
['FullYear','Month','Date','Day','Hours','Minutes','Seconds','Milliseconds'].forEach(function(g){
DP['get'+g]=function(){var t=this.getTime();if(t!==t)return NaN;return new OD(t+off(t)*60000)['getUTC'+g]();};});
DP.getTimezoneOffset=function(){var t=this.getTime();if(t!==t)return NaN;return 0-off(t);};
['FullYear','Month','Date','Hours','Minutes','Seconds','Milliseconds'].forEach(function(s){
DP['set'+s]=function(){var t=this.getTime();if(t!==t)t=0;var o=off(t);var d=new OD(t+o*60000);
d['setUTC'+s].apply(d,arguments);var n=d.getTime();if(n!==n){this.setTime(NaN);return NaN;}
var g=n-o*60000;return this.setTime(n-off(g)*60000);};});
var DIAS=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'],MES=['Jan','Feb','Mar','Apr','May','Jun','Jul','Aug','Sep','Oct','Nov','Dec'];
function dos(n){return (n<10?'0':'')+n;}
function parteDia(d){return DIAS[d.getDay()]+' '+MES[d.getMonth()]+' '+dos(d.getDate())+' '+String(d.getFullYear()).padStart(4,'0');}
function parteHora(d){var t=d.getTime(),o=off(t),s=o>=0?'+':'-',a=Math.abs(o);
var nm='';fnm.formatToParts(new OD(t)).forEach(function(x){if(x.type==='timeZoneName')nm=x.value;});
return dos(d.getHours())+':'+dos(d.getMinutes())+':'+dos(d.getSeconds())+' GMT'+s+dos(Math.floor(a/60))+dos(a%60)+' ('+nm+')';}
DP.toDateString=function(){return this.getTime()!==this.getTime()?'Invalid Date':parteDia(this);};
DP.toTimeString=function(){return this.getTime()!==this.getTime()?'Invalid Date':parteHora(this);};
DP.toString=function(){return this.getTime()!==this.getTime()?'Invalid Date':parteDia(this)+' '+parteHora(this);};
window.Date=new Proxy(OD,{construct:function(t,a,nt){
if(a.length>=2){var v=Array.prototype.slice.call(a);var t0=OD.UTC.apply(null,v.map(Number));
if(t0===t0){var g=t0-off(t0)*60000;t0=t0-off(g)*60000;}return new OD(t0);}
return Reflect.construct(t,a,nt);}});
}
}catch(e){}
if(NIVEL<1)return;
try{
def(N,'globalPrivacyControl',function(){return true;});
def(N,'doNotTrack',function(){return '1';});
def(N,'hardwareConcurrency',function(){return 8;});
def(N,'deviceMemory',function(){return 8;});
def(N,'connection',function(){return undefined;});
try{Object.defineProperty(N,'getBattery',{value:undefined,configurable:true,writable:true});}catch(e){}
}catch(e){}
if(NIVEL<2)return;
try{
var m=document.createElement('meta');m.name='referrer';m.content='same-origin';
(document.head||document.documentElement).appendChild(m);
def(Document.prototype,'referrer',function(){return '';});
}catch(e){}
try{
function ruido(im){var d=im.data,r=rng(SEMILLA);for(var i=0;i<d.length;i+=4){var v=r();if(v<0.06){var k=(v*1000|0)%3;d[i+k]=d[i+k]^1;}}}
var CP=HTMLCanvasElement.prototype,oTD=CP.toDataURL,oTB=CP.toBlob,oGC=CP.getContext;
var CX=CanvasRenderingContext2D.prototype,oGI=CX.getImageData;
var otros=new WeakSet();
CP.getContext=function(t){var r=oGC.apply(this,arguments);if(t&&String(t).indexOf('2d')<0)otros.add(this);return r;};
function copia(c){
if(otros.has(c))return null;
var w=c.width,h=c.height;if(!w||!h||w*h>2000000)return null;
try{var t=document.createElement('canvas');t.width=w;t.height=h;
var x=oGC.call(t,'2d');x.drawImage(c,0,0);
var im=oGI.call(x,0,0,w,h);ruido(im);x.putImageData(im,0,0);return t;}catch(e){return null;}}
CP.toDataURL=function(){var s=copia(this);return oTD.apply(s||this,arguments);};
CP.toBlob=function(){var s=copia(this);return oTB.apply(s||this,arguments);};
CX.getImageData=function(){var im=oGI.apply(this,arguments);try{ruido(im);}catch(e){}return im;};
}catch(e){}
try{
[window.WebGLRenderingContext,window.WebGL2RenderingContext].forEach(function(C){
if(!C)return;var o=C.prototype.getParameter;
C.prototype.getParameter=function(p){if(p===37445)return 'Google Inc.';if(p===37446)return 'ANGLE (Generic Renderer)';return o.apply(this,arguments);};});
}catch(e){}
try{
if(window.AudioBuffer){var oCD=AudioBuffer.prototype.getChannelData,vis=new WeakSet();
AudioBuffer.prototype.getChannelData=function(){var a=oCD.apply(this,arguments);
if(!vis.has(a)){vis.add(a);var r=rng(SEMILLA^a.length);for(var i=0;i<a.length;i+=7){a[i]+=(r()-0.5)*1e-7;}}return a;};}
if(window.AnalyserNode){var oF=AnalyserNode.prototype.getFloatFrequencyData;
AnalyserNode.prototype.getFloatFrequencyData=function(a){oF.apply(this,arguments);var r=rng(SEMILLA);for(var i=0;i<a.length;i++){a[i]+=(r()-0.5)*0.1;}};}
}catch(e){}
try{
if(window.MediaDevices&&MediaDevices.prototype.enumerateDevices){
MediaDevices.prototype.enumerateDevices=function(){return Promise.resolve([]);};}
}catch(e){}
})();"""
