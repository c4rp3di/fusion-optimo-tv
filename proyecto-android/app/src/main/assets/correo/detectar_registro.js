(function(){var e=document.activeElement;while(e&&e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;
if(!e||e.tagName!=='INPUT'||e.value||e.readOnly||e.disabled||!/^(email|text|)$/i.test(e.getAttribute('type')||''))return false;
var l=e.labels?[].map.call(e.labels,function(x){return x.textContent}).join(' '):'';
var d=[e.type,e.name,e.id,e.autocomplete,e.placeholder,e.getAttribute('aria-label'),l].join(' ').toLowerCase();
if(!/e-?mail|correo/.test(d))return false;
var f=e.form||e.getRootNode();
var claves=[].filter.call(f.querySelectorAll('input[type=password]'),function(p){return p.offsetParent!==null&&p.autocomplete!=='new-password'});
if(claves.length!==1)return true;
var s=[location.pathname+location.search,document.title].concat([].map.call(document.querySelectorAll('h1,h2'),function(x){return x.textContent}),[].map.call(f.querySelectorAll('button[type=submit],input[type=submit]'),function(x){return x.textContent||x.value})).join(' ');
return /regist|sign.?up|create.?account|crear.{0,8}cuenta|cree.{0,8}cuenta|creaci[oó]n.{0,12}cuenta|alta.{0,6}(cliente|usuario)/i.test(s)})()
