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
 */
object RouteGraph {
    val JS = """
var RouteCalc=(function(){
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
   fetch(url).then(function(r){return r.json();})
    .then(function(j){
     if(done)return; done=true; clearTimeout(timer);
     var coords=j&&j.routes&&j.routes[0]&&
      j.routes[0].geometry&&j.routes[0].geometry.coordinates;
     cb(coords&&coords.length>1?coords:null);
    })
    .catch(function(){
     if(done)return; done=true; clearTimeout(timer); cb(null);
    });
  }
 };
})();
""".trimIndent()
}
