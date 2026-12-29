package com.adrielmusic.app.playback

import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Timer para dormir. Quem para a música é o [Mixer], abaixando o volume nos últimos segundos. */
class SleepTimer(private val clock: () -> Long = SystemClock::elapsedRealtime) {
    sealed interface State
    data class At(val time: Long) : State
    data object EndOfSong : State

    private val _state = MutableStateFlow<State?>(null)
    val state = _state.asStateFlow()

    fun start(minutes: Int) { _state.value = At(clock() + minutes * 60_000L) }
    fun atEndOfSong() { _state.value = EndOfSong }
    fun cancel() { _state.value = null }

    /** Quanto falta, ou nulo quando não há horário marcado. */
    fun leftMs(): Long? = (_state.value as? At)?.let { it.time - clock() }

    /** Se o horário passou com a música já pausada, não há mais o que fazer. */
    fun clearExpired() { if ((leftMs() ?: 1) <= 0) cancel() }
}
