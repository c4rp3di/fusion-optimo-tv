// Receta «Rellenar un campo»: escribe el valor en el campo (una vez por campo, para no pelearse contigo) y avisa a la página.
var SEL = __SELECTOR__, VAL = __VALOR__, cola = 0;
function rellenar() {
  cola = 0;
  try {
    var l = document.querySelectorAll(SEL);
    for (var i = 0; i < l.length; i++) {
      var c = l[i];
      if (c.__optimoRelleno) continue;
      var proto = c.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : c.tagName === 'SELECT' ? HTMLSelectElement.prototype : HTMLInputElement.prototype;
      var d = Object.getOwnPropertyDescriptor(proto, 'value');
      if (!d || !d.set) continue;
      c.__optimoRelleno = 1;
      d.set.call(c, VAL);
      c.dispatchEvent(new Event('input', { bubbles: true }));
      c.dispatchEvent(new Event('change', { bubbles: true }));
    }
  } catch (e) {}
}
new MutationObserver(function () { if (!cola) cola = setTimeout(rellenar, 200); })
  .observe(document.documentElement, { childList: true, subtree: true });
rellenar();
