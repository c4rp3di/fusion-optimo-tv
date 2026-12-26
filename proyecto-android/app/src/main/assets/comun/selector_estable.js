function(el,unico){
  // Selector corto y estable de un elemento (id o clases; posicional si no hay otra forma). Lo comparten el selector de
  // elementos de «Personalizar este sitio» y el inspector de las herramientas de desarrollo: un único algoritmo.
  function esc(s){ return (window.CSS&&CSS.escape)?CSS.escape(s):String(s).replace(/[^a-zA-Z0-9_-]/g,'\\$&'); }
  function cuenta(s){ try{ return document.querySelectorAll(s).length; }catch(e){ return 0; } }
  function ruta(n0,posicional,prof){
    var p=[], m=n0;
    for(var d=0; m&&m.nodeType===1&&m!==document.body&&m!==document.documentElement&&d<(prof||(posicional?12:5)); d++, m=m.parentElement){
      var t=m.localName;
      if(m.id&&!/\d{4,}/.test(m.id)){ p.unshift(t+'#'+esc(m.id)); break; }
      var cl=posicional?[]:(typeof m.className==='string'?m.className:'').trim().split(/\s+/).filter(function(c){ return c&&!/\d{3,}/.test(c); }).slice(0,2);
      if(cl.length){ t+='.'+cl.map(esc).join('.'); }
      else { var k=1, s=m; while((s=s.previousElementSibling)){ if(s.localName===m.localName) k++; } t+=':nth-of-type('+k+')'; }
      p.unshift(t);
      if(!posicional&&cuenta(p.join('>'))===1) break;
    }
    return p.join('>');
  }
  if(!el||el.nodeType!==1) return {sel:'',n:0};
  var sel=ruta(el,false);
  // unico: un selector que solo case con este elemento (ruta posicional completa si el corto coincide con varios).
  if(unico){ if(cuenta(sel)!==1) sel=ruta(el,true,40); }
  else if(cuenta(sel)>6) sel=ruta(el,true);
  return {sel:sel,n:sel?cuenta(sel):0};
}
