package com.adrielmusic.app.ui

import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import java.io.DataInputStream
import kotlin.math.hypot

/** Um país do mapa. As medidas são as do arquivo: de −32000 a 32000, do oeste ao leste. */
class MapCountry(val code: String, val x: Float, val y: Float, val simple: Path, val detailed: Path, private val rings: List<FloatArray>) {
    val bounds = RectF().also { detailed.computeBounds(it, true) }

    /** Um país dentro de outro, como o Lesoto, é um buraco no de fora: cada contorno cruzado inverte a resposta. */
    fun contains(px: Float, py: Float): Boolean {
        if (!bounds.contains(px, py)) return false
        var inside = false
        for (ring in rings) {
            var j = ring.size - 2
            for (i in ring.indices step 2) {
                val y1 = ring[i + 1]; val y2 = ring[j + 1]
                if ((y1 > py) != (y2 > py) && px < (ring[j] - ring[i]) * (py - y1) / (y2 - y1) + ring[i]) inside = !inside
                j = i
            }
        }
        return inside
    }
}

/** O mapa-múndi, na projeção de Robinson. Os contornos são do Natural Earth, de domínio público (`tools/mapa.py`). */
class WorldMap(val countries: List<MapCountry>, val outline: Path, val grid: Path) {
    private val byCode = countries.associateBy { it.code }
    operator fun get(code: String) = byCode[code]

    /** O país deste ponto ou, se for no mar, o mais próximo a até [reach]: uma ilha pequena é difícil de acertar. */
    fun at(x: Float, y: Float, reach: Float): MapCountry? = countries.firstOrNull { it.bounds.width() < TINY && it.code.isNotBlank() && it.distance(x, y) <= minOf(reach / 2, TINY) }
        ?: countries.firstOrNull { it.code.isNotBlank() && it.contains(x, y) }
        ?: countries.filter { it.code.isNotBlank() }.minByOrNull { it.distance(x, y) }?.takeIf { it.distance(x, y) <= reach }

    private fun MapCountry.distance(px: Float, py: Float) = hypot(x - px, y - py)

    companion object {
        const val HALF_WIDTH = 32_000f
        const val HALF_HEIGHT = 16_230f
        /** O Vaticano some dentro da Itália: bem de perto, ele vem antes. */
        private const val TINY = 30f
        @Volatile private var loaded: WorldMap? = null

        /** Lê um arquivo de 200 KB: fora da linha principal. */
        fun of(context: Context): WorldMap = loaded ?: synchronized(this) { loaded ?: DataInputStream(context.assets.open("mundo.bin").buffered()).use(::read).also { loaded = it } }

        private fun read(input: DataInputStream): WorldMap {
            fun ring() = FloatArray(input.readUnsignedShort() * 2) { input.readShort().toFloat() }
            fun Path.add(ring: FloatArray, close: Boolean) {
                moveTo(ring[0], ring[1])
                for (i in 2 until ring.size step 2) lineTo(ring[i], ring[i + 1])
                if (close) close()
            }
            fun path(rings: List<FloatArray>) = Path().apply { fillType = Path.FillType.EVEN_ODD; rings.forEach { add(it, close = true) } }
            val countries = List(input.readUnsignedShort()) {
                val code = String(charArrayOf(input.readByte().toInt().toChar(), input.readByte().toInt().toChar()))
                val x = input.readShort().toFloat(); val y = input.readShort().toFloat()
                val simple = List(input.readUnsignedShort()) { ring() }
                val detailed = List(input.readUnsignedShort()) { ring() }
                MapCountry(code, x, y, path(simple), path(detailed), detailed)
            }
            val lines = List(input.readUnsignedShort()) { ring() }
            return WorldMap(countries, path(lines.take(1)), Path().apply { lines.drop(1).forEach { add(it, close = false) } })
        }
    }
}
