package com.adrielmusic.app.data

import com.adrielmusic.app.drive.isAway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** As batidas por minuto (0 = não há uma batida clara) e a agitação medida no som. */
data class Rhythm(val bpm: Int, val energy: Float)

fun interface RhythmListener { suspend fun rhythmOf(song: Song): Rhythm }

/** Mede o ritmo de cada música uma única vez, uma por vez, para o modo treino. */
class RhythmFinder(
    private val dao: MusicDao, private val listener: RhythmListener, private val canListen: () -> Boolean, private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val listening = Mutex()
    private val unreadable = HashSet<String>()
    private var watching = false

    fun watch(scope: CoroutineScope) {
        if (watching) return
        watching = true
        // Uma música que entra durante a medição fica para a volta seguinte.
        scope.launch { dao.observeSongCount().distinctUntilChanged().collectLatest { pause(5_000); scope.launch { run() } } }
    }

    suspend fun run() = listening.withLock {
        withContext(Dispatchers.Default) {
            val known = dao.rhythms().mapTo(HashSet()) { it.fileKey }
            for (song in dao.allSongs().filter { it.fileKey !in known && !it.isAway && it.fileKey !in unreadable }.sortedByDescending { it.lastPlayedAt }) {
                if (!canListen()) break
                try {
                    listener.rhythmOf(song).let { dao.saveRhythm(SongRhythmInfo(song.fileKey, it.bpm, it.energy)) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Arquivo ausente ou ilegível: fica para outra vez.
                    unreadable += song.fileKey
                }
                // Um respiro entre uma e outra, para o celular não esquentar.
                pause(200)
            }
        }
    }
}
