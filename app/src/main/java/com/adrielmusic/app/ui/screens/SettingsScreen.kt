package com.adrielmusic.app.ui.screens

import androidx.compose.ui.platform.LocalContext
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.playback.EqPreset
import com.adrielmusic.app.widget.PlayerWidget
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adrielmusic.app.BuildConfig
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.floating.FloatingPlayer
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.adrielmusic.app.ui.ConfirmDialog
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.Wordmark
import com.adrielmusic.app.ui.megabytes
import com.adrielmusic.app.ui.songCount

@Composable
fun SettingsScreen(
    settings: Settings, songTotal: Int, onlyCopies: Int, update: ((Settings) -> Settings) -> Unit,
    onPickFiles: () -> Unit, onScan: () -> Unit, onCheckFiles: () -> Unit, onClearLibrary: () -> Unit, onClearListening: () -> Unit,
    onEqualizer: () -> Unit, onDuplicates: () -> Unit, removedTotal: Int, onRemoved: () -> Unit, onBackup: () -> Unit, onTidy: () -> Unit, onDrive: () -> Unit, onTv: () -> Unit, computersOn: Boolean, onComputer: () -> Unit,
    karaokes: Int, karaokeBytes: Long, onClearKaraokes: () -> Unit, speechBytes: Long, onClearSpeech: () -> Unit, onNoFloating: () -> Unit, onBack: () -> Unit,
) {
    val context = LocalContext.current
    var confirmClear by remember { mutableStateOf(false) }
    var confirmHistory by remember { mutableStateOf(false) }
    var confirmKaraokes by remember { mutableStateOf(false) }
    var confirmSpeech by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Configurações", onBack)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Group("Aparência")
            Choice("Tema", ThemeMode.entries, settings.theme, { it.label }) { v -> update { it.copy(theme = v) } }
            Choice("Cor de destaque", Accent.entries, settings.accent, { it.label }) { v -> update { it.copy(accent = v) } }
            Toggle("Efeitos visuais", "Luzes e equalizador animados no player, e o personagem em movimento", settings.visualEffects) { v -> update { it.copy(visualEffects = v) } }

            if (remember { PlayerWidget.canPin(context) }) Action("Colocar na tela inicial", "Widget com a capa e os controles da música") { PlayerWidget.pin(context) }

            // A autorização é dada fora do app; confere de novo a cada volta.
            var canFloat by remember { mutableStateOf(FloatingPlayer.canFloat(context)) }
            LifecycleResumeEffect(Unit) { canFloat = FloatingPlayer.canFloat(context); onPauseOrDispose {} }
            val floats = settings.floatingPlayer && canFloat
            Toggle(
                "Mini player sobre outros apps",
                if (settings.floatingPlayer && !canFloat) "Falta autorizar. Toque aqui, escolha AdrielMusic e ligue “Permitir sobreposição a outros apps”"
                else "Uma cápsula no meio da barra de status enquanto a música toca. Toque no tracinho logo abaixo dela para abrir os controles; arraste dali para cima para tirar",
                floats,
            ) { v ->
                update { it.copy(floatingPlayer = v) }
                if (v && !canFloat && !FloatingPlayer.askPermission(context)) onNoFloating()
            }
            if (floats) Toggle("Letra na cápsula", "Ao tocar nela, os controles mostram o verso que está sendo cantado e a tradução, se estiver ligada na tela da letra", settings.capsuleLyrics) { v -> update { it.copy(capsuleLyrics = v) } }

            Group("Reprodução")
            Choice("Velocidade", listOf(0.75f, 1f, 1.25f, 1.5f, 2f), settings.speed, { "${it.toString().removeSuffix(".0").replace('.', ',')}x" }) { v ->
                update { it.copy(speed = v) }
            }
            Action("Equalizador", if (settings.equalizer && settings.eqAuto) "Automático" else if (settings.equalizer) EqPreset.entries.firstOrNull { it.gains == settings.eqGains }?.label ?: "Personalizado" else "Desligado", onEqualizer)
            Toggle("Equalizador conforme a música", "Usa o estilo do gênero de cada música, como Rock para nu metal. Sem um estilo que combine, o som fica normal", settings.equalizer && settings.eqAuto) { v ->
                // Ao desligar, volta o ajuste escolhido pela pessoa, que começa no normal.
                update { if (v) it.copy(equalizer = true, eqAuto = true) else it.copy(eqAuto = false) }
            }
            Action("Ouvir no computador", if (computersOn) "Ligado" else "Toque suas músicas no Windows pelo Wi-Fi de casa", onComputer)
            Action("Ver na televisão", "Capa, letra e próximas músicas em tela cheia, com o som na televisão", onTv)
            Choice("Transição suave entre músicas", listOf(0, 2, 4, 6, 8, 12), settings.crossfade, { if (it == 0) "Desligada" else "$it s" }) { v -> update { it.copy(crossfade = v) } }
            Toggle("Tocar sem parar", "Quando a fila acaba, continua com músicas parecidas da sua biblioteca", settings.keepPlaying) { v -> update { it.copy(keepPlaying = v) } }
            Toggle("Volume equilibrado", "Abaixa as músicas gravadas muito altas, para todas tocarem parecido", settings.evenVolume) { v -> update { it.copy(evenVolume = v) } }
            Toggle("Letra acompanhando a música", "Mostra os versos no player. Procura no LRCLIB pelo título e artista", settings.liveLyrics) { v -> update { it.copy(liveLyrics = v) } }
            Toggle("Pular silêncio", "Encurta trechos sem som dentro das músicas", settings.skipSilence) { v -> update { it.copy(skipSilence = v) } }
            Toggle("Pausar ao tirar o fone", "Também vale para Bluetooth desconectado", settings.pauseOnDisconnect) { v -> update { it.copy(pauseOnDisconnect = v) } }
            Toggle("Continuar de onde parou", "Guarda a fila e a posição ao fechar o app", settings.rememberQueue) { v -> update { it.copy(rememberQueue = v) } }

            Group("Biblioteca")
            Action("Cópia de segurança", if (settings.autoBackupFolder.isEmpty()) "Salve ou restaure playlists, favoritas, histórico e ajustes" else if (settings.autoBackupFailed) "A cópia automática não conseguiu gravar na pasta. Toque para ver" else "Automática, uma vez por semana", onBackup)
            Action("Músicas no Google Drive", if (settings.driveAccount.isEmpty()) "Guarde as músicas lá e libere espaço no celular" else "Ligado em ${settings.driveAccount}", onDrive)
            Action("Arrumar nomes e capas", "Corrige nomes como “fulano - música (clipe oficial)”. Você confere antes", onTidy)
            Toggle("Encontrar músicas novas sozinho", "Ao abrir o app, se a busca no celular já foi permitida", settings.autoScan) { v -> update { it.copy(autoScan = v) } }
            Toggle("Descobrir o gênero pela internet", "Quando o arquivo não informa. O artista é enviado ao MusicBrainz e, se ele não o conhece, o título e o artista à Deezer", settings.findGenres) { v -> update { it.copy(findGenres = v) } }
            Toggle("Descobrir o gênero ouvindo a música", "Uma IA dentro do app dá um palpite nas que continuam sem gênero. Nada é enviado", settings.hearGenres) { v -> update { it.copy(hearGenres = v) } }
            Toggle("Descobrir o país dos artistas", "Envia só o nome do artista ao MusicBrainz e, se ele não estiver lá, aos acervos de biografias. Aparece em Biblioteca, Países", settings.findCountries) { v -> update { it.copy(findCountries = v) } }
            Toggle("Descobrir o idioma pela letra", "Procura a letra de cada música no LRCLIB, com o título e o artista. A língua é reconhecida no celular", settings.findLanguages) { v -> update { it.copy(findLanguages = v) } }
            Toggle("Descobrir o idioma ouvindo a música", "Uma IA dentro do app ouve as que ficaram sem letra, com o app aberto. Pausa na economia de bateria. Nada é enviado", settings.hearLanguages) { v -> update { it.copy(hearLanguages = v) } }
            Toggle("Medir o ritmo das músicas", "Para o modo treino. Feito no celular, uma vez por música. Pausa na economia de bateria. Nada é enviado", settings.findRhythm) { v -> update { it.copy(findRhythm = v) } }
            Toggle("Colocar a letra sozinho", "Procura a letra de todas as músicas no LRCLIB. Se não achar pelo nome do arquivo, pergunta à Deezer o nome oficial. O título e o artista são enviados", settings.findLyrics) { v -> update { it.copy(findLyrics = v) } }
            Toggle("Escrever a letra com IA", "Quando ninguém tem a letra, o celular ouve a música e escreve, com alguns erros. Baixa a IA uma vez (${megabytes(SpeechPack.WRITER.bytes)}), só no Wi-Fi. Pausa na economia de bateria. O som não é enviado", settings.writeLyrics) { v -> update { it.copy(writeLyrics = v) } }
            Action("Escolher arquivos", "Adicione uma ou várias músicas", onPickFiles)
            Action("Buscar no celular", "Traz as músicas novas. As que você retirou e as gravações de voz ficam de fora", onScan)
            Action("Músicas repetidas", "Encontra cópias da mesma música para você escolher qual manter", onDuplicates)
            Action("Músicas retiradas", if (removedTotal == 0) "As que você tirar ficam aqui e não voltam nas buscas" else "${songCount(removedTotal)} fora das buscas. Toque para ver ou trazer de volta", onRemoved)
            Action("Verificar arquivos", "Procura músicas que foram apagadas ou movidas", onCheckFiles)
            if (karaokes > 0) Action("Apagar karaokês preparados", "${songCount(karaokes)}, ${megabytes(karaokeBytes)}") { confirmKaraokes = true }
            if (speechBytes > 0) Action("Apagar a IA das letras", "${megabytes(speechBytes)}, usados para escrever letras e encontrar o tempo dos versos") { confirmSpeech = true }
            if (songTotal > 0) {
                Action("Esvaziar biblioteca", songCount(songTotal)) { confirmClear = true }
            }
            Action("Apagar histórico de audições", "Zera as estatísticas, a retrospectiva e as conquistas") { confirmHistory = true }

            Group("Sobre")
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Wordmark(24.sp)
                Text("Suas músicas, sempre com você!", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge)
                Text(
                    "Versão ${BuildConfig.VERSION_NAME}\nSuas músicas e playlists ficam somente neste aparelho e tocam sem internet. A internet é usada para pesquisar e baixar músicas, buscar letras e gêneros e baixar o tradutor. A tradução é feita no aparelho pelo Google ML Kit, que envia ao Google dados técnicos de uso, sem a letra.\nA separação de voz do karaokê é feita no aparelho com o modelo Spleeter, da Deezer. O tempo dos versos é encontrado no aparelho com os modelos FastConformer, da NVIDIA, e SenseVoice, da Alibaba (FunASR), baixados só quando você pede. As letras escritas pela IA usam o modelo Parakeet TDT 0.6B v3, da NVIDIA (licença CC BY 4.0), no próprio aparelho. O idioma das músicas sem letra é reconhecido no aparelho com o modelo Whisper, da OpenAI.\nFonte Montserrat, licença SIL OFL 1.1.",
                    Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (confirmKaraokes) {
        ConfirmDialog(
            "Apagar os karaokês preparados?", "Libera ${megabytes(karaokeBytes)}. As músicas continuam na biblioteca, e o karaokê volta a reduzir a voz na hora.",
            "Apagar", { confirmKaraokes = false }, onClearKaraokes,
        )
    }
    if (confirmSpeech) {
        ConfirmDialog(
            "Apagar a IA das letras?", "Libera ${megabytes(speechBytes)} e desliga “Escrever a letra com IA”. As letras prontas continuam no app; para outras, será preciso baixar de novo.",
            "Apagar", { confirmSpeech = false }, { update { it.copy(writeLyrics = false) }; onClearSpeech() },
        )
    }
    if (confirmHistory) {
        ConfirmDialog(
            "Apagar o histórico?", "As estatísticas de cada semana, mês e ano, a retrospectiva, a sequência de dias, as conquistas e o seu personagem recomeçam do zero. Suas músicas e playlists não mudam.",
            "Apagar", { confirmHistory = false }, onClearListening,
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            "Esvaziar a biblioteca?",
            "As ${songCount(songTotal)} saem do app, das playlists e dos favoritos. Os arquivos originais não são apagados do celular, e “Buscar no celular” traz essas músicas de novo. As que você já tinha retirado continuam fora." +
                if (onlyCopies > 0) "\n\nAtenção: ${songCount(onlyCopies)} que você baixou por dentro do app serão apagadas de vez." else "",
            "Esvaziar", { confirmClear = false }, onClearLibrary,
        )
    }
}

@Composable
private fun Group(title: String) {
    HorizontalDivider(Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(title, Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun <T> Choice(title: String, options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Text(title, Modifier.padding(start = 20.dp, top = 10.dp), style = MaterialTheme.typography.bodyLarge)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { FilterChip(it == selected, { onSelect(it) }, { Text(label(it)) }) }
    }
}

@Composable
private fun Toggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) { Labels(title, detail) }
        Switch(checked, null)
    }
}

@Composable
private fun Action(title: String, detail: String, onClick: () -> Unit) =
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp)) { Labels(title, detail) }

@Composable
private fun Labels(title: String, detail: String) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
