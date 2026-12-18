package com.jeanvitor.carlauncher

/**
 * v16: mapa leve para central fraca (WebView antigo/GPU fraca,
 * onde o MapLibre GL JS nao renderiza: tela azul vazia na
 * multimidia do Astra, 17/12/2026).
 *
 * NAO e modo degradado: os tiles sao PRE-RENDERIZADOS aqui na
 * maquina de build com o MESMO MapLibre e o MESMO estilo GTA
 * (terra escura, ruas cinza em hierarquia, agua apagada, nomes
 * de rua), em z13 (menu START afastado) e z15 (home), WebP
 * 512px em assets/tiles.zip. Na central, um canvas 2D simples
 * desenha os tiles + blips quadrados coloridos + rota roxa
 * continua + chevron branco do jogador. Zero WebGL, zero
 * worker, zero rede: so drawImage, que qualquer central aguenta.
 *
 * Mesma interface JS do mapa MapLibre (updatePos/clearPos/
 * setDest/clearDest/menuZoomOut/menuZoomBack/setPauseMode/
 * setPoiFilter/onResizeMap) e mesmo toque em blip/ponto vazio
 * via AndroidPoi. Reducao honesta: sem radar circular opcional
 * neste modo (a tela ja e o radar) e zoom acima de 15 amplia o
 * tile z15 (leve borrao), igual overzoom do vetorial.
 */
object LiteMap {

    fun html(pois: Boolean): String = """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,height=device-height,initial-scale=1,maximum-scale=1,user-scalable=no,viewport-fit=cover">
<style>
 html,body{width:100%;height:100%;margin:0;overflow:hidden;background:#0E0E13}
 #cv{position:fixed;top:0;right:0;bottom:0;left:0;width:100%;height:100%;touch-action:none}
 #erro{color:#fff;font-family:sans-serif;padding:24px;display:none}
</style></head><body><canvas id="cv"></canvas><div id="erro"></div>
<button id="btn-recenter" style="display:none;position:fixed;right:14px;bottom:84px;z-index:7;width:52px;height:52px;border-radius:50%;border:2px solid rgba(255,255,255,.85);background:rgba(10,10,16,.88);color:#A855F7;font-size:26px;line-height:1;box-shadow:0 2px 14px rgba(0,0,0,.65)">◎</button>
<script>
function diag(o){try{if(window.AndroidDiag)AndroidDiag.report(JSON.stringify(o));}catch(e){}}
window.onerror=function(m,s,l){diag({mode:'lite',event:'js-error',msg:String(m)+' @'+l});};
var SHOW_POIS=__POIS__;
__ROUTE_JS__
var cv=document.getElementById('cv'),ctx=cv.getContext('2d');
var W=0,H=0,DPR=1;
var center=[-52.61,-23.66],zoom=15,followMode=true,menuOpen=false,pauseMode=false;
var lastPos=null,dest=null,poiFilter='',pois=[];
var routeCoords=null,routeAt=0,routeFrom=null;
function refreshRoute(force){
 if(!dest||!lastPos){routeCoords=null;return;}
 var now=Date.now();
 if(!force&&routeCoords&&now-routeAt<4000)return;
 if(!force&&routeFrom&&distM(routeFrom,lastPos)<40&&now-routeAt<15000)return;
 routeAt=now;routeFrom=lastPos.slice();
 var from=lastPos.slice(),to=dest.slice();
 RouteCalc.compute(from,to,function(coords){
  if(dest&&dest[0]===to[0]&&dest[1]===to[1]){
   routeCoords=coords;draw();}
 });
}
var dispPos=null,dispHeading=-1,anim=null,animRaf=0,lastFixT=0;
var bearing=0,dispSpeed=0; // v21: rotacao do mapa (graus)
var tileCache={},tilesDrawn=0,reported=false;
var CAT_STYLE={mercado:'#22C55E',posto:'#F97316',restaurante:'#EF4444',
 farmacia:'#EC4899',banco:'#EAB308',bar:'#A855F7',loja:'#38BDF8',
 saude:'#F43F5E',escola:'#60A5FA',igreja:'#E7E5E4',parque:'#4ADE80',
 academia:'#2DD4BF',servicos:'#94A3B8',casa:'#4ADE80',barbearia:'#F472B6',oficina:'#FACC15'};
var CAT_PRIO={posto:1,mercado:2,farmacia:3,saude:4,restaurante:5,banco:6,
 loja:7,bar:8,escola:9,igreja:10,parque:11,academia:12,servicos:13};
var MAJOR=['mercado','posto','saude','banco','restaurante','farmacia'];
// v30: catalogo CNPJ (4k blips) - categoria densa so em zoom perto.
function poiVisible(p){
 if(poiFilter)return p.cat===poiFilter;
 if(p.cat==='casa')return true;
 if(p.cat==='loja'||p.cat==='servicos')return zoom>=15.3;
 if(p.cat==='barbearia'||p.cat==='oficina')return zoom>=14.5;
 if(MAJOR.indexOf(p.cat)>=0)return zoom>=13.5;
 return zoom>=14.5;
}
function worldSize(z){return 512*Math.pow(2,z);}
function proj(lng,lat,z){var w=worldSize(z);
 var s=Math.sin(lat*Math.PI/180);
 return [(lng+180)/360*w,(0.5-Math.log((1+s)/(1-s))/(4*Math.PI))*w];}
function unproj(x,y,z){var w=worldSize(z);
 var lng=x/w*360-180;
 var lat=Math.atan(Math.sinh(Math.PI*(1-2*y/w)))*180/Math.PI;
 return [lng,lat];}
function resize(){
 DPR=Math.min(window.devicePixelRatio||1,2);
 W=window.innerWidth;H=window.innerHeight;
 cv.width=Math.round(W*DPR);cv.height=Math.round(H*DPR);
 draw();
}
window.onResizeMap=resize;
window.addEventListener('resize',resize);
window.addEventListener('orientationchange',function(){setTimeout(resize,120);});
function tileImg(z,x,y){
 var k=z+'/'+x+'/'+y,im=tileCache[k];
 if(im)return im;
 im=new Image();tileCache[k]=im;
 im.onload=function(){draw();};
 im.onerror=function(){im.failed=true;};
 im.src='https://launcher.local/tiles/'+z+'/'+x+'/'+y+'.webp';
 return im;
}
var BLIP_PATHS={"mercado": "M25.45 63.043l-4.364 17.463 8.73 2.18L90.44 97.846l29.402 44.1 62.44 187.32-36.845 73.693h17.827c-2.086 4.238-3.264 8.99-3.264 14 0 17.567 14.433 32 32 32s32-14.433 32-32c0-5.01-1.178-9.762-3.264-14h102.528c-2.086 4.238-3.264 8.99-3.264 14 0 17.567 14.433 32 32 32s32-14.433 32-32c0-5.01-1.178-9.762-3.264-14H393v-18H174.562l23-46h192.924l70-210h-327.67L101.56 82.07 34.183 65.227l-8.733-2.184zm115.038 83.914H231v46h-75.178l-15.334-46zm108.512 0h78v46h-78v-46zm96 0h90.512l-15.334 46H345v-46zm-183.18 64H231v46h-53.846l-15.334-46zm87.18 0h78v46h-78v-46zm96 0h69.18l-15.334 46H345v-46zm-161.846 64H231v46h-32.514l-15.332-46zm65.846 0h78v46h-78v-46zm96 0h47.846l-15.332 46H345v-46zm-153 128c7.84 0 14 6.16 14 14s-6.16 14-14 14-14-6.16-14-14 6.16-14 14-14zm160 0c7.84 0 14 6.16 14 14s-6.16 14-14 14-14-6.16-14-14 6.16-14 14-14z", "posto": "M288 133v18h160v-18H288zm41 34v16h78v-16h-78zM64 201c-5.75 0-10.406 1.939-15.074 6.023-4.668 4.085-9.078 10.48-12.701 18.631C28.978 241.96 25 265 25 288s3.978 46.041 11.225 62.346c3.623 8.152 8.033 14.546 12.7 18.63C53.595 373.062 58.25 375 64 375h5.055l2-17.994.89-8.006h80.11l2.888 26H183V201H64zm137 0v46h46v-46h-46zm64 0v174h28.055l2-17.994.89-8.006h80.11l2.888 26H448c5.75 0 10.406-1.94 15.074-6.023 4.668-4.085 9.08-10.48 12.703-18.631 7.247-16.304 11.225-39.343 11.225-62.342 0-23-3.976-46.04-11.223-62.344-3.623-8.152-8.034-14.55-12.703-18.635-4.668-4.084-9.326-6.024-15.076-6.025H265zm-64 64v46h46v-46h-46zm0 64v46h46v-46h-46zM88.057 367l-14 126h75.886l-13.998-126H88.057zm224 0l-14 126h75.886l-13.998-126h-47.888zM183 384v110h18v-37h46v37h18V384h-18v55h-46v-55h-18zm226 9v30h30v-30h-30zm6.803 48c5.844 19.928 16.417 32.884 28.318 40.563C462.214 493.235 482 493 490 493v-18c-8 0-23.214-.235-36.121-8.563-7.548-4.87-14.772-12.42-19.473-25.437h-18.603z", "restaurante": "M445.588 56l-.026 384.352c6.881 11.323 14 15.677 19.97 15.648 5.924-.028 12.967-4.434 19.714-15.418L466.82 244.27l-.215-2.391 1.475-1.906c21.174-27.169 28.573-74.108 22.533-113.81-3.02-19.852-9.342-37.82-18.195-50.522-7.424-10.652-16.28-17.447-26.828-19.641h-.002zm-372.375.004l-.016 67.127-12.56-.016V56.008H46.332l.002 67.11H33.756v-67.11h-14.57v103.228c-.001 11.417 6.23 17.748 16.04 21.662l4.06 1.622-.09 4.37c-2 84.57-3.977 169.139-5.962 253.708C40.074 451.79 47.1 456.028 52.95 456c5.85-.028 12.87-4.377 19.623-15.432-2.315-84.547-4.63-169.096-6.941-253.644l-.12-4.4 4.073-1.606c10.324-4.106 17.039-11.074 17.039-21.676V56.004h-13.41zM256 95A161 161 0 0 0 95 256a161 161 0 0 0 161 161 161 161 0 0 0 161-161A161 161 0 0 0 256 95z", "farmacia": "M211.1 33c-25.9 0-49.4 2.68-65.7 6.76-8.2 2.04-14.6 4.51-18.2 6.65-1.3.78-1.7 1.18-2.1 1.59.4.41.8.81 2.1 1.59 3.6 2.14 10 4.61 18.2 6.65 16.3 4.08 39.8 6.76 65.7 6.76 25.9 0 49.4-2.68 65.7-6.76 8.2-2.04 14.6-4.51 18.2-6.65 1.3-.78 1.7-1.18 2.1-1.59-.4-.41-.8-.81-2.1-1.59-3.6-2.14-10-4.61-18.2-6.65C260.5 35.68 237 33 211.1 33zm-87 35.13v40.07c6.5 3.3 15 6.6 21.3 8.2 16.3 4.1 39.8 6.8 65.7 6.8 25.9 0 49.4-2.7 65.7-6.8 12-2.9 13.4-3.2 21.3-8.2V68.13c-4.9 2.16-10.5 3.97-16.9 5.57-18.5 4.61-43 7.3-70.1 7.3-27.1 0-51.6-2.69-70.1-7.3-6.4-1.6-12-3.41-16.9-5.57zm8.6 63.47c-8.3 2.9-16.5 8.1-23.2 14.8C98.88 156.9 92.1 171 92.1 184v64c0 5 2.2 9.3 7.86 14.2 5.64 4.8 14.74 9.5 25.94 13.3 22.6 7.5 53.9 11.5 85.2 11.5 31.2 0 62.6-4 85.2-11.5 11.2-3.8 20.3-8.5 25.9-13.3 5.7-4.9 7.9-9.2 7.9-14.2v-64c0-13-6.8-27.1-17.4-37.6-6.7-6.7-14.8-11.9-23.2-14.8-2.6.8-5.4 1.6-8.3 2.3-18.5 4.6-43 7.3-70.1 7.3-27.1 0-51.6-2.7-70.1-7.3-2.9-.7-5.7-1.5-8.3-2.3zM92.1 278.9V344c0 5 2.2 9.3 7.86 14.2 5.64 4.8 14.74 9.5 25.94 13.3 22.6 7.5 53.9 11.5 85.2 11.5 31.2 0 62.6-4 85.2-11.5 11.2-3.8 20.3-8.5 25.9-13.3 5.7-4.9 7.9-9.2 7.9-14.2v-65.1c-7.8 5.6-17.3 10-28.2 13.6-25.4 8.5-58.1 12.5-90.8 12.5-32.8 0-65.4-4-90.8-12.5-10.9-3.6-20.45-8-28.2-13.6zm0 96V440c0 5 2.2 9.3 7.86 14.2 5.64 4.8 14.74 9.5 25.94 13.3 22.6 7.5 53.9 11.5 85.2 11.5 17.5 0 35.2-1.3 51.2-3.7-3.2-4.5-5.2-9.6-5.2-15.4 0-11.8 8.3-21.1 18.7-26.9 6.3-3.6 13.8-6.1 22-7.6 2.2-8.9 9.4-16 17.9-20.8 4.3-2.4 9.2-4.4 14.4-5.9v-23.8c-7.8 5.6-17.3 10-28.2 13.6-25.4 8.5-58.1 12.5-90.8 12.5-32.8 0-65.4-4-90.8-12.5-10.9-3.6-20.45-8-28.2-13.6zM354 413.6c-11.9 0-22.6 2.8-29.5 6.7-2.3 1.3-4 2.6-5.4 3.8 12.6.7 24.2 3.8 33.3 8.9 6.2 3.5 11.7 8.2 15 13.9 3-7.5 9.4-13.6 17-17.8 2-1.1 4.1-2.1 6.3-3.1-1.5-1.8-3.8-3.8-7.2-5.7-6.9-3.9-17.6-6.7-29.5-6.7zm68.7 24.5c-11.9 0-22.6 2.8-29.5 6.7-7 3.9-9.5 8.1-9.5 11.2 0 3.1 2.5 7.3 9.5 11.2 6.9 3.9 17.6 6.7 29.5 6.7 11.9 0 22.6-2.8 29.5-6.7 7-3.9 9.5-8.1 9.5-11.2 0-3.1-2.5-7.3-9.5-11.2-6.9-3.9-17.6-6.7-29.5-6.7zM314.1 442c-11.9 0-22.6 2.8-29.5 6.7-7 3.9-9.5 8.1-9.5 11.2 0 3.1 2.5 7.3 9.5 11.2 6.9 3.9 17.6 6.7 29.5 6.7 11.9 0 22.6-2.8 29.5-6.7 7-3.9 9.5-8.1 9.5-11.2 0-3.1-2.5-7.3-9.5-11.2-6.9-3.9-17.6-6.7-29.5-6.7z", "banco": "M256 25.6L52 134.4h170v-56h68v55.094c2.53.258 5.04.567 7.54.906H460L256 25.6zm-16 70.8v57.38l-6.248 2.005c-14.24 4.573-26.103 11.94-36.07 22.322-17.686 18.425-26.735 43.597-26.735 77.368 0 33.38 8.89 58.507 26.282 77.144 10.118 10.787 22.11 18.3 36.477 22.83l6.293 1.984V420.4h32v-59.85l8.373-.587c9.6-.67 18.958-2.145 28.092-4.45 11.206-2.827 22.043-6.956 32.588-12.26V252.11h-61.035v19.974h30.955v49.576l-5.403 2.356c-4.373 1.906-9.156 3.264-14.322 4.152l-.08.014-.08.013c-5.003.768-10.33 1.133-15.988 1.133-21.365 0-39.558-7.483-51.834-22.228-11.08-13.308-17.89-27.01-17.89-51.625 0-24.844 7.066-38.687 18.532-51.912h.002c12.767-14.722 31.483-22.09 53.56-22.09 11.836 0 23.63 1.875 35.264 5.574 7.058 2.227 14.08 5.21 21.075 8.764v-32.35a138.957 138.957 0 0 0-26.992-9.155h-.006l-.008-.002c-8.43-1.94-17.185-3.16-26.287-3.65l-8.517-.458V96.4h-32zm-192 54v18h25v206H48v18h96v-18h-25v-206h25v-18H48zm320 0v18h25v206h-25v18h96v-18h-25v-206h25v-18h-96zm-327 258v30h181v-30H41zm249 0v30h181v-30H290zm-265 48v30h462v-30H25z", "bar": "M382.313 17.156L347 80.594H58.937l13.657 15.53 172.03 195.5v155.063l-118.343 35.438v13.22h255.376v-13.22l-118.344-35.438V291.595l172-195.47 13.657-15.53h-80.595l30.28-54.344-16.342-9.094zM100.25 99.28h236.344l-12.25 21.97c-5.352-2.042-11.14-3.188-17.188-3.188-17.4 0-32.74 9.283-41.344 23.126H137.125L100.25 99.28zm257.72 0h49.686l-36.875 41.907h-22.31c-2.3-3.7-5.08-7.073-8.25-10.03l17.75-31.876zm-50.814 37.47c16.652 0 29.938 13.33 29.938 30s-13.286 29.97-29.938 29.97-29.97-13.3-29.97-29.97c.002-1.01.062-2.017.158-3 2.26 3.716 6.303 6.22 10.97 6.22 7.112 0 12.905-5.79 12.905-12.907 0-7.118-5.794-12.875-12.908-12.875-.35 0-.688.035-1.03.062 5.276-4.67 12.213-7.5 19.874-7.5z", "loja": "M32 144l48 64 64-32-16 304c64 16 192 16 256 0l-16-304 64 32 48-64-112-96-48-16c-16 64-112 64-128 0l-48 16z", "saude": "M256 73c-62.875 0-91.913 11.948-105.273 26.979-11.632 13.086-13.324 30.848-13.59 51.021h30.437c1.634-13.963 7.309-26.44 19.438-34.518C201.703 106.7 223.253 103 256 103c32.753 0 54.311 3.739 68.996 13.54 12.115 8.084 17.788 20.546 19.426 34.46h30.441c-.266-20.173-1.958-37.935-13.59-51.021C347.913 84.948 318.875 73 256 73zm-135 94v16h62v-16h-62zm208 0v16h62v-16h-62zM81.47 201c-13.866 0-28.232 6.837-38.97 17.412C31.762 228.988 25 243 25 256v192c0 14.5 3.485 23.754 9.37 29.633C40.253 483.51 49.53 487 64.063 487h384.387c14.253 0 23.382-3.463 29.219-9.342C483.507 471.78 487 462.5 487 448V256c0-13-6.777-27.05-17.363-37.637C459.05 207.777 445 201 432 201H81.47zM224 256h64v64h64v64h-64v64h-64v-64h-64v-64h64v-64z", "escola": "M256 89.61L22.486 177.18 256 293.937l111.22-55.61-104.337-31.9A16 16 0 0 1 256 208a16 16 0 0 1-16-16 16 16 0 0 1 16-16l-2.646 8.602 18.537 5.703a16 16 0 0 1 .008.056l27.354 8.365L455 246.645v12.146a16 16 0 0 0-7 13.21 16 16 0 0 0 7.293 13.406C448.01 312.932 448 375.383 448 400c16 10.395 16 10.775 32 0 0-24.614-.008-87.053-7.29-114.584A16 16 0 0 0 480 272a16 16 0 0 0-7-13.227v-25.42L413.676 215.1l75.838-37.92L256 89.61zM119.623 249L106.5 327.74c26.175 3.423 57.486 18.637 86.27 36.627 16.37 10.232 31.703 21.463 44.156 32.36 7.612 6.66 13.977 13.05 19.074 19.337 5.097-6.288 11.462-12.677 19.074-19.337 12.453-10.897 27.785-22.128 44.156-32.36 28.784-17.99 60.095-33.204 86.27-36.627L392.375 249h-6.25L256 314.063 125.873 249h-6.25z", "igreja": "M163.5 22.754l-68.178 170.16h136.356L163.5 22.754zm-73.328 186.16v280.332H131.5v-72c20.034-22.093 41.16-25.61 64 0v72h40V208.914H90.172zm33.328 16.332h16v32h-16v-32zm32 0h16v32h-16v-32zm32 0h16v32h-16v-32zm64 47.715v216.286h48V324.264c-2.595-2.982-13.49-15.47-26.64-29.56-7.4-7.93-15.062-15.85-21.22-21.622-.055-.052-.084-.07-.14-.12zm-177.328 1.267c-5.95 5.658-13.084 13.03-20.033 20.476-13.15 14.09-24.045 26.58-26.64 29.56v164.983h46.672v-215.02zm89.328 7.35c30.933 0 56.186 24.12 56.186 53.67 0 29.547-25.253 53.67-56.186 53.67s-56.186-24.123-56.186-53.67c0-29.55 25.253-53.67 56.186-53.67zm-9 16.614c-4.782 1.046-9.23 2.898-13.172 5.415l13.172 12.957v-18.37zm18 0v19.847l15.14-13.088c-4.407-3.203-9.544-5.536-15.14-6.76zm-42.61 16.605c-2.68 4.026-4.588 8.57-5.53 13.45h19.2l-13.67-13.45zm68.485 2.025l-13.217 11.426h17.48c-.785-4.078-2.24-7.923-4.263-11.426zM315.5 330.246v30h156.27l-30-30H315.5zm-190.135 16c.993 3.174 2.404 6.17 4.176 8.932l10.33-8.932h-14.505zm59.31 0l11.278 11.096c2.486-3.335 4.422-7.07 5.682-11.096h-16.96zM154.5 354.75l-13.662 11.813c4.064 2.68 8.68 4.65 13.662 5.738v-17.55zm18 1.965V372.3c4.084-.892 7.924-2.373 11.414-4.357L172.5 356.715zm143 21.53v110h169v-110h-169zm25 23h18v32h-18v-32zm32 0h18v32h-18v-32zm32 0h18v32h-18v-32zm32 0h18v32h-18v-32z", "parque": "M249.28 19.188v.25c-18.114 38.634-45.065 72.36-77.686 102.937l37.72-3.938-51.345 65.032 24.81-7.907-33.624 54.875 16.53 9.843-65.25 92.157 36.095.188-51.686 83.594 63.562-8.126 12 32.094 66.438-25.282L215.5 493.28h52.938l-6.532-68.217 38.188 16.406 10.187-24.783 44.283 20.97 56.406-20.75-37.064-64.094-12.437-2.282 6.78 17.19 7.844 19.905-19.938-7.78-50.906-19.908V395.688l-14.156-8.594-69.375-42-21.595 21.25-18.03 17.75 2.155-25.22 2.125-24.655 18.188 1.56 9.218-9.092 5.19-5.094 6.218 3.75 61.375 37.156v-29.906l12.75 4.97 43.718 17.092-5.092-12.906-6.157-15.656 16.533 3.03 45.468 8.345-34.53-38.94-23.625 14.033-6.688 3.968-5.125-5.874-14.28-16.437.218 1.217-18.406 3.22-5.97-34.313-5.75-33.063 22 25.345 31.188 35.875 43.907-26.03c-24.67-19.543-39.507-33.87-49.658-48.814l.813 12.656 1.97 31-18.75-24.75-34.47-45.437-22.25 46.813-13.844 29.125-3.843-32.032-3.5-28.843 16.532-1.968 16.624-34.97 6.594-13.875 9.28 12.22 25 32.936-.75-11.53-.906-14.28 13.47 4.936L341.81 188l-26.125-35.156-55.843-28.875-8.938 20.218-9.656 21.937-7.72-22.688-7.468-21.875 16.97-5.78 3.718-8.438 4-9.125 8.844 4.593 49.375 25.53 16.467-5.562c-43.42-34.31-64.63-68.886-76.156-103.593z", "academia": "M77.492 18.457l-17.726 3.127L69.09 74.47a1630.67 1630.67 0 0 0-15.8 2.54l-6.503-36.89-17.726 3.124 6.49 36.795a1877.847 1877.847 0 0 0-17.196 3.112l3.292 17.696c5.728-1.066 11.397-2.09 17.028-3.084l7.056 40.02 17.727-3.124-7.04-39.93c5.304-.88 10.57-1.725 15.798-2.54l9.777 55.45 17.727-3.126-9.697-54.99c8.483-1.218 16.866-2.338 25.18-3.38 15.54 46.39 34.697 99.995 66.936 134.448C190.86 250.992 192 268 214.56 310 192 348 176 412 167.21 471l-48 6v15H192c16-48 64-144 64-144s48 96 64 144h72.79v-15l-48-6C336 412 320 348 294 310c26-42 24.175-59.585 35.83-89.377 32.25-34.452 51.42-88.075 66.967-134.478 8.314 1.04 16.697 2.16 25.18 3.38l-9.696 54.99 17.728 3.124 9.777-55.45c5.23.815 10.494 1.66 15.8 2.54l-7.042 39.93 17.727 3.125 7.056-40.02c5.63.993 11.3 2.017 17.028 3.083l3.292-17.696c-5.78-1.075-11.507-2.11-17.195-3.113l6.49-36.796-17.727-3.125-6.504 36.89c-5.303-.88-10.57-1.727-15.8-2.54l9.324-52.886-17.726-3.127-9.406 53.35C365.982 63.31 310.982 59.04 256 59.04c-54.98 0-109.983 4.27-169.102 12.767l-9.406-53.35zM256 76.98c35.53 0 71.07 1.83 107.822 5.463-14.082 34.858-38.454 73.504-63.203 101.967C290.293 199.27 274.35 209 256 209c-18.35 0-34.294-9.73-44.62-24.59-24.748-28.463-49.12-67.11-63.202-101.967 36.75-3.633 72.29-5.463 107.822-5.463zM256 97c-20.835 0-39 20.24-39 47s18.165 47 39 47 39-20.24 39-47-18.165-47-39-47z", "servicos": "M265.344 17.5l-4.188 25.313c-17.994-.1-35.62 2.066-52.562 6.28l-9.438-25.062-55.125 20.75 9.907 26.282c-15.008 8.587-28.96 18.95-41.5 30.876L90 83.53l-37.375 45.5L75.75 148c-8.54 14.428-15.47 30.036-20.5 46.594l-30.063-4.97-9.593 58.095L46 252.75c-.374 17.218 1.313 34.127 4.906 50.438L22 314.063l20.75 55.125 28.625-10.782c8.07 15.027 17.91 29.046 29.28 41.75L81.688 423.25l45.532 37.344 18.343-22.344c14.386 9.118 30.04 16.577 46.687 22.125l-4.53 27.5 58.093 9.594 4.343-26.283c18.046.874 35.764-.54 52.875-4.03l8.97 23.78 55.094-20.75-8.53-22.656c16.126-8.343 31.134-18.683 44.655-30.78l17.936 14.72 37.344-45.533-17.188-14.093c9.733-15.35 17.606-32.125 23.25-50.03l21.407 3.53 9.56-58.094-21.06-3.47c.608-18.84-1.282-37.305-5.408-55.06l19.844-7.47-20.75-55.125-20.187 7.594c-8.89-16.114-19.817-31.033-32.5-44.376l14.155-17.25-45.5-37.375-14.72 17.936c-15.396-9.116-32.13-16.37-49.936-21.47l3.967-24.092-58.093-9.594zm-8.03 47.938c11.136-.15 22.437.685 33.81 2.562C395.113 85.164 465.665 183.606 448.5 287.594 431.336 391.58 332.894 462.134 228.906 444.97 124.92 427.803 54.366 329.36 71.53 225.374c15.02-90.99 92.292-156.386 181.032-159.813 1.585-.06 3.16-.103 4.75-.124zm.217 18.687c-1.437.018-2.88.04-4.31.094-80.154 3.037-149.672 61.917-163.25 144.186-15.52 94.022 47.977 182.606 142 198.125 94.02 15.52 182.573-47.977 198.093-142 15.52-94.02-47.947-182.573-141.97-198.092-10.283-1.698-20.496-2.44-30.562-2.313zm.408 18.156c9-.116 18.145.546 27.343 2.064 84.096 13.88 140.85 93.092 126.97 177.187-13.88 84.096-93.06 140.85-177.156 126.97-25.808-4.26-49.03-14.68-68.438-29.5l109.688-133.625 52.844 43.375 58.437-71.188-108.22-88.78-101.842 35.53 71 58.25L140.78 353.938c-26.985-33.066-40.165-77.126-32.655-122.625 12.146-73.583 74.283-126.223 145.97-128.937 1.28-.048 2.557-.077 3.843-.094z", "barbearia": "M187.125 19.53c-.733-.008-1.454.004-2.188.032-3.91.152-7.823.84-11.656 2.157-15.33 5.26-25.474 19.04-29.843 35.218-4.368 16.177-3.47 35.265 3.125 54.25 1.056 3.038 2.25 5.988 3.532 8.843l9.72 28.22 54.686 18.844c2.874-.326 5.74-.97 8.563-1.938 15.33-5.262 25.475-19.04 29.843-35.22 4.368-16.176 3.47-35.264-3.125-54.25-6.595-18.983-17.755-34.555-31.218-44.592-9.465-7.058-20.435-11.42-31.437-11.563zm-1.28 18.657c6.724-.256 14.112 2.322 21.56 7.876 9.933 7.404 19.25 20.007 24.72 35.75 5.47 15.742 5.93 31.353 2.72 43.25-3.213 11.896-9.573 19.556-17.876 22.406-8.303 2.848-18.1.716-28.032-6.69-3.308-2.464-6.543-5.523-9.594-9.06l-16.125-29.69c-4.522-14.7-4.756-29.12-1.75-40.25 3.21-11.895 9.57-19.524 17.874-22.374 2.076-.712 4.258-1.133 6.5-1.218zm-111.595 106c-6.73.138-13.183 1.02-19.25 2.657-16.178 4.368-29.957 14.544-35.22 29.875-5.26 15.33-.66 31.786 9.376 45.25 10.037 13.46 25.61 24.653 44.594 31.25 18.985 6.595 38.072 7.46 54.25 3.093 13.807-3.73 25.866-11.66 32.375-23.438l.063.063 14.343-25.72 6.595 3.563c.026.076.036.082.063.157l57.937 31.344.03.032 251.19 136.344c14.236-41.16-36.206-109.062-143.626-146.22l-228.814-78.905c-2.875-1.29-5.845-2.498-8.906-3.56-11.865-4.124-23.785-6.01-35-5.782zm.344 18.72c1.773-.035 3.597-.006 5.437.093 6.374.345 13.134 1.512 19.94 3.594l29.81 16.187c3.54 3.057 6.598 6.288 9.064 9.595 7.405 9.932 9.537 19.73 6.687 28.03-2.85 8.304-10.51 14.664-22.405 17.876-11.896 3.213-27.507 2.752-43.25-2.718-15.743-5.47-28.345-14.818-35.75-24.75-7.405-9.93-9.506-19.728-6.656-28.03 2.85-8.304 10.478-14.664 22.374-17.876 4.46-1.204 9.43-1.896 14.75-2zm115.844 74.187c12.42 36.016 25.524 74.023 38.593 111.812 37.156 107.42 105.06 157.862 146.22 143.625L255.75 272.44l-65.313-35.344z", "oficina": "M331.188 16.72c-40.712-.002-81.41 15.408-112.438 46.436-43.866 43.864-56.798 107-38.813 162.25L17.03 388.312v25.75l170.22-170.218c2.75 5.84 5.847 11.555 9.344 17.094L17.03 440.5v51.78H64l181.875-181.874c5.516 3.515 11.212 6.668 17.03 9.438L90.44 492.28h27.03l164.75-164.75c55.182 17.85 118.21 4.884 162-38.905 41.415-41.414 54.998-99.91 41.282-152.813L380.22 241.125l-90.033-23.938-23.968-90.03L371.53 21.843c-13.213-3.41-26.772-5.125-40.342-5.125z", "casa": "M256 19.27L25.637 249.638 19.27 256 32 268.73l6.363-6.367L256 44.727l217.637 217.636L480 268.73 492.73 256l-6.367-6.363zM96 48v107.273l64-64.002V48zm160 20.727l-192 192V486h64V320h96v166h224V260.727zM288 320h96v80h-96z"};
var blipCache={};
function blipCanvas(cat){
 // v30: glifo game-icons.net (CC BY 3.0) sem quadradinho,
 // cor da categoria + contorno preto, estilo blip GTA.
 var c=document.createElement('canvas');c.width=56;c.height=56;
 var g=c.getContext('2d');var col=CAT_STYLE[cat]||'#38BDF8';
 var d=BLIP_PATHS[cat];
 if(!d){g.fillStyle=col;g.beginPath();g.arc(28,28,10,0,7);g.fill();return c;}
 var path=new Path2D(d);
 g.translate(4,4);g.scale(48/512,48/512);
 g.lineJoin='round';g.lineWidth=36;g.strokeStyle='rgba(0,0,0,0.9)';
 g.stroke(path);
 g.fillStyle=col;g.fill(path);
 return c;
}
var blipImgs={};
Object.keys(CAT_STYLE).forEach(function(cat){blipImgs[cat]=blipCanvas(cat);});
function toScreen(lng,lat){
 var c=proj(center[0],center[1],zoom),p=proj(lng,lat,zoom);
 return [p[0]-c[0]+W/2,p[1]-c[1]+H/2];
}
function draw(){
 if(!W)return;
 ctx.setTransform(DPR,0,0,DPR,0,0);
 ctx.imageSmoothingEnabled=true;ctx.imageSmoothingQuality='high';
 ctx.fillStyle='#0E0E13';ctx.fillRect(0,0,W,H);
 // v21: mapa gira (heading-up no follow, gesto de dois dedos
 // no explore). Camadas do mapa giram juntas; seta e blips
 // ficam em pe.
 if(!menuOpen&&followMode&&dispHeading>=0&&dispSpeed>1){
  var target=-dispHeading;
  var bd=((target-bearing+540)%360)-180;
  bearing+=bd*0.12;
 }
 // v23 (pesquisa GTA V): radar afasta com a velocidade, continuo.
 // Parado zoom perto; rapido, ve mais estrada a frente.
 if(!menuOpen&&followMode){
  var kmh=dispSpeed*3.6;
  var tz2=15-Math.min(1.6,kmh/60*1.2);
  zoom+=(tz2-zoom)*0.04;
 }
 ctx.save();
 ctx.translate(W/2,H/2);
 // v23: perspectiva inclinada leve do radar em veiculo (GTA V).
 // v33: inclinacao mais visivel (0.88 o Jean nem percebia na
 // central) e SEMPRE na home, independente de velocidade/GPS.
 if(!menuOpen)ctx.scale(1,0.80);
 ctx.rotate(bearing*Math.PI/180);
 ctx.translate(-W/2,-H/2);
 // Nivel de tile pre-renderizado mais perto do zoom atual:
 // z15 na home (zoom 15), z13 no START afastado (11,5).
 var tz=zoom>=13.6?15:13;
 var scale=Math.pow(2,zoom-tz),ts=512*scale;
 var c=proj(center[0],center[1],tz);
 var diagR=Math.hypot(W,H)/2/scale;
 var x0=Math.floor((c[0]-diagR)/512),x1=Math.floor((c[0]+diagR)/512);
 var y0=Math.floor((c[1]-diagR)/512),y1=Math.floor((c[1]+diagR)/512);
 var drawn=0;
 for(var tx=x0;tx<=x1;tx++)for(var ty=y0;ty<=y1;ty++){
  var im=tileImg(tz,tx,ty);
  var sx=(tx*512-c[0])*scale+W/2,sy=(ty*512-c[1])*scale+H/2;
  if(im.complete&&im.naturalWidth>0){
   ctx.drawImage(im,sx,sy,ts+1,ts+1);drawn++;
  }
 }
 if(drawn>0){tilesDrawn=drawn;
  if(!reported){reported=true;
   diag({mode:'lite',event:'rendered',tiles:drawn,zoom:zoom});}}
 // Rota continua roxa estilo GTA (contorno escuro + solido).
 if(dest){
  var dp=toScreen(dest[0],dest[1]);
  if(dispPos){
   // v17: rota pelas ruas (grafo offline); linha reta so como
   // reserva enquanto calcula ou se nao achar caminho.
   var pts=(routeCoords&&routeCoords.length>1)?routeCoords:[dispPos,dest];
   if(routeCoords&&routeCoords.length>2){
    // v20: o roxo some atras conforme avanca, igual GTA —
    // desenha so do ponto mais perto da seta pra frente.
    var bi=0,bd=1e18;
    for(var pi=0;pi<pts.length;pi++){
     var pd=distM(pts[pi],dispPos);
     if(pd<bd){bd=pd;bi=pi;}
    }
    pts=[dispPos].concat(pts.slice(bi+1));
    if(pts.length<2)pts=[dispPos,dest];
   }
   ctx.lineCap='round';ctx.lineJoin='round';
   for(var pass=0;pass<2;pass++){
    ctx.strokeStyle=pass?'#A855F7':'#1E1033';
    ctx.lineWidth=pass?5:8;ctx.globalAlpha=pass?1:0.85;
    ctx.beginPath();
    for(var ri=0;ri<pts.length;ri++){
     var rp=toScreen(pts[ri][0],pts[ri][1]);
     if(ri===0)ctx.moveTo(rp[0],rp[1]);else ctx.lineTo(rp[0],rp[1]);
    }
    ctx.stroke();
   }
   ctx.globalAlpha=1;
  }
  ctx.beginPath();ctx.arc(dp[0],dp[1],7,0,Math.PI*2);
  ctx.fillStyle='#A855F7';ctx.fill();
  ctx.lineWidth=3;ctx.strokeStyle='#FFFFFF';ctx.stroke();
 }
 // Blips quadrados coloridos, mesmos limiares do MapLibre:
 // principais de longe (11,5), resto de perto (13,5), com
 // colisao simples p/ nao empilhar em area densa.
 if(SHOW_POIS&&pois.length&&zoom>=11.4){
  var placed=[];
  var sorted=pois.slice().sort(function(a,b){
   return (CAT_PRIO[a.cat]||9)-(CAT_PRIO[b.cat]||9);});
  for(var i=0;i<sorted.length;i++){
   var p=sorted[i];
   if(poiFilter&&p.cat!==poiFilter)continue;
   if(!poiVisible(p))continue;
   var sp=toScreen(p.lng,p.lat);
   if(sp[0]<-30||sp[0]>W+30||sp[1]<-30||sp[1]>H+30)continue;
   var clash=false;
   for(var j=0;j<placed.length;j++){
    var dx=placed[j][0]-sp[0],dy=placed[j][1]-sp[1];
    if(dx*dx+dy*dy<24*24){clash=true;break;}
   }
   if(clash)continue;
   placed.push(sp);
   var size=zoom>=15?26:22;
   ctx.save();ctx.translate(sp[0],sp[1]);
   ctx.rotate(-bearing*Math.PI/180);
   ctx.drawImage(blipImgs[p.cat]||blipImgs.servicos,
    -size/2,-size/2,size,size);
   ctx.restore();
  }
 }
 ctx.restore();
 // Chevron branco do jogador com contorno preto (v14).
 if(dispPos){
  var raw=toScreen(dispPos[0],dispPos[1]);
  var br=bearing*Math.PI/180;
  var rx=raw[0]-W/2,ry=raw[1]-H/2;
  var ap=[W/2+rx*Math.cos(br)-ry*Math.sin(br),
          H/2+rx*Math.sin(br)+ry*Math.cos(br)];
  if(!menuOpen)ap[1]=H/2+(ap[1]-H/2)*0.80; // acompanha a inclinacao
  ctx.save();ctx.translate(ap[0],ap[1]);
  ctx.rotate(((dispHeading>=0?dispHeading:0)+bearing)*Math.PI/180);
  ctx.shadowColor='rgba(0,0,0,0.8)';ctx.shadowBlur=3;ctx.shadowOffsetY=1;
  ctx.beginPath();
  ctx.moveTo(0,-17);ctx.lineTo(13,14);ctx.lineTo(0,7);ctx.lineTo(-13,14);
  ctx.closePath();
  ctx.fillStyle='#FFFFFF';ctx.fill();
  ctx.lineWidth=2.5;ctx.strokeStyle='#000000';ctx.lineJoin='round';ctx.stroke();
  ctx.restore();
 }
 // v27: disco N do radar, gira com o mapa (norte real).
 if(!menuOpen){
  var na=(bearing-90)*Math.PI/180;
  var dxn=Math.cos(na),dyn=Math.sin(na);
  var tx=dxn>0.001?(W/2-10)/dxn:(dxn<-0.001?(-W/2+10)/dxn:1e9);
  var ty=dyn>0.001?(H/2-10)/dyn:(dyn<-0.001?(-H/2+10)/dyn:1e9);
  var tt=Math.min(tx,ty);
  var nx=W/2+dxn*tt, ny=H/2+dyn*tt;
  ctx.beginPath();ctx.arc(nx,ny,14,0,7);
  ctx.fillStyle='rgba(0,0,0,0.8)';ctx.fill();
  ctx.lineWidth=1.5;ctx.strokeStyle='#FFFFFF';ctx.stroke();
  ctx.fillStyle='#FFFFFF';ctx.font='bold 14px sans-serif';
  ctx.textAlign='center';ctx.textBaseline='middle';
  ctx.fillText('N',nx,ny+1);
 }
}
// ---- gesto: arrastar explora, pinca zoom, toque blip/vazio ----
var pointers={},dragMoved=0,downAt=0,downPos=null,pinchD=0,pinchA=0;
function userMoved(){if(followMode){followMode=false;
 document.getElementById('btn-recenter').style.display='block';}}
var longTimer=0;
cv.addEventListener('pointerdown',function(e){
 pointers[e.pointerId]=[e.clientX,e.clientY];
 clearTimeout(longTimer);
 longTimer=setTimeout(function(){
  if(dragMoved<=6&&Object.keys(pointers).length===1){
   var br3=-bearing*Math.PI/180;
   var tx=e.clientX-W/2,ty=e.clientY-H/2;
   var x=W/2+tx*Math.cos(br3)-ty*Math.sin(br3);
   var y=H/2+tx*Math.sin(br3)+ty*Math.cos(br3);
   var c=proj(center[0],center[1],zoom);
   var ll=unproj(c[0]+x-W/2,c[1]+y-H/2,zoom);
   if(window.AndroidPoi&&AndroidPoi.onLongPress)
    AndroidPoi.onLongPress(ll[1],ll[0]);
  }
 },650);
 if(Object.keys(pointers).length===1){
  dragMoved=0;downAt=Date.now();downPos=[e.clientX,e.clientY];}
 if(Object.keys(pointers).length===2){
  var ps=Object.values(pointers);
  pinchD=Math.hypot(ps[0][0]-ps[1][0],ps[0][1]-ps[1][1]);
  pinchA=Math.atan2(ps[1][1]-ps[0][1],ps[1][0]-ps[0][0]);}
});
cv.addEventListener('pointermove',function(e){
 if(!pointers[e.pointerId])return;
 var prev=pointers[e.pointerId];
 pointers[e.pointerId]=[e.clientX,e.clientY];
 var ids=Object.keys(pointers);
 if(ids.length===1){
  var dx=e.clientX-prev[0],dy=e.clientY-prev[1];
  dragMoved+=Math.abs(dx)+Math.abs(dy);
  // v33: limiar alto p/ considerar arrasto real. Com 6px, o
  // tremor do toque na central desligava o follow sozinho e a
  // camera parava de acompanhar (Jean tinha que recentralizar).
  if(dragMoved>24){
   userMoved();
   var pr=-bearing*Math.PI/180;
   var rdx=dx*Math.cos(pr)-dy*Math.sin(pr);
   var rdy=dx*Math.sin(pr)+dy*Math.cos(pr);
   var c=proj(center[0],center[1],zoom);
   center=unproj(c[0]-rdx,c[1]-rdy,zoom);
   draw();
  }
 }else if(ids.length===2){
  var ps=Object.values(pointers);
  var d=Math.hypot(ps[0][0]-ps[1][0],ps[0][1]-ps[1][1]);
  if(pinchD>0&&d>0){
   if(Math.abs(d-pinchD)>2)userMoved();
   zoom=Math.max(10,Math.min(16,zoom+Math.log2(d/pinchD)));
   var ang=Math.atan2(ps[1][1]-ps[0][1],ps[1][0]-ps[0][0]);
   bearing+=(ang-pinchA)*180/Math.PI;
   pinchA=ang;
   draw();
  }
  pinchD=d;dragMoved=99;
 }
});
function endPointer(e){
 clearTimeout(longTimer);
 var wasTap=Object.keys(pointers).length===1&&dragMoved<=6&&
  Date.now()-downAt<400&&downPos;
 delete pointers[e.pointerId];pinchD=0;
 if(wasTap)handleTap(e.clientX,e.clientY);
}
cv.addEventListener('pointerup',endPointer);
cv.addEventListener('pointercancel',function(e){
 delete pointers[e.pointerId];pinchD=0;});
cv.addEventListener('wheel',function(e){
 e.preventDefault();userMoved();
 zoom=Math.max(10,Math.min(16,zoom+(e.deltaY<0?0.4:-0.4)));draw();
},{passive:false});
function handleTap(x,y){
 var br2=-bearing*Math.PI/180;
 var tx=x-W/2,ty=y-H/2;
 x=W/2+tx*Math.cos(br2)-ty*Math.sin(br2);
 y=H/2+tx*Math.sin(br2)+ty*Math.cos(br2);
 if(SHOW_POIS&&pois.length){
  var best=-1,bestD=30;
  for(var i=0;i<pois.length;i++){
   var p=pois[i];
   if(poiFilter&&p.cat!==poiFilter)continue;
   if(!poiVisible(p))continue;
   var sp=toScreen(p.lng,p.lat);
   var d=Math.hypot(sp[0]-x,sp[1]-y);
   if(d<bestD){bestD=d;best=i;}
  }
  if(best>=0&&window.AndroidPoi){AndroidPoi.onPoiTap(best);return;}
 }
 if(pauseMode&&window.AndroidPoi&&AndroidPoi.onMapTap){
  var c=proj(center[0],center[1],zoom);
  var ll=unproj(c[0]+(x-W/2),c[1]+(y-H/2),zoom);
  AndroidPoi.onMapTap(ll[1],ll[0]);
 }
}
// v20: camera de navegacao estilo GTA — perto da seta, com a
// seta no terco inferior e o mapa olhando pra frente (lookahead
// na direcao do movimento). Explorar livre continua igual;
// so o botao de voltar pra marcacao entra nesse modo.
function gtaCamCenter(){
 if(!dispPos)return center;
 var h=(dispHeading>=0?dispHeading:0)*Math.PI/180;
 var ahead=dispSpeed>1?70:45; // seta no terco inferior mesmo parado
 return [dispPos[0]+ahead*Math.sin(h)/(111320*Math.cos(dispPos[1]*Math.PI/180)),
         dispPos[1]+ahead*Math.cos(h)/110540];
}
document.getElementById('btn-recenter').addEventListener('click',function(){
 followMode=true;this.style.display='none';
 if(dispPos||lastPos)animateView(gtaCamCenter(),15,700);
});
var viewAnim=null;
function animateView(toCenter,toZoom,ms){
 var fromC=center.slice(),fromZ=zoom,t0=performance.now();
 if(viewAnim)cancelAnimationFrame(viewAnim);
 function step(now){
  var t=Math.min(1,(now-t0)/ms),e=1-Math.pow(1-t,3);
  center=[fromC[0]+(toCenter[0]-fromC[0])*e,
          fromC[1]+(toCenter[1]-fromC[1])*e];
  zoom=fromZ+(toZoom-fromZ)*e;
  draw();
  if(t<1)viewAnim=requestAnimationFrame(step);else viewAnim=null;
 }
 viewAnim=requestAnimationFrame(step);
}
window.setPauseMode=function(on){pauseMode=!!on;};
window.setPoiFilter=function(cat){poiFilter=cat||'';draw();};
window.menuZoomOut=function(){menuOpen=true;bearing=0;
 animateView(lastPos||[-52.61,-23.66],11.5,900);};
window.menuZoomBack=function(){menuOpen=false;followMode=true;
 document.getElementById('btn-recenter').style.display='none';
 animateView(dispPos?gtaCamCenter():(lastPos||center),15,900);};
window.setDest=function(lat,lng){dest=[lng,lat];routeCoords=null;
 refreshRoute(true);draw();};
window.clearDest=function(){dest=null;routeCoords=null;draw();};
// ---- movimento fluido da seta (mesma logica da v15) ----
function angLerp(a,b,t){var d=((b-a+540)%360)-180;return (a+d*t+360)%360;}
function distM(a,b){var dx=(b[0]-a[0])*111320*Math.cos(a[1]*Math.PI/180);
 var dy=(b[1]-a[1])*110540;return Math.sqrt(dx*dx+dy*dy);}
function animStep(now){
 animRaf=0;
 if(!anim||!dispPos)return;
 var t=(now-anim.t0)/anim.dur;
 if(t<1){
  dispPos=[anim.from[0]+(anim.to[0]-anim.from[0])*t,
           anim.from[1]+(anim.to[1]-anim.from[1])*t];
  if(anim.heading>=0)
   dispHeading=dispHeading<0?anim.heading:angLerp(dispHeading,anim.heading,0.18);
 }else{
  dispPos=anim.to.slice();
  if(anim.heading>=0)dispHeading=angLerp(
   dispHeading<0?anim.heading:dispHeading,anim.heading,0.35);
  var extra=now-(anim.t0+anim.dur);
  if(anim.speed>1.5&&anim.heading>=0&&extra<2500){
   var d=anim.speed*Math.min(extra,2500)/1000;
   var r=anim.heading*Math.PI/180;
   dispPos=[anim.to[0]+d*Math.sin(r)/(111320*Math.cos(anim.to[1]*Math.PI/180)),
            anim.to[1]+d*Math.cos(r)/110540];
  }else{draw();return;}
 }
 if(!menuOpen&&followMode)center=gtaCamCenter();
 draw();
 animRaf=requestAnimationFrame(animStep);
}
window.clearPos=function(){
 lastPos=null;dispPos=null;dispHeading=-1;anim=null;
 if(animRaf)cancelAnimationFrame(animRaf);animRaf=0;draw();
};
window.setHome=function(lat,lng){
 pois=pois.filter(function(p){return p.cat!=='casa';});
 if(lat)pois.unshift({name:'Casa',cat:'casa',lat:lat,lng:lng});
 draw();
};
window.updatePos=function(lat,lng,heading,speed){
 lastPos=[lng,lat];dispSpeed=speed||0;
 if(followMode)document.getElementById('btn-recenter').style.display='none';
 if(dest)refreshRoute(false);
 var pos=[lng,lat],now=performance.now();
 var gap=lastFixT?now-lastFixT:1000;lastFixT=now;
 if(!dispPos||distM(dispPos,pos)>300){
  dispPos=pos.slice();
  if(heading>=0)dispHeading=heading;
  anim={from:pos,to:pos,t0:now,dur:1,heading:heading,speed:speed||0};
  if(!menuOpen&&followMode)center=gtaCamCenter();
  draw();
 }else{
  anim={from:dispPos.slice(),to:pos,t0:now,
   dur:Math.max(400,Math.min(1500,gap)),heading:heading,speed:speed||0};
  if(!animRaf)animRaf=requestAnimationFrame(animStep);
 }
};
if(SHOW_POIS){
 fetch('https://launcher.local/pois.json')
  .then(function(r){return r.json();})
  .then(function(j){pois=j.pois||[];draw();})
  .catch(function(e){diag({mode:'lite',event:'pois-error',msg:String(e)});});
}
diag({mode:'lite',event:'init',ua:navigator.userAgent});
resize();
if(window._pending)updatePos(window._pending[0],window._pending[1],
 window._pending[2],window._pending[3]);
</script></body></html>
""".trimIndent().replace("__POIS__", pois.toString())
        .replace("__ROUTE_JS__", RouteGraph.JS)
}
