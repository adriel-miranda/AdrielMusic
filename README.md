<h1 align="center">AdrielMusic</h1>
<p align="center"><b>Suas músicas, sempre com você!</b><br>
Reprodutor de músicas para Android que toca os arquivos do celular, sem internet.</p>

<p align="center">
<a href="https://github.com/adriel-miranda/AdrielMusic/raw/downloads/AdrielMusic-Windows-1.5.0.exe"><img src="docs/baixar-windows.svg" width="300" alt="Baixar para Windows"></a>
<br><sub>Windows 10 ou 11, 98 MB. Precisa do AdrielMusic no celular, no mesmo Wi-Fi. <a href="#ouvir-no-computador">Como conectar</a></sub>
</p>

<p align="center">
<img src="docs/inicio.png" width="31%" alt="Tela inicial"> <img src="docs/player.png" width="31%" alt="Player com a letra e as cores da capa"> <img src="docs/metas.png" width="31%" alt="Metas e conquistas">
<br><img src="docs/karaoke.png" width="95%" alt="Karaokê em tela cheia">
<br><sub>Músicas, artistas, capas e letra das imagens são fictícios.</sub>
</p>

> **In English:** AdrielMusic is an offline-first Android music player written in Kotlin with Jetpack Compose, Media3 and Room. It features synced lyrics with on-device translation, karaoke mode with on-device vocal removal, a dedicated TV layout, crossfade, loudness normalization, a 5-band equalizer, listening stats, automatic genres and languages, artist biographies, an optional floating mini player, backups and a home screen widget. A Windows companion (Electron) plays the phone's library over the local network. The interface is in Brazilian Portuguese.

## O que ele faz

- **Biblioteca**: músicas, artistas, álbuns, playlists, favoritas, repetidas e pesquisa. Gravações de voz ficam de fora.
- **Letra acompanhando a música**, com tradução feita no aparelho e **karaokê** em tela cheia.
- **Letras sem tempo** também acompanham: o celular ouve a música e encontra cada verso, sem enviar nada.
- **Karaokê sem a voz do cantor**: na hora ou com uma rede neural que roda no próprio aparelho.
- **Som**: equalizador, transição suave, volume equilibrado, velocidade e timer para dormir.
- **Tela própria para televisão**, com capa, letra e próximas músicas.
- **Ouvir no computador**: um programa para Windows toca as músicas do celular pelo Wi-Fi de casa.
- **Músicas no Google Drive**, com versões menores no celular para tocar sem internet e a opção de cuidar de tudo sozinho.
- **Modo treino**: escolhe as músicas pelo ritmo e pela duração.
- **Tocar sem parar**: quando a fila acaba, entram músicas parecidas da biblioteca.
- **Gêneros e idiomas** descobertos sozinhos, com mais de 40 variações de rock, o rap de anime e o palpite de uma IA que ouve a música no aparelho.
- **Biografia e foto do artista**, créditos e atalho para o clipe no próprio player.
- **Mini player sobre outros apps**, opcional.
- **Estatísticas** da semana, do mês e do ano, com retrospectiva anual.
- **50 conquistas** e um personagem que evolui com elas, calculados no aparelho.
- **Editar informações, cortar músicas e criar toques**, sem alterar o arquivo original.
- **Cópia de segurança** em um arquivo, que se junta ao que já existe ao restaurar.
- **Cartões** da música, da letra e das mais ouvidas para compartilhar, e **widget**.
- **Músicas gratuitas** do Jamendo (pelo Openverse) e do Internet Archive.

## Ouvir no computador

As músicas continuam no celular; o computador as toca pelo Wi-Fi, sem passar pela internet.

1. No Windows, [baixe o instalador](https://github.com/adriel-miranda/AdrielMusic/raw/downloads/AdrielMusic-Windows-1.5.0.exe) e abra. Quem preferir pode gerar o seu (veja **Programa para Windows**). Ele não tem assinatura digital paga, então o Windows pode mostrar "O Windows protegeu o computador": clique em **Mais informações > Executar assim mesmo**.
2. No celular, abra **Configurações > Ouvir no computador** e ligue a função.
3. Com os dois no mesmo Wi-Fi, o programa encontra o celular sozinho. Digite nele o código de seis números que aparece no celular. É só na primeira vez.

O programa tem biblioteca, playlists, favoritas, pesquisa, fila, letra com tradução, karaokê, equalizador, transição suave, estatísticas, retrospectiva, gêneros, metas e o personagem das conquistas. O que se ouve, favorita, classifica por gênero ou põe em playlists no computador é guardado no celular. Os gêneros aparecem quando o celular tem a versão 2.9.0 ou mais nova. Baixar, importar, editar e cortar músicas continua sendo no celular.

O equalizador do computador também tem o **Automático**, com as mesmas regras do celular (`windows/ui/genres.js`), e os idiomas que a IA do celular descobre aparecem lá sozinhos. Em **Compartilhar**, no menu de cada música e no player, o programa cria o cartão da música no formato dos Stories: a capa em movimento ou um vídeo da pessoa viram MP4 (com o [Mediabunny](https://github.com/Vanilagy/mediabunny), licença MPL 2.0), e os outros fundos, imagem, para salvar ou copiar. A foto do artista e os cartões da letra e das mais ouvidas ficam só no celular.

Com o app 2.22.0 ou mais novo no celular, o computador mostra também os mixes de **Feitas para você**, as **Parecidas com esta**, a pesquisa por um trecho da letra e, em **Biblioteca > Países**, o mapa-múndi dos artistas: a roda do mouse ou dois cliques aproximam, arrastar move. A página do artista ganha foto, biografia, país e integrantes. Quem calcula e pesquisa é o celular; o computador só mostra. As músicas que estão no Google Drive tocam também: o celular baixa e repassa. Com o app 2.25.0 ou mais novo, entram também o **Modo treino**, no Início, e o **Tocar sem parar**, nas Configurações: o celular escolhe as músicas com as mesmas regras de lá. Com o Google Drive ligado no celular, **Manter offline no celular** aparece no menu das músicas, das playlists e nas favoritas. As bandeiras são do [country-flag-icons](https://gitlab.com/catamphetamine/country-flag-icons), licença MIT.

- **No celular** (`pc/`): um servidor HTTP próprio, desligado por padrão, que só atende endereços da rede local. O código vale enquanto a tela está aberta e é bloqueado depois de cinco erros. Cada computador recebe uma chave, e o celular guarda só o SHA-256 dela. A conversa entre os dois não é criptografada: em Wi-Fi público, deixe a função desligada.
- **No computador** (`windows/`): só ficam os ajustes, a lista de músicas, as capas e a chave, cifrada pelo Windows. As músicas não são copiadas, então o celular precisa estar ligado e na mesma rede.
- Se o programa não achar o celular, confira se a rede não é a de visitantes, que costuma isolar os aparelhos, ou digite o endereço que aparece no celular.

## Tecnologias

Kotlin, Jetpack Compose, Media3 (ExoPlayer, sessão de mídia e Transformer), Room, Coroutines, Coil, Google ML Kit e ONNX Runtime. Android 8.0 (API 26) ou mais novo.

Programa para Windows: Electron e Preact. Windows 10 ou 11 de 64 bits.

## Como rodar

1. Abra a pasta em uma versão recente do Android Studio (Narwhal 3 / 2025.1.3 ou mais nova) e aguarde o Gradle baixar as dependências.
2. Escolha um celular ou emulador e clique em **Run**.

Pelo terminal (no Windows, `gradlew.bat`), com o Android SDK instalado:

```
./gradlew :app:assembleDebug                          # APK de teste
./gradlew :app:testDebugUnitTest :app:lintRelease     # testes e análise
```

### Programa para Windows

Com o Node.js 22 ou mais novo, na pasta `windows`:

```
npm install
npm start            # abre o programa
npm test             # testes
npm run installer    # cria dist/AdrielMusic-Windows-<versão>.exe
```

`test/app.test.mjs` abre o programa com um celular simulado e mede o som na saída. Precisa do Playwright; sem ele, só os outros testes rodam.

### Assinar uma versão

O projeto não traz chave: sem uma, a versão final usa a chave de teste do Android. Para usar a sua, crie `keystore.properties` na raiz, que o Git ignora:

```
storeFile=minha-chave.jks
storePassword=...
keyAlias=...
keyPassword=...
```

O Android só atualiza um app instalado se a nova versão tiver a mesma chave. Nunca publique esses arquivos.

## Como funciona

### Músicas da internet

**Músicas gratuitas** busca no Openverse e no Internet Archive; confira a licença de cada faixa antes de reutilizá-la. **Pesquisar na web** abre um navegador interno, que pede confirmação e só aceita áudio por https. Baixe apenas o que você tem direito de guardar. As músicas baixadas ficam na área privada do app e somem se ele for desinstalado; inclua-as na cópia de segurança.

### Importar uma lista como playlist

Em **Playlists**, o botão **Importar lista** lê uma página HTML ou planilha CSV com as colunas Música e Artista (Duração ajuda), ou um texto com `Artista - Música` por linha. O app cria a playlist com as músicas que já estão no celular, na ordem da lista, e mostra as que faltam. Elas entram sozinhas quando os arquivos chegarem ao aparelho. Nada é baixado.

### Link do Spotify

Cole o link de uma playlist, álbum ou música (ou use Compartilhar no Spotify). O app lê nomes, capa e a prévia oficial de 30 segundos na página pública e monta a playlist com o que já está no celular. **Nenhuma música é baixada.** A página pública mostra até 100 músicas por playlist; para listas maiores, exporte um CSV e use Importar lista.

### O player

A tela rola: capa, verso, título, controles e, abaixo, a prévia da letra, o artista com a biografia, os créditos e mais músicas parecidas da biblioteca (`ui/screens/PlayerScreen.kt`, `PlayerCards.kt`). Ao passar dos controles, uma barra com pausar e favoritar fica no alto.

**Ver clipe no YouTube**, embaixo do nome da música, só aparece com internet. Abre no YouTube a pesquisa pelo artista e título; o app não baixa nada de lá (`online/MusicVideo.kt`).

A biografia vem da Wikipédia, em português ou, se não houver, em inglês (`online/ArtistInfo.kt`), e fica guardada no celular. O app envia só o nome do artista, quando a página dele é aberta ou quando o player é rolado para baixo. Com vários artistas ("Aaron Smith, Krono, Luvli"), se não há artigo para o nome inteiro, vale o do artista principal: o que tem o artigo mais visitado no último mês, com os convidados e quem fez o remix por último. As músicas da biblioteca desempatam artistas de mesmo nome, sem serem enviadas. Artistas pouco conhecidos podem não ter uma.

Quem não está na Wikipédia é procurado em outros acervos (`online/ArtistElsewhere.kt`): primeiro uma biografia escrita, no TheAudioDB; se não houver, um resumo com dados da Deezer e do MusicBrainz (origem, início, gêneros, fãs, músicas mais ouvidas e álbuns), que a tela identifica como resumo. Entre artistas de mesmo nome, o app compara os endereços e as músicas e, na dúvida, não mostra nada. O TheAudioDB é consultado com a chave pública de testes dele.

A foto do alto da página do artista e do cartão **Sobre o artista** é da mesma pessoa ou banda da biografia (`online/ArtistPhoto.kt`): a do artigo da Wikipédia, com o nome do autor, ou, se não houver, a da Deezer. Ela também recebe só o nome do artista, e as músicas da biblioteca são comparadas no celular para separar artistas de mesmo nome. A foto fica guardada; a capa do álbum só aparece no lugar dela quando falta internet.

### Mini player sobre outros apps

Em **Configurações > Mini player sobre outros apps** (`floating/`). Com a música tocando e o app fora da tela, uma cápsula fica no meio da barra de status, em volta da câmera quando ela é central. O Android não entrega a outro app os toques feitos sobre essa barra; por isso, uma faixa de 152 por 36 dp logo abaixo da cápsula, marcada por um tracinho, recebe o toque, mesmo torto ou demorado. Em telas com recorte largo, a cápsula inteira fica abaixo da barra. O toque abre o cartão com o tempo e os controles; arrastar dali para cima, com um gesto claro, tira a cápsula até o app ser aberto de novo. Some um minuto depois de pausar, com o celular deitado e em tela cheia. Precisa da autorização "Sobrepor a outros apps", que só pode ser dada nas configurações do Android. No Android 15 ou mais novo, um app instalado por APK pode ter de ser liberado antes em **Informações do app > ⋮ > Permitir configurações restritas**.

Os controles que a cápsula abre mostram o verso que está sendo cantado e, com a tradução ligada na tela da letra, o português dele (`floating/CapsuleLyrics.kt`). Com letra, eles ficam abertos até um toque fora. Desliga em **Configurações > Letra na cápsula**.

### Letras

O player mostra o verso atual e o próximo, e um cartão embaixo com os versos em volta; um toque abre a letra inteira, que rola sozinha e tem botões discretos de anterior, pausar e próxima. Tocar em um verso leva a música até ele, e **Adiantar/Atrasar letra** corrige a sincronia daquela música. As letras vêm do LRCLIB, pelo título e artista, e ficam guardadas para uso sem internet. Se o acervo só tem a letra sem os tempos, o próprio celular ouve a música e encontra cada verso (veja **Letra sem tempo**). A busca automática pode ser desligada em Configurações.

O botão de traduzir, na tela da letra, mostra o português embaixo de cada verso. Músicas que misturam idiomas são traduzidas verso a verso, cada um do seu (`online/VerseLanguages.kt`). A tradução é feita no aparelho pelo Google ML Kit; o tradutor de cada idioma (cerca de 30 MB) é baixado uma vez, só depois de o usuário aceitar. O ML Kit envia ao Google dados técnicos de uso, sem a letra.

### Karaokê sem a voz

No karaokê, o botão da voz oferece **Com a voz**, **Voz baixinha** (serve de guia) e **Sem a voz**. A escolha fica guardada e só vale dentro do karaokê. Há dois jeitos de tirar a voz, os dois no próprio aparelho e sem mexer no arquivo original:

- **Na hora** (`playback/VoiceReducer.kt`): apaga o que toca igual nos dois lados do estéreo, onde a voz quase sempre está, e preserva os graves. Funciona em qualquer música estéreo, sem espera. Em gravação mono não há o que separar, e o app avisa.
- **Preparar karaokê** (`playback/VoiceSeparator.kt`, `playback/Karaoke.kt`): a rede neural Spleeter, da Deezer, separa a voz dos instrumentos e grava as duas versões (sem voz e com ela baixinha), cerca de 2,4 MB por minuto de música. O app precisa ficar aberto até terminar. Fica no menu da música e no karaokê; as Configurações mostram o espaço usado e apagam tudo.

Em 16 trechos do conjunto MUSDB18, a sobra de voz caiu 14 dB (mediana) no modo na hora e 16,5 dB no preparado, que também preserva bem mais os instrumentos (SDR de 5,7 e 10,8 dB). Algumas gravações deixam mais voz que outras. Testado no emulador, ainda não em um celular real.

`assets/karaoke.onnx` junta as redes de voz e de acompanhamento do modelo `spleeter:2stems` com pesos em 8 bits: recebe a magnitude de 512 quadros de 1024 frequências por canal e devolve a parte que é instrumento.

### Som

- **Equalizador**: cinco faixas e oito estilos prontos, aplicados no próprio app (`playback/Equalizer.kt`). No **Automático**, que já vem ligado e pode ser desligado em **Configurações > Equalizador conforme a música**, ele segue o gênero de cada música: rock, metal e variações usam **Rock**; pop e K-pop, **Pop**; eletrônica, phonk e lo-fi, **Eletrônica**; folk, bossa nova e versões acústicas, **Acústico**. Os outros gêneros e as músicas sem gênero ficam com o som normal. Quem já tinha um ajuste próprio continua com ele.
- **Transição suave**: um segundo tocador assume o final da música enquanto a próxima começa (`playback/Mixer.kt`). Fica desligada ao repetir uma só música.
- **Volume equilibrado**: mede cada música uma vez pela norma ITU-R BS.1770 e abaixa as mais altas até −16 LUFS (`playback/Loudness.kt`). Nunca aumenta, para não distorcer.
- **Timer para dormir**: no menu do player, por tempo ou no fim da música.

### Cores da capa

O player, a letra e a fila usam até três cores principais da capa (`ui/CoverColors.kt`). Sem capa, ficam as cores do app. O resto do app segue a cor escolhida em Configurações.

### Compartilhar

O player, as mais ouvidas do mês e a retrospectiva geram um cartão no formato dos Stories (`share/`). O fundo pode ser a foto do artista ou a capa em movimento, uma cor lisa ou um degradê com a cor da capa, um cartão de papel inclinado, uma foto ou um vídeo da própria pessoa, ou os três fundos antigos.

Quando o fundo se mexe, o cartão vira um vídeo MP4 de 8 segundos que recomeça sem emenda, montado no próprio celular com o Media3 Transformer (`ShareVideo.kt`). Um vídeo da galeria entra com até 15 segundos. Os vídeos não têm som: nos Stories, a figurinha de música do Instagram já é licenciada. A foto do artista é a mesma da página dele, com o nome do autor quando a licença pede. O app não usa trechos de vídeos do YouTube, porque eles são protegidos por direitos autorais em qualquer duração.

O app entrega a imagem ou o vídeo ao Instagram, ao WhatsApp ou a outro app; quem publica é o usuário. O acesso direto aos Stories depende de o Instagram oferecer essa tela.

### Widget, repetidas e retiradas

O widget da tela inicial tem capa, título e controles. **Configurações > Músicas repetidas** agrupa cópias pelo título, artista e duração e já marca a que mostra a foto e a biografia do artista (`suggestedCopy`); a pessoa pode escolher outra antes de remover, uma música por vez ou em **Remover todas as repetidas**; a cópia mantida herda playlists, favorito e audições.

O que sai da biblioteca não volta nas buscas, nem com o arquivo renomeado ou em outra cópia da mesma gravação que continua no app (`MusicRepository.kt`, `isRemovedCopy`). A lista fica em **Configurações > Músicas retiradas**, onde dá para trazer uma ou todas de volta. **Esvaziar biblioteca** não conta como retirar: uma busca feita pela pessoa traz tudo de novo.

### Mixes e pesquisa pela letra

O Início traz **Feitas para você** (`data/Mixes.kt`): mais ouvidas do mês, parecidas com a que você mais tocou, um mix para cada gênero e idioma com músicas suficientes e as esquecidas há meses. São montados no celular, sem internet, e mudam uma vez por dia; o menu do mix o guarda como playlist. No menu de cada música, **Parecidas com esta** faz uma lista a partir dela.

**Tocar sem parar** (Configurações > Reprodução) põe músicas parecidas da biblioteca quando a última da fila começa. Não age com a repetição ligada nem com o timer até o fim da música.

A pesquisa também procura nas letras guardadas (`data/LyricsIndex.kt`): primeiro o trecho exato, depois versos próximos com a maioria das palavras, para quem lembra só de um pedaço.

### Modo treino

O celular ouve três trechos de cada música uma única vez (`playback/SongRhythm.kt`) e mede as batidas por minuto e a agitação. Nada é enviado, e a medição pausa na economia de bateria. Em **Início > Modo treino**, a pessoa escolhe o ritmo (leve, médio, forte ou crescente) e a duração; quem decide a ordem é a agitação, comparada com o resto da biblioteca. As batidas aparecem como referência: em algumas músicas o número pode sair pela metade, em dobro ou errado, e naquelas sem batida clara ele não aparece.

### Arrumar nomes e capas

**Configurações > Arrumar nomes e capas** confere as músicas com nome de vídeo ("Lia - Farol (Clipe Oficial)"), sem artista ou sem capa (`data/TidyNames.kt`). O título e o artista são enviados à Deezer, e a resposta só vale se a duração também bater. A pessoa desmarca o que não quiser e aceita o resto de uma vez. O arquivo da música não muda. Sem internet, o app só tira os enfeites do nome.

### Android Auto

O app aparece na tela do carro com quatro abas (Para você, Playlists, Artistas e Músicas) e atende a pedidos como "toque Numb no AdrielMusic" (`playback/CarLibrary.kt`, `data/SpokenRequest.kt`). Como ele não vem da Play Store, é preciso liberar uma vez: nas configurações do Android Auto, toque várias vezes em **Versão** para abrir o modo de desenvolvedor e, no menu dele, marque **Fontes desconhecidas**. Só o próprio app, o Android, o Android Auto, o assistente, o relógio e o Bluetooth podem ver a lista.

### Músicas no Google Drive

Em **Configurações > Músicas no Google Drive** (`drive/`), as músicas vão para uma pasta do Drive da pessoa, só no Wi-Fi. **Liberar espaço no celular** confere no Drive que cada uma está lá e só então tira do celular, com a confirmação do Android. Ao tocar, o app baixa a música inteira, adianta a próxima e guarda as últimas até o limite escolhido. **Trazer todas de volta** desfaz tudo. Com a cópia de segurança, elas se completam: em um celular novo, restaurar a cópia e entrar na mesma conta do Drive traz playlists, favoritos e músicas, uma de cada.

Para ouvir sem internet há dois caminhos. **Versões menores para ouvir offline** guarda no celular uma cópia AAC de 96 kbps de cada música que está no Drive (`playback/SongShrinker.kt`), cerca de 2,5 MB cada. Ao tocar, a original do Drive tem preferência; a menor entra sem internet, nos dados móveis quando a pessoa não os liberou ou quando a original demora mais de 8 segundos (`playback/DriveSource.kt`). Com ela ligada, **Liberar espaço** só tira do celular as que já têm a cópia, e **Trazer todas de volta** sempre baixa as originais. **Manter offline**, no menu de cada música, das playlists e das favoritas, baixa o arquivo original e o guarda fora do limite de espaço, mesmo que ele já tenha sido apagado do celular. A música marcada sozinha baixa na hora, também nos dados móveis se você os liberou para o Drive; playlists e favoritas baixam no Wi-Fi, e o que entra nelas depois vem junto.

**Cuidar das músicas sozinho** junta tudo: a música nova do celular entra na biblioteca, vai para o Drive, ganha a versão menor e só então a original sai. Para apagar das pastas do celular sem perguntar, o Android pede a permissão especial **Gerenciar mídia** (Android 12 ou mais novo), que a pessoa liga se quiser; isso só acontece com o app aberto.

Com o app fechado, o envio, os downloads marcados e as versões menores continuam enquanto o celular carrega no Wi-Fi (`drive/DriveJob.kt`). O Android decide a hora e a duração de cada rodada; depois de reiniciar o celular, volta quando o app é aberto.

A permissão pedida é `drive.file`: o app só enxerga os arquivos que ele mesmo mandou. Por isso, músicas postas na pasta por outro meio não aparecem. Cada arquivo enviado é conferido pela soma MD5.

O Google só atende apps registrados, e isso é feito uma vez por quem assina o APK:

1. crie um projeto no [Google Cloud](https://console.cloud.google.com/projectcreate) e ative nele a [Google Drive API](https://console.cloud.google.com/apis/library/drive.googleapis.com);
2. na [Google Auth Platform](https://console.cloud.google.com/auth/audience), escolha o público **Externo** e toque em **Publicar app**;
3. em [Clientes](https://console.cloud.google.com/auth/clients), crie um do tipo **Android** com o pacote `com.adrielmusic.app` e o SHA-1 da assinatura. A tela do app mostra os dois, com botão de copiar.

Nenhuma chave fica no código. Para prender o Drive a uma só conta, acrescente `driveAccount=alguem@gmail.com` ao `keystore.properties`, que não vai para o repositório: o app abre o Google nela e recusa outra.

### Cópia de segurança

**Configurações > Cópia de segurança** grava um ZIP com um índice em JSON (`adrielmusic.json`), as capas e, se o usuário quiser, as músicas que só existem dentro do app (`data/Backup.kt`). As demais músicas entram só como referência (nome e tamanho do arquivo) e são religadas quando a busca no celular as encontra. Restaurar junta: nada do que está no app é apagado.

A **cópia automática** grava uma por semana em uma pasta escolhida pela pessoa e mantém as quatro mais recentes (`data/AutoBackup.kt`). Ela não leva as músicas que só existem dentro do app.

### Televisão

Menu da música ou Configurações > Ver na televisão. O botão abre a lista de telas do próprio celular (Smart View, Transmitir, Espelhar tela). Com a conexão feita, `tv/TvOutput.kt` desenha na televisão uma tela própria (`tv/TvScreen.kt`): capa, letra com tradução e próximas músicas. O som vai junto pela transmissão do Android. Depende de o celular oferecer a televisão aos apps como segunda tela; quando não oferece, a televisão mostra a cópia do celular. Testado com uma segunda tela simulada, ainda não em uma televisão real. A tela do celular precisa ficar acesa. Para testar no emulador: `adb shell settings put global overlay_display_devices 1920x1080/320`.

### Editar e cortar

As informações editadas e o corte ficam no banco do app; o arquivo da música não muda. O corte usa o recorte do Media3. O toque de celular é um arquivo novo em AAC, gravado na pasta de toques (Android 10 ou mais novo).

### Metas e conquistas

São 50 conquistas, calculadas do histórico de audições (`data/Goals.kt`); só a meta do mês é guardada.

O personagem evolui com elas em 11 estágios, da **Semente Sonora** à **Divindade da Música**, que pede as 50. Ele balança, pisca e tem brilhos que pulsam; **Configurações > Efeitos visuais** desliga o movimento. Os desenhos são originais e vetoriais: `python3 tools/personagem.py` gera `app/src/main/assets/personagem.json`, usado pelo celular (`ui/Avatar.kt`) e pelo Windows.

### Gêneros

Cada música que entra na biblioteca recebe um gênero (`data/GenreFinder.kt`), nesta ordem:

1. o que está gravado no arquivo;
2. o que as outras músicas do mesmo artista têm, com preferência para o que a pessoa escolheu;
3. o do artista no MusicBrainz ou, em "Gotye, Kimbra", o do primeiro. Se o acervo está ocupado, o app insiste com pausas enquanto está aberto e mostra em **Sem gênero** quantas músicas faltam. Só o nome do artista é enviado, e dá para desligar em **Configurações > Descobrir o gênero pela internet**;
4. o do álbum da música na Deezer, para quem o MusicBrainz não conhece (`online/DeezerGenres.kt`). Onde ela só diz "música brasileira" ou outra região, vale o que a maioria dos artistas parecidos canta. São enviados o título e o artista;
5. o palpite de uma IA que ouve quatro trechos da música no próprio celular, sem internet (`playback/SongGenre.kt`). Aparece como "palpite da IA" no menu da música, e o gênero do artista toma o lugar dele se for achado depois. Desliga em **Configurações > Descobrir o gênero ouvindo a música**.

O gênero do arquivo às vezes erra. Por isso, ele é comparado com as marcas do artista no MusicBrainz, e só dá lugar a elas quando são claras (`betterGenre`): "Alternative" em uma banda de nu metal vira nu metal, mas o reggae de quem também canta reggae fica. Linkin Park, Slipknot, Korn, Limp Bizkit e Papa Roach são nu metal mesmo sem internet.

**Rap de anime** é uma variação do rap (`data/AnimeRap.kt`). O app põe nela a música que tem sinal de rap e fala de um anime no título ou no álbum; raps de jogos, de heróis e aberturas de anime ficam de fora.

O rock é separado em mais de 40 variações, como nu metal, metalcore, grunge e pop punk (`ROCK_STYLES`), pelo arquivo e pelo MusicBrainz. Pesquisar "rock" acha todas.

A IA é a rede Discogs-EffNet com a camada MTG-Jamendo, juntas em `assets/genero.onnx`. Em 232 músicas do MTG-Jamendo separadas só para a medição final, acertou 50% quando respondia sempre. Por isso só dá palpite em metal, punk, rap, jazz, reggae e clássica, e quando tem folga: nesses casos acertou 75% (44 de 59), em uma de cada quatro músicas. Ela não distingue as variações do rock (9% de acerto) nem foi medida com gêneros brasileiros.

O que a pessoa escolhe no menu da música, em **Gênero**, nunca é trocado pelo app, e vale na hora para as outras músicas do mesmo artista que ainda não têm gênero. Pesquisar o gênero mostra todas as músicas dele, e **Biblioteca > Gêneros** reúne cada um.

### Idiomas

**Biblioteca > Idiomas** separa as músicas pela língua em que são cantadas (`data/Languages.kt`, `LanguageFinder.kt`). O app procura a letra de cada música no LRCLIB, com o título e o artista, e o ML Kit reconhece a língua no próprio celular. Sem letra, vale a escrita do título (japonês, coreano, russo…) ou a língua das outras músicas do artista, com o aviso "(deduzido)". Sem essas pistas, valem gêneros cantados quase só em português, como sertanejo, pagode e piseiro. São quatro letras procuradas ao mesmo tempo. O que sobra fica em **Sem idioma** e pode ser escolhido à mão. Desliga em **Configurações > Descobrir o idioma pela letra**.

As que continuam sem idioma são **ouvidas por uma IA dentro do app** (`playback/SongLanguage.kt`), uma por vez, com o app aberto. Ela escuta dois trechos de 30 segundos com os instrumentos; se não bastar, separa a voz e ouve até oito. Três músicas do mesmo artista no mesmo idioma decidem as outras dele, e enquanto procura as letras ela já vai ouvindo. Usa a parte do [Whisper](https://github.com/openai/whisper) "base" (OpenAI, licença MIT) que reconhece 99 idiomas, enxuta para vir no app: nada é baixado nem enviado. Quando não há certeza, a música continua em **Sem idioma**; quando não há voz, vai para **Instrumental**. Em 103 músicas livres, em 10 idiomas, com a regra anterior, que ouvia sempre sem os instrumentos, 72 respostas bateram com o rótulo, 21 ficaram sem resposta e 10 divergiram: nove sem voz, apesar do título, e uma cantada em catalão que estava marcada como instrumental. Pausa na economia de bateria e desliga em **Configurações > Descobrir o idioma ouvindo a música**.

### Países

**Biblioteca > Países** mostra os artistas em um mapa-múndi (`ui/WorldMap.kt`, `ui/screens/WorldScreens.kt`). O número em cada país é o de artistas; o mapa aumenta com dois dedos, com o toque duplo ou com os botões, e uma ilha pequena aceita o toque ao lado dela. Tocar no país abre a lista de quem nasceu lá, com foto e biografia.

O país vem do [MusicBrainz](https://musicbrainz.org) (`online/OriginFinder.kt`): a cidade em que a pessoa nasceu, subindo até o país, ou aquela em que o grupo se formou. Se o nascimento não está lá, vale o país da carreira, e a tela diz isso. Quem não está no acervo é procurado na biografia, que diz "cantora brasileira". Em grupos e bandas, a lista e a página do artista mostram cada integrante com o país, o que toca e se ainda faz parte. Só os nomes são enviados. O lápis corrige ou escolhe o país à mão, e essa escolha não muda sozinha. Desliga em **Configurações > Descobrir o país dos artistas**. O acervo aceita um pedido por segundo; por isso, o país de todos vem primeiro, 25 artistas por pedido, e a cidade exata e os integrantes chegam depois. O que já foi achado fica guardado se o app fechar no meio.

Os contornos são do [Natural Earth](https://www.naturalearthdata.com), de domínio público, na projeção de Robinson. `tools/mapa.py` gera o arquivo `assets/mundo.bin`.

### Escolha da letra com tempo

O LRCLIB é aberto e tem versões com o tempo errado. `chooseTimed` compara as versões da mesma música, descarta as que contradizem a maioria e fica com a de duração mais próxima. Quando não há versão com tempo com o mesmo título, `pickRetitled` procura a mesma música com o título escrito de outro jeito e só aceita se a maior parte dos versos for igual. Ao mudar a regra, aumente `Lyrics.RULE`: as letras guardadas são conferidas de novo.

### Letra que o acervo não tem

O app coloca a letra sozinho em toda a biblioteca, sem ninguém pedir (`data/LyricsFinder.kt`), nesta ordem:

1. o LRCLIB, pelo título e artista do arquivo;
2. o LRCLIB de novo, pelo nome oficial da música, que a Deezer informa (`online/OfficialNames.kt`). Serve para nomes de vídeo: a gravação precisa durar o mesmo e ter o artista e uma palavra do título em comum;
3. a letra de outra gravação da mesma música, ao vivo ou de estúdio, sem os tempos dela;
4. **uma IA que ouve a música no próprio celular e escreve a letra**, já com os tempos (`playback/SongWriter.kt`). É o [Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3), da NVIDIA (CC BY 4.0), na versão do sherpa-onnx, para 25 idiomas europeus, entre eles português, inglês e espanhol. Não escreve em japonês, coreano nem chinês. São 488 MB baixados uma vez, só no Wi-Fi e com espaço sobrando, e depois 671 MB no aparelho, que precisa ter 4 GB de memória.

A letra da IA **tem erros** e o app avisa isso no fim dela. Em 10 músicas livres com a letra conhecida, errou de 20% a 69% das palavras, metade delas abaixo de 34%; em 12 músicas marcadas como instrumentais, escreveu em uma só, que na verdade é cantada em catalão, e com certeza baixa demais para ser aceita. Uma vez por semana o app procura de novo, e a letra de verdade entra no lugar. Os dois passos desligam em **Configurações > Colocar a letra sozinho** e **Escrever a letra com IA**. Tudo isso acontece com o app aberto ou tocando.

Quem preferir colocar a letra certa na hora tem **Procurar no Letras**, que abre o site dentro do app e traz a letra da página com um toque em **Usar esta letra** (`LyricsSiteScreen.kt`), **Procurar em outros sites** e **Colar letra**, com o texto conferido antes de salvar (`OwnLyrics.kt`, `OwnLyricsScreen.kt`). Depois, o app procura no acervo os tempos para a letra colada, sem mudar o texto dela; se não houver, o celular ouve a música e encontra o tempo de cada verso, como explicado abaixo. **Corrigir ou trocar a letra**, no fim de qualquer letra, muda palavras erradas; com o mesmo número de versos, os tempos continuam. A letra da pessoa fica na cópia de segurança e nenhuma busca entra no lugar dela.

A busca entende títulos de vídeo: em 美波「カワキヲアメク」MV, o que está entre 「」 ou aspas é tratado como o nome da música, e o resto também vale como artista, porque o nome dele pode estar em outra escrita.

A letra não é escrita por inteligência artificial: em 6 músicas livres medidas, os modelos que cabem em um celular erraram de 21% a 84% das palavras.

## Letra sem tempo

Muitas letras do acervo não dizem quando cada verso é cantado. Nelas, a tela da letra oferece baixar uma vez um modelo de fala (cerca de 103 MB, `online/SpeechPack.kt`), e depois tudo acontece no aparelho, sem internet (`playback/VerseTiming.kt`):

1. `VoiceEars.kt` separa a voz com a mesma rede do karaokê.
2. O modelo de fala dá a chance de cada pedaço de palavra a cada 80 milésimos de segundo.
3. `VerseAligner.kt` procura o caminho mais provável que passa por todos os versos, na ordem. Fala que não está na letra é ignorada.

O resultado fica guardado com a letra e vale também para o karaokê, a televisão e o computador. Se menos de 35% dos versos forem ouvidos com clareza, a letra continua parada. Medido em 10 músicas livres que já tinham os tempos marcados por pessoas: nas 9 aceitas, de 59% a 98% dos versos ficaram a menos de 1 segundo, descontada a diferença constante de cada música. Voz gritada, coro e muito efeito atrapalham.

Há um modelo para japonês, coreano, mandarim e cantonês (163 MB). Foi medido em 7 músicas livres em inglês, que ele também entende: em 6 delas, de 86% a 100% dos versos ficaram a menos de 1 segundo, descontada a diferença constante; na outra, 70%. Com a letra de outra música, nenhum verso soou claro, e por isso nele bastam 15%. O canto em japonês e em coreano não foi medido, por falta de gravações livres com a letra marcada. A pronúncia no alfabeto latino (romaji), quando vem junto, aparece com o verso dela.

Há também um modelo para o português e outro para inglês, espanhol, francês, alemão, italiano, russo, ucraniano, bielorrusso, polonês e croata.

Os modelos são da NVIDIA (FastConformer) e, no caso dos idiomas asiáticos, da Alibaba ([SenseVoice](https://github.com/FunAudioLLM/SenseVoice), com a licença de modelos do FunASR), convertidos pelo projeto [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) e baixados da página dele. O de português tem licença CC BY-NC 4.0: **só para uso sem fins comerciais**. Em um computador comum (x86), o ONNX Runtime 1.22 calcula errado com eles; em processadores de celular (ARM), a conta foi conferida.

### Estatísticas e retrospectiva

O app guarda no celular o que você ouve. Cada música conta depois de 30 segundos ouvidos (ou da metade, se tiver menos de 1 minuto). A aba **Estatísticas** mostra cada semana (de segunda a domingo), mês e ano: minutos, músicas, artistas e gêneros mais ouvidos, a comparação com o período anterior e os períodos passados. O mês também abre semana a semana. A retrospectiva do ano tem uma tela só dela, que fica no ano em Estatísticas e ganha destaque no início em dezembro e janeiro.

Os gêneros contam só as músicas que ainda estão na biblioteca. A contagem começa na versão 2.0.0 e pode ser zerada em **Configurações**.

## Organização

```
app/src/main/java/com/adrielmusic/app/
├── AdrielMusicApp.kt          cria o repositório e as preferências
├── MainActivity.kt            janela, tema e ligação com o player
├── data/
│   ├── Entities.kt            músicas, playlists, artistas e álbuns
│   ├── MusicDatabase.kt       banco local (Room)
│   ├── MusicRepository.kt     importação, leitura das informações e capas
│   ├── SongList.kt            leitura de listas e comparação com a biblioteca
│   ├── Listening.kt, Goals.kt histórico, estatísticas, metas e conquistas
│   ├── Genres.kt, GenreFinder.kt  gêneros das músicas
│   ├── Languages.kt, LanguageFinder.kt  idiomas das músicas
│   ├── Backup.kt              cópia de segurança
│   └── SettingsStore.kt       preferências e última fila
├── online/                    catálogos gratuitos, letras, tradução, gêneros, biografias e downloads
├── playback/
│   ├── PlaybackService.kt     ExoPlayer + MediaSessionService
│   ├── ListenTracker.kt       conta o tempo ouvido de cada música
│   ├── Queue.kt               ordem da fila, inclusive no modo aleatório
│   ├── PlayerConnection.kt    comandos da interface para o serviço
│   ├── Karaoke.kt             escolha da voz e karaokês preparados
│   ├── VoiceReducer.kt        redução da voz na hora
│   ├── VoiceSeparator.kt      separação com a rede neural
│   └── Mixer.kt, Equalizer.kt, Loudness.kt, SleepTimer.kt, Spectrum.kt
├── floating/                  mini player sobre os outros apps
├── tv/                        tela própria na televisão
├── pc/                        servidor para o computador ouvir as músicas
├── share/                     cartões para compartilhar
├── widget/                    widget da tela inicial
└── ui/
    ├── AppRoot.kt             abertura, navegação, menus e diálogos
    ├── MusicViewModel.kt      estado e ações das telas
    ├── Theme.kt, Components.kt, Sheets.kt
    └── screens/               início, biblioteca, artistas, álbuns, playlists,
                               favoritas, pesquisa, internet, estatísticas, retrospectiva, metas,
                               player, fila e configurações

windows/
├── main/                      janela, ligação com o celular e arquivos
├── ui/                        telas (Preact), som, fila, letra e cores
├── app/                       página, estilo, fontes, ícones e mapa
├── build/                     ícones e empacotamento
└── test/                      testes e celular simulado
```

## Permissões

| Permissão | Para quê |
| --- | --- |
| Música e áudio | Pedida só quando você toca em "Encontrar minhas músicas" ou "Buscar no celular"; depois, o app acha as músicas novas ao abrir |
| Serviço em primeiro plano, manter ativo | Continuar tocando com a tela apagada |
| Internet e estado da rede | Pesquisar, ouvir prévias, baixar músicas, buscar letras, gêneros, países, biografias e fotos de artistas, baixar o tradutor e, no Wi-Fi, a IA que escreve letras e, se você ligar, atender o computador |
| Sobrepor a outros apps | Só para o mini player sobre os outros apps, se você ligar e autorizar |
| Gerenciar mídia | Só com **Cuidar das músicas sozinho** ligado e se você autorizar: tirar das pastas do celular, sem perguntar a cada vez, as músicas que já estão no seu Drive |
| Dispositivos conectados em primeiro plano, Wi-Fi multicast | Só com **Ouvir no computador** ligado, para o computador ouvir com a tela do celular apagada |

## Privacidade

O histórico, as playlists e as músicas ficam no aparelho. A internet é usada para pesquisar e baixar músicas, ler links do Spotify, buscar letras no LRCLIB (pelo título e artista, também para descobrir o idioma de cada música), gêneros no MusicBrainz e biografias na Wikipédia (só pelo nome do artista) e baixar o tradutor. O programa para Windows conversa apenas com o celular, pela rede local. O Google ML Kit envia ao Google dados técnicos de uso, sem a letra.

## Sobre o projeto

Desenvolvido com ajuda de inteligência artificial: a ideia, a identidade visual e as decisões são do autor, com código escrito em conjunto com o Claude.

Projeto independente, sem vínculo com Spotify, Instagram, Google, LRCLIB, Openverse, Jamendo, Internet Archive, MusicBrainz, Wikipédia, YouTube, Universitat Pompeu Fabra ou Deezer.

## Licença

Código sob a [licença MIT](LICENSE). A fonte Montserrat segue a SIL Open Font License 1.1 (`MONTSERRAT-OFL.txt`). O Google ML Kit segue os termos do Google. O modelo de separação de voz vem do [Spleeter](https://github.com/deezer/spleeter), da Deezer, na conversão para ONNX do projeto [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). O código do Spleeter usa a licença MIT (`SPLEETER-LICENSE.txt`); a Deezer publica o modelo no mesmo repositório, sem indicar uma licença própria para ele. A licença MIT não cobre `app/src/main/assets/genero.onnx`: a IA de gêneros é a [Discogs-EffNet](https://essentia.upf.edu/models.html), do Music Technology Group (Universitat Pompeu Fabra), sob a CC BY-NC-SA 4.0, que não permite uso em app vendido ou com anúncios. O nome e o logotipo AdrielMusic identificam este app; se publicar uma versão modificada, use outros. O modelo `assets/idioma.onnx` é uma parte do Whisper, Copyright (c) 2022 OpenAI, também sob a licença MIT.
