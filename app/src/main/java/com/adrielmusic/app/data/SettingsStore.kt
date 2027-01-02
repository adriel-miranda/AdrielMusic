package com.adrielmusic.app.data

import android.content.Context
import androidx.core.content.edit
import com.adrielmusic.app.playback.VoiceMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class ThemeMode(val label: String) {
    DARK("Escuro"), BLACK("Preto total"), LIGHT("Claro"), SYSTEM("Igual ao sistema")
}

enum class Accent(val label: String) { PURPLE("Roxo neon"), MAGENTA("Magenta"), INDIGO("Índigo") }

enum class SongSort(val label: String) {
    TITLE("Nome"), ARTIST("Artista"), ALBUM("Álbum"), RECENT("Adicionadas recentemente"), DURATION("Duração")
}

data class Settings(
    val theme: ThemeMode = ThemeMode.DARK,
    val accent: Accent = Accent.PURPLE,
    val visualEffects: Boolean = true,
    val sort: SongSort = SongSort.TITLE,
    val speed: Float = 1f,
    val skipSilence: Boolean = false,
    val pauseOnDisconnect: Boolean = true,
    val rememberQueue: Boolean = true,
    val autoScan: Boolean = true,
    val liveLyrics: Boolean = true,
    /** Procurar pela internet o gênero que o arquivo não informa. */
    val findGenres: Boolean = true,
    /** A IA ouve as que ficaram sem gênero. */
    val hearGenres: Boolean = true,
    /** Procura a letra de cada música para saber em que idioma ela é cantada. */
    val findLanguages: Boolean = true,
    val findCountries: Boolean = true,
    /** A IA ouve as que ficaram sem idioma. */
    val hearLanguages: Boolean = true,
    /** Procura sozinho a letra de toda a biblioteca. */
    val findLyrics: Boolean = true,
    /** A IA escreve a letra das que nenhum acervo tem. */
    val writeLyrics: Boolean = true,
    val translateLyrics: Boolean = false,
    /** Transição entre músicas, em segundos; 0 desliga. */
    val crossfade: Int = 0,
    val evenVolume: Boolean = false,
    val equalizer: Boolean = true,
    /** O equalizador segue o gênero de cada música. */
    val eqAuto: Boolean = true,
    val eqGains: List<Int> = List(5) { 0 },
    /** Minutos por mês; 0 = sem meta. */
    val monthGoal: Int = 0,
    val lastBackupAt: Long = 0,
    /** Tela própria na televisão, em vez da cópia do celular. */
    val tvLayout: Boolean = true,
    /** A voz do cantor na tela do karaokê. */
    val karaokeVoice: VoiceMode = VoiceMode.OFF,
    /** Mini player por cima dos outros apps. Também depende da autorização do Android. */
    val floatingPlayer: Boolean = false,
    /** O verso de agora nos controles que a cápsula abre. */
    val capsuleLyrics: Boolean = true,
    /** Pasta da cópia automática; vazia = desligada. */
    val autoBackupFolder: String = "",
    val autoBackupAt: Long = 0,
    /** A última tentativa não conseguiu gravar na pasta. */
    val autoBackupFailed: Boolean = false,
    /** A conta do Google Drive em uso; vazia = sem Drive. */
    val driveAccount: String = "",
    /** Manda as músicas para o Drive, e as novas também, no Wi-Fi. */
    val driveUpload: Boolean = false,
    /** Toca do Drive também com os dados móveis. */
    val driveOnMobile: Boolean = true,
    /** Espaço no celular para as músicas do Drive, em MB. */
    val driveCacheMb: Int = 1_000,
    /** Uma versão compactada de cada música do Drive fica no celular, para tocar sem internet. */
    val driveSmall: Boolean = false,
    /** O que já está no Drive e tem a versão compactada sai do celular sozinho. */
    val driveAuto: Boolean = false,
    /** Quando a fila acaba, entram músicas parecidas. */
    val keepPlaying: Boolean = true,
    /** Mede o ritmo de cada música, para o modo treino. */
    val findRhythm: Boolean = true,
)

data class SavedQueue(
    val songIds: List<Long>, val index: Int, val positionMs: Long, val shuffle: Boolean, val repeatMode: Int,
    /** Ordem de reprodução (posições em [songIds]) do modo aleatório. */
    val order: List<Int> = emptyList(),
)

/** Dizem respeito a este aparelho: não vão para a cópia nem voltam dela. */
private val OF_THIS_PHONE = setOf("lastBackupAt", "autoBackupFolder", "autoBackupAt", "autoBackupFailed", "driveAccount", "driveUpload", "driveSmall", "driveAuto")

/** Preferências e fila de reprodução, guardadas localmente no aparelho. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val queuePrefs = context.getSharedPreferences("queue", Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings = _settings.asStateFlow()

    fun update(change: (Settings) -> Settings) {
        val s = change(_settings.value)
        _settings.value = s
        prefs.edit {
            putString("theme", s.theme.name)
            putString("accent", s.accent.name)
            putBoolean("effects", s.visualEffects)
            putString("sort", s.sort.name)
            putFloat("speed", s.speed)
            putBoolean("skipSilence", s.skipSilence)
            putBoolean("pauseOnDisconnect", s.pauseOnDisconnect)
            putBoolean("rememberQueue", s.rememberQueue)
            putBoolean("autoScan", s.autoScan)
            putBoolean("liveLyrics", s.liveLyrics)
            putBoolean("findGenres", s.findGenres)
            putBoolean("hearGenres", s.hearGenres)
            putBoolean("findLanguages", s.findLanguages)
            putBoolean("findCountries", s.findCountries)
            putBoolean("hearLanguages", s.hearLanguages)
            putBoolean("findLyrics", s.findLyrics)
            putBoolean("writeLyrics", s.writeLyrics)
            putBoolean("translateLyrics", s.translateLyrics)
            putInt("crossfade", s.crossfade)
            putBoolean("evenVolume", s.evenVolume)
            putBoolean("equalizer", s.equalizer)
            putBoolean("eqAuto", s.eqAuto)
            putString("eqGains", s.eqGains.joinToString(","))
            putInt("monthGoal", s.monthGoal)
            putLong("lastBackupAt", s.lastBackupAt)
            putBoolean("tvLayout", s.tvLayout)
            putString("karaokeVoice", s.karaokeVoice.name)
            putBoolean("floatingPlayer", s.floatingPlayer)
            putBoolean("capsuleLyrics", s.capsuleLyrics)
            putString("autoBackupFolder", s.autoBackupFolder)
            putLong("autoBackupAt", s.autoBackupAt)
            putBoolean("autoBackupFailed", s.autoBackupFailed)
            putString("driveAccount", s.driveAccount)
            putBoolean("driveUpload", s.driveUpload)
            putBoolean("driveOnMobile", s.driveOnMobile)
            putInt("driveCacheMb", s.driveCacheMb)
            putBoolean("driveSmall", s.driveSmall)
            putBoolean("driveAuto", s.driveAuto)
            putBoolean("keepPlaying", s.keepPlaying)
            putBoolean("findRhythm", s.findRhythm)
        }
        if (!s.rememberQueue) queuePrefs.edit { clear() }
    }

    fun export() = JSONObject().apply { prefs.all.forEach { (key, value) -> if (key !in OF_THIS_PHONE) put(key, value) } }

    /** Aceita só ajustes conhecidos e do tipo certo; o resto da cópia é ignorado. */
    fun import(saved: JSONObject) {
        update { it }
        val known = prefs.all
        prefs.edit {
            known.forEach { (key, current) ->
                if (key in OF_THIS_PHONE || !saved.has(key)) return@forEach
                when (current) {
                    is Boolean -> putBoolean(key, saved.optBoolean(key, current))
                    is Int -> putInt(key, saved.optInt(key, current))
                    is Float -> putFloat(key, saved.optDouble(key, current.toDouble()).toFloat())
                    is String -> putString(key, saved.optString(key, current))
                }
            }
            // Uma cópia antiga não conhece o automático: vale a mesma regra de quem atualiza o app.
            if (saved.has("equalizer") && !saved.has("eqAuto")) remove("eqAuto")
        }
        _settings.value = load()
    }

    private fun load(): Settings {
        val d = Settings()
        // Antes do automático, o equalizador vinha desligado. Quem já tinha um ajuste próprio fica com ele.
        val ownSound = prefs.getBoolean("equalizer", false) && prefs.getString("eqGains", null).orEmpty().split(",").any { (it.toIntOrNull() ?: 0) != 0 }
        val knowsAuto = prefs.contains("eqAuto")
        return Settings(
            theme = enumOr("theme", d.theme),
            accent = enumOr("accent", d.accent),
            visualEffects = prefs.getBoolean("effects", d.visualEffects),
            sort = enumOr("sort", d.sort),
            speed = prefs.getFloat("speed", d.speed).takeIf { it in 0.5f..2f } ?: d.speed,
            skipSilence = prefs.getBoolean("skipSilence", d.skipSilence),
            pauseOnDisconnect = prefs.getBoolean("pauseOnDisconnect", d.pauseOnDisconnect),
            rememberQueue = prefs.getBoolean("rememberQueue", d.rememberQueue),
            autoScan = prefs.getBoolean("autoScan", d.autoScan),
            liveLyrics = prefs.getBoolean("liveLyrics", d.liveLyrics),
            findGenres = prefs.getBoolean("findGenres", d.findGenres),
            hearGenres = prefs.getBoolean("hearGenres", d.hearGenres),
            findCountries = prefs.getBoolean("findCountries", d.findCountries),
            findLanguages = prefs.getBoolean("findLanguages", d.findLanguages),
            hearLanguages = prefs.getBoolean("hearLanguages", d.hearLanguages),
            findLyrics = prefs.getBoolean("findLyrics", d.findLyrics),
            writeLyrics = prefs.getBoolean("writeLyrics", d.writeLyrics),
            translateLyrics = prefs.getBoolean("translateLyrics", d.translateLyrics),
            crossfade = prefs.getInt("crossfade", d.crossfade).coerceIn(0, 12),
            evenVolume = prefs.getBoolean("evenVolume", d.evenVolume),
            equalizer = if (knowsAuto) prefs.getBoolean("equalizer", d.equalizer) else true,
            eqAuto = if (knowsAuto) prefs.getBoolean("eqAuto", d.eqAuto) else !ownSound,
            eqGains = prefs.getString("eqGains", null)?.split(",")?.mapNotNull { it.toIntOrNull() }?.takeIf { it.size == d.eqGains.size } ?: d.eqGains,
            monthGoal = prefs.getInt("monthGoal", d.monthGoal).coerceIn(0, 44_640),
            lastBackupAt = prefs.getLong("lastBackupAt", 0),
            tvLayout = prefs.getBoolean("tvLayout", d.tvLayout),
            karaokeVoice = enumOr("karaokeVoice", d.karaokeVoice),
            floatingPlayer = prefs.getBoolean("floatingPlayer", d.floatingPlayer),
            capsuleLyrics = prefs.getBoolean("capsuleLyrics", d.capsuleLyrics),
            autoBackupFolder = prefs.getString("autoBackupFolder", "").orEmpty(),
            autoBackupAt = prefs.getLong("autoBackupAt", 0),
            autoBackupFailed = prefs.getBoolean("autoBackupFailed", false),
            driveAccount = prefs.getString("driveAccount", "").orEmpty(),
            driveUpload = prefs.getBoolean("driveUpload", false),
            driveOnMobile = prefs.getBoolean("driveOnMobile", d.driveOnMobile),
            driveCacheMb = prefs.getInt("driveCacheMb", d.driveCacheMb).coerceIn(200, 50_000),
            driveSmall = prefs.getBoolean("driveSmall", false),
            driveAuto = prefs.getBoolean("driveAuto", false),
            keepPlaying = prefs.getBoolean("keepPlaying", d.keepPlaying),
            findRhythm = prefs.getBoolean("findRhythm", d.findRhythm),
        )
    }

    private inline fun <reified T : Enum<T>> enumOr(key: String, default: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: default

    fun saveQueue(ids: List<Long>, order: List<Int>) = queuePrefs.edit {
        putString("ids", ids.joinToString(","))
        putString("order", order.joinToString(","))
    }

    fun savePosition(index: Int, positionMs: Long, shuffle: Boolean, repeatMode: Int) = queuePrefs.edit {
        putInt("index", index)
        putLong("position", positionMs)
        putBoolean("shuffle", shuffle)
        putInt("repeat", repeatMode)
    }

    fun loadQueue(): SavedQueue? {
        if (!_settings.value.rememberQueue) return null
        val ids = queuePrefs.getString("ids", null).orEmpty().split(",").mapNotNull { it.toLongOrNull() }
        if (ids.isEmpty()) return null
        return SavedQueue(
            ids, queuePrefs.getInt("index", 0), queuePrefs.getLong("position", 0),
            queuePrefs.getBoolean("shuffle", false), queuePrefs.getInt("repeat", 0),
            queuePrefs.getString("order", null).orEmpty().split(",").mapNotNull { it.toIntOrNull() },
        )
    }
}
