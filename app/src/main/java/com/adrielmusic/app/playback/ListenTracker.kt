package com.adrielmusic.app.playback

/**
 * Soma o tempo realmente ouvido da música atual (pausas não contam) e avisa quando ela já vale como
 * uma audição: 30 segundos, ou metade da música se ela for curta. Pular logo no começo não conta.
 */
class ListenTracker(
    private val clock: () -> Long, private val wallClock: () -> Long,
    private val onListen: (songId: Long, startedAt: Long, listenedMs: Long) -> Unit,
) {
    private var songId: Long? = null
    private var startedAt = 0L
    private var listened = 0L
    private var reported = 0L
    private var playingSince: Long? = null
    private var durationMs = 0L

    /** Outra música, ou a mesma de novo na repetição. */
    fun onSongChanged(id: Long?) {
        report(force = true)
        durationMs = 0
        songId = id
        startedAt = if (playingSince != null) wallClock() else 0
        listened = 0
        reported = 0
        if (playingSince != null) playingSince = clock()
    }

    fun onPlaying(playing: Boolean, durationMs: Long) {
        if (durationMs > 0) this.durationMs = durationMs
        if (playing == (playingSince != null)) return
        update()
        playingSince = if (playing) clock() else null
        // A fila restaurada só começa a contar quando o usuário aperta o play.
        if (playing && startedAt == 0L) startedAt = wallClock()
        if (!playing) report(force = true)
    }

    /** Chamado de tempos em tempos, para nada se perder se o sistema encerrar o app. */
    fun tick(durationMs: Long) {
        this.durationMs = durationMs
        report(force = false)
    }

    private fun update() {
        val since = playingSince ?: return
        val now = clock()
        listened += now - since
        playingSince = now
    }

    private fun report(force: Boolean) {
        update()
        val id = songId ?: return
        val enough = if (durationMs in 1 until 60_000) durationMs / 2 else 30_000
        if (listened < enough || listened == reported) return
        if (!force && reported > 0 && listened - reported < 30_000) return
        reported = listened
        onListen(id, startedAt, listened)
    }
}
