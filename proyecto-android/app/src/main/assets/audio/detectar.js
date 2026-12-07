(function () {
  // Detector de sonido de Optimo. Se instala al empezar cada documento (también en iframes) y deja window.__optimoSuena(),
  // que devuelve 1 si la página está sonando de verdad: medios HTML (también los creados con new Audio() y los que viven en
  // Shadow DOM), Web Audio (mide la señal que llega al altavoz) y reproductores dentro de iframes (avisan a la página principal).
  if (window.__optimoDet) return;
  window.__optimoDet = 1;
  var medios = [];
  var ctxs = [];

  function registrar(lista, x, max) {
    for (var i = 0; i < lista.length; i++) if (lista[i] === x) return;
    lista.push(x);
    if (lista.length > max) lista.shift();
  }

  function medioSuena(e) {
    try { return !e.paused && !e.ended && e.readyState > 2 && !e.muted && e.volume > 0; } catch (x) { return false; }
  }

  // Cualquier elemento que se ponga a reproducir queda registrado, esté o no en la página.
  try {
    var P = HTMLMediaElement.prototype;
    var play = P.play;
    P.play = function () {
      registrar(medios, this, 60);
      return play.apply(this, arguments);
    };
  } catch (x) {}

  // Web Audio: lo que se conecta al destino pasa también por un analizador, para saber si hay señal.
  try {
    var AN = window.AudioNode && AudioNode.prototype;
    var con = AN && AN.connect;
    if (con) {
      AN.connect = function (d) {
        try {
          if (d && d.context && d === d.context.destination) {
            var c = d.context;
            registrar(ctxs, c, 20);
            if (!c.__optAn) {
              c.__optAn = c.createAnalyser();
              c.__optAn.fftSize = 256;
            }
            con.call(this, c.__optAn);
          }
        } catch (x) {}
        return con.apply(this, arguments);
      };
    }
  } catch (x) {}

  var ultimoWA = 0;
  function webAudioSuena() {
    for (var i = 0; i < ctxs.length; i++) {
      var c = ctxs[i];
      try {
        if (c.state !== 'running' || !c.__optAn) continue;
        var a = new Uint8Array(c.__optAn.fftSize);
        c.__optAn.getByteTimeDomainData(a);
        for (var j = 0; j < a.length; j++) {
          if (Math.abs(a[j] - 128) > 3) { ultimoWA = Date.now(); break; }
        }
      } catch (x) {}
    }
    // La señal puede tener pausas entre notas: se da por buena durante un instante.
    return Date.now() - ultimoWA < 1500;
  }

  function suenaLocal() {
    var v = document.querySelectorAll('video,audio');
    for (var i = 0; i < v.length; i++) if (medioSuena(v[i])) return true;
    for (var j = 0; j < medios.length; j++) if (medioSuena(medios[j])) return true;
    return webAudioSuena();
  }

  if (window !== window.top) {
    // En un iframe: se avisa a la página principal mientras suene algo.
    setInterval(function () {
      try { if (suenaLocal()) window.top.postMessage('__optimoSuena', '*'); } catch (x) {}
    }, 1000);
  } else {
    window.addEventListener('message', function (e) {
      if (e.data === '__optimoSuena') window.__optSuenaFrames = Date.now();
    }, false);
  }

  window.__optimoSuena = function () {
    try {
      if (window.__optimoMudo) return 0;
      return (suenaLocal() || Date.now() - (window.__optSuenaFrames || 0) < 2500) ? 1 : 0;
    } catch (x) { return 0; }
  };
})();
