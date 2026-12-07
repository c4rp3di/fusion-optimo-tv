// Prueba del detector de sonido (app/src/main/assets/audio/detectar.js) con un navegador simulado.
// Desde la raíz del proyecto:  node pruebas/audio/detectar.test.js
const fs=require('fs');
function entorno(esTop){
  const mensajes=[];
  const w={};
  w.window=w; w.top=esTop?w:{postMessage:(m)=>mensajes.push(m)};
  const lista=[];
  w.document={querySelectorAll:(s)=>lista};
  w.HTMLMediaElement=function(){}; w.HTMLMediaElement.prototype.play=function(){this.paused=false;return Promise.resolve()};
  w.AudioNode=function(){}; w.AudioNode.prototype.connect=function(d){return d};
  w.Uint8Array=Uint8Array; w.Math=Math; w.Date=Date;
  const oyentes={}; w.addEventListener=(t,f)=>{oyentes[t]=f};
  w.setInterval=()=>0;
  return {w,lista,oyentes,mensajes};
}
function cargar(e){ const f=new Function('window','document','HTMLMediaElement','AudioNode','Uint8Array','Math','Date','setInterval',fs.readFileSync('app/src/main/assets/audio/detectar.js','utf8')+'\n'); 
  f.call(e.w,e.w,e.w.document,e.w.HTMLMediaElement,e.w.AudioNode,Uint8Array,Math,Date,e.w.setInterval); }
function medio(sono){return Object.assign(new (function(){}),{paused:false,ended:false,readyState:4,muted:false,volume:1,...sono})}
let ok=true; function t(n,c){console.log((c?'OK  ':'FALLA ')+n); if(!c) ok=false}

// 1) sin nada: 0
let e=entorno(true); cargar(e); t('silencio -> 0', e.w.__optimoSuena()===0);
// 2) video en el DOM sonando: 1
e=entorno(true); cargar(e); e.lista.push(medio({})); t('video en el DOM -> 1', e.w.__optimoSuena()===1);
// 3) video en el DOM mudo: 0
e=entorno(true); cargar(e); e.lista.push(medio({muted:true})); t('video mudo -> 0', e.w.__optimoSuena()===0);
// 4) new Audio().play() fuera del DOM
e=entorno(true); cargar(e); const a=new e.w.HTMLMediaElement(); Object.assign(a,{paused:true,ended:false,readyState:4,muted:false,volume:1}); a.play=e.w.HTMLMediaElement.prototype.play; e.w.HTMLMediaElement.prototype.play.call(a); t('new Audio() fuera del DOM -> 1', e.w.__optimoSuena()===1);
// 5) Web Audio con señal
e=entorno(true); cargar(e);
const ctx={state:'running',destination:{}, createAnalyser(){ return {fftSize:0,getByteTimeDomainData(a){for(let i=0;i<a.length;i++)a[i]=128+(i%2?20:-20)}} }};
ctx.destination.context=ctx; const nodo=new e.w.AudioNode(); nodo.connect(ctx.destination); t('Web Audio con señal -> 1', e.w.__optimoSuena()===1);
// 6) Web Audio en silencio
e=entorno(true); cargar(e);
const ctx2={state:'running',destination:{}, createAnalyser(){ return {fftSize:0,getByteTimeDomainData(a){a.fill(128)}} }};
ctx2.destination.context=ctx2; new e.w.AudioNode().connect(ctx2.destination); t('Web Audio en silencio -> 0', e.w.__optimoSuena()===0);
// 7) iframe avisa a la principal
e=entorno(true); cargar(e); e.oyentes.message({data:'__optimoSuena'}); t('aviso desde iframe -> 1', e.w.__optimoSuena()===1);
// 8) silenciada
e=entorno(true); cargar(e); e.lista.push(medio({})); e.w.__optimoMudo=true; t('silenciada -> 0', e.w.__optimoSuena()===0);
process.exit(ok?0:1);
