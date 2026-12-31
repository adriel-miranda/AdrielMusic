package com.adrielmusic.app

import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.SettingsStore
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.gainsFor
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EqSettingsTest {
    @Test fun `quem ja tinha um ajuste proprio continua com ele`() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val prefs = app.getSharedPreferences("settings", 0)
        fun load(on: Boolean, gains: String): Settings {
            prefs.edit().clear().putBoolean("equalizer", on).putString("eqGains", gains).commit()
            return SettingsStore(app).settings.value
        }
        assertEquals(listOf(true, false), load(true, "7,4,0,0,0").let { listOf(it.equalizer, it.eqAuto) })
        assertEquals(listOf(true, true), load(false, "0,0,0,0,0").let { listOf(it.equalizer, it.eqAuto) })
        // Desligado depois do automático continua desligado.
        SettingsStore(app).update { it.copy(equalizer = false) }
        assertEquals(false, SettingsStore(app).settings.value.equalizer)
        // Cópia de segurança antiga, com ajuste próprio.
        val store = SettingsStore(app)
        store.import(org.json.JSONObject().put("equalizer", true).put("eqGains", "7,4,0,0,0"))
        assertEquals(listOf(7, 4, 0, 0, 0), store.settings.value.gainsFor(Song(id = 1, uri = "", fileKey = "1", title = "Farol", artist = "Lia", album = "", durationMs = 1, genre = "Rock")))
        prefs.edit().clear().commit()
    }
}
