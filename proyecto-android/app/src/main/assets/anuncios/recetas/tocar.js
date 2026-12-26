// Receta «Tocar cuando aparezca»: cuando aparece un elemento que encaja, hace click() sobre él (como mucho __MAX__ veces).
var SEL = __SELECTOR__, TXT = __TEXTO__.toLowerCase(), MAX = __MAX__, hechos = 0, cola = 0;
function buscar() {
  var r = [];
  try {
    var l = document.querySelectorAll(SEL);
    for (var i = 0; i < l.length; i++) if (!TXT || (l[i].textContent || l[i].value || '').toLowerCase().indexOf(TXT) >= 0) r.push(l[i]);
  } catch (e) {}
  return r;
}
function mirar() {
  cola = 0;
  if (hechos >= MAX) { mo.disconnect(); return; }
  var l = buscar();
  for (var i = 0; i < l.length && hechos < MAX; i++) {
    if (l[i].__optimoTocado) continue;
    l[i].__optimoTocado = 1; hechos++;
    try { l[i].click(); } catch (e) {}
  }
  if (hechos >= MAX) mo.disconnect();
}
var mo = new MutationObserver(function () { if (!cola) cola = setTimeout(mirar, 200); });
mo.observe(document.documentElement, { childList: true, subtree: true });
mirar();
