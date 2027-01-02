package com.adrielmusic.app

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.adrielmusic.app.tv.TvScreen
import com.adrielmusic.app.tv.TvOutput
import android.app.SearchManager
import android.content.Intent
import android.provider.MediaStore
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adrielmusic.app.pc.ComputerService
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.AppRoot
import com.adrielmusic.app.ui.MusicViewModel
import com.adrielmusic.app.ui.isDark

class MainActivity : ComponentActivity() {
    private val vm: MusicViewModel by viewModels()
    private lateinit var tv: TvOutput
    private var showPlayer by mutableStateOf(false)
    /** Texto recebido pelo botão Compartilhar de outro app. */
    private var sharedLink by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        showPlayer = savedInstanceState?.getBoolean(EXTRA_OPEN_PLAYER) ?: intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)
        if (savedInstanceState == null) { sharedLink = intent.sharedText(); intent.playRequested() }
        tv = TvOutput(this, ::onTvChanged) { TvScreen(vm) }
        lifecycleScope.launch { vm.settings.map { it.tvLayout }.distinctUntilChanged().collect { tv.enabled = it } }
        setContent {
            val settings by vm.settings.collectAsStateWithLifecycle()
            // Vindo da notificação, vai direto ao player.
            var splashDone by rememberSaveable { mutableStateOf(showPlayer) }
            val dark = isDark(settings.theme)
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark && splashDone
                    isAppearanceLightNavigationBars = !dark && splashDone
                }
            }
            AdrielMusicTheme(settings.theme, settings.accent) {
                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                    AppRoot(vm, sharedLink, { sharedLink = null }, showPlayer, { showPlayer = it }, splashDone, { splashDone = true })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_PLAYER, false)) showPlayer = true
        intent.sharedText()?.let { sharedLink = it }
        intent.playRequested()
    }

    private fun Intent.playRequested() {
        if (action == MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) vm.playRequest(getStringExtra(SearchManager.QUERY).orEmpty().take(200))
    }

    private fun Intent.sharedText(): String? {
        if (action != Intent.ACTION_SEND) return null
        return getStringExtra(Intent.EXTRA_TEXT)?.take(2_000)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(EXTRA_OPEN_PLAYER, showPlayer)
    }

    private fun onTvChanged(name: String?) {
        if (name != null && vm.tvName.value != name) vm.say("Mostrando na televisão.")
        vm.tvName.value = name
        if (name == null && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) vm.player.disconnect()
    }

    override fun onStart() {
        super.onStart()
        (application as AdrielMusicApp).onScreen.value = true
        vm.player.connect()
        vm.sync()
        // Depois de reiniciar o celular, volta a atender o computador assim que o app abre.
        if (vm.computers.enabled.value && ComputerService.port.value == null) ComputerService.update(this, on = true)
    }

    override fun onStop() {
        // Com o app em segundo plano, a televisão continua acompanhando a música.
        if (!tv.isShowing) vm.player.disconnect()
        vm.online.stopPreview()
        (application as AdrielMusicApp).onScreen.value = false
        super.onStop()
    }

    companion object {
        const val EXTRA_OPEN_PLAYER = "open_player"
    }
}
