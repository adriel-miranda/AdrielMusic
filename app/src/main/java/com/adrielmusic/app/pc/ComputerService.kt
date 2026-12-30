package com.adrielmusic.app.pc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.adrielmusic.app.AdrielMusicApp
import com.adrielmusic.app.MainActivity
import com.adrielmusic.app.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

/** Mantém o celular atendendo o computador, mesmo com a tela apagada, até o usuário desligar. */
class ComputerService : Service() {
    private val app get() = application as AdrielMusicApp
    private var server: HttpServer? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var sleep: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_OFF) app.computers.setEnabled(false)
        // Mesmo para desligar, quem foi iniciado em primeiro plano precisa se apresentar antes.
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION, notification(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
            )
        } catch (_: Exception) {
            // Reiniciado pelo sistema em um momento em que ele não permite: volta quando o app for aberto.
            stopSelf()
            return START_NOT_STICKY
        }
        if (!app.computers.enabled.value) { stopSelf(); return START_NOT_STICKY }
        if (server == null) start()
        return START_STICKY
    }

    private fun start() {
        val api = ComputerApi(app, onUse = { app.scope.launch { stayAwake() } })
        val created = HttpServer(api::handle)
        try {
            _port.value = PORTS.firstNotNullOf { port -> try { created.start(port) } catch (_: IOException) { null } }
            server = created
        } catch (_: NoSuchElementException) {
            _port.value = FAILED
        }
    }

    /** Sem o computador por perto, o celular volta a dormir normalmente e não gasta bateria. */
    private fun stayAwake() {
        if (server == null) return
        if (wake == null) {
            wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "adrielmusic:computador").apply { setReferenceCounted(false) }
            @Suppress("DEPRECATION") // O modo novo só funciona com o app aberto na tela.
            wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "adrielmusic:computador")?.apply { setReferenceCounted(false) }
        }
        wake?.acquire(AWAKE_MS)
        wifi?.acquire()
        sleep?.cancel()
        sleep = app.scope.launch { delay(AWAKE_MS); release() }
    }

    private fun release() {
        runCatching { if (wake?.isHeld == true) wake?.release() }
        runCatching { if (wifi?.isHeld == true) wifi?.release() }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Ouvir no computador", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val off = PendingIntent.getService(this, 2, Intent(this, ComputerService::class.java).setAction(ACTION_OFF), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_computer).setContentTitle("Ouvir no computador")
            .setContentText("Ligado. Suas músicas tocam no computador pelo Wi-Fi.").setContentIntent(open).setOngoing(true).setSilent(true)
            .addAction(0, "Desligar", off).build()
    }

    override fun onDestroy() {
        server?.close()
        server = null
        _port.value = null
        sleep?.cancel()
        release()
        super.onDestroy()
    }

    companion object {
        /** O programa do computador procura nestas portas. */
        val PORTS = listOf(47_800, 47_801)
        const val FAILED = -1
        private const val ACTION_OFF = "desligar"
        private const val CHANNEL = "computador"
        private const val NOTIFICATION = 7
        private const val AWAKE_MS = 6 * 60_000L

        private val _port = MutableStateFlow<Int?>(null)
        /** Porta em uso; nula com a função desligada, [FAILED] se não foi possível abrir. */
        val port = _port.asStateFlow()

        /** Chamado com o app aberto, que é quando o sistema permite iniciar. */
        fun update(context: Context, on: Boolean) {
            val intent = Intent(context, ComputerService::class.java)
            if (on) runCatching { ContextCompat.startForegroundService(context, intent) } else context.stopService(intent)
        }
    }
}
