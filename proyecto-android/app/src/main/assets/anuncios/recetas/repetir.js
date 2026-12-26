// Receta «Repetir un toque cada X segundos»: click() sobre el elemento cada __SEGUNDOS__ s, con la pestaña visible, hasta __MAX__ veces.
var SEL = __SELECTOR__, TXT = __TEXTO__.toLowerCase(), SEG = __SEGUNDOS__, MAX = __MAX__, n = 0;
var t = setInterval(function () {
  if (document.hidden) return;
  try {
    var l = document.querySelectorAll(SEL);
    for (var i = 0; i < l.length; i++) {
      if (!TXT || (l[i].textContent || l[i].value || '').toLowerCase().indexOf(TXT) >= 0) { l[i].click(); break; }
    }
  } catch (e) {}
  if (++n >= MAX) clearInterval(t);
}, SEG * 1000);
