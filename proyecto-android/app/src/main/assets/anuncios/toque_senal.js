(function(){
  // Aviso de la página para el «Toque automático»: dice a la app, con una sola señal sin datos, que algo cambió en la página.
  // La app vuelve a buscar el elemento por su cuenta y solo toca si está de verdad; la página no ve las reglas.
  // Solo en la ventana principal y solo en los sitios con reglas de toque (la app lo instala por origen).
  if(window.top!==window) return;
  var P=window.__optimoToque;
  if(!P||typeof P.postMessage!=='function') return;
  var espera=0, ultimo=0;
  function avisar(){
    if(espera) return;
    var ahora=Date.now(), t=Math.max(50,120-(ahora-ultimo));
    espera=setTimeout(function(){ espera=0; ultimo=Date.now(); try{ P.postMessage('1'); }catch(e){} },t);
  }
  function iniciar(){
    var raiz=document.documentElement;
    if(!raiz) return;
    try{ new MutationObserver(avisar).observe(raiz,{childList:true,subtree:true,attributes:true,characterData:true}); }catch(e){}
    document.addEventListener('transitionend',avisar,true);
    document.addEventListener('animationend',avisar,true);
    window.addEventListener('load',avisar);
    avisar();
  }
  if(document.documentElement) iniciar();
  else{
    var mo=new MutationObserver(function(){ if(document.documentElement){ mo.disconnect(); iniciar(); } });
    mo.observe(document,{childList:true});
  }
})();
