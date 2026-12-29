<h1 align="center">AdrielMusic</h1>
<p align="center"><b>Suas músicas, sempre com você!</b><br>
Reprodutor de músicas para Android que toca os arquivos do celular, sem internet.</p>

<p align="center">
<img src="docs/inicio.png" width="31%" alt="Tela inicial"> <img src="docs/player.png" width="31%" alt="Player com a letra e as cores da capa"> <img src="docs/metas.png" width="31%" alt="Metas e conquistas">
<br><img src="docs/karaoke.png" width="95%" alt="Karaokê em tela cheia">
<br><sub>Músicas, artistas, capas e letra das imagens são fictícios.</sub>
</p>

> **In English:** AdrielMusic is an offline-first Android music player written in Kotlin with Jetpack Compose, Media3 and Room. It features synced lyrics with on-device translation, karaoke mode with on-device vocal removal, a dedicated TV layout, crossfade, loudness normalization, a 5-band equalizer, listening stats, backups and a home screen widget. The interface is in Brazilian Portuguese.

## O que ele faz

- **Biblioteca**: músicas, artistas, álbuns, playlists, favoritas, repetidas e pesquisa. Gravações de voz ficam de fora.
- **Letra acompanhando a música**, com tradução feita no aparelho e **karaokê** em tela cheia.
- **Karaokê sem a voz do cantor**: na hora ou com uma rede neural que roda no próprio aparelho.
- **Som**: equalizador, transição suave, volume equilibrado, velocidade e timer para dormir.
- **Tela própria para televisão**, com capa, letra e próximas músicas.
- **Mais ouvidas, retrospectiva, metas e conquistas**, calculadas no aparelho.
- **Editar informações, cortar músicas e criar toques**, sem alterar o arquivo original.
- **Cópia de segurança** em um arquivo, que se junta ao que já existe ao restaurar.
- **Cartões** da música, da letra e das mais ouvidas para compartilhar, e **widget**.
- **Músicas gratuitas** do Jamendo (pelo Openverse) e do Internet Archive.

## Tecnologias

Kotlin, Jetpack Compose, Media3 (ExoPlayer, sessão de mídia e Transformer), Room, Coroutines, Coil, Google ML Kit e ONNX Runtime. Android 8.0 (API 26) ou mais novo.

## Como rodar

1. Abra a pasta em uma versão recente do Android Studio (Narwhal 3 / 2025.1.3 ou mais nova) e aguarde o Gradle baixar as dependências.
2. Escolha um celular ou emulador e clique em **Run**.

Pelo terminal (no Windows, `gradlew.bat`), com o Android SDK instalado:

```
./gradlew :app:assembleDebug                          # APK de teste
./gradlew :app:testDebugUnitTest :app:lintRelease     # testes e análise
```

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

### Letras

O player mostra o verso atual e o próximo enquanto a música toca; um toque abre a letra inteira, que rola sozinha. Tocar em um verso leva a música até ele, e **Adiantar/Atrasar letra** corrige a sincronia daquela música. As letras vêm do LRCLIB, pelo título e artista, e ficam guardadas para uso sem internet. Músicas sem os tempos no acervo mostram a letra parada. A busca automática pode ser desligada em Configurações.

O botão de traduzir, na tela da letra, mostra o português embaixo de cada verso. A tradução é feita no aparelho pelo Google ML Kit; o tradutor de cada idioma (cerca de 30 MB) é baixado uma vez, só depois de o usuário aceitar. O ML Kit envia ao Google dados técnicos de uso, sem a letra.

### Karaokê sem a voz

No karaokê, o botão da voz oferece **Com a voz**, **Voz baixinha** (serve de guia) e **Sem a voz**. A escolha fica guardada e só vale dentro do karaokê. Há dois jeitos de tirar a voz, os dois no próprio aparelho e sem mexer no arquivo original:

- **Na hora** (`playback/VoiceReducer.kt`): apaga o que toca igual nos dois lados do estéreo, onde a voz quase sempre está, e preserva os graves. Funciona em qualquer música estéreo, sem espera. Em gravação mono não há o que separar, e o app avisa.
- **Preparar karaokê** (`playback/VoiceSeparator.kt`, `playback/Karaoke.kt`): a rede neural Spleeter, da Deezer, separa a voz dos instrumentos e grava as duas versões (sem voz e com ela baixinha), cerca de 2,4 MB por minuto de música. O app precisa ficar aberto até terminar. Fica no menu da música e no karaokê; as Configurações mostram o espaço usado e apagam tudo.

Em 16 trechos do conjunto MUSDB18, a sobra de voz caiu 14 dB (mediana) no modo na hora e 16,5 dB no preparado, que também preserva bem mais os instrumentos (SDR de 5,7 e 10,8 dB). Algumas gravações deixam mais voz que outras. Testado no emulador, ainda não em um celular real.

`assets/karaoke.onnx` junta as redes de voz e de acompanhamento do modelo `spleeter:2stems` com pesos em 8 bits: recebe a magnitude de 512 quadros de 1024 frequências por canal e devolve a parte que é instrumento.

### Som

- **Equalizador**: cinco faixas e oito estilos prontos, aplicados no próprio app (`playback/Equalizer.kt`).
- **Transição suave**: um segundo tocador assume o final da música enquanto a próxima começa (`playback/Mixer.kt`). Fica desligada ao repetir uma só música.
- **Volume equilibrado**: mede cada música uma vez pela norma ITU-R BS.1770 e abaixa as mais altas até −16 LUFS (`playback/Loudness.kt`). Nunca aumenta, para não distorcer.
- **Timer para dormir**: no menu do player, por tempo ou no fim da música.

### Cores da capa

O player, a letra e a fila usam até três cores principais da capa (`ui/CoverColors.kt`). Sem capa, ficam as cores do app. O resto do app segue a cor escolhida em Configurações.

### Compartilhar

O player, as mais ouvidas do mês e a retrospectiva geram um cartão no formato dos Stories (`share/`). O app entrega a imagem ao Instagram, ao WhatsApp ou a outro app; quem publica é o usuário. O acesso direto aos Stories depende de o Instagram oferecer essa tela.

### Widget e repetidas

O widget da tela inicial tem capa, título e controles. **Configurações > Músicas repetidas** agrupa cópias pelo título, artista e duração; a cópia mantida herda playlists, favorito e audições.

### Cópia de segurança

**Configurações > Cópia de segurança** grava um ZIP com um índice em JSON (`adrielmusic.json`), as capas e, se o usuário quiser, as músicas que só existem dentro do app (`data/Backup.kt`). As demais músicas entram só como referência (nome e tamanho do arquivo) e são religadas quando a busca no celular as encontra. Restaurar junta: nada do que está no app é apagado.

### Televisão

Menu da música ou Configurações > Ver na televisão. O botão abre a lista de telas do próprio celular (Smart View, Transmitir, Espelhar tela). Com a conexão feita, `tv/TvOutput.kt` desenha na televisão uma tela própria (`tv/TvScreen.kt`): capa, letra com tradução e próximas músicas. O som vai junto pela transmissão do Android. Depende de o celular oferecer a televisão aos apps como segunda tela; quando não oferece, a televisão mostra a cópia do celular. Testado com uma segunda tela simulada, ainda não em uma televisão real. A tela do celular precisa ficar acesa. Para testar no emulador: `adb shell settings put global overlay_display_devices 1920x1080/320`.

### Editar e cortar

As informações editadas e o corte ficam no banco do app; o arquivo da música não muda. O corte usa o recorte do Media3. O toque de celular é um arquivo novo em AAC, gravado na pasta de toques (Android 10 ou mais novo).

### Metas e conquistas

São calculadas do histórico de audições (`data/Goals.kt`); só a meta do mês é guardada.

### Escolha da letra com tempo

O LRCLIB é aberto e tem versões com o tempo errado. `chooseTimed` compara as versões da mesma música, descarta as que contradizem a maioria e fica com a de duração mais próxima. Ao mudar a regra, aumente `Lyrics.RULE`: as letras guardadas são conferidas de novo.

### Mais ouvidas e retrospectiva

O app guarda no celular o que você ouve. Cada música conta depois de 30 segundos ouvidos (ou da metade, se tiver menos de 1 minuto). **Início > Mais ouvidas** mostra o ranking de cada mês. A retrospectiva do ano fica na mesma tela e ganha destaque no início em dezembro e janeiro. A contagem começa na versão 2.0.0 e pode ser zerada em **Configurações**.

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
│   ├── Listening.kt, Goals.kt histórico, rankings, metas e conquistas
│   ├── Backup.kt              cópia de segurança
│   └── SettingsStore.kt       preferências e última fila
├── online/                    catálogos gratuitos, letras, tradução e downloads
├── playback/
│   ├── PlaybackService.kt     ExoPlayer + MediaSessionService
│   ├── ListenTracker.kt       conta o tempo ouvido de cada música
│   ├── Queue.kt               ordem da fila, inclusive no modo aleatório
│   ├── PlayerConnection.kt    comandos da interface para o serviço
│   ├── Karaoke.kt             escolha da voz e karaokês preparados
│   ├── VoiceReducer.kt        redução da voz na hora
│   ├── VoiceSeparator.kt      separação com a rede neural
│   └── Mixer.kt, Equalizer.kt, Loudness.kt, SleepTimer.kt, Spectrum.kt
├── tv/                        tela própria na televisão
├── share/                     cartões para compartilhar
├── widget/                    widget da tela inicial
└── ui/
    ├── AppRoot.kt             abertura, navegação, menus e diálogos
    ├── MusicViewModel.kt      estado e ações das telas
    ├── Theme.kt, Components.kt, Sheets.kt
    └── screens/               início, biblioteca, artistas, álbuns, playlists,
                               favoritas, pesquisa, internet, mais ouvidas, retrospectiva, player,
                               fila e configurações
```

## Permissões

| Permissão | Para quê |
| --- | --- |
| Música e áudio | Pedida só quando você toca em "Encontrar minhas músicas" ou "Buscar no celular"; depois, o app acha as músicas novas ao abrir |
| Serviço em primeiro plano, manter ativo | Continuar tocando com a tela apagada |
| Internet e estado da rede | Pesquisar, ouvir prévias, baixar músicas, buscar letras e baixar o tradutor |

## Privacidade

O histórico, as playlists e as músicas ficam no aparelho. A internet é usada para pesquisar e baixar músicas, ler links do Spotify, buscar letras no LRCLIB (pelo título e artista) e baixar o tradutor. O Google ML Kit envia ao Google dados técnicos de uso, sem a letra.

## Sobre o projeto

Desenvolvido com ajuda de inteligência artificial: a ideia, a identidade visual e as decisões são do autor, com código escrito em conjunto com o Claude.

Projeto independente, sem vínculo com Spotify, Instagram, Google, LRCLIB, Openverse, Jamendo, Internet Archive ou Deezer.

## Licença

Código sob a [licença MIT](LICENSE). A fonte Montserrat segue a SIL Open Font License 1.1 (`MONTSERRAT-OFL.txt`). O Google ML Kit segue os termos do Google. O modelo de separação de voz vem do [Spleeter](https://github.com/deezer/spleeter), da Deezer, na conversão para ONNX do projeto [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx). O código do Spleeter usa a licença MIT (`SPLEETER-LICENSE.txt`); a Deezer publica o modelo no mesmo repositório, sem indicar uma licença própria para ele. O nome e o logotipo AdrielMusic identificam este app; se publicar uma versão modificada, use outros.
