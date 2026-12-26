(function(){
  // Plantilla de cada script propio. MotorAnuncios sustituye las marcas de doble guion bajo en mayúsculas (clave, nombre, páginas, arranque, forzar y código).
  // Solo en la ventana principal. GM_xmlhttpRequest pasa por la app (solo a los dominios de @connect, nunca a la red local).
  if(window.top!==window) return;
  var CLAVE=__CLAVE__;
  if(CLAVE){ if(window[CLAVE]) return; window[CLAVE]=1; }
  var NOMBRE=__NOMBRE__;
  var PAT={m:__MATCH__,i:__INCLUDE__,x:__EXCLUDE__};
  var ARRANQUE=__ARRANQUE__;
  var FORZAR=__FORZAR__;
  var FUENTE=__FUENTE__;
  var TOKEN=__TOKEN__;
  var ETQ='[Optimo · '+NOMBRE+']';

  // ---- estado visible desde las herramientas de desarrollo (pestaña Script): espera / ok / error / omitido
  var ME={s:'espera',c:0,e:'',m:[],f:[]};
  try{
    var SIM=Symbol.for('optimo.scripts'), H=window[SIM];
    if(!H){ H={}; Object.defineProperty(window,SIM,{value:H,enumerable:false,configurable:true}); }
    H[CLAVE||('probar:'+NOMBRE)]=ME;
  }catch(e){}
  // «Recargar sin scripts»: una marca de unos segundos en sessionStorage hace que se omita (salvo en «Probar»).
  try{
    var sin=window.sessionStorage.getItem('__optimo_sin');
    if(!FORZAR&&sin&&(Date.now()-(+sin))<8000){ ME.s='omitido'; return; }
  }catch(e){}
  window.addEventListener('error',function(ev){
    try{ if(ev&&ev.filename&&ev.filename.indexOf(FUENTE)>=0){ ME.s='error'; ME.e=String(ev.message||'error').slice(0,300); } }catch(x){}
  });

  // ---- ¿Se ejecuta en esta página? (@match, @include, @exclude; sin ellos, en todo el sitio)
  function esc(s){ return s.replace(/[.+?^${}()|[\]\\*]/g,'\\$&'); }
  function reMatch(p){
    if(p==='<all_urls>') return /^https?:\/\//i;
    var m=/^(\*|https?):\/\/([^\/]+)(\/.*)?$/i.exec(p); if(!m) return null;
    var sch=m[1]==='*'?'https?':m[1].toLowerCase(), h=m[2], ruta=m[3]||'/';
    var hre;
    if(h==='*') hre='[^\/:]+';
    else if(h.indexOf('*.')===0) hre='(?:[^\/:]+\\.)?'+esc(h.slice(2));
    else hre=esc(h).replace(/\\\*/g,'[^\/:]*');
    if(h.indexOf(':')<0) hre+='(?::\\d+)?';
    return new RegExp('^'+sch+':\\/\\/'+hre+esc(ruta).replace(/\\\*/g,'.*')+'$','i');
  }
  function reGlob(g){
    var r=/^\/(.+)\/([a-z]*)$/.exec(g);
    if(r){ try{ return new RegExp(r[1],r[2]); }catch(e){ return null; } }
    if(g==='*') return /^https?:\/\//i;
    return new RegExp('^'+esc(g).replace(/\\\*/g,'.*')+'$','i');
  }
  function compilar(lista,f){ var o=[]; for(var i=0;i<lista.length;i++){ try{ var r=f(lista[i]); if(r) o.push(r); }catch(e){} } return o; }
  var RM=compilar(PAT.m,reMatch).concat(compilar(PAT.i,reGlob)), RX=compilar(PAT.x,reGlob);
  var TIENE=(PAT.m.length+PAT.i.length+PAT.x.length)>0;
  function coincide(){
    if(FORZAR||!TIENE) return true;
    var u=location.protocol+'//'+location.host+location.pathname+location.search, ok=false, i;
    if(PAT.m.length+PAT.i.length===0) ok=true;
    for(i=0;i<RM.length&&!ok;i++) if(RM[i].test(u)) ok=true;
    for(i=0;i<RX.length&&ok;i++) if(RX[i].test(u)||RX[i].test(u+location.hash)) ok=false;
    return ok;
  }

  // ---- mini API de Tampermonkey (la red y las acciones pasan por la app, con permisos)
  var K='__optimo_gm:'+location.hostname+':';
  function ls(){ try{ return window.localStorage; }catch(e){ return null; } }
  function GM_getValue(k,d){
    var s=ls(); if(!s) return d;
    try{ var v=s.getItem(K+k); return v===null?d:JSON.parse(v); }catch(e){ return d; }
  }
  function GM_setValue(k,v){ var s=ls(); if(!s) return; try{ s.setItem(K+k,JSON.stringify(v)); }catch(e){} }
  function GM_deleteValue(k){ var s=ls(); if(!s) return; try{ s.removeItem(K+k); }catch(e){} }
  function GM_listValues(){
    var s=ls(), r=[]; if(!s) return r;
    try{ for(var i=0;i<s.length;i++){ var n=s.key(i); if(n&&n.indexOf(K)===0) r.push(n.slice(K.length)); } }catch(e){}
    return r;
  }
  function GM_addStyle(css){
    var st=document.createElement('style'); st.textContent=css;
    var r=document.head||document.documentElement;
    if(r) r.appendChild(st);
    return st;
  }
  function GM_log(){ try{ console.log.apply(console,[ETQ].concat([].slice.call(arguments))); }catch(e){} }
  // Comandos de menú: los nombres se ven en la pestaña Script y la app los lanza desde ahí (la página no recibe nada de la app).
  function GM_registerMenuCommand(nombre,fn){
    if(typeof fn!=='function'||ME.m.length>=20) return 0;
    ME.m.push(String(nombre).slice(0,60)); ME.f.push(fn); return ME.m.length;
  }
  function GM_unregisterMenuCommand(id){ var i=(+id)-1; if(ME.f[i]){ ME.f[i]=null; ME.m[i]=''; } }
  function noDisponible(n){ return function(){ throw new Error(n+' no está disponible en Optimo'); }; }

  // ---- red: GM_xmlhttpRequest. Un único puente por página (se guarda sin enumerar y congelado); la app comprueba @connect y el token.
  var HUB=null;
  try{
    var SX=Symbol.for('optimo.xhr'); HUB=window[SX]||null;
    if(!HUB){
      var P0=window.__optimoXhr;
      if(P0&&typeof P0.postMessage==='function'){
        var pend={};
        HUB={ enviar:function(msg,cb){
          pend[msg.id]=cb;
          try{ P0.postMessage(JSON.stringify(msg)); }catch(e){ delete pend[msg.id]; cb({error:'el canal de red se cerró'}); }
        } };
        P0.addEventListener('message',function(ev){
          var d; try{ d=JSON.parse(ev.data); }catch(e){ return; }
          var cb=d&&pend[d.id]; if(!cb) return; delete pend[d.id]; cb(d);
        });
        Object.freeze(HUB);
        Object.defineProperty(window,SX,{value:HUB,enumerable:false});
        try{ delete window.__optimoXhr; }catch(e){}
      }
    }
  }catch(e){}
  function llamar(f,a){ if(typeof f==='function'){ try{ f(a); }catch(e){ try{ console.error(ETQ,e); }catch(x){} } } }
  function GM_xmlhttpRequest(d){
    d=d||{};
    var ctl={ abort:function(){ ctl.x=1; } };
    function error(msg,tiempo){ setTimeout(function(){ var e={error:msg,status:0,readyState:4}; llamar(tiempo?d.ontimeout:d.onerror,e); llamar(d.onloadend,e); },0); return ctl; }
    if(!HUB) return error('Sin canal de red en esta pestaña: el script necesita @grant GM_xmlhttpRequest y @connect, y la página debe abrirse de nuevo (pestaña nueva) tras instalarlo.');
    var tipo=String(d.responseType||'').toLowerCase();
    if(tipo&&tipo!=='text'&&tipo!=='json') return error('Optimo solo admite responseType text o json');
    var dato=d.data;
    if(dato!=null&&typeof dato==='object'){ if(typeof URLSearchParams!=='undefined'&&dato instanceof URLSearchParams) dato=dato.toString(); else return error('Optimo solo admite texto en «data»'); }
    var h={}; try{ if(d.headers) for(var k in d.headers) h[String(k)]=String(d.headers[k]); }catch(e){}
    var msg={ id:(Math.random().toString(36).slice(2)+Math.random().toString(36).slice(2)+(++SEQ)), t:TOKEN,
      m:String(d.method||'GET').toUpperCase(), u:String(d.url||''), h:h, d:dato==null?null:String(dato), to:+d.timeout||0 };
    HUB.enviar(msg,function(r){
      if(ctl.x){ llamar(d.onabort,{}); return; }
      if(r.error){ var e={error:r.error,status:0,readyState:4}; llamar(r.error==='timeout'?d.ontimeout:d.onerror,e); llamar(d.onloadend,e); return; }
      var resp={ status:r.status, statusText:r.statusText, readyState:4, responseHeaders:r.headers, finalUrl:r.url, responseText:r.text, response:r.text, context:d.context };
      if(tipo==='json'){ try{ resp.response=JSON.parse(r.text); }catch(e){ resp.response=null; } }
      llamar(d.onload,resp); llamar(d.onloadend,resp);
    });
    return ctl;
  }
  var SEQ=0;
  function xmlHttpRequestP(d){
    return new Promise(function(ok,ko){
      var c={}; for(var k in (d||{})) c[k]=d[k];
      c.onload=function(r){ ok(r); }; c.onerror=function(r){ ko(r); }; c.ontimeout=function(r){ ko(r); };
      GM_xmlhttpRequest(c);
    });
  }
  // ---- acciones con permiso (pestañas, avisos, portapapeles, descargas): pasan por el mismo puente y la app las vuelve a comprobar.
  function gesto(){ try{ return !!(navigator.userActivation&&navigator.userActivation.isActive); }catch(e){ return false; } }
  function aviso(txt){ try{ console.warn(ETQ,txt); }catch(e){} }
  function operar(op,datos,fin){
    if(!HUB){ aviso('Sin canal en esta pestaña: declara el @grant y abre la página de nuevo (pestaña nueva) tras instalar el script.'); if(fin) fin({error:'sin canal'}); return false; }
    var m=datos||{}; m.id=Math.random().toString(36).slice(2)+Math.random().toString(36).slice(2)+(++SEQ); m.t=TOKEN; m.op=op;
    HUB.enviar(m,function(r){ if(r.error) aviso(op+': '+r.error); if(fin) fin(r); });
    return true;
  }
  function GM_openInTab(url,opciones){
    var bg=false;
    if(typeof opciones==='boolean') bg=opciones; else if(opciones&&opciones.active===false) bg=true;
    var res={ closed:false, close:function(){}, onclose:null };
    if(!gesto()){ aviso('GM_openInTab solo funciona justo después de un toque tuyo en la página'); return res; }
    operar('tab',{u:String(url||''),bg:bg});
    return res;
  }
  function GM_notification(a,b,c,d){
    var det=(a&&typeof a==='object')?a:{text:a,title:b,image:c,onclick:d};
    operar('notif',{title:String(det.title||'').slice(0,60),text:String(det.text||'').slice(0,200)},function(r){ if(!r.error) llamar(det.ondone,{}); });
  }
  function GM_setClipboard(texto){
    if(!gesto()){ aviso('GM_setClipboard solo funciona justo después de un toque tuyo en la página'); return; }
    operar('copy',{text:String(texto==null?'':texto)});
  }
  // Texto «data:» -> Blob (sin red ni fetch, para que no lo frene la CSP de la página).
  function dataABlob(u){
    var m=/^data:([^,]*),([\s\S]*)$/i.exec(u); if(!m) return null;
    var cab=m[1], b64=/;base64$/i.test(cab), mime=(cab.replace(/;base64$/i,'').split(';')[0])||'text/plain', carga=m[2];
    try{
      if(carga.indexOf('%')>=0) carga=decodeURIComponent(carga);
      var bytes;
      if(b64){ var bin=atob(carga.replace(/\s+/g,'')); bytes=new Uint8Array(bin.length); for(var i=0;i<bin.length;i++) bytes[i]=bin.charCodeAt(i); }
      else bytes=new TextEncoder().encode(carga);
      return new Blob([bytes],{type:mime});
    }catch(e){ return null; }
  }
  // blob: y data: no usan la red ni el canal: se lanza una descarga normal de la página (<a download>) y la app pregunta siempre,
  // con el nombre y el tamaño, por el mismo camino que cualquier descarga blob: de una web. Solo tras un toque del usuario.
  function descargaLocal(u,nombre,det){
    function error(m){ llamar(det.onerror,{error:'not_succeeded',details:m}); }
    if(!gesto()){ aviso('GM_download con blob: o data: solo funciona justo después de un toque tuyo en la página'); error('hace falta un toque del usuario'); return; }
    var href=u;
    if(/^data:/i.test(u)){ var bl=dataABlob(u); if(!bl){ error('data: no válido'); return; } href=URL.createObjectURL(bl); }
    var el=document.createElement('a');
    el.href=href; el.download=nombre||'descarga'; el.style.display='none';
    (document.body||document.documentElement).appendChild(el);
    el.click();
    setTimeout(function(){ try{ el.remove(); if(href!==u) URL.revokeObjectURL(href); }catch(e){} },120000);
    llamar(det.onload,{});
  }
  function GM_download(a,b){
    var det=(a&&typeof a==='object')?a:{url:a,name:b};
    var ctl={ abort:function(){} };
    var u=String(det.url||''), nombre=String(det.name||'');
    if(/^(blob|data):/i.test(u)){ descargaLocal(u,nombre,det); return ctl; }
    operar('dl',{u:u,n:nombre},function(r){
      if(r.error){ var e={error:'not_succeeded',details:r.error}; llamar(det.onerror,e); }
      else { llamar(det.onload,{}); }
    });
    return ctl;
  }
  // Recursos de @resource: solo texto, ya descargados por la app (CSS, JSON, SVG, JS).
  var RECURSOS=__RECURSOS__;
  function GM_getResourceText(n){ var r=RECURSOS[n]; return r?r.t:null; }
  function GM_getResourceURL(n){
    var r=RECURSOS[n]; if(!r) return null;
    try{ return 'data:'+r.m+';charset=utf-8;base64,'+btoa(unescape(encodeURIComponent(r.t))); }catch(e){ return null; }
  }
  var GM_info={ scriptHandler:'Optimo', version:'1', script:{ name:NOMBRE, namespace:'optimo' } };
  var GM={
    getValue:function(k,d){ return Promise.resolve(GM_getValue(k,d)); },
    setValue:function(k,v){ return Promise.resolve(GM_setValue(k,v)); },
    deleteValue:function(k){ return Promise.resolve(GM_deleteValue(k)); },
    listValues:function(){ return Promise.resolve(GM_listValues()); },
    addStyle:function(c){ return Promise.resolve(GM_addStyle(c)); },
    registerMenuCommand:GM_registerMenuCommand,
    xmlHttpRequest:xmlHttpRequestP, openInTab:GM_openInTab,
    notification:function(a,b,c,d){ GM_notification(a,b,c,d); return Promise.resolve(); },
    setClipboard:function(t){ GM_setClipboard(t); return Promise.resolve(); },
    download:function(a,b){ return new Promise(function(ok,ko){ var d=(a&&typeof a==='object')?Object.assign({},a):{url:a,name:b}; d.onload=function(){ ok(); }; d.onerror=function(e){ ko(e); }; GM_download(d); }); },
    getResourceText:function(n){ return Promise.resolve(GM_getResourceText(n)); },
    getResourceUrl:function(n){ return Promise.resolve(GM_getResourceURL(n)); },
    log:GM_log, info:GM_info
  };
  var unsafeWindow=window;

  // ---- ejecución
  function ejecutar(){
    ME.c++; if(ME.s!=='error') ME.s='ok';
    try{
__CODIGO__
    }catch(e){ ME.s='error'; ME.e=String(e&&e.message||e).slice(0,300); try{ console.error(ETQ,e); }catch(x){} }
  }
  function arrancar(){
    if(ARRANQUE==='start'||(ARRANQUE!=='body'&&document.readyState!=='loading')) { ejecutar(); return; }
    if(ARRANQUE==='body'){
      if(document.body){ ejecutar(); return; }
      var mo=new MutationObserver(function(){ if(document.body){ mo.disconnect(); ejecutar(); } });
      mo.observe(document,{childList:true,subtree:true});
      return;
    }
    document.addEventListener('DOMContentLoaded',ejecutar,{once:true});
  }
  var hecho=false;
  function intentar(){
    if(hecho) return true;
    if(!coincide()) return false;
    hecho=true; arrancar(); return true;
  }
  if(!intentar()){
    // Webs que cambian de dirección sin recargar: se vuelve a comprobar cuando cambia la URL.
    var tic=function(){ setTimeout(intentar,0); };
    ['pushState','replaceState'].forEach(function(n){
      var o=history[n];
      history[n]=function(){ var r=o.apply(this,arguments); tic(); return r; };
    });
    window.addEventListener('popstate',tic);
    window.addEventListener('hashchange',tic);
  }
})();
