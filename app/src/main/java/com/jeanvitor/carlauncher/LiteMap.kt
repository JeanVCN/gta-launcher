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
 academia:'#2DD4BF',servicos:'#94A3B8',casa:'#4ADE80'};
var CAT_PRIO={posto:1,mercado:2,farmacia:3,saude:4,restaurante:5,banco:6,
 loja:7,bar:8,escola:9,igreja:10,parque:11,academia:12,servicos:13};
var MAJOR=['mercado','posto','saude','banco','restaurante','farmacia'];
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
function blipCanvas(cat){
 var c=document.createElement('canvas');c.width=48;c.height=48;
 var g=c.getContext('2d');var col=CAT_STYLE[cat]||'#38BDF8';
 g.beginPath();
 if(g.roundRect)g.roundRect(7,7,34,34,7);else g.rect(7,7,34,34);
 g.fillStyle=col;g.fill();
 g.lineWidth=2.5;g.strokeStyle='rgba(0,0,0,0.85)';g.stroke();
 g.strokeStyle='#FFFFFF';g.fillStyle='#FFFFFF';g.lineWidth=2.6;
 g.lineCap='round';g.lineJoin='round';
 function line(x1,y1,x2,y2){g.beginPath();g.moveTo(x1,y1);g.lineTo(x2,y2);g.stroke();}
 function rect(x,y,w,h,fill){g.beginPath();g.rect(x,y,w,h);fill?g.fill():g.stroke();}
 function circ(x,y,r,fill){g.beginPath();g.arc(x,y,r,0,Math.PI*2);fill?g.fill():g.stroke();}
 function lineWidthFix(g){g.lineWidth=2.6;line(0,-5,0,5);}
 if(cat==='mercado'){line(15,17,18,17);line(18,17,20,28);line(20,28,33,28);
  line(19,21,33,21);line(33,21,32,28);circ(21,32,2,true);circ(31,32,2,true);}
 else if(cat==='posto'){rect(17,15,11,18);rect(19,18,7,6,true);
  line(28,19,32,23);line(32,23,32,31);}
 else if(cat==='restaurante'){line(19,15,19,33);line(16,15,16,21);
  line(22,15,22,21);line(16,21,22,21);line(30,15,30,33);
  g.beginPath();g.arc(30,19,4,Math.PI,0);g.stroke();}
 else if(cat==='saude'){rect(21,15,6,18,true);rect(15,21,18,6,true);}
 else if(cat==='farmacia'){g.save();g.translate(24,24);g.rotate(-0.7);
  g.beginPath();if(g.roundRect)g.roundRect(-11,-5,22,10,5);else g.rect(-11,-5,22,10);
  g.fill();g.strokeStyle=col;lineWidthFix(g);g.restore();}
 else if(cat==='servicos'){circ(17,17,4);circ(17,31,4);
  line(20,20,33,32);line(20,28,33,16);}
 else if(cat==='banco'){g.font='bold 24px sans-serif';g.textAlign='center';
  g.textBaseline='middle';g.fillText('$',24,25);}
 else if(cat==='bar'){line(15,15,33,15);line(15,15,24,25);line(33,15,24,25);
  line(24,25,24,33);line(18,33,30,33);}
 else if(cat==='loja'){g.beginPath();g.moveTo(19,14);g.lineTo(13,19);
  g.lineTo(17,24);g.lineTo(17,34);g.lineTo(31,34);g.lineTo(31,24);
  g.lineTo(35,19);g.lineTo(29,14);g.arc(24,14,5,0,Math.PI);g.closePath();g.fill();}
 else if(cat==='escola'){g.beginPath();g.moveTo(24,16);g.lineTo(35,21);
  g.lineTo(24,26);g.lineTo(13,21);g.closePath();g.fill();
  line(18,24,18,31);g.beginPath();g.arc(24,31,6,0,Math.PI);g.stroke();}
 else if(cat==='igreja'){line(24,12,24,20);line(20,16,28,16);
  line(16,24,24,18);line(24,18,32,24);rect(18,24,12,10);}
 else if(cat==='parque'){circ(24,19,7,true);line(24,25,24,34);}
 else if(cat==='academia'){line(14,24,34,24);rect(14,18,4,12,true);
  rect(30,18,4,12,true);rect(19,20,3,8,true);rect(26,20,3,8,true);}
 else if(cat==='casa'){g.beginPath();g.moveTo(24,13);g.lineTo(36,24);
  g.lineTo(32,24);g.lineTo(32,35);g.lineTo(16,35);g.lineTo(16,24);
  g.lineTo(12,24);g.closePath();g.fill();
  g.fillStyle=col;g.fillRect(21,27,6,8);}
 else{g.beginPath();for(var i=0;i<10;i++){var a=-Math.PI/2+i*Math.PI/5;
   var r=i%2?4.5:10;var x=24+Math.cos(a)*r,y=24+Math.sin(a)*r;
   i?g.lineTo(x,y):g.moveTo(x,y);}g.closePath();g.fill();}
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
 if(!menuOpen)ctx.scale(1,0.88); // radar inclinado sempre na home
 ctx.rotate(bearing*Math.PI/180);
 ctx.translate(-W/2,-H/2);
 // Nivel de tile pre-renderizado mais perto do zoom atual:
 // z15 na home (zoom 15), z13 no START afastado (11,5).
 var tz=zoom>=13.6?15:13;
 var scale=Math.pow(2,zoom-tz),ts=512*scale;
 var c=proj(center[0],center[1],tz);
 var diag=Math.hypot(W,H)/2/scale;
 var x0=Math.floor((c[0]-diag)/512),x1=Math.floor((c[0]+diag)/512);
 var y0=Math.floor((c[1]-diag)/512),y1=Math.floor((c[1]+diag)/512);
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
   if(!poiFilter&&zoom<13.5&&MAJOR.indexOf(p.cat)<0)continue;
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
  var tx=dxn>0.001?(W/2-26)/dxn:(dxn<-0.001?(-W/2+26)/dxn:1e9);
  var ty=dyn>0.001?(H/2-26)/dyn:(dyn<-0.001?(-H/2+26)/dyn:1e9);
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
  if(dragMoved>6){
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
   userMoved();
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
   if(!poiFilter&&zoom<13.5&&MAJOR.indexOf(p.cat)<0)continue;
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
