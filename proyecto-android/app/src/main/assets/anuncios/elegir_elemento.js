function(x,y,nivel,selFn){
  try{
    function quitar(){ var m=window.__optimoMarca; if(m){ try{ m.el.style.outline=m.o; m.el.style.outlineOffset=m.oo; }catch(e){} window.__optimoMarca=null; } }
    quitar();
    var el=document.elementFromPoint(x,y);
    if(document.elementsFromPoint&&(!el||el===document.body||el===document.documentElement)){
      var pila=document.elementsFromPoint(x,y);
      for(var q=0;q<pila.length;q++){ if(pila[q]!==document.body&&pila[q]!==document.documentElement){ el=pila[q]; break; } }
    }
    if(!el||el===document.body||el===document.documentElement) return null;
    for(var i=0;i<nivel;i++){
      var p=el.parentElement;
      if(!p||p===document.body||p===document.documentElement) break;
      el=p;
    }
    var padre=el.parentElement;
    var hayPadre=!!(padre&&padre!==document.body&&padre!==document.documentElement);

    // El selector lo construye el algoritmo compartido (assets/comun/selector_estable.js), el mismo del inspector de desarrollo.
    var res=selFn(el);
    var sel=res.sel;
    if(!sel) return null;

    // Resalta lo elegido mientras el cuadro de opciones está abierto (solo estilo CSSOM, no toca el HTML).
    window.__optimoMarca={el:el,o:el.style.outline,oo:el.style.outlineOffset};
    el.style.outline='3px solid #FF5722';
    el.style.outlineOffset='-3px';

    var r=el.getBoundingClientRect();
    var tx=(el.textContent||'').replace(/\s+/g,' ').trim().slice(0,60);
    return JSON.stringify({sel:sel,tag:el.tagName.toLowerCase(),w:Math.round(r.width),h:Math.round(r.height),n:res.n,hayPadre:hayPadre,texto:tx});
  }catch(e){ return null; }
}
