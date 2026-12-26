/* Dar formato a un JavaScript (para leerlo): sangrado, saltos de línea y espacios. Solo mira el texto, no lo ejecuta.
   Se usa en un WebView vacío y sin red (FormateadorJs.kt) y se prueba con pruebas/scripts/probar_formatear.js.
   No cambia lo que hace el código: la secuencia de símbolos es la misma, solo cambian espacios y saltos. */
(function (raiz) {
  'use strict';

  var PALABRAS_ANTES_REGEX = { 'return': 1, 'typeof': 1, 'instanceof': 1, 'in': 1, 'of': 1, 'new': 1, 'delete': 1, 'void': 1, 'throw': 1, 'case': 1, 'do': 1, 'else': 1, 'yield': 1, 'await': 1 };
  var PALABRAS = { 'if': 1, 'for': 1, 'while': 1, 'switch': 1, 'catch': 1, 'with': 1, 'return': 1, 'typeof': 1, 'void': 1, 'delete': 1, 'await': 1, 'yield': 1, 'case': 1, 'in': 1, 'of': 1, 'instanceof': 1, 'new': 1, 'else': 1, 'do': 1, 'throw': 1, 'var': 1, 'let': 1, 'const': 1, 'function': 1, 'class': 1, 'try': 1, 'finally': 1, 'default': 1, 'break': 1, 'continue': 1, 'extends': 1, 'import': 1, 'export': 1, 'static': 1, 'async': 1, 'get': 0, 'set': 0 };
  var PUNTOS = ['>>>=', '...', '===', '!==', '**=', '<<=', '>>=', '>>>', '&&=', '||=', '??=', '=>', '==', '!=', '<=', '>=', '&&', '||', '??', '?.', '++', '--', '+=', '-=', '*=', '/=', '%=', '&=', '|=', '^=', '<<', '>>', '**'];
  var BINARIOS = { '+': 1, '-': 1, '*': 1, '/': 1, '%': 1, '**': 1, '=': 1, '==': 1, '===': 1, '!=': 1, '!==': 1, '<': 1, '>': 1, '<=': 1, '>=': 1, '&&': 1, '||': 1, '??': 1, '&': 1, '|': 1, '^': 1, '<<': 1, '>>': 1, '>>>': 1, '+=': 1, '-=': 1, '*=': 1, '/=': 1, '%=': 1, '&=': 1, '|=': 1, '^=': 1, '<<=': 1, '>>=': 1, '>>>=': 1, '**=': 1, '&&=': 1, '||=': 1, '??=': 1, '=>': 1 };
  var NUM = /^(0[xXbBoO][0-9a-fA-F_]+n?|(\d[\d_]*\.?[\d_]*|\.\d[\d_]*)([eE][+-]?\d+)?n?)/;

  function esIdIni(c) { return /[A-Za-z_$#\\]/.test(c) || c.charCodeAt(0) > 127; }
  function esIdCar(c) { return /[A-Za-z0-9_$\\]/.test(c) || c.charCodeAt(0) > 127; }
  function esDigito(c) { return c >= '0' && c <= '9'; }

  function saltarCadena(s, i) {
    var q = s[i]; i++;
    while (i < s.length) {
      var c = s[i];
      if (c === '\\') { i += 2; continue; }
      if (c === q) return i + 1;
      if (c === '\n') return i; // cadena sin cerrar: no seguir
      i++;
    }
    return i;
  }

  function saltarPlantilla(s, i) {
    i++;
    while (i < s.length) {
      var c = s[i];
      if (c === '\\') { i += 2; continue; }
      if (c === '`') return i + 1;
      if (c === '$' && s[i + 1] === '{') {
        i += 2;
        var prof = 1;
        while (i < s.length && prof > 0) {
          var d = s[i];
          if (d === '"' || d === "'") i = saltarCadena(s, i);
          else if (d === '`') i = saltarPlantilla(s, i);
          else if (d === '{') { prof++; i++; }
          else if (d === '}') { prof--; i++; }
          else i++;
        }
        continue;
      }
      i++;
    }
    return i;
  }

  function saltarRegex(s, i) {
    i++;
    var clase = false;
    while (i < s.length) {
      var c = s[i];
      if (c === '\\') { i += 2; continue; }
      if (c === '\n') return -1;
      if (clase) { if (c === ']') clase = false; }
      else if (c === '[') clase = true;
      else if (c === '/') { i++; while (i < s.length && esIdCar(s[i])) i++; return i; }
      i++;
    }
    return -1;
  }

  /* Trocea el texto. Cada símbolo: {t: tipo, v: texto, nl: había salto de línea antes}. Tipos: lc (comentario de línea), bc (de bloque),
     s (cadena), pl (plantilla), re (regex), n (número), id (nombre o palabra), p (signo). */
  function trocear(s) {
    var toks = [], i = 0, n = s.length, nl = false, prev = null;
    if (s.charCodeAt(0) === 0xFEFF) i = 1;
    if (s.slice(i, i + 2) === '#!') { while (i < n && s[i] !== '\n') i++; }
    function poner(t, v) { var k = { t: t, v: v, nl: nl }; toks.push(k); nl = false; if (t !== 'lc' && t !== 'bc') prev = k; return k; }
    while (i < n) {
      var c = s[i];
      if (c === '\n' || c === '\r' || c === '\u2028' || c === '\u2029') { nl = true; i++; continue; }
      if (c === ' ' || c === '\t' || c === '\f' || c === '\v' || c === '\u00a0' || c === '\ufeff' || /\s/.test(c)) { i++; continue; }
      if (c === '/' && s[i + 1] === '/') { var f = i; while (i < n && s[i] !== '\n' && s[i] !== '\r') i++; poner('lc', s.slice(f, i)); continue; }
      if (c === '/' && s[i + 1] === '*') {
        var e = s.indexOf('*/', i + 2); e = e < 0 ? n : e + 2;
        var txt = s.slice(i, e); var salto = /[\n\r]/.test(txt);
        poner('bc', txt); i = e; if (salto) nl = true; continue;
      }
      if (c === '"' || c === "'") { var f2 = i; i = saltarCadena(s, i); poner('s', s.slice(f2, i)); continue; }
      if (c === '`') { var f3 = i; i = saltarPlantilla(s, i); poner('pl', s.slice(f3, i)); continue; }
      if (esDigito(c) || (c === '.' && esDigito(s[i + 1] || ''))) {
        var m = NUM.exec(s.slice(i, i + 80));
        if (m) { poner('n', m[0]); i += m[0].length; continue; }
      }
      if (esIdIni(c)) {
        var f4 = i; i++;
        while (i < n && esIdCar(s[i])) i++;
        poner('id', s.slice(f4, i)); continue;
      }
      if (c === '/') {
        var regex = false;
        if (!prev) regex = true;
        else if (prev.t === 'p') regex = !(prev.v === ')' || prev.v === ']' || prev.v === '}' || prev.v === '++' || prev.v === '--');
        else if (prev.t === 'id') regex = !!PALABRAS_ANTES_REGEX[prev.v];
        if (regex) {
          var fin = saltarRegex(s, i);
          if (fin > 0) { poner('re', s.slice(i, fin)); i = fin; continue; }
        }
      }
      var op = null;
      for (var k = 0; k < PUNTOS.length; k++) {
        var p = PUNTOS[k];
        if (s.substr(i, p.length) === p) {
          if (p === '?.' && esDigito(s[i + 2] || '')) continue;
          op = p; break;
        }
      }
      if (!op) op = c;
      poner('p', op); i += op.length;
    }
    return toks;
  }

  function formatear(s) {
    var toks = trocear(s);
    var sal = [];
    var linea = '';          // línea en curso
    var sangria = 0;
    var marcos = [];         // pila de ( [ {: {v, ternario, sw, caso, dowhile}
    var ultimoParenKw = '';
    var parenKw = [];
    var prev = null;         // símbolo anterior (con .unario)
    var i;

    function indentar() { var r = ''; for (var k = 0; k < sangria && k < 40; k++) r += '  '; return r; }
    function cerrarLinea() { if (linea.trim() !== '') sal.push(linea.replace(/\s+$/, '')); linea = ''; }
    function salto() { cerrarLinea(); }
    function escribir(txt, espacio) {
      if (linea === '') linea = indentar() + txt;
      else linea += (espacio ? ' ' : '') + txt;
    }
    function marco() { return marcos.length ? marcos[marcos.length - 1] : null; }
    function palabra(k) { return k && (k.t === 'id' || k.t === 'n' || k.t === 's' || k.t === 'pl' || k.t === 're'); }
    function esPalabraClave(k) { return k && k.t === 'id' && PALABRAS[k.v] === 1; }
    function apertura(k) { return k && k.t === 'p' && (k.v === '(' || k.v === '['); }
    function finDeValor(k) {
      if (!k) return false;
      if (k.t === 'n' || k.t === 's' || k.t === 'pl' || k.t === 're') return true;
      if (k.t === 'id') return !(PALABRAS[k.v] === 1 && k.v !== 'function' && k.v !== 'class');
      if (k.t === 'p') return k.v === ')' || k.v === ']' || k.v === '}' || (k.postfijo === true);
      return false;
    }

    function necesitaEspacio(p, t) {
      if (!p) return false;
      var pv = p.v, tv = t.v;
      if (t.t === 'p') {
        if (tv === ')' || tv === ']' || tv === ',' || tv === ';' || tv === '.' || tv === '?.') return false;
        if (tv === '(') {
          if (p.t === 'id') {
            if (PALABRAS[pv] === 1 && pv !== 'function' && pv !== 'async' && pv !== 'class' && pv !== 'default' && pv !== 'extends') return true;
            return false;
          }
          if (p.t === 'p') {
            if (pv === ')' || pv === ']') return false;
            if (pv === '(' || pv === '[' || pv === '.' || pv === '?.' || pv === '...' || pv === '!' || pv === '~') return false;
            return true;
          }
          return false;
        }
        if (tv === '[') {
          if (p.t === 'id') return PALABRAS[pv] === 1 && pv !== 'function';
          if (p.t === 'p') return !(pv === ')' || pv === ']' || pv === '(' || pv === '[' || pv === '.' || pv === '?.' || pv === '...' || pv === '!' || pv === '~' || p.unario);
          return false;
        }
        if (tv === '{') return !(p.t === 'p' && (pv === '(' || pv === '['));
        if (tv === ':') return t.ternario === true;
        if (tv === '++' || tv === '--') { if (t.postfijo) return false; }
      }
      if (p.t === 'p') {
        if (pv === '(' || pv === '[' || pv === '.' || pv === '?.' || pv === '...' || pv === '!' || pv === '~') return false;
        if (p.unario) return false;
        if (pv === '++' || pv === '--') return p.postfijo === true && !(t.t === 'p');
      }
      if (t.t === 'pl' && p.t === 'id' && PALABRAS[pv] !== 1) return false; // plantilla etiquetada
      return true;
    }

    function siguienteSig(j) {
      for (var k = j + 1; k < toks.length; k++) if (toks[k].t !== 'lc' && toks[k].t !== 'bc') return toks[k];
      return null;
    }

    for (i = 0; i < toks.length; i++) {
      var t = toks[i];

      if (t.t === 'lc') {
        if (linea === '') escribir(t.v, false); else escribir(t.v, true);
        salto();
        continue;
      }
      if (t.t === 'bc') {
        if (linea !== '' && t.nl) salto();
        escribir(t.v, linea !== '');
        var sig0 = toks[i + 1];
        if (/[\n\r]/.test(t.v) || (sig0 && sig0.nl)) salto();
        continue;
      }

      var f = marco();
      var sigT = siguienteSig(i);

      // --- marca de unario/postfijo y de ":" ternario
      if (t.t === 'p') {
        if ((t.v === '+' || t.v === '-') && !finDeValor(prev)) t.unario = true;
        if (t.v === '!' || t.v === '~') t.unario = true;
        if (t.v === '++' || t.v === '--') {
          if (finDeValor(prev) && !t.nl) t.postfijo = true; else t.unario = true;
        }
        if (t.v === '?') { if (f) f.ternario = (f.ternario || 0) + 1; }
        if (t.v === ':') {
          if (f && f.ternario > 0) { t.ternario = true; f.ternario--; }
        }
      }
      if (t.t === 'id' && (t.v === 'typeof' || t.v === 'void' || t.v === 'delete' || t.v === 'new' || t.v === 'await' || t.v === 'yield')) t.unario = false;

      // --- saltos que ya traía el original, solo donde importa (ASI) y no rompe una expresión
      var forzarSalto = false;
      if (t.nl && prev && linea !== '') {
        var pOk = palabra(prev) || (prev.t === 'p' && (prev.v === ')' || prev.v === ']' || prev.postfijo === true)) ||
          (prev.t === 'id' && (prev.v === 'return' || prev.v === 'break' || prev.v === 'continue' || prev.v === 'throw' || prev.v === 'yield'));
        var tCont = t.t === 'p' && (t.v === '.' || t.v === '?.' || t.v === ')' || t.v === ']' || t.v === '}' || t.v === ',' || t.v === ';' || t.v === ':' || t.v === '?' || t.v === '(' || t.v === '[' || (BINARIOS[t.v] === 1 && !t.unario));
        var tCont2 = t.t === 'id' && (t.v === 'in' || t.v === 'of' || t.v === 'instanceof');
        var asiHazard = prev.t === 'id' && (prev.v === 'return' || prev.v === 'break' || prev.v === 'continue' || prev.v === 'throw' || prev.v === 'yield');
        if (pOk && ((!tCont && !tCont2) || asiHazard)) forzarSalto = true;
      }
      if (forzarSalto) salto();

      // --- casos de switch: sangría hacia fuera
      if (t.t === 'id' && (t.v === 'case' || t.v === 'default') && f && f.v === '{' && f.sw && !(prev && prev.t === 'p' && (prev.v === '.' || prev.v === '?.'))) {
        if (f.caso) { sangria--; f.caso = false; }
        salto();
        f.enCaso = true;
      }

      if (t.t === 'p' && t.v === '{') {
        var vacio = sigT && sigT.t === 'p' && sigT.v === '}' && toks.indexOf(sigT, i) === i + 1;
        var fr = { v: '{', ternario: 0, sw: prev && prev.t === 'p' && prev.v === ')' && ultimoParenKw === 'switch', caso: false, dowhile: prev && prev.t === 'id' && prev.v === 'do',
          obj: !!prev && ((prev.t === 'p' && prev.v !== ')' && prev.v !== '{' && prev.v !== '}' && prev.v !== ';' && prev.v !== '=>') || (prev.t === 'id' && prev.v === 'return')) };
        if (vacio) {
          escribir('{}', necesitaEspacio(prev, t));
          i++; // consume la llave que cierra
          prev = toks[i];
          var s2 = siguienteSig(i);
          cerrarTrasLlave(s2, fr);
          continue;
        }
        escribir('{', necesitaEspacio(prev, t));
        sangria++;
        marcos.push(fr);
        salto();
        prev = t;
        continue;
      }

      if (t.t === 'p' && t.v === '}') {
        var fm = marco();
        if (fm && fm.v === '{') {
          if (fm.caso) { sangria--; fm.caso = false; }
          marcos.pop();
        }
        if (sangria > 0) sangria--;
        salto();
        escribir('}', false);
        prev = t;
        cerrarTrasLlave(sigT, fm);
        continue;
      }

      if (t.t === 'p' && (t.v === '(' || t.v === '[')) {
        escribir(t.v, necesitaEspacio(prev, t));
        marcos.push({ v: t.v, ternario: 0 });
        if (t.v === '(') parenKw.push(prev && prev.t === 'id' ? prev.v : '');
        prev = t;
        continue;
      }
      if (t.t === 'p' && (t.v === ')' || t.v === ']')) {
        var fp = marco();
        if (fp && (fp.v === '(' || fp.v === '[')) marcos.pop();
        if (t.v === ')') ultimoParenKw = parenKw.length ? parenKw.pop() : '';
        escribir(t.v, false);
        prev = t;
        continue;
      }

      if (t.t === 'p' && t.v === ';') {
        escribir(';', false);
        var fq = marco();
        if (fq && fq.v === '(') { prev = t; continue; } // cabecera de for(;;)
        salto();
        prev = t;
        continue;
      }

      if (t.t === 'p' && t.v === ',') {
        escribir(',', false);
        var fc = marco();
        if (fc && fc.v === '{') salto();
        prev = t;
        continue;
      }

      if (t.t === 'p' && t.v === ':' && f && f.v === '{' && f.sw && f.enCaso && !t.ternario) {
        escribir(':', false);
        f.enCaso = false;
        f.caso = true;
        sangria++;
        salto();
        prev = t;
        continue;
      }

      escribir(t.v, necesitaEspacio(prev, t));
      prev = t;
    }
    cerrarLinea();
    return sal.join('\n') + '\n';

    // Tras «}»: ¿sigue en la misma línea (else, ), ,, ;…) o empieza otra cosa?
    function cerrarTrasLlave(sig, fr) {
      if (!sig) { salto(); return; }
      var v = sig.v;
      if (sig.nl && !(sig.t === 'p' && (v === ')' || v === ']' || v === ',' || v === ';' || v === '.' || v === '?.'))) {
        if (!(!(fr && fr.obj) && sig.t === 'id' && (v === 'else' || v === 'catch' || v === 'finally' || (v === 'while' && fr && fr.dowhile)))) { salto(); return; }
      }
      if (sig.t === 'p') {
        var mismaLinea = v === ')' || v === ']' || v === ',' || v === ';' || v === '.' || v === '?.' || v === '(' || v === '[' || v === ':' || v === '?' || v === '}' ? false : false;
        if (v === ')' || v === ']' || v === ',' || v === ';' || v === '.' || v === '?.' || v === '(' || v === '[' || v === ':' || v === '?' || v === '=' || v === '=>' || v === '&&' || v === '||' || v === '??' || v === '*' || v === '/' || v === '%' || v === '<' || v === '>' || v === '<=' || v === '>=' || v === '==' || v === '===' || v === '!=' || v === '!==') return;
        if (v === '}' ) { salto(); return; }
        salto(); return;
      }
      if (sig.t === 'id') {
        if (v === 'else' || v === 'catch' || v === 'finally' || v === 'in' || v === 'of' || v === 'instanceof') return;
        if (v === 'while' && fr && fr.dowhile) return;
      }
      salto();
    }
  }

  raiz.__formatearJs = formatear;
  raiz.__trocearJs = trocear;
})(typeof window !== 'undefined' ? window : (typeof globalThis !== 'undefined' ? globalThis : this));
