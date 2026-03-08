package com.proxydroid.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.proxydroid.MainActivity
import com.proxydroid.R
import com.proxydroid.proxy.CertificateAuthority
import com.proxydroid.proxy.ProxyEngine
import com.proxydroid.state.StateOrchestrator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

// ─────────────────────────────────────────────────────────────────────────────
//  ProxyForegroundService
//
//  AUDIT FIXES v2:
//  [MEDIUM-12] AtomicBoolean 'isStopping' guard prevents concurrent double-stop
//              when onDestroy() fires simultaneously with ACTION_STOP intent.
//  [LOW-15]    WakeLock timeout extended to 12 hours (from 1 h) for long sessions.
//              Proxy use cases legitimately run for hours during pentest engagements.
// ─────────────────────────────────────────────────────────────────────────────

class ProxyForegroundService : LifecycleService() {

    companion object {
        private const val TAG             = "ProxyForegroundService"
        const val CHANNEL_ID              = "proxydroid_channel"
        const val NOTIFICATION_ID         = 1001
        const val ACTION_START            = "com.proxydroid.ACTION_START"
        const val ACTION_STOP             = "com.proxydroid.ACTION_STOP"
        const val EXTRA_PORT              = "extra_port"
        private const val DEFAULT_PORT    = 8080
        // [FIX LOW-15] Extended to cover a full pentest session
        private const val WAKELOCK_TIMEOUT_MS = 12L * 60 * 60 * 1000   // 12 hours

        fun start(context: Context, port: Int = DEFAULT_PORT) {
            val intent = Intent(context, ProxyForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_PORT, port)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, ProxyForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    private var proxyEngine: ProxyEngine?    = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var uptimeJob: Job?              = null
    private var startTime: Long              = 0L

    // [FIX MEDIUM-12] Atomic flag prevents double-stop race between onDestroy()
    // and ACTION_STOP intent arriving at the same time.
    private val isStopping = AtomicBoolean(false)

    // ── Service lifecycle ─────────────────────────────────────────────────────

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START -> {
                val port = intent.getIntExtra(EXTRA_PORT, DEFAULT_PORT)
                startForeground(NOTIFICATION_ID, buildNotification("Starting…"))
                launchProxy(port)
            }
            ACTION_STOP -> stopProxy()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent): IBinder? {
        super.onBind(intent)
        return null
    }

    override fun onDestroy() {
        super.onDestroy()
        stopProxy()  // Guard inside stopProxy() prevents double-execution
    }

    // ── Proxy start/stop ──────────────────────────────────────────────────────

    private fun launchProxy(port: Int) {
        // Reset stopping flag when starting fresh
        isStopping.set(false)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                acquireWakeLock()
                val ca = CertificateAuthority(applicationContext)
                ca.initialize()

                val engine = ProxyEngine(ca, port)
                proxyEngine = engine
                engine.start()   // Use local val — no force-unwrap needed
                startTime = System.currentTimeMillis()

                withContext(Dispatchers.Main) {
                    updateNotification("Running on port $port")
                    startUptimeTicker()
                }
                Log.i(TAG, "Proxy started on port $port")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to start proxy: ${e.message}", e)
                withContext(Dispatchers.Main) {
                    updateNotification("Error: ${e.message?.take(60)}")
                    StateOrchestrator.setRunning(false)
                }
            }
        }
    }

    private fun stopProxy() {
        // [FIX MEDIUM-12] CAS ensures only one caller proceeds
        if (!isStopping.compareAndSet(false, true)) {
            Log.d(TAG, "Stop already in progress — skipping duplicate call")
            return
        }

        uptimeJob?.cancel()
        uptimeJob = null

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                proxyEngine?.stop()
                proxyEngine = null
            } catch (e: Exception) {
                Log.w(TAG, "Stop error: ${e.message}")
            } finally {
                releaseWakeLock()
                withContext(Dispatchers.Main) {
                    StateOrchestrator.setRunning(false)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    // ── Uptime ticker ─────────────────────────────────────────────────────────

    private fun startUptimeTicker() {
        uptimeJob?.cancel()
        uptimeJob = lifecycleScope.launch {
            while (isActive) {
                val seconds = (System.currentTimeMillis() - startTime) / 1000
                StateOrchestrator.setUptime(seconds)
                delay(1_000L)
            }
        }
    }

    // ── Notification ──────────────────────────────────────────────────────────

    private fun createNotificationChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "ProxyDroid Proxy Service",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "ProxyDroid MITM Proxy foreground service"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(status: String): Notification {
        val openPi = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 1,
            Intent(this, ProxyForegroundService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("ProxyDroid")
            .setContentText(status)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_delete, "Stop", stopPi)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun updateNotification(status: String) {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(status))
    }

    // ── WakeLock ──────────────────────────────────────────────────────────────

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return   // Already held; no double-acquire
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "ProxyDroid:ProxyWakeLock"
        ).also {
            it.acquire(WAKELOCK_TIMEOUT_MS)  // [FIX LOW-15] 12 h for long pentest sessions
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }
}
