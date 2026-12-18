# Como publicar uma atualização do Car Launcher (GitHub Releases)

Repositório: **https://github.com/JeanVCN/gta-launcher**
(sem hífen no final — conferido em 18/12/2026: o nome antigo
`gta-launcher-` só redireciona. É `JeanVCN/gta-launcher` que o
app procura na constante `REPO` em `Updater.kt`. Se um dia
renomear o repo, tem que mudar essa constante e gerar APK novo.)

O atualizador dentro do app lê a **release mais recente** desse
repositório. Para ele funcionar, três coisas precisam ser verdade:

1. O repositório está **público** (privado = o app recebe 404,
   porque não vai nenhum token/senha dentro do APK).
2. Existe uma **Release publicada** (não rascunho/draft).
3. A Release tem o arquivo **.apk anexado** como asset.

## Publicar a v10 (release atual)

1. Instale a v10 no celular do jeito de sempre (baixando pelo app
   Muse) e teste: blips de comércio, missão e menu START.
2. No GitHub, abra o repositório `JeanVCN/gta-launcher` →
   **Releases** (lado direito) → **Create a new release**
   (ou **Draft a new release**).
3. Em **Choose a tag**, digite `v10` e clique em
   **Create new tag: v10 on publish**.
   - A tag é como o app sabe a versão: `v8`, `v9`, `v10`…
     (também aceita `0.8`, `0.9` — o importante é crescer).
4. **Release title:** `Car Launcher v10`
5. **Describe this release:** cole o texto pronto do arquivo
   `release-notes-v10.txt` (nesta mesma pasta).
6. Em **Attach binaries**, arraste o arquivo
   `car-launcher-v10.apk` (fica ao lado desta pasta do projeto) e
   espere o upload terminar.
7. Clique em **Publish release**.
8. Confira no celular: ⚙ Configurar → **Atualizar o launcher**.
   Como você já está na v10, ele deve dizer que está atualizado
   (última release: v10). Isso prova que o caminho funciona.
   (Se a v8 nunca foi publicada, tudo bem: publique direto a v9;
   quem estiver na v8 atualiza pulando para a v9.)

## Nas próximas versões (v10, v11…)

1. A Muse compila o APK novo e te entrega (ou, com o código no
   repo, você mesmo compila).
2. Você cria uma Release nova com tag maior (`v10`), cola as
   notas da versão e anexa o `car-launcher-v10.apk`.
3. No celular e na central do Astra: o app checa sozinho ao
   abrir (no máximo 1×/dia) ou você toca em
   ⚙ Configurar → **Atualizar o launcher** → **Baixar e instalar**
   → o Android abre o instalador → você toca em **Instalar**.
   Pronto, sem baixar pacote na mão.

## Avisos honestos

- Na primeira atualização pelo app, o Android pode pedir para
  permitir que o Car Launcher instale apps ("Permitir desta
  fonte"). O app te leva direto para essa tela; é uma vez só.
- O toque final em **Instalar** é sempre seu: atualização 100%
  silenciosa só a Play Store (ou aparelho rooteado) faz.
- A assinatura do APK precisa continuar a mesma (debug keystore
  atual). Se um dia trocar a chave de assinatura, o Android não
  instala por cima e teria que desinstalar antes.
- Sem internet, sem release ou repo privado: o app mostra uma
  mensagem clara e segue funcionando normal, offline.
