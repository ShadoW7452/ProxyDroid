package com.proxydroid

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.proxydroid.service.ProxyForegroundService
import com.proxydroid.state.ProxyStats
import com.proxydroid.state.StateOrchestrator
import com.proxydroid.state.TrafficEntry
import com.proxydroid.ui.TrafficAdapter
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// ─────────────────────────────────────────────────────────────────────────────
//  MainActivity – Material3 Dark dashboard
//  Stat cards + toggle + live traffic log
// ─────────────────────────────────────────────────────────────────────────────

class MainActivity : AppCompatActivity() {

    // ── Views ─────────────────────────────────────────────────────────────────
    private lateinit var switchProxy: SwitchMaterial
    private lateinit var tvStatus: TextView
    private lateinit var tvPort: TextView
    private lateinit var tvUptime: TextView
    private lateinit var rvTraffic: RecyclerView
    private lateinit var cardRequests: MaterialCardView
    private lateinit var tvRequestCount: TextView
    private lateinit var cardIntercepted: MaterialCardView
    private lateinit var tvInterceptedCount: TextView
    private lateinit var cardSqli: MaterialCardView
    private lateinit var tvSqliCount: TextView
    private lateinit var cardBytes: MaterialCardView
    private lateinit var tvBytesTransferred: TextView
    private lateinit var cardConnections: MaterialCardView
    private lateinit var tvActiveConnections: TextView
    private lateinit var tvEmptyLog: TextView

    private lateinit var trafficAdapter: TrafficAdapter
    private var proxyPort = 8080

    // ── Permission launcher ───────────────────────────────────────────────────
    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(this, "Notification permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setSupportActionBar(findViewById(R.id.toolbar))

        bindViews()
        setupRecyclerView()
        setupSwitch()
        observeState()
        requestNotificationPermission()
    }

    // ── View binding ──────────────────────────────────────────────────────────

    private fun bindViews() {
        switchProxy          = findViewById(R.id.switchProxy)
        tvStatus             = findViewById(R.id.tvStatus)
        tvPort               = findViewById(R.id.tvPort)
        tvUptime             = findViewById(R.id.tvUptime)
        rvTraffic            = findViewById(R.id.rvTraffic)
        tvEmptyLog           = findViewById(R.id.tvEmptyLog)
        cardRequests         = findViewById(R.id.cardRequests)
        tvRequestCount       = findViewById(R.id.tvRequestCount)
        cardIntercepted      = findViewById(R.id.cardIntercepted)
        tvInterceptedCount   = findViewById(R.id.tvInterceptedCount)
        cardSqli             = findViewById(R.id.cardSqli)
        tvSqliCount          = findViewById(R.id.tvSqliCount)
        cardBytes            = findViewById(R.id.cardBytes)
        tvBytesTransferred   = findViewById(R.id.tvBytesTransferred)
        cardConnections      = findViewById(R.id.cardConnections)
        tvActiveConnections  = findViewById(R.id.tvActiveConnections)
    }

    // ── RecyclerView ──────────────────────────────────────────────────────────

    private fun setupRecyclerView() {
        trafficAdapter = TrafficAdapter()
        rvTraffic.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = trafficAdapter
            setHasFixedSize(true)
        }
    }

    // ── Toggle switch ─────────────────────────────────────────────────────────

    private fun setupSwitch() {
        switchProxy.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                showPortDialog()
            } else {
                stopProxy()
            }
        }
    }

    private fun showPortDialog() {
        val editText = android.widget.EditText(this).apply {
            hint = "Proxy port"
            setText(proxyPort.toString())
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        AlertDialog.Builder(this)
            .setTitle("Start Proxy")
            .setMessage("Configure listening port:")
            .setView(editText)
            .setPositiveButton("Start") { _, _ ->
                val port = editText.text.toString().toIntOrNull()?.coerceIn(1024, 65535) ?: 8080
                proxyPort = port
                startProxy(port)
            }
            .setNegativeButton("Cancel") { _, _ ->
                switchProxy.isChecked = false
            }
            .setCancelable(false)
            .show()
    }

    private fun startProxy(port: Int) {
        tvStatus.text = "Starting…"
        ProxyForegroundService.start(this, port)
        tvPort.text = "Port: $port"
        Toast.makeText(this, "Configure device proxy: 127.0.0.1:$port", Toast.LENGTH_LONG).show()
    }

    private fun stopProxy() {
        tvStatus.text = "Stopped"
        ProxyForegroundService.stop(this)
        StateOrchestrator.reset()
    }

    // ── State observation ─────────────────────────────────────────────────────

    private fun observeState() {
        lifecycleScope.launch {
            StateOrchestrator.stats.collectLatest { stats ->
                updateStatsUI(stats)
            }
        }
        lifecycleScope.launch {
            StateOrchestrator.trafficLog.collectLatest { log ->
                updateTrafficUI(log)
            }
        }
    }

    private fun updateStatsUI(stats: ProxyStats) {
        // Toggle sync (without firing listener)
        switchProxy.setOnCheckedChangeListener(null)
        switchProxy.isChecked = stats.isRunning
        switchProxy.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) showPortDialog() else stopProxy()
        }

        tvStatus.text = if (stats.isRunning) "● Running" else "○ Stopped"
        tvStatus.setTextColor(
            if (stats.isRunning)
                ContextCompat.getColor(this, android.R.color.holo_green_light)
            else
                ContextCompat.getColor(this, android.R.color.holo_red_light)
        )

        tvPort.text    = "Port: ${stats.listenPort}"
        tvUptime.text  = "Uptime: ${formatUptime(stats.uptime)}"
        tvRequestCount.text      = stats.requestCount.toString()
        tvInterceptedCount.text  = stats.interceptedCount.toString()
        tvSqliCount.text         = stats.sqliAlertCount.toString()
        tvBytesTransferred.text  = formatBytes(stats.bytesTransferred)
        tvActiveConnections.text = stats.activeConnections.toString()

        // Highlight SQLi card if alerts present
        cardSqli.strokeColor = if (stats.sqliAlertCount > 0)
            ContextCompat.getColor(this, android.R.color.holo_red_light)
        else
            ContextCompat.getColor(this, R.color.card_stroke)
    }

    private fun updateTrafficUI(log: List<TrafficEntry>) {
        trafficAdapter.submitList(log)
        tvEmptyLog.visibility = if (log.isEmpty()) View.VISIBLE else View.GONE
        rvTraffic.visibility  = if (log.isEmpty()) View.GONE else View.VISIBLE
    }

    // ── Menu ──────────────────────────────────────────────────────────────────

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_clear -> {
                StateOrchestrator.reset()
                true
            }
            R.id.action_about -> {
                showAboutDialog()
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }

    private fun showAboutDialog() {
        AlertDialog.Builder(this)
            .setTitle("ProxyDroid v1.0")
            .setMessage(
                "Explicit HTTP/HTTPS MITM Proxy\n\n" +
                "• Configure your device proxy to 127.0.0.1:PORT\n" +
                "• Install the exported CA certificate from:\n" +
                "  /sdcard/Android/data/com.proxydroid/files/proxydroid_ca.crt\n" +
                "• Traffic is passively scanned for SQLi patterns\n\n" +
                "For authorized security testing only."
            )
            .setPositiveButton("OK", null)
            .show()
    }

    // ── Permissions ───────────────────────────────────────────────────────────

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this, Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun formatUptime(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return "%02d:%02d:%02d".format(h, m, s)
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024           -> "${bytes}B"
        bytes < 1024 * 1024    -> "${"%.1f".format(bytes / 1024.0)}KB"
        bytes < 1024L * 1024 * 1024 -> "${"%.1f".format(bytes / (1024.0 * 1024))}MB"
        else                   -> "${"%.2f".format(bytes / (1024.0 * 1024 * 1024))}GB"
    }
}
