package com.adrielmusic.app.playback

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.SessionCommand

/** Pedidos da interface ao serviço que o player padrão não faz sozinho no modo aleatório. */
object QueueCommand {
    const val PLAY = "com.adrielmusic.app.PLAY"
    const val ADD = "com.adrielmusic.app.ADD"
    const val MOVE = "com.adrielmusic.app.MOVE"
    const val CLEAR = "com.adrielmusic.app.CLEAR"
    const val REFRESH = "com.adrielmusic.app.REFRESH"
    val all = listOf(PLAY, ADD, MOVE, CLEAR, REFRESH).map { SessionCommand(it, Bundle.EMPTY) }
}

/** Índices das músicas na ordem em que vão tocar. */
fun Player.playOrder(): List<Int> {
    val timeline = currentTimeline
    val order = ArrayList<Int>(timeline.windowCount)
    var index = timeline.getFirstWindowIndex(shuffleModeEnabled)
    while (index != C.INDEX_UNSET && order.size < timeline.windowCount) {
        order += index
        index = timeline.getNextWindowIndex(index, Player.REPEAT_MODE_OFF, shuffleModeEnabled)
    }
    return order
}

/** Define a ordem do modo aleatório. Sem uma ordem válida, sorteia deixando a atual em primeiro. */
@OptIn(UnstableApi::class)
fun ExoPlayer.setPlayOrder(order: List<Int>?) {
    val count = mediaItemCount
    if (count == 0) return
    val valid = order?.takeIf { it.size == count && it.toSet() == (0 until count).toSet() }
        ?: (listOf(currentMediaItemIndex) + ((0 until count) - currentMediaItemIndex).shuffled())
    setShuffleOrder(DefaultShuffleOrder(valid.toIntArray(), System.nanoTime()))
}

fun ExoPlayer.playQueue(items: List<MediaItem>, index: Int, shuffle: Boolean) {
    if (items.isEmpty()) return
    setMediaItems(items, index.coerceIn(items.indices), 0)
    shuffleModeEnabled = shuffle
    if (shuffle) setPlayOrder(null)
    prepare()
    play()
}

fun ExoPlayer.addToQueue(items: List<MediaItem>, next: Boolean) {
    if (items.isEmpty()) return
    if (mediaItemCount == 0) return playQueue(items, 0, shuffle = false)
    if (!shuffleModeEnabled) {
        addMediaItems(if (next) currentMediaItemIndex + 1 else mediaItemCount, items)
        return
    }
    val order = playOrder().toMutableList()
    val first = mediaItemCount
    addMediaItems(items)
    order.addAll(if (next) order.indexOf(currentMediaItemIndex) + 1 else order.size, (first until first + items.size).toList())
    setPlayOrder(order)
}

fun ExoPlayer.moveInQueue(from: Int, to: Int) {
    if (from !in 0 until mediaItemCount || to !in 0 until mediaItemCount || from == to) return
    if (shuffleModeEnabled) setPlayOrder(playOrder().toMutableList().apply { add(to, removeAt(from)) }) else moveMediaItem(from, to)
}

/** Atualiza na fila as músicas editadas, cortadas ou com outra versão da voz, sem mudar a ordem nem o ponto em que estão. */
@OptIn(UnstableApi::class)
fun ExoPlayer.refreshQueue(items: List<MediaItem>) {
    val byId = items.associateBy { it.mediaId }
    val order = if (shuffleModeEnabled) playOrder() else null
    for (i in 0 until mediaItemCount) {
        val old = getMediaItemAt(i)
        val new = byId[old.mediaId]?.takeIf { it != old } ?: continue
        val sameSound = new.clippingConfiguration == old.clippingConfiguration && new.localConfiguration?.uri == old.localConfiguration?.uri
        if (sameSound) replaceMediaItem(i, new) else replaceTrimmed(i, old, new)
    }
    if (order != null) setPlayOrder(order)
}

/** O player ignora um corte ou arquivo novo em música já carregada; é preciso pôr outra no lugar, no mesmo ponto. */
@OptIn(UnstableApi::class)
private fun ExoPlayer.replaceTrimmed(index: Int, old: MediaItem, new: MediaItem) {
    val now = old.clippingConfiguration.startPositionMs + currentPosition
    val clip = new.clippingConfiguration
    val inside = now >= clip.startPositionMs && (clip.endPositionMs == C.TIME_END_OF_SOURCE || now < clip.endPositionMs)
    val isCurrent = index == currentMediaItemIndex
    addMediaItem(index + 1, new)
    if (isCurrent) seekTo(index + 1, if (inside) now - clip.startPositionMs else 0)
    removeMediaItem(index)
}

/** Permite ir a qualquer ponto também em arquivos sem índice, o que o corte exige. */
@OptIn(UnstableApi::class)
fun seekableExtractors() = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)

fun ExoPlayer.clearQueue() {
    if (mediaItemCount == 0) return
    val current = currentMediaItemIndex
    removeMediaItems(current + 1, mediaItemCount)
    removeMediaItems(0, current)
}
