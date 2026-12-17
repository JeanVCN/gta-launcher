package com.jeanvitor.carlauncher

/**
 * Rota seguindo as ruas.
 *
 * v17 tentou grafo offline extraido do tile generalizado: o
 * grafo vinha fragmentado e as pontes entre componentes viravam
 * zigzag pelo mato (print do Jean, 17/12/2026) — trajeto
 * invalido. v19: calculo ONLINE via OSRM publico (mesma base
 * OpenStreetMap do mapa, sem chave), igual o Google Maps faz
 * com internet. Sem internet ou sem resposta, quem chama volta
 * para a linha reta — honesto, sem inventar caminho.
 *
 * Recalculo e limitado por quem chama (refreshRoute), entao o
 * uso do servico publico fica leve: 1 consulta ao marcar o
 * destino e recalculos espacados ao andar.
 *
 * v33: na multimidia do Astra a rota ficava RETA mesmo com
 * internet (no celular seguia as ruas) — o fetch dentro do
 * WebView antigo falha (TLS/CORS). A busca agora vai pela
 * bridge AndroidRoute (HttpURLConnection no Kotlin) e o
 * fetch vira so reserva. Sem internet de verdade, continua
 * caindo para a linha reta.
 */
object RouteGraph {
    val JS = """
var RouteCalc=(function(){
 var seq=0,cbs={};
 // O Kotlin devolve o JSON cru (ou null em erro) por aqui.
 window.__routeDone=function(id,json){
  var cb=cbs[id];delete cbs[id];
  if(!cb)return;
  if(!json){cb(null);return;}
  try{cb(JSON.parse(json));}catch(e){cb(null);}
 };
 return {
  // from/to = [lng,lat]; cb(coords|null)
  compute:function(from,to,cb){
   var url='https://router.project-osrm.org/route/v1/driving/'
    +from[0]+','+from[1]+';'+to[0]+','+to[1]
    +'?overview=full&geometries=geojson';
   var done=false;
   var timer=setTimeout(function(){
    if(!done){done=true;cb(null);}
   },7000);
   function finish(j){
    if(done)return; done=true; clearTimeout(timer);
    var coords=j&&j.routes&&j.routes[0]&&
     j.routes[0].geometry&&j.routes[0].geometry.coordinates;
    cb(coords&&coords.length>1?coords:null);
   }
   function viaFetch(){
    if(done)return;
    fetch(url).then(function(r){return r.json();})
     .then(finish)
     .catch(function(){finish(null);});
   }
   if(window.AndroidRoute&&AndroidRoute.fetch){
    var id=++seq;
    cbs[id]=function(j){if(j)finish(j);else viaFetch();};
    try{AndroidRoute.fetch(url,id);}
    catch(e){delete cbs[id];viaFetch();}
   }else viaFetch();
  }
 };
})();
""".trimIndent()
}
