// Prueba de assets/devtools/formatear.js (Dar formato): el resultado compila igual y tiene los mismos símbolos que el original.
// Uso, desde la raíz del proyecto:  node pruebas/scripts/probar_formatear.js [carpeta-con-js]
const fs = require('fs'), path = require('path'), vm = require('vm');
require(path.join(__dirname, '../../app/src/main/assets/devtools/formatear.js'));
const fmt = globalThis.__formatearJs, troc = globalThis.__trocearJs;
let fallos = 0, ok = 0, saltados = 0;
function compila(s) { try { new Function(s); return true; } catch (e) { return false; } }
function simbolos(s) { return troc(s).filter(t => t.t !== 'lc' && t.t !== 'bc').map(t => t.v).join('\u0001'); }
function probar(nombre, src) {
  if (!compila(src)) { saltados++; return; }
  let r;
  try { r = fmt(src); } catch (e) { console.log('FALLO (excepción)', nombre, e.message); fallos++; return; }
  if (!compila(r)) { console.log('FALLO (el resultado no compila)', nombre); fallos++; fs.writeFileSync('/tmp/fallo_fmt.js', r); return; }
  if (simbolos(src) !== simbolos(r)) { console.log('FALLO (símbolos distintos)', nombre); fallos++; return; }
  ok++;
}
const casos = {
  minificado: 'var a=1,b={x:1,y:[1,2,3],z:function(){return a+b}};if(a){b.x++}else{b.y=2}for(var i=0;i<3;i++){console.log(i)}switch(a){case 1:b=2;break;default:b=3}',
  regex: 'var r=/ab+c/g,d=a/b/c;x=y.replace(/\\//g,"/");if(/x/.test(s))z=1',
  plantilla: 'var s=`a${b+`c${d}`}e`,t=tag`x`;',
  asi: 'var a=1\nvar b=2\nreturn\nb\n++a\n(function(){})()',
  flechas: 'const f=(a,b)=>a+b,g=async x=>{await x;return -x},h=()=>({a:1});',
  ternario: 'var x=a?b:c,o={k:a?1:2,"m":3};label:for(;;){break label}',
  dowhile: 'do{x++}while(x<3);while(y){y--}',
  comentarios: '// hola\nvar a=1;/* b */var c=2;// fin',
  unarios: 'x=!a&&~b||-c+ +d-(-e);y=typeof z==="undefined"?void 0:delete o.p;i++;--j;a=b++ +c;'
};
for (const k in casos) probar('caso:' + k, casos[k]);
console.log('--- muestra ---\n' + fmt(casos.minificado));
const raiz = process.argv[2] || '/opt/node22/lib/node_modules';
function recorrer(d, n) {
  let es; try { es = fs.readdirSync(d, { withFileTypes: true }); } catch (e) { return; }
  for (const e of es) {
    const p = path.join(d, e.name);
    if (e.isDirectory()) { if (n < 60000) recorrer(p, n); }
    else if (e.name.endsWith('.js') && fs.statSync(p).size < 400000) probar(p, fs.readFileSync(p, 'utf8'));
  }
}
recorrer(raiz, 0);
console.log(`probados ${ok}, saltados (no compilan solos) ${saltados}, fallos ${fallos}`);
process.exit(fallos ? 1 : 0);
