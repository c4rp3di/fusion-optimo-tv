// Receta «Cambiar un texto»: sustituye el texto de los elementos que encajan y lo mantiene si la página lo reescribe.
var SEL = __SELECTOR__, NUEVO = __VALOR__, cola = 0;
function poner() {
  cola = 0;
  try {
    var l = document.querySelectorAll(SEL);
    for (var i = 0; i < l.length; i++) if (l[i].textContent !== NUEVO) l[i].textContent = NUEVO;
  } catch (e) {}
}
new MutationObserver(function () { if (!cola) cola = setTimeout(poner, 150); })
  .observe(document.documentElement, { childList: true, subtree: true, characterData: true });
poner();
