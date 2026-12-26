// Receta «Quitar del todo»: borra del documento los elementos que encajan, cada vez que aparezcan.
var SEL = __SELECTOR__, TXT = __TEXTO__.toLowerCase(), cola = 0;
function limpiar() {
  cola = 0;
  try {
    var l = document.querySelectorAll(SEL);
    for (var i = 0; i < l.length; i++) {
      if (!TXT || (l[i].textContent || '').toLowerCase().indexOf(TXT) >= 0) l[i].remove();
    }
  } catch (e) {}
}
new MutationObserver(function () { if (!cola) cola = setTimeout(limpiar, 150); })
  .observe(document.documentElement, { childList: true, subtree: true });
limpiar();
