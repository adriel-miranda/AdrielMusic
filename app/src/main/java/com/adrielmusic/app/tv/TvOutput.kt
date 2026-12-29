package com.adrielmusic.app.tv

import android.app.Presentation
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.provider.Settings
import android.view.Display
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Quando o celular está conectado a uma televisão (sem fio ou por cabo), desenha nela uma tela
 * própria em vez da cópia do celular. O som já segue para a televisão pelo próprio Android.
 */
class TvOutput(private val activity: ComponentActivity, private val onChange: (name: String?) -> Unit, private val content: @Composable () -> Unit) :
    DefaultLifecycleObserver, DisplayManager.DisplayListener {
    private val displays = activity.getSystemService(DisplayManager::class.java)
    private var screen: TvPresentation? = null
    var enabled = true
        set(value) { field = value; refresh() }
    val isShowing get() = screen != null

    init { activity.lifecycle.addObserver(this) }

    override fun onCreate(owner: LifecycleOwner) {
        displays.registerDisplayListener(this, null)
        refresh()
    }

    override fun onStart(owner: LifecycleOwner) = refresh()

    override fun onDestroy(owner: LifecycleOwner) {
        displays.unregisterDisplayListener(this)
        close()
    }

    override fun onDisplayAdded(displayId: Int) = refresh()
    override fun onDisplayRemoved(displayId: Int) = refresh()

    override fun onDisplayChanged(displayId: Int) {
        // A resolução da televisão pode mudar depois de conectada; a janela antiga ficaria no tamanho errado.
        val shown = screen ?: return refresh()
        if (shown.display.displayId == displayId && !shown.fits()) { close(); refresh() }
    }

    private fun refresh() {
        val tv = if (enabled) displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull { it.isValid && it.state != Display.STATE_OFF } else null
        if (tv?.displayId == screen?.display?.displayId) return
        close()
        if (tv == null) return onChange(null)
        val next = TvPresentation(activity, tv, content)
        try {
            next.show()
        } catch (_: WindowManager.InvalidDisplayException) {
            // A televisão foi desligada neste instante.
            return onChange(null)
        }
        screen = next
        // O Android encerra a transmissão sem fio quando a tela do celular apaga.
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onChange(tv.name)
    }

    private fun close() {
        screen?.dismiss()
        screen = null
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        /** Abre a lista de televisões do celular. O nome dessa tela muda conforme a marca. */
        fun openPicker(context: Context): Boolean =
            listOf("com.samsung.wfd.LAUNCH_WFD_PICKER_DLG", Settings.ACTION_CAST_SETTINGS, "android.settings.WIFI_DISPLAY_SETTINGS").any { action ->
                try {
                    context.startActivity(Intent(action))
                    true
                } catch (_: ActivityNotFoundException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
    }
}

/** Continua viva com o app em segundo plano, por isso tem o próprio ciclo de vida. */
private class TvPresentation(context: Context, display: Display, private val content: @Composable () -> Unit) : Presentation(context, display), SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val mode = display.mode

    @Suppress("DEPRECATION")
    fun fits() = display.isValid && display.mode.physicalWidth == mode.physicalWidth && display.mode.physicalHeight == mode.physicalHeight

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
        window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            setBackgroundDrawableResource(android.R.color.black)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            decorView.setViewTreeLifecycleOwner(this@TvPresentation)
            decorView.setViewTreeSavedStateRegistryOwner(this@TvPresentation)
        }
        setContentView(ComposeView(context).apply { setContent { content() } })
    }

    override fun dismiss() {
        registry.currentState = Lifecycle.State.DESTROYED
        super.dismiss()
    }
}
