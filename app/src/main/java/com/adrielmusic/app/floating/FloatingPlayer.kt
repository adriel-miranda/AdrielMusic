package com.adrielmusic.app.floating

import android.annotation.SuppressLint
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.media3.common.Player
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlin.math.abs

/** O que está tocando, para a cápsula e o cartão. */
data class FloatingSong(val title: String, val artist: String, val artworkPath: String?, val playing: Boolean)

/**
 * O mini player que fica no alto da tela enquanto a pessoa usa outro aplicativo. Fechado é uma cápsula com a
 * capa; um toque abre o cartão com os controles. Só existe se a pessoa ligar e o Android autorizar.
 */
class FloatingPlayer(private val service: Service, private val player: Player, private val scope: CoroutineScope) : Player.Listener {
    private val app = service.application as AdrielMusicApp
    private val windows = service.getSystemService(WindowManager::class.java)
    private var window: FloatingWindow? = null
    private var hiding: Job? = null
    private val songId = MutableStateFlow<Long?>(null)
    /** Jogada para cima: só volta depois que o app for aberto de novo. */
    private var dismissed = false

    init {
        player.addListener(this)
        scope.launch {
            combine(app.onScreen, app.settings.settings.map { it.floatingPlayer }.distinctUntilChanged()) { a, _ -> a }.collect {
                if (it) dismissed = false
                refresh()
            }
        }
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(Player.EVENT_MEDIA_METADATA_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_TIMELINE_CHANGED)) refresh()
    }

    fun release() {
        player.removeListener(this)
        hide()
    }

    private fun refresh() {
        val playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE
        val allowed = app.settings.settings.value.floatingPlayer && !app.onScreen.value && !dismissed && player.mediaItemCount > 0
        if (!allowed || !canFloat(service)) return hide()
        val data = player.mediaMetadata
        songId.value = player.currentMediaItem?.mediaId?.toLongOrNull()
        val song = FloatingSong(data.title?.toString().orEmpty(), data.artist?.toString().orEmpty(), data.artworkUri?.path, playing)
        hiding?.cancel()
        val shown = window
        if (shown != null) shown.song = song else if (playing) show(song)
        // Pausada, espera um pouco para dar tempo de continuar e depois sai da frente.
        if (!playing && window != null) hiding = scope.launch {
            delay(PAUSED_MS)
            while (window?.open == true) delay(1_000)
            hide()
        }
    }

    private fun show(song: FloatingSong) {
        val next = FloatingWindow(service, song)
        next.view.setContent { FloatingContent(next, app.settings, player, { followLyrics(app, player, songId) { next.verse = it } }, ::openApp) { dismissed = true; hide() } }
        // O Android pode retirar a autorização entre a conferência e este ponto.
        if (runCatching { windows.addView(next.view, params(next.spot)) }.isSuccess) window = next else next.close()
    }

    private fun hide() {
        hiding?.cancel()
        window?.let {
            it.close()
            runCatching { windows.removeViewImmediate(it.view) }
        }
        window = null
    }

    private fun openApp() {
        service.startActivity(
            Intent(service, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(MainActivity.EXTRA_OPEN_PLAYER, true),
        )
    }

    companion object {
        private const val PAUSED_MS = 60_000L

        fun canFloat(context: Context) = Settings.canDrawOverlays(context)

        /** Leva à tela do Android em que a pessoa autoriza. */
        fun askPermission(context: Context): Boolean = try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri()))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}

/** A janela por cima dos outros apps. Como não é uma tela do app, tem o próprio ciclo de vida. */
internal class FloatingWindow(context: Context, song: FloatingSong) : SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry
    val view = ComposeView(context)
    var song by mutableStateOf(song)
    var verse by mutableStateOf<CapsuleVerse?>(null)
    var open by mutableStateOf(false)
    /** Falso com um vídeo ou jogo em tela cheia: aí a cápsula não aparece. */
    var clear by mutableStateOf(true)

    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
        view.setOnTouchListener(outside)
    }

    /** O Android atualiza esta informação, mas não avisa uma janela que não encosta na barra de status. */
    fun checkFullScreen() {
        if (Build.VERSION.SDK_INT >= 30) clear = view.rootWindowInsets?.isVisible(WindowInsets.Type.statusBars()) ?: true
    }

    /** Onde a cápsula cabe na barra de status deste aparelho. */
    val spot = capsuleSpot(context)

    /**
     * O Android limita a 320 dp uma janela de largura automática; o cartão precisa pedir a sua. Ele também desce
     * para baixo da barra de status, onde os botões recebem os toques.
     */
    fun resize(width: Int) {
        val params = view.layoutParams as? WindowManager.LayoutParams ?: return
        val y = if (width == WindowManager.LayoutParams.WRAP_CONTENT) spot.top else spot.bar
        if ((params.width == width && params.y == y) || !view.isAttachedToWindow) return
        params.width = width
        params.y = y
        view.context.getSystemService(WindowManager::class.java).updateViewLayout(view, params)
    }

    /** Um toque fora do cartão o fecha. O toque segue para o app que está embaixo. */
    private val outside: View.OnTouchListener
        @SuppressLint("ClickableViewAccessibility")
        get() = View.OnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) open = false
            false
        }

    fun close() { registry.currentState = Lifecycle.State.DESTROYED }
}

private fun params(spot: CapsuleSpot) = WindowManager.LayoutParams(
    WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
    PixelFormat.TRANSLUCENT,
).apply {
    gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
    y = spot.top
    if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    title = "AdrielMusic"
}

/**
 * O lugar da cápsula, em pixels: [width] por [height], com o centro em [center]. [top] é onde a janela começa e
 * [bar], onde a barra de status termina. O Android entrega à barra os toques feitos sobre ela; por isso a janela
 * continua por [reach] abaixo da barra, para receber o toque que abre os controles. A área de toque tem [touch] de
 * largura, mais que a cápsula, para caber um dedo sem mira.
 */
internal data class CapsuleSpot(val top: Int, val bar: Int, val width: Int, val height: Int, val center: Int, val reach: Int, val touch: Int)

/** Um dedo precisa de uns 48 dp; com menos altura que isso, a faixa não tira dos outros apps os botões do alto. */
private const val REACH_DP = 36
private const val TOUCH_DP = 152

/** [camera] é o recorte da tela que fica no meio do alto, se houver: a capa e as barrinhas ficam dos lados dele. */
internal fun capsuleSpot(bar: Int, density: Float, camera: Rect?): CapsuleSpot {
    fun dp(value: Int) = (value * density).toInt()
    // Um recorte largo ocupa o espaço dos ícones, e uma barra muito baixa não comporta a cápsula: aí ela fica logo abaixo.
    if (bar < dp(20) || camera != null && camera.width() > dp(60)) return CapsuleSpot(bar, bar, dp(104), dp(34), dp(17), dp(16), dp(TOUCH_DP))
    val height = (bar - dp(6)).coerceAtMost(dp(30))
    val center = (camera?.centerY() ?: (bar / 2)).coerceIn(height / 2, bar - height / 2)
    val width = maxOf(dp(74), (camera?.width() ?: 0) + dp(54))
    return CapsuleSpot(0, bar, width, height, center, dp(REACH_DP), maxOf(dp(TOUCH_DP), width))
}

private fun capsuleSpot(context: Context): CapsuleSpot {
    val density = context.resources.displayMetrics.density
    if (Build.VERSION.SDK_INT >= 30) {
        val metrics = context.getSystemService(WindowManager::class.java).maximumWindowMetrics
        val bar = metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
        val camera = metrics.windowInsets.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty && abs(it.centerX() - metrics.bounds.centerX()) < 40 * density }
        return capsuleSpot(bar, density, camera)
    }
    @SuppressLint("InternalInsetResource", "DiscouragedApi")
    val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
    return capsuleSpot(if (id != 0) context.resources.getDimensionPixelSize(id) else (24 * density).toInt(), density, null)
}
