(function(R){
  // Búsqueda del elemento de una regla de «Toque automático». Solo lee: devuelve el punto donde tocar, o una cadena vacía.
  // R: lista de reglas {t: texto, s: selector}. Lo ejecuta la app con evaluateJavascript; ningún dato llega a la página.
  var GENERICO='a,button,[role=button],input[type=button],input[type=submit],summary,[onclick],[tabindex]';
  function norm(s){ return (s||'').replace(/\s+/g,' ').trim().toLowerCase(); }
  function texto(el){ return norm(el.textContent||el.value||el.getAttribute('aria-label')||''); }
  function visible(el){
    var cs=getComputedStyle(el);
    if(cs.visibility==='hidden'||cs.display==='none'||cs.pointerEvents==='none'||parseFloat(cs.opacity)===0) return false;
    var r=el.getBoundingClientRect();
    return r.width>0&&r.height>0;
  }
  var vv=window.visualViewport;
  var W=vv?vv.width:window.innerWidth, H=vv?vv.height:window.innerHeight;
  var oL=vv?vv.offsetLeft:0, oT=vv?vv.offsetTop:0;
  for(var k=0;k<R.length;k++){
    var regla=R[k], aguja=norm(regla.t), lista;
    try{ lista=document.querySelectorAll(regla.s||GENERICO); }catch(e){ continue; }
    for(var i=0;i<lista.length;i++){
      var el=lista[i];
      if(aguja){
        if(texto(el).indexOf(aguja)<0) continue;
        // El más interior: si un hijo ya contiene el texto, es el hijo (y no su contenedor) quien se toca.
        var hijoCoincide=false;
        for(var c=0;c<el.children.length;c++){ if(texto(el.children[c]).indexOf(aguja)>=0){ hijoCoincide=true; break; } }
        if(hijoCoincide) continue;
      }
      if(!visible(el)) continue;
      var r=el.getBoundingClientRect();
      // Parte del elemento que está dentro de lo que se ve en pantalla (un aviso puede salirse por un lado).
      var x0=Math.max(r.left,oL), x1=Math.min(r.right,oL+W), y0=Math.max(r.top,oT), y1=Math.min(r.bottom,oT+H);
      if(x1-x0<4||y1-y0<4) continue;
      var cx=(x0+x1)/2, cy=(y0+y1)/2;
      // Comprueba que, en ese punto, lo de más arriba es el propio elemento (o algo suyo) y no una capa que lo tapa.
      var arriba=document.elementFromPoint(cx,cy);
      if(!arriba||!(arriba===el||el.contains(arriba))) continue;
      return JSON.stringify({x:cx,y:cy,W:W,H:H,oL:oL,oT:oT,i:k});
    }
  }
  return '';
})(__REGLAS__)
