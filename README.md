# Car Launcher MVP — central do Astra (Y6/NXOS, 1024x600)

Launcher Android simples, feito para a sua central multimídia genérica
(plataforma **Y6 / NXOS**, tela **1024×600**, Android 12 na info do sistema,
vista no vídeo de 16/12/2026).

**Não é troca de firmware.** É um app normal que se declara como tela
inicial (`HOME`). Se der ruim, desinstala e volta a interface original —
sem risco de travar a central.


## v16 — mapa leve p/ central fraca + diagnóstico (17/12/2026)

versionCode 16 / versionName 1.6. Na multimídia do Astra a v15
instalou e virou tela padrão, a interface renderizou perfeita,
mas o **mapa abriu azul vazio** (sem rua/blip) — o MapLibre GL
JS depende de WebGL + worker, ponto fraco de WebView antigo/
GPU fraca de central chinesa. GPS funcionou (±5 m) depois de
acertar a hora da central.

**Mapa leve, mesma estética (exigência do Jean: nada de modo
feio):** tiles **pré-renderizados na máquina de build com o
mesmo MapLibre e o mesmo estilo GTA** (terra escura, ruas cinza
em hierarquia, água apagada, nomes de rua), z13 (START
afastado) e z15 (home), WebP 512px em `assets/tiles.zip`
(~876 tiles). Na central, canvas 2D desenha tiles + blips
quadrados coloridos + rota roxa contínua + chevron branco,
com arrastar/pinça/toque em blip e follow fluido da v15.
Zero WebGL, zero worker, zero rede. Redução honesta: sem radar
circular opcional neste modo e zoom >15 amplia o tile z15.

**Queda automática:** se o mapa vetorial não desenhar em 9 s,
grava a falha e recarrega no mapa leve (e já abre nele nas
próximas vezes). Manual em ⚙ Configurar → **Mapa leve
(central fraca, sem WebGL)**; desligar tenta o vetorial de novo.
MapLibre também ganhou `antialias:false, pixelRatio:1,
failIfMajorPerformanceCaveat:false`.

**Diagnóstico** em ⚙ Configurar: versão, Android/SDK, aparelho,
tela/densidade, pacote/versão do WebView, modo do mapa, último
relatório JS do mapa (WebGL ok/renderer, bytes do PMTiles,
erro, renderizou), provedores GPS/rede, permissão, último fix
(provedor, ±m, hora do GPS x hora do aparelho). Botão copiar.

**START sem sobreposição:** engrenagem, HUD e chip de rota
somem no menu de pausa (foto na central: engrenagem sobre o
chip CIANORTE, HUD sobre a lista da direita).

## v15 — seta fluida + conferência 1024×600 (17/12/2026)

versionCode 15 / versionName 1.5. Release automática no GitHub
(tag `v15`): atualize pela engrenagem ⚙ → Atualizar o launcher,
ou baixe o APK da Release (ver "Instalar na multimídia sem cabo").

**Seta sem pulinho:** o GPS entrega ~1 posição por segundo e a
seta teleportava entre uma e outra (teste do Jean de moto,
17/12). Agora cada posição vira um trecho animado
(`requestAnimationFrame`, velocidade constante) a partir de onde
a seta está, com rumo suavizado pelo menor ângulo, velocidade do
HUD com média móvel e um dead-reckoning curto (máx. 2,5 s, só em
movimento) entre posições — a posição seguinte corrige sem salto.
Parado não deriva; sem posição real continua sem seta; arrastar o
mapa continua desligando o seguir-você (a seta anima igual).
Salto grande (>300 m, sair de garagem/túnel) encaixa direto.
Atualizações de localização pedidas a cada 500 ms (o GPS entrega
no ritmo dele, ~1 Hz; rede/fused podem entregar mais).

**Auditoria 1024×600 (central, densidade mdpi, dp≈px):** abas do
START somam 758dp de largura (cabem sem rolar) e subiram de 40
para **48dp** de altura; chips da lista da direita 42→**52dp**
(lista 300dp, ~442dp de rolagem, ~8 chips visíveis); botão
VOLTAR das dicas 34→48dp; botões do cartão do local 44→48dp;
START 92×44→**104×52dp**; engrenagem 48×48 e chip de rota sem
sobreposição (folga de 22dp); HUD ~108dp de altura no canto.
Espaçamentos da lista/dicas ajustados para as novas alturas.
Configurar já rolava e os botões têm 64dp — utilizável nos
600dp de altura. Blips (~20px) e nomes de rua seguem legíveis.

## Instalar na multimídia sem cabo (Wi-Fi de casa)

Sem USB, sem depuração, sem Bluetooth (nessas centrais o
Bluetooth costuma ser só telefone/música e não recebe arquivo).
Em casa, com a central no **Wi-Fi de casa**:

1. Na multimídia, conecte no Wi-Fi de casa (Configurações →
   Wi-Fi). Não precisa de internet no celular.
2. Abra o **Chrome/navegador da multimídia** e entre em
   `github.com/JeanVCN/gta-launcher/releases`
3. Na Release mais recente, baixe o arquivo
   `car-launcher-vXX.apk` (o `.apk`, não o código-fonte).
4. Abra o download e instale. Se pedir, permita instalar de
   **fontes desconhecidas** para o navegador/arquivos.
5. Abra o Car Launcher, permita a **localização** e escolha o
   tema GTA Missão em ⚙ Configurar, se não abrir nele.
6. Aperte **Home** → escolha **Car Launcher** → **Sempre**
   (ou Configurações → Apps → Apps padrão → App inicial).
7. **Para voltar** à interface original: escolha o launcher de
   fábrica no mesmo lugar, ou desinstale o Car Launcher.

Depois dessa primeira vez, as próximas versões vêm pelo
**atualizador interno** (⚙ → Atualizar o launcher) com a central
no Wi-Fi de casa — sem baixar nada na mão.

**Checklist do primeiro teste na central:** GPS fixando ao ar
livre (seta na rua certa, velocidade batendo), START abre o mapa
de pausa e marca rota, atalhos de música/telefone Bluetooth
abrem, câmera de ré continua abrindo por cima do launcher,
desligar/ligar o carro e o Car Launcher continua como tela
inicial, e a seta deslizando sem pulinho em movimento.

## v10 — redesign visual GTA V + só START (16/12/2026)

APK: `car-launcher-v10.apk` (versionCode 10 / versionName 1.0,
**4,0 MB**), ao lado deste projeto. APKs v1-v9 mantidos intactos.
Instale por cima da v9 no celular (mesma assinatura debug).

O Jean testou a v9: o funcionamento rolou (missão até o Auto Posto
Ipiranga, 2,8 km), mas o layout ficou feio — seletor de missão em
caixa cinza do Android, menu START só texto branco flutuando, blips
gigantes um em cima do outro e barra de missão larga. Correção dele,
com referências dos mini mapas GTA e da tela de mapa do GTA V:
**remover o botão de escolher missão; só o START**, que vai para o
mapa com as opções marcadas — as rotas são decididas lá, e o menu
também fica lá.

**Home minimalista (só START):** sem botão/pill de missão, sem dock,
sem radar circular por padrão. Só o mapa-radar seguindo o jogador
(zoom 15), seta branca do jogador, blips pequenos, relógio/
velocidade/status GPS no canto superior direito e um único botão
**▶ START** no canto inferior direito. Com rota ativa, um chip preto
discreto no canto inferior esquerdo mostra só `2,8 km • Auto Posto
Ipiranga` (não clicável).

**START = tela de mapa de pausa estilo GTA V:** o mapa afasta para
Cianorte inteira (estilo escuro: terra quase preta, ruas cinza) e
por cima entram: **abas no topo** (MAPA selecionada em branco/preto,
APPS, MÚSICA, TELEFONE, YOUTUBE, CONFIGURAR, ATUALIZAR), **lista à
direita em chips pretos** com texto branco e ícone (categorias de
locais com distância do mais perto; tocar numa categoria filtra os
blips no mapa e lista os lugares mais perto com nome + distância;
tocar num lugar marca a rota e volta para a home; **Cancelar rota**
quando há rota ativa), chip **CIANORTE** no canto inferior esquerdo
e barra de dicas embaixo (`‹ VOLTAR • Toque num local p/ marcar
destino • Pinça p/ zoom`). No retrato a lista vira folha inferior
com rolagem e as abas rolam na horizontal. Tocar num blip abre
cartão preto estilo GTA (nome, categoria, distância, **MARCAR
DESTINO**); tocar em ponto vazio do mapa de pausa marca destino
livre. Voltar/START de novo/botão voltar do Android fecha e o mapa
aproxima de volta para o jogador, com waypoint + linha roxa
tracejada (**linha reta, placeholder — não é navegação curva a
curva**), distância atualizando e chegada a ~50 m concluindo.

**Blips redesenhados:** ícones pequenos (~20 px) desenhados em
canvas — carrinho, bomba de posto, cruz, garfo, banco, caneca,
sacola, coração, capelo, igreja, árvore, haltere, estrela — círculo
escuro com anel da cor da categoria e silhueta branca, igual às
referências. Colisão ligada no MapLibre: em área densa os menos
prioritários somem em vez de empilhar. Categorias principais
aparecem de longe (zoom 11,5), o resto de perto (13,5).

**Sem diálogos cinza no fluxo GTA:** seletor de missão removido,
cartão do blip e menus em chips pretos com fonte condensada,
permissão de localização pedida direto (status no HUD explica) e
missão concluída vira aviso curto + chip na home.

Mantidos: GPS real sem seta falsa, mapa offline PMTiles + 101 POIs,
atualizador via GitHub `JeanVCN/gta-launcher-`, temas não-GTA,
toggles em Configurar (blips, mini mapa circular opcional desligado
por padrão), retrato + paisagem.

**Como testar:** instalar por cima da v9 → home só com START (print
vertical + horizontal) → **START** (mapa afastado, abas, lista à
direita; print) → escolher categoria → lugar → rota na home com
chip de distância → START de novo e **Cancelar rota**.

Limites honestos: rota em linha reta; comércio fora do
OpenStreetMap não aparece; sem aparelho real na VM, validação
visual é nos prints do Jean. Nada enviado ao GitHub (deploy key
pendente).

## v9 — blips de comércio GTA + missão funcional + menu START (16/12/2026)

APK: `car-launcher-v9.apk` (versionCode 9 / versionName 0.9,
**4,0 MB**), ao lado deste projeto. APKs v1-v8 mantidos intactos.
Instale por cima da v8 no celular (mesma assinatura debug).

Pedidos do Jean no print das 23:00 (GPS já funcionando: 0 km/h,
±3 m, seta na rua dele): a barra da missão era grande e não fazia
nada, faltavam os **pontos de comércio no estilo do jogo**; e os
botões do dock não estavam legais — minimalista, só um **START**,
que afasta o mapa e mostra as opções igual menu de pausa do GTA.

**Blips de comércio (offline):** a camada `pois` do PMTiles
embutido foi inspecionada e extraída aqui para `assets/pois.json`:
**101 pontos, 97 com nome** — escola 20, igreja 15, parque/praça
15, academia/esporte 10, farmácia 9, mercado 7, saúde 7, posto 5,
restaurante/lanche 5, loja 3, serviços 3, banco 1, bar 1. É a
mesma base OpenStreetMap do mapa (conferido também via Overpass:
o OSM de Cianorte é esparso em comércio, então só aparece o que
está mapeado — nenhum ponto inventado). Ícones redondos coloridos
por categoria, gerados em canvas no aparelho (sem rede/emoji):
categorias principais (mercado, posto, saúde, banco, restaurante,
farmácia) aparecem de longe, o resto só de perto, para não
poluir; no mini mapa são bolinhas coloridas menores. Tocar num
blip abre o cartão do ponto (nome, categoria, distância do GPS)
com **Definir como missão**. Liga/desliga em ⚙ Configurar →
**Pontos de comércio (blips GTA)**, padrão ligado.

**Missão menor e funcional:** a barra virou uma pill compacta de
uma linha (13-14sp), sem cobrir mini mapa nem START. Tocar nela
abre o seletor de destino: **Mais perto de mim** ou por categoria
(mercado, posto, restaurante, farmácia, banco, bar, loja...), com
os pontos mais próximos, nome + distância (sem GPS, distância
`--` e o destino ainda é definido). Escolhido o destino: waypoint
roxo no mapa e no mini mapa, linha roxa tracejada até ele
(**linha reta, placeholder — não é navegação curva a curva**),
pill mostra `MISSÃO: Vá até <nome> • X m/km` atualizando com o
GPS, destino persiste ao fechar/abrir, **Cancelar missão** no
seletor, e chegando a ~50 m: "Missão concluída!".

**Sem radar circular por padrão:** como o Jean colocou, a tela da
multimídia **é** o mini mapa do GTA. O mapa principal segue o
jogador de perto (zoom 15, seta no centro, blips e nomes de rua
legíveis) e o círculo some, liberando a tela. Quem sentir falta
religa em ⚙ Configurar → **Mini mapa circular** (migração única
desliga o padrão ligado das v6-v8; depois vale a sua escolha).

**START / menu de pausa:** dock inferior/lateral removido da home
GTA. Home minimalista: mapa-radar em tela cheia, relógio/velocidade/
status GPS, pill da missão e um único botão **▶ START** no canto
inferior direito. START afasta o mapa (zoom ~11,5, Cianorte
inteira) atrás de overlay escuro translúcido com as opções
**Continuar, Mapa, Apps, Música, Telefone, YouTube, Configurar,
Atualizar** (toque destaca em roxo). Continuar/Mapa/START de novo/
voltar do Android fecha e o mapa volta animado para perto de você.
Apps, configurações e atualizador continuam acessíveis pelo menu.
Temas não-GTA seguem como estavam. No modo opcional Google Maps
não há blips (só no mapa offline padrão); missão/START funcionam.

Como testar:

1. Instale a v9 por cima da v8. Home GTA sem dock e sem radar
   circular (a tela é o mini mapa), só START no
   canto inferior direito; blips coloridos de comércio ao redor.
   Print na vertical e na horizontal.
2. Toque num blip → cartão com nome/distância → **Definir como
   missão**: waypoint + linha roxa, pill com distância.
3. Toque na pill da missão → escolha por categoria (ex.: Posto)
   ou **Mais perto de mim**; ande um pouco e veja a distância
   mudar. Cancele pelo mesmo seletor.
4. Toque **START**: mapa afasta, menu de pausa aparece. Print.
   **Continuar** volta o mapa para perto de você.

Limites honestos: sem aparelho real na VM (validação visual é nos
prints do Jean; Chromium headless aqui não cria WebGL, então a
prova do mapa é estrutural: sintaxe JS, POIs extraídos e
conferidos, APK assinado/verificado). Rota é linha reta até o
destino, não curva a curva. Comércio fora do OpenStreetMap não
aparece.

## v8 — localização real (sem seta falsa) + mini mapa legível + atualizador (16/12/2026)

APK: `car-launcher-v8.apk` (versionCode 8 / versionName 0.8,
**3,9 MB**), ao lado deste projeto. APKs v1-v7 mantidos intactos.
Instale por cima da v7 no celular (mesma assinatura debug).

**Bug da v7 (print do Jean, 22:49):** localização do celular
LIGADA e permissão CONCEDIDA, mesmo assim `-- km/h` e seta roxa
marcada num lugar aleatório (centro padrão de Cianorte), mini mapa
estranho sem dar para ver o endereço. Causas encontradas no código:

1. **Só o primeiro provedor era ouvido:** a lista era
   GPS → rede, mas o loop tinha `break` no primeiro que registrava.
   Dentro de casa o GPS não fixa e o provedor de rede (Wi-Fi/célula)
   nunca era ouvido. Agora registra **GPS + rede + fused**
   (Android 12+) ao mesmo tempo, distância mínima 0 m e ainda pede
   a **posição atual** (`getCurrentLocation`, Android 11+) na
   abertura, para fix rápido dentro de casa via rede.
2. **Seta falsa por desenho:** o marcador nascia no centro padrão
   e o mini mapa sempre mostrava a seta, com ou sem fix. Agora
   **sem posição real não tem seta**: mapa centrado em Cianorte,
   mini mapa com "?" cinza e HUD com status discreto
   ("Buscando GPS…", "GPS ±8 m", "Última posição conhecida ±X m",
   "Localização negada — ative em Configurar"). Waypoint/rota
   inventados também saíram (só voltam com destino real).
3. **Última posição conhecida sem critério de idade** e velocidade
   só se o fix trouxesse speed. Agora última posição só entra se
   tiver **≤5 min**; com fix e parado mostra **0 km/h**; fix velho
   (>30 s sem update) volta a `--` com "Buscando GPS…", mantendo a
   seta na última posição **real**.
4. **Permissão nunca pedida no tema GTA** (só pelo botão do painel
   não-GTA). Agora pede na primeira abertura da v8 com explicação
   em pt-BR e em ⚙ Configurar → **Localização** ("Permissão de
   localização: concedida/negada — tocar para pedir", mais botão
   para as configurações do app no Android).
5. **Mini mapa ilegível:** zoom 16 (perto demais, só prédio
   apagado, sem nome de rua). Agora zoom **14,8**, ruas mais
   claras e largas que no mapa principal, prédios apagados e
   **nomes das ruas dentro do radar**. Tamanhos da v7 mantidos
   (148dp paisagem / 150dp retrato, do ladinho, com toggle).
   Rumo: só gira com rumo real do GPS em movimento; parado é
   norte para cima. Ponte JS reforçada (reenvio da posição após a
   página carregar, para não perder coordenada no caminho).

**Atualizador interno (novo):** ⚙ Configurar → **Atualizar o
launcher** (mostra a versão instalada) e checagem discreta ao
abrir, no máximo 1×/dia, silenciosa se estiver offline. Consulta
as Releases de **github.com/JeanVCN/gta-launcher-** (slug exato,
com hífen no final), compara a tag (`v9`, `0.9`…) com a versão
instalada, baixa o APK novo dentro do app com progresso e abre o
instalador do Android — o toque final em **Instalar** é do Jean.
Sem token embutido: só funciona com o repositório **público** e
uma Release publicada com o `.apk` anexado; privado/sem release/
offline = mensagem clara, sem travar. Passo a passo para publicar
a primeira release (tag `v8` + `car-launcher-v8.apk`) em
`RELEASE.md`, com texto pronto em `release-notes-v8.txt`.

Como testar:

1. Instale a v8 por cima da v7, localização ligada e permissão
   concedida, de preferência perto de janela ou na rua: a seta
   tem que estar **na sua rua**, velocidade **0 km/h** parado,
   status no HUD tipo "GPS ±X m" ou "Localização ±X m", e o mini
   mapa mostrando as ruas ao redor **com nomes**. Mande print.
2. Teste sem fix (modo avião + localização desligada, ou negando
   a permissão em Configurar): mapa em Cianorte **sem seta**,
   "?" no mini mapa e status explicando. Nada de lugar aleatório.
3. Depois de publicar a Release v8 no GitHub (RELEASE.md):
   Configurar → Atualizar o launcher deve dizer que você já está
   na versão mais recente.

Limites honestos da v8: sem aparelho/GPS real na VM — prova aqui é
estrutural (JS `node --check`, strings/URL do atualizador no
`classes.dex`, APK assinado/verificado v2/v3, PMTiles/fontes
presentes); validação final é no celular do Jean. Dentro de casa
o fix de rede pode vir com precisão de dezenas de metros (o HUD
mostra o ±). Rota continua sem destino real (sem waypoint falso).

## v7 — mini mapa com ruas + menor na horizontal + HUD limpo (16/12/2026)

APK: `car-launcher-v7.apk` (versionCode 7 / versionName 0.7,
**3,9 MB**), ao lado deste projeto. APKs v1-v6 mantidos intactos.
Instale por cima da v6 no celular (mesma assinatura debug).

**Mini mapa preto vazio (prints do Jean na v6):** o retrato em
tela cheia e o mapa principal estavam perfeitos, mas o radar
circular era so um circulo preto com a seta roxa, sem rua nenhuma
nas duas orientacoes. Causa encontrada no codigo: para esconder
os rotulos no mini mapa, a v6 usava `minzoom:99` nas camadas de
rotulo — mas a especificacao de estilo do MapLibre limita o
`minzoom` de camada a no maximo 24. Estilo invalido = o MapLibre
nao carrega a fonte de tiles daquele mapa, entao so sobrava o
fundo escuro. Reproduzido aqui servindo a pagina real do mapa num
Chromium headless: na v6 a fonte `protomaps` do mini mapa nem
existia (`NOSRC`); com a correcao ela existe, com as camadas de
ruas e sem rotulos. Correcao na v7: no mini mapa as camadas de
rotulo sao **omitidas** do estilo (nada de minzoom impossivel).
O zoom 16 do radar continua valendo por overzoom do tile z15
(fonte declara `maxzoom:15`; o tile z15 do centro de Cianorte
existe no PMTiles embutido, conferido em Node).

**Mini mapa menor na horizontal + missao sem cortar:** na
paisagem o radar caiu de 196dp para **148dp** (retrato continua
150dp, que estava bom no print). A barra de missao agora ocupa
toda a largura restante depois do mini mapa, com o texto
centralizado: nao corta mais na direita ("MISSÃO: Vá até o
desti...").

**HUD limpo:** o texto "Mapa offline de Cianorte: incluído no
app • 2,8 MB" saiu da tela inicial GTA nas duas orientacoes
(pedido do Jean). Relogio e velocidade continuam no HUD; a
informacao do mapa offline continua em Configurar → "Mapa
offline — Cianorte".

Como testar: instale a v7 por cima da v6, abra o tema GTA na
vertical e na horizontal (modo aviao pode ficar ligado): o mini
mapa do ladinho tem que mostrar as ruas ao redor da seta roxa,
menor na horizontal, missao inteira visivel e sem o texto do
mapa offline no HUD. Mande os dois prints.

Limites honestos da v7: sem aparelho real na VM; no Chromium
headless os tiles nao renderizam nem no mapa principal (limite
do ambiente), entao a prova aqui e estrutural (fonte/camadas do
mini mapa presentes, JS com `node --check`, tile z15 existente,
APK assinado/verificado) e a validacao visual final e nos prints
do Jean. Rota continua placeholder.

## v6 — retrato tela cheia + mini mapa GTA do ladinho (16/12/2026)

APK: `car-launcher-v6.apk` (versionCode 6 / versionName 0.6,
**3,9 MB**), ao lado deste projeto. APKs v1-v5 mantidos intactos.
Instale por cima da v5 no celular (mesma assinatura debug).

**Retrato meia tela (print do Jean na v5):** a paisagem estava
otima, mas na vertical o mapa ocupava so meia tela. Causa provavel:
a activity nao e recriada ao girar (`configChanges`) e o WebView
estava com `useWideViewPort`/`loadWithOverviewMode` ligados, entao
o viewport/canvas mantinha as dimensoes da paisagem; o unico
`map.resize()` era 150 ms apos girar, antes do layout assentar.
Correcao em camadas: viewport de app em tela cheia
(`width=device-width,height=device-height`), WebView sem viewport
largo/overview, `#map` fixo cobrindo a tela, containers Android
`match_parent` explicitos nas duas orientacoes, resize pedido ao
girar/voltar das configuracoes/mudar o tamanho do WebView e tambem
no JS (`resize`, `orientationchange`, `ResizeObserver`, varias
passadas), preservando centro/zoom. Vale abrindo ja em retrato,
abrindo em paisagem e girando nos dois sentidos. Temas nao-GTA no
retrato: painel compacto em cima (sem o espaco elastico da
paisagem) e grade de atalhos preenchendo o resto da tela.

**Mini mapa GTA (radar circular do ladinho):** no tema GTA Missao,
um segundo MapLibre pequeno e circular, borda clara fina, estilo
escuro igual ao mapa principal, sem rotulos, zoom 16 (ruas mais de
perto), seta roxa do jogador fixa no centro e o mini mapa girando
com o rumo do GPS (sem rumo, norte para cima). Waypoint/rota roxos
aparecem se estiverem dentro do raio do radar. Usa o **mesmo**
`cianorte.pmtiles` embutido ja carregado: sem rede, sem segundo
download. Posicao: paisagem no canto inferior esquerdo, ao lado
do dock lateral (196dp); retrato no lado esquerdo, acima do dock
inferior (150dp). A barra de missao comeca depois do mini mapa
para nunca ficar coberta. Liga/desliga em Configurar →
"Mini mapa GTA (radar circular)" (padrao ligado; desligado, a
missao volta a posicao da v5). No modo opcional Google Maps o
mini mapa nao aparece; o padrao offline e o caminho principal.

Como testar:

1. Instale a v6 por cima da v5, abra o tema GTA **ja na vertical**:
   mapa em tela cheia, dock embaixo, mini mapa circular do ladinho
   esquerdo acima do dock, missao ao lado dele, HUD no topo.
   Mande print.
2. Gire para horizontal e volte para vertical: mapa continua tela
   cheia nos dois, mini mapa ao lado do dock lateral na paisagem,
   centro do mapa preservado. Mande print da paisagem tambem.
3. Modo aviao continua valendo: tudo offline, sem baixar nada.

Limites honestos da v6: nao testado em aparelho real aqui na VM
(JS conferido com `node --check`, APK assinado/verificado); a
validacao visual e no celular do Jean. Mini mapa e um segundo
contexto WebGL pequeno (pixelRatio 1, sem interacao) para nao
pesar na central barata, mas so o teste na central confirma o
desempenho. Rota continua placeholder, nao e navegacao curva a
curva.

## v5 — mapa offline PMTiles embutido, correcao do 403 (16/12/2026)

APK: `car-launcher-v5.apk` (versionCode 5 / versionName 0.5,
**3,9 MB**), ao lado deste projeto. APKs v1-v4 mantidos intactos,
mas **nao use o download de mapa da v4**.

**Causa do 403:** a v4 baixava 3.172 tiles raster em massa de
`tile.openstreetmap.org`. Esse servidor e mantido por voluntarios
e a politica de tiles do OpenStreetMap nao permite download em
massa/offline desse jeito, entao ele bloqueou com
"403 Access blocked" — e as imagens de erro foram parar no cache
(foi o print do Jean: "Mapa offline: 3172 tiles" so de 403).
Nao contornamos o bloqueio.

**Correcao v5:** o mapa de Cianorte ja vem **dentro do APK**, num
arquivo vetorial unico `assets/cianorte.pmtiles` (**2,9 MB**),
extrato regional gerado com `go-pmtiles` a partir do build
Protomaps de 2026-12-16 (dados OpenStreetMap), bbox
lon -52.76..-52.46, lat -23.80..-23.52 (Cianorte e ~15 km ao
redor), zoom maximo 15. Renderizacao local com **MapLibre GL JS
+ pmtiles.js embutidos** (`assets/map/`, licencas BSD incluidas),
estilo escuro tipo GTA, rotulos de ruas/lugares com fonte
Noto Sans embutida (`assets/fonts/`, OFL), atribuicao
"© OpenStreetMap contributors · Protomaps" visivel no mapa.
**Sem baixar nada, sem internet, sem chave.** O campo de chave
Google Maps continua opcional e nao e necessario.

Na primeira abertura, a v5 **apaga automaticamente o cache de
tiles bloqueados da v4**. Nao ha mais botao de baixar/apagar mapa:
em Configurar o status e "Mapa offline de Cianorte: incluído no
app • 2,9 MB". Como o mapa e parte do APK, nao tem como apagar
sem desinstalar o app.

Como testar:

1. Instale o `car-launcher-v5.apk` no **celular**, por cima da v4
   (mesma assinatura debug, atualiza mantendo tema/configuracoes).
2. Abra o tema **GTA Missão**, ligue o **modo avião**: o mapa de
   Cianorte, seta do jogador, waypoint, HUD, velocidade GPS e
   dock devem funcionar 100% offline. Mande um print.
3. Aprovado, instale na central do Astra por pendrive ou
   `adb install -r car-launcher-v5.apk` — ja vem com o mapa, nao
   precisa baixar pacote nenhum nela nem rotear o celular.

Limites honestos da v5:

- Offline vale para a area embutida (bbox acima, zoom ate 15;
  acima disso o MapLibre amplia o vetor). Fora dela o mapa fica
  vazio/escuro, sem travar. Outra cidade/raio e um extrato novo.
- Rotulos: ruas e lugares com nome em portugues quando o OSM tem
  (`name:pt` ou `name`); fontes embutidas cobrem latim basico +
  acentos. Icones de POI nao entram (visual limpo de minimapa).
- Rota continua placeholder (waypoint + linha tracejada), nao e
  navegacao curva a curva.
- Nao testado em aparelho real aqui na VM: a leitura do PMTiles
  foi verificada em Node com o mesmo `pmtiles.js` (header e tile
  de Cianorte OK) e o APK foi assinado/verificado, mas a
  validacao visual e no celular do Jean, depois na central.
- Build pelo pipeline manual (aapt2 → kotlinc → d8 → zipalign →
  apksigner), Gradle sem rede nesta VM.

## v4 — mapa offline de Cianorte + responsivo celular/central (16/12/2026)

> **Superado na v5:** o download em massa de tiles da v4 foi
> bloqueado pelo OpenStreetMap (403). Nao use esse download;
> instale a v5, que ja traz o mapa embutido.

APK: `car-launcher-v4.apk` (versionCode 4 / versionName 0.4), ao lado
deste projeto. APKs v1-v3 mantidos intactos.

Jean normalmente **não tem internet no celular** e não vai ficar
roteando para a central. Então o mapa GTA agora tem **pacote
offline de Cianorte**: baixa uma vez no Wi-Fi e depois funciona
sem internet nenhuma.

### Baixar o mapa offline (uma vez, no Wi-Fi)

1. Instale o `car-launcher-v4.apk` primeiro no **celular** (por
   cima da v3 atualiza, mesma assinatura debug).
2. Abra **⚙ CONFIGURAR → Mapa offline — Cianorte →
   ⬇ Baixar mapa offline de Cianorte**, conectado no Wi-Fi.
   - Pacote: centro aproximado de Cianorte/PR (-23.66, -52.61),
     **raio de 15 km, zooms 11 a 16, 3.172 tiles**, estimativa de
     **25 a 46 MB**. Zoom acima de 16 amplia o tile 16.
   - A tela mostra progresso `baixados/total (%)` e falhas. Se
     cair a internet, toque em baixar de novo: o que já baixou é
     pulado (retomável). Download com no máximo 2 threads e
     User-Agent identificando o app, dentro da política de tiles
     do OpenStreetMap; atribuição "© OpenStreetMap contributors"
     visível no mapa.
   - Status em Configurar e no HUD GTA: `Mapa offline: X tiles • Y MB`.
   - **Apagar mapa offline** limpa o cache (fica em
     `files/tiles/osm/` dentro do app; desinstalar também apaga).
3. Escolha o tema **GTA Missão** e teste **em modo avião**: o mapa
   de Cianorte, a seta do jogador, HUD, velocidade GPS e dock
   funcionam offline. Tiles fora da área/zoom baixados ficam
   vazios (fundo escuro), sem travar; voltando a internet, tiles
   novos são baixados e guardados no mesmo cache.
4. Aprovado no celular, instale na central do Astra (1024x600) por
   pendrive ou `adb install -r car-launcher-v4.apk` e baixe o
   pacote offline nela também, uma vez no Wi-Fi (o cache é por
   aparelho). Depois, sem rotear o celular.

Detalhe técnico: o **Leaflet agora vem embutido no APK**
(`assets/leaflet/`, licença BSD no próprio APK) — na v3 ele vinha
de CDN e offline o mapa nem abriria. Os tiles são servidos do
cache local pelo `shouldInterceptRequest` do WebView
(`TileCache.kt`).

### Responsivo: celular E central (launcher geral)

Sem trava de paisagem. O mesmo app serve como launcher do celular
e da central do Astra:

- **Paisagem (central 1024x600):** painel esquerdo com relógio/
  velocímetro, grade grande; no GTA, dock lateral estilo CarPlay,
  HUD e missão como na v3. Alvos grandes para uso no carro.
- **Retrato (celular):** painel compacto em cima e grade de
  atalhos embaixo; no GTA, mapa em tela cheia, HUD menor e dock
  vira **barra inferior** (uso com uma mão), missão acima da barra.
- Girar o aparelho **não recria a tela nem perde tema, missão ou
  configurações** (tudo salvo em SharedPreferences; o mapa só se
  reajusta ao novo tamanho).
- Configurações rolam na vertical e funcionam nas duas orientações.

**Definir como launcher padrão** (celular ou central): aperte Home
e escolha **Car Launcher → Sempre**, ou Configurações do Android
→ Apps → Apps padrão → App inicial → Car Launcher. **Para voltar**
ao launcher anterior, escolha ele de novo no mesmo lugar, ou
desinstale o Car Launcher. No celular, testar sem definir como
padrão também funciona: é só abrir pelo ícone.

Limites honestos da v4:

- Offline vale para a área baixada (Cianorte + 15 km, zooms
  11-16). Viagem para fora disso precisa de internet ou de um
  pacote novo (outra cidade/raio é ajuste futuro, se o Jean pedir).
- Rota continua placeholder (waypoint + linha tracejada), não é
  navegação curva a curva. Velocidade/GPS são grátis, sem chave.
  Google Maps continua opcional com chave própria; o padrão é
  OpenStreetMap grátis, agora com cache offline.
- Não testado em aparelho real aqui na VM; validação é no celular
  do Jean (inclusive modo avião), depois na central do Astra.
- Build pelo pipeline manual (aapt2 → kotlinc → d8 → zipalign →
  apksigner), Gradle sem rede nesta VM.

## v3 — tema GTA Missão: mapa real do Google com visual GTA (16/12/2026)

APK: `car-launcher-v3.apk` (versionCode 3 / versionName 0.3), ao lado
deste projeto. Os APKs da v1 e da v2 foram mantidos intactos.

Conceito do Astra: a tela principal, sempre aberta, é estilo
Android Auto/CarPlay, mas o mapa é um **mapa real das ruas com
visual de GTA** — como se estivesse fazendo uma missão. A ideia de
computador de bordo via OBD ficou para o **Lancer**, depois; ela
**não** entrou nesta v3 do Astra.

Como usar:

1. Instale o `car-launcher-v3.apk` primeiro no celular (por cima da
   v2 atualiza, mesma assinatura debug). A tela abre deitada
   (paisagem), esperado.
2. Abra **⚙ CONFIGURAR**, escolha o tema **GTA Missão**.
3. **Não precisa de chave nenhuma:** o mapa padrão é o
   **OpenStreetMap, grátis**, com visual escuro tipo GTA. Se quiser,
   edite o **Texto da missão** (padrão: `MISSÃO: Vá até o destino`)
   e salve. A chave do Google Maps em Configurar é **opcional**,
   só para quem preferir o mapa do Google (ver abaixo).
4. Volte para a tela inicial: mapa em tela cheia, dock lateral
   (Maps, Música, YouTube, Telefone, Apps, Configurar), HUD no
   canto superior direito com relógio e velocidade GPS (`-- km/h`
   sem sinal), seta roxa do jogador no mapa seguindo seu GPS,
   waypoint roxo com linha tracejada e a barra da missão embaixo.
   **Velocidade e GPS são grátis e não usam chave nenhuma** — vêm
   do Android (LocationManager).
5. Só depois do layout aprovado no celular, instale na central do
   Astra (1024x600) por pendrive ou `adb install -r car-launcher-v3.apk`,
   aperte Home e escolha o Car Launcher. Desinstalar volta à
   interface original.

### Mapa grátis (padrão) x Google Maps (opcional, com chave)

**Padrão, sem pagar nada:** Leaflet + tiles do **OpenStreetMap**,
com filtro escuro tipo GTA, seta do jogador, waypoint roxo e a
atribuição "© OpenStreetMap contributors" visível no mapa, como a
licença pede. Uso pessoal leve, sem baixar tiles em massa, dentro
da política de uso dos tiles do OSM
(<https://operations.osmfoundation.org/policies/tiles/>).

**Google Maps é opcional** e é a parte que **exige chave de API +
conta de faturamento** no Google Cloud — por isso ele **não** é o
padrão e nada no launcher depende dele: velocidade, GPS, HUD, dock
e missão funcionam sem chave. A chave não vem embutida no APK e
ninguém deve inventar uma: cada pessoa usa a sua, porque o uso
conta na conta de quem criou. Se mesmo assim você quiser o mapa
do Google:

1. Entre em <https://console.cloud.google.com/> com sua conta Google
   e crie um projeto (ex.: `car-launcher-astra`).
2. Ative a **Maps JavaScript API** nesse projeto
   (APIs e serviços → Biblioteca → Maps JavaScript API → Ativar).
3. Em **APIs e serviços → Credenciais → Criar credenciais → Chave
   de API**, crie a chave e copie.
4. **Restrinja a chave** (recomendado): limite às APIs
   (só Maps JavaScript API) e, se der, ao uso no seu aparelho/app.
   Não compartilhe a chave publicamente.
5. Cole a chave no launcher em **Configurar → Chave Google Maps →
   Salvar**. Ela fica salva só no aparelho (SharedPreferences) e o
   mapa troca para o Google. Apagar a chave e salvar volta ao
   OpenStreetMap grátis.
6. **Billing/cota, sem letra miúda:** o Google Maps Platform pede
   uma conta de faturamento ativa no projeto e cobra por uso acima
   da cota gratuita mensal que o Google oferece no momento. Para
   uso pessoal leve, normalmente fica dentro da cota, mas confira
   os preços/cota atuais no console antes de deixar rodando direto
   e coloque um alerta de orçamento. Se não quiser ativar billing,
   simplesmente não cole chave nenhuma: o mapa OpenStreetMap
   grátis continua sendo o padrão.

Limites honestos da v3:

- **Sem chave, o mapa funciona igual**, pelo OpenStreetMap grátis.
  Chave do Google é opcional e só troca a fonte do mapa.
- ~~O mapa precisa de internet.~~ **Superado na v4** pelo pacote
  offline de Cianorte (ver seção v4 acima).
- A posição do mapa é a do GPS do aparelho (LocationManager) e é
  usada só como centro/marcador do mapa no aparelho; os tiles são
  baixados do OpenStreetMap (ou do Google, se você colar a chave).
  Nada mais é enviado pelo launcher.
- Não foi testado em aparelho real aqui na VM; a validação visual
  é no seu celular primeiro, depois na central.
- Build pelo pipeline manual já conhecido nesta VM
  (aapt2 → kotlinc → d8 → zipalign → apksigner), porque o Gradle
  não tem rede aqui. Na sua máquina, `./gradlew assembleDebug`
  continua valendo.

## v2 — layout configuravel + temas (16/12/2026)

APK: `car-launcher-v2.apk` (versionCode 2 / versionName 0.2), ao lado
deste projeto. O APK da v1 (`car-launcher-mvp.apk`) foi mantido intacto.

Na tela inicial, toque em **⚙ CONFIGURAR** (botao grande no painel
esquerdo) para abrir as Configuracoes do Launcher:

- **Tema** (salvo e aplicado na hora ao voltar):
  - Escuro Esportivo (preto + vermelho)
  - Azul Noturno (azul escuro + ciano)
  - Claro Minimalista (claro + azul)
- **Mostrar na tela inicial**: ligar/desligar Relogio e data,
  ligar/desligar Velocimetro GPS
- **Tamanho dos icones / grade**: Normal (4 colunas) ou
  Grande (3 colunas, icones maiores)

Tudo fica salvo em SharedPreferences e a tela inicial relê no
`onResume`, sem precisar reiniciar o app. Fluxo combinado: testar
primeiro no celular (tela abre deitada/paisagem, esperado), iterar
o layout, e so depois instalar na central do Astra (1024x600).
Desinstalar volta a interface original da central.

## O que já vem no MVP

- Tela inicial em paisagem 1024×600, alvos grandes de toque
- Relógio grande + data em pt-BR, atualizando a cada segundo
- Velocímetro por GPS (`LocationManager`, sem Play Services):
  mostra `--` sem sinal ou sem permissão, em vez de inventar número
- Grade de atalhos: Maps, Spotify, YouTube, Chrome, WhatsApp e
  Configurações primeiro (só entram se existirem na central), depois
  todos os apps instalados em ordem alfabética
- Botão **TODOS OS APPS** para abrir o seletor completo do sistema
- Zero dependências AndroidX/Compose — só framework Android, leve
  para central com pouca RAM

## Limites conhecidos nestas centrais

- **Rádio FM, Música BT, Telefone BT, Entrada de vídeo/AV** são apps
  fechados do fabricante. Dá para abrir por atalho/seletor, controlar
  por dentro do seu launcher nem sempre dá (depende de broadcast/SDK
  que a central não expõe).
- **Câmera de ré** geralmente é do MCU/sistema e abre por cima do
  launcher — isso continua funcionando.
- Para descobrir o nome do pacote de um app fechado da sua central:
  `adb shell pm list packages` (com a central em modo depuração USB,
  se disponível) ou compare os apps da lista "TODOS OS APPS".

## APK ja compilado (16/12/2026, na maquina da Muse)

O APK debug ja foi compilado aqui e esta em
`car-launcher-v2.apk` (ao lado deste projeto) e em
`app/build/outputs/apk/debug/app-debug.apk` dentro do zip.
Voce **nao** precisa de Android Studio: se um dia quiser recompilar,
e VS Code + terminal, `./gradlew assembleDebug` com JDK 17 e
Android SDK 34 (o Gradle Wrapper 8.7 agora acompanha o projeto).

Nota tecnica honesta: nesta VM o Java nao tem rede direta
(permissao de TCP), entao o Gradle nao conseguiu baixar as
dependencias do AGP/Kotlin aqui. O APK foi gerado com o pipeline
equivalente das ferramentas do SDK (aapt2 -> kotlinc 2.0.20 -> d8
-> zipalign -> apksigner, assinatura debug v2/v3 verificada),
a partir do mesmo codigo-fonte. Na sua maquina o
`./gradlew assembleDebug` normal continua valendo.

## Testar primeiro no celular (fluxo combinado)

1. Instale o `car-launcher-v2.apk` no celular (permita instalar
   de fontes desconhecidas, se pedir).
2. **A tela e travada em paisagem** (`screenOrientation=landscape`),
   porque o alvo e a central 1024x600. No celular ele abre deitado
   mesmo com o aparelho em pe — isso e esperado, nao e bug.
   A grade de atalhos rola na vertical, entao funciona em outra
   resolucao, so fica mais apertada que na central.
3. Confira relogio, velocimetro (pede permissao de localizacao;
   sem sinal mostra `--`) e se os atalhos abrem os apps.
4. So depois do layout aprovado no celular, instale na central.

Nao precisa definir como launcher padrao no celular para testar:
e so abrir o app pelo icone. Se definir sem querer, volte em
Configuracoes > Apps > Apps padrao > App inicial.

## Instalar na central

Opção A — USB (mais simples):
1. Copie `app-debug.apk` para um pendrive.
2. Na central, permita instalar de fontes desconhecidas
   (Configurar > Segurança, se existir).
3. Abra o APK pelo explorador de arquivos da central e instale.

Opção B — ADB (se a central aceitar depuração):
```bash
adb install -r car-launcher-v2.apk
```

## Definir como tela inicial

1. Instale o APK.
2. Aperte o botão **Home** da central — o Android pergunta qual
   launcher usar. Escolha **Car Launcher** e, se perguntar,
   "Sempre" / "Definir como padrão".
3. Alternativa: Configurar > Apps > Apps padrão > App inicial
   (o nome do caminho varia nesta ROM).

## Voltar para a interface original

Desinstale o Car Launcher, ou em Configurar > Apps limpe o padrão
do Car Launcher. A interface de fábrica volta na hora.

## Próximos passos sugeridos

1. Rodar na central e anotar quais atalhos abrem/não abrem
   (principalmente os apps fechados) — ajustar `pinnedPackages`
   no `MainActivity.kt` com os pacotes reais.
2. Trocar o visual: fundo, tamanho do relógio, cor de destaque.
3. Só depois: widget de música atual, atalho para a câmera de ré
   manual, tema claro/escuro automático.

## Estrutura

```
settings.gradle.kts / build.gradle.kts   (versões)
app/build.gradle.kts                     (compileSdk 34, minSdk 26)
app/src/main/AndroidManifest.xml         (HOME + LAUNCHER)
app/src/main/java/com/jeanvitor/carlauncher/MainActivity.kt / SettingsActivity.kt / LauncherPrefs.kt
app/src/main/res/layout/activity_main.xml (1024x600 paisagem)
```
