package com.proxydroid.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

// ─────────────────────────────────────────────────────────────────────────────
//  Data models
// ─────────────────────────────────────────────────────────────────────────────

data class ProxyStats(
    val isRunning: Boolean       = false,
    val listenPort: Int          = 8080,
    val requestCount: Long       = 0L,
    val interceptedCount: Long   = 0L,
    val sqliAlertCount: Int      = 0,
    val bytesTransferred: Long   = 0L,
    val activeConnections: Int   = 0,
    val uptime: Long             = 0L   // seconds
)

enum class AlertSeverity { INFO, WARNING, CRITICAL }

data class TrafficEntry(
    val id: Long,
    val timestamp: Long,
    val method: String,
    val host: String,
    val path: String,
    val statusCode: Int,
    val responseSize: Long,
    val durationMs: Long,
    val isHttps: Boolean,
    val sqliDetected: Boolean,
    val alertSeverity: AlertSeverity = AlertSeverity.INFO,
    val alertDetail: String?         = null
)

// ─────────────────────────────────────────────────────────────────────────────
//  StateOrchestrator — thread-safe singleton using a single explicit lock.
//
//  AUDIT FIXES v2:
//  [MEDIUM-11] setRunning() is now @Synchronized to prevent race between
//              setRunning(true) from Netty thread and reset() from UI thread.
//              All @Synchronized methods use the same object monitor (this),
//              so they are mutually exclusive — no partial state possible.
//  [HIGH-06]   addTrafficEntry() is the single source of truth for SQLi counter.
//              incrementSqliAlert() is no longer public — callers must go through
//              addTrafficEntry() to avoid double-counting.
// ─────────────────────────────────────────────────────────────────────────────

object StateOrchestrator {

    private val _stats      = MutableStateFlow(ProxyStats())
    val stats: StateFlow<ProxyStats> = _stats.asStateFlow()

    private val _trafficLog = MutableStateFlow<List<TrafficEntry>>(emptyList())
    val trafficLog: StateFlow<List<TrafficEntry>> = _trafficLog.asStateFlow()

    private val _alerts     = MutableStateFlow<List<String>>(emptyList())
    val alerts: StateFlow<List<String>> = _alerts.asStateFlow()

    private val entryCounter = AtomicLong(0L)

    // ── Running state ─────────────────────────────────────────────────────────

    // [FIX MEDIUM-11] Added @Synchronized — prevents race between setRunning(true/false)
    // calls arriving from the Netty EventLoop and the UI coroutine.
    @Synchronized
    fun setRunning(running: Boolean, port: Int = 8080) {
        _stats.value = _stats.value.copy(isRunning = running, listenPort = port)
        if (!running) resetCounters()
    }

    // ── Counters ──────────────────────────────────────────────────────────────

    @Synchronized
    fun incrementRequest() {
        _stats.value = _stats.value.copy(requestCount = _stats.value.requestCount + 1)
    }

    @Synchronized
    fun incrementIntercepted() {
        _stats.value = _stats.value.copy(interceptedCount = _stats.value.interceptedCount + 1)
    }

    // [FIX HIGH-06] Made private — only addTrafficEntry() calls this.
    // External code previously calling incrementSqliAlert() would double-count.
    @Synchronized
    private fun incrementSqliAlert() {
        _stats.value = _stats.value.copy(sqliAlertCount = _stats.value.sqliAlertCount + 1)
    }

    @Synchronized
    fun addBytes(bytes: Long) {
        _stats.value = _stats.value.copy(bytesTransferred = _stats.value.bytesTransferred + bytes)
    }

    @Synchronized
    fun setActiveConnections(count: Int) {
        _stats.value = _stats.value.copy(activeConnections = count)
    }

    @Synchronized
    fun setUptime(seconds: Long) {
        _stats.value = _stats.value.copy(uptime = seconds)
    }

    // ── Traffic log ───────────────────────────────────────────────────────────

    @Synchronized
    fun addTrafficEntry(entry: TrafficEntry) {
        val current = _trafficLog.value.toMutableList()
        current.add(0, entry)
        _trafficLog.value = if (current.size > 1000) current.subList(0, 1000) else current

        if (entry.sqliDetected) {
            // [FIX HIGH-06] Single canonical location for SQLi count increment
            incrementSqliAlert()
            pushAlert("[SQLi][${entry.alertSeverity}] ${entry.method} ${entry.host}${entry.path} — ${entry.alertDetail}")
        }
    }

    fun buildEntry(
        method: String,
        host: String,
        path: String,
        statusCode: Int,
        responseSize: Long,
        durationMs: Long,
        isHttps: Boolean,
        sqliDetected: Boolean,
        alertSeverity: AlertSeverity = AlertSeverity.INFO,
        alertDetail: String? = null
    ): TrafficEntry = TrafficEntry(
        id            = entryCounter.incrementAndGet(),
        timestamp     = System.currentTimeMillis(),
        method        = method,
        host          = host,
        path          = path,
        statusCode    = statusCode,
        responseSize  = responseSize,
        durationMs    = durationMs,
        isHttps       = isHttps,
        sqliDetected  = sqliDetected,
        alertSeverity = alertSeverity,
        alertDetail   = alertDetail
    )

    // ── Alerts ────────────────────────────────────────────────────────────────

    @Synchronized
    private fun pushAlert(message: String) {
        val current = _alerts.value.toMutableList()
        current.add(0, message)
        _alerts.value = if (current.size > 100) current.subList(0, 100) else current
    }

    // ── Reset ─────────────────────────────────────────────────────────────────

    @Synchronized
    fun reset() {
        _trafficLog.value = emptyList()
        _alerts.value     = emptyList()
        entryCounter.set(0L)
        resetCounters()
    }

    // Shared between reset() and setRunning(false) — both already hold the monitor
    private fun resetCounters() {
        _stats.value = _stats.value.copy(
            requestCount    = 0L,
            interceptedCount = 0L,
            sqliAlertCount  = 0,
            bytesTransferred = 0L,
            activeConnections = 0,
            uptime          = 0L
        )
    }
}
