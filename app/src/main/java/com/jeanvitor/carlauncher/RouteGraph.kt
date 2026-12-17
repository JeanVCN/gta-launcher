package com.jeanvitor.carlauncher

/**
 * v17: rota seguindo as ruas, 100% offline.
 *
 * A lib de mapa (MapLibre) so desenha — nao calcula rota, igual
 * ao Google Maps JS sem a Directions API. Entao o calculo e
 * nosso: grafo viario de Cianorte extraido do MESMO PMTiles
 * embutido (camada roads z14, assets/road-graph.json, ~10,7 mil
 * nos), com Dijkstra em JS rodando no WebView. Sem rede, sem
 * chave, sem servico externo (OSRM/GraphHopper exigiriam
 * servidor ou grafo proprio muito maior).
 *
 * Honestidade: o grafo vem de tile generalizado, entao a rota
 * segue as ruas de forma aproximada (pode cortar uma esquina ou
 * dar uma volta a mais). Se nao achar caminho, quem chama volta
 * para a linha reta de antes.
 */
object RouteGraph {
    val JS = """
var RouteCalc=(function(){
 var nodes=null,adj=null,loading=false,waiters=[];
 function distM(a,b){var dx=(b[0]-a[0])*102000,dy=(b[1]-a[1])*111000;
  return Math.sqrt(dx*dx+dy*dy);}
 function load(cb){
  if(nodes){cb(true);return;}
  waiters.push(cb);
  if(loading)return; loading=true;
  fetch('https://launcher.local/road-graph.json')
   .then(function(r){return r.json();})
   .then(function(g){
    nodes=g.nodes; adj=new Array(nodes.length);
    for(var i=0;i<nodes.length;i++)adj[i]=[];
    g.edges.forEach(function(e){
     var d=distM(nodes[e[0]],nodes[e[1]]);
     adj[e[0]].push([e[1],d]); adj[e[1]].push([e[0],d]);
    });
    waiters.forEach(function(w){w(true);}); waiters=[];
   })
   .catch(function(){loading=false;
    waiters.forEach(function(w){w(false);}); waiters=[];});
 }
 function nearest(p){
  var best=-1,bestD=1e18;
  for(var i=0;i<nodes.length;i++){
   var d=distM(nodes[i],p);
   if(d<bestD){bestD=d;best=i;}
  }
  return best;
 }
 // Dijkstra com heap binario simples.
 function dijkstra(s,t){
  var D=new Float64Array(nodes.length).fill(Infinity);
  var prev=new Int32Array(nodes.length).fill(-1);
  var heap=[[0,s]]; D[s]=0;
  function push(item){heap.push(item);var i=heap.length-1;
   while(i>0){var p=(i-1)>>1;
    if(heap[p][0]<=heap[i][0])break;
    var tmp=heap[p];heap[p]=heap[i];heap[i]=tmp;i=p;}}
  function pop(){var top=heap[0],last=heap.pop();
   if(heap.length){heap[0]=last;var i=0;
    for(;;){var l=2*i+1,r=l+1,m=i;
     if(l<heap.length&&heap[l][0]<heap[m][0])m=l;
     if(r<heap.length&&heap[r][0]<heap[m][0])m=r;
     if(m===i)break;
     var tmp=heap[m];heap[m]=heap[i];heap[i]=tmp;i=m;}}
   return top;}
  while(heap.length){
   var cur=pop(),d=cur[0],u=cur[1];
   if(u===t)break;
   if(d>D[u])continue;
   var es=adj[u];
   for(var k=0;k<es.length;k++){
    var nd=d+es[k][1];
    if(nd<D[es[k][0]]){D[es[k][0]]=nd;prev[es[k][0]]=u;
     push([nd,es[k][0]]);}
   }
  }
  if(!isFinite(D[t]))return null;
  var path=[],u2=t;
  while(u2!==-1){path.push(nodes[u2]);if(u2===s)break;u2=prev[u2];}
  path.reverse();
  return path;
 }
 return {
  // from/to = [lng,lat]; cb(coords|null) coords inclui from..to
  compute:function(from,to,cb){
   load(function(ok){
    if(!ok||!nodes){cb(null);return;}
    try{
     var s=nearest(from),t=nearest(to);
     var path=dijkstra(s,t);
     if(!path){cb(null);return;}
     cb([from].concat(path,[to]));
    }catch(e){cb(null);}
   });
  }
 };
})();
""".trimIndent()
}
