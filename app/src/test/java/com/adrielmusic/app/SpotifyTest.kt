package com.adrielmusic.app

import com.adrielmusic.app.data.ListedSong
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.lineAt
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.online.FoundLyrics
import com.adrielmusic.app.data.parseSongList
import com.adrielmusic.app.online.SpotifyException
import com.adrielmusic.app.online.SpotifyRef
import com.adrielmusic.app.online.parseSpotifyPage
import com.adrielmusic.app.online.pickLyrics
import com.adrielmusic.app.online.spotifyLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SpotifyTest {
    private val id = "4cOdK2wGLETKBW3PvgPWqT"
    private fun page(entity: String) =
        """<html><script id="__NEXT_DATA__" type="application/json">{"props":{"pageProps":{"state":{"data":{"entity":$entity}}}}}</script></html>"""

    @Test fun `reconhece links do Spotify`() {
        assertEquals("https://open.spotify.com/track/$id", spotifyLink("Ouça: https://open.spotify.com/intl-pt/track/$id?si=abc"))
        assertEquals("https://open.spotify.com/playlist/$id", spotifyLink("spotify:playlist:$id"))
        assertEquals("https://spotify.link/AbC123", spotifyLink("veja https://spotify.link/AbC123"))
        assertNull(spotifyLink("https://open.spotify.com/artist/$id"))
        assertNull(spotifyLink("https://youtu.be/aqz-KE-bpKQ"))
    }

    @Test fun `le playlist e musica da pagina publica`() {
        val list = parseSpotifyPage(
            page(
                """{"name":"Pedal","trackList":[{"uri":"spotify:track:$id","title":"Maré","subtitle":"Lia,\u00a0Rui","duration":200000,"audioPreview":{"url":"https://p.scdn.co/a"}},
                {"uri":"spotify:track:$id","title":"Noite","subtitle":"Rui","duration":1000,"audioPreview":null}],
                "visualIdentity":{"image":[{"url":"https://i/300","maxWidth":300},{"url":"https://i/640","maxWidth":640}]}}""",
            ), SpotifyRef("playlist", id),
        )
        assertEquals("Pedal", list.name)
        assertEquals("https://i/640", list.coverUrl)
        assertEquals(false, list.partial)
        assertEquals(listOf(ListedSong("Maré", "Lia, Rui", 200_000, id, "https://p.scdn.co/a"), ListedSong("Noite", "Rui", 1_000, id)), list.songs)
        val track = parseSpotifyPage(page("""{"name":"Maré","artists":[{"name":"Lia"}],"duration":5000}"""), SpotifyRef("track", id))
        assertEquals(listOf(ListedSong("Maré", "Lia", 5_000, id)), track.songs)
        assertThrows(SpotifyException::class.java) { parseSpotifyPage("<html></html>", SpotifyRef("track", id)) }
        assertThrows(SpotifyException::class.java) { parseSpotifyPage(page("""{"name":"Vazia","trackList":[]}"""), SpotifyRef("album", id)) }
    }

    @Test fun `le planilha exportada do Spotify`() {
        val csv = "\"Track URI\",\"Track Name\",\"Album Name\",\"Artist Name(s)\",\"Duration (ms)\"\n\"spotify:track:$id\",\"Maré\",\"Mar\",\"Lia,Rui\",\"200123\"\n"
        assertEquals(listOf(ListedSong("Maré", "Lia,Rui", 200_123, id)), parseSongList(csv, "p.csv").songs)
    }

    @Test fun `escolhe a letra da mesma gravacao`() {
        val json = """[{"trackName":"Maré","artistName":"Outra","duration":200,"plainLyrics":"errada"},{"trackName":"Mare","artistName":"Lia","duration":300,"plainLyrics":"longa"},
            {"trackName":"Maré (Ao Vivo)","artistName":"Lia","duration":200,"plainLyrics":"ao vivo"},
            {"trackName":"MARÉ","artistName":"Lia & Rui","duration":203,"plainLyrics":"certa","syncedLyrics":null},{"trackName":"Maré","artistName":"Lia","duration":200,"plainLyrics":null}]"""
        assertEquals(FoundLyrics("certa", null), pickLyrics(json, "Maré (Official Video)", "Lia", 200_000))
        assertNull(pickLyrics("[]", "Maré", "Lia", 200_000))
        val timed = """[{"trackName":"Maré","artistName":"Lia","duration":200,"plainLyrics":"simples"},{"trackName":"Maré","artistName":"Lia","duration":202,"plainLyrics":"a\nb","syncedLyrics":"[00:01.00] a\n[00:02.00] b"}]"""
        assertEquals(FoundLyrics("a\nb", "[00:01.00] a\n[00:02.00] b"), pickLyrics(timed, "Maré", "Lia", 200_000))
        // Gravação bem mais longa: a letra serve, os tempos não.
        assertEquals(FoundLyrics("simples", null), pickLyrics(timed, "Maré", "Lia", 194_000))
    }

    @Test fun `le os tempos e acha o verso atual`() {
        val lines = parseLrc("[ar:Lia]\n[00:10.50] um\n[00:20.5]<00:20.50>dois <00:21.00> versos\n[00:05.00]\n[00:30][01:00.123] refrão\nsem tempo")
        assertEquals(
            listOf(LyricLine(5_000, ""), LyricLine(10_500, "um"), LyricLine(20_500, "dois versos"), LyricLine(30_000, "refrão"), LyricLine(60_123, "refrão")), lines,
        )
        assertEquals(listOf(-1, 0, 0, 1, 4), listOf(0L, 5_000L, 10_499L, 10_500L, 999_999L).map(lines::lineAt))
        assertEquals(-1, emptyList<LyricLine>().lineAt(5))
    }
}
