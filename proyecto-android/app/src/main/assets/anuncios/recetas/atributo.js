// Receta «Cambiar un atributo»: pone el atributo a los elementos que encajan (también a los que aparezcan después).
var SEL = __SELECTOR__, ATR = __ATRIBUTO__, VAL = __VALOR__, cola = 0;
function poner() {
  cola = 0;
  try {
    var l = document.querySelectorAll(SEL);
    for (var i = 0; i < l.length; i++) if (l[i].getAttribute(ATR) !== VAL) l[i].setAttribute(ATR, VAL);
  } catch (e) {}
}
new MutationObserver(function () { if (!cola) cola = setTimeout(poner, 150); })
  .observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: [ATR] });
poner();
