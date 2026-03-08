package com.proxydroid.scanner

import android.util.Log
import com.proxydroid.state.AlertSeverity
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

// ─────────────────────────────────────────────────────────────────────────────
//  SqliScanner — passive, read-only SQL injection detector.
//
//  AUDIT FIXES v2:
//  [MEDIUM-10] Body truncated to SCAN_BODY_LIMIT (64 KB) before any regex work.
//              Prevents IO thread stalls on 10 MB aggregated request bodies.
//              URL parameters are always scanned in full (they are short by spec).
// ─────────────────────────────────────────────────────────────────────────────

data class ScanResult(
    val detected: Boolean,
    val severity: AlertSeverity,
    val matchedPattern: String?,
    val detail: String?
)

object SqliScanner {

    private const val TAG            = "SqliScanner"
    // [FIX MEDIUM-10] Hard limit: regex engine sees at most 64 KB of body content
    private const val SCAN_BODY_LIMIT = 64 * 1024   // 64 KB

    // ── Signature table ───────────────────────────────────────────────────────

    private data class Signature(
        val name: String,
        val pattern: Regex,
        val severity: AlertSeverity
    )

    private val signatures: List<Signature> = listOf(
        Signature("UNION SELECT",
            Regex("""(?i)\bunion\b.{0,20}\bselect\b"""),
            AlertSeverity.CRITICAL),

        Signature("Boolean Blind OR",
            Regex("""(?i)\bor\b\s+['"]?\d+['"]?\s*=\s*['"]?\d+['"]?"""),
            AlertSeverity.WARNING),

        Signature("Boolean Blind AND",
            Regex("""(?i)\band\b\s+['"]?\d+['"]?\s*=\s*['"]?\d+['"]?"""),
            AlertSeverity.WARNING),

        Signature("Time-based (SLEEP/WAITFOR)",
            Regex("""(?i)\b(sleep|waitfor\s+delay|pg_sleep|benchmark)\s*\("""),
            AlertSeverity.CRITICAL),

        Signature("Stacked Queries",
            Regex(""";\s*(select|insert|update|delete|drop|create|alter)\b""", RegexOption.IGNORE_CASE),
            AlertSeverity.CRITICAL),

        Signature("Error-based (extractvalue/updatexml)",
            Regex("""(?i)\b(extractvalue|updatexml|exp|floor|rand)\s*\("""),
            AlertSeverity.CRITICAL),

        Signature("SQL Comment",
            Regex("""(/\*.*?\*/|--\s|#\s*${'$'})"""),
            AlertSeverity.WARNING),

        Signature("Quote + Tautology",
            Regex("""'[^']*'\s*(?:or|and)\s*'[^']*'""", RegexOption.IGNORE_CASE),
            AlertSeverity.CRITICAL),

        Signature("Information Schema",
            Regex("""(?i)\binformation_schema\b"""),
            AlertSeverity.WARNING),

        Signature("System Tables",
            Regex("""(?i)\b(sysobjects|syscolumns|sys\.tables|pg_tables|sqlite_master)\b"""),
            AlertSeverity.WARNING),

        Signature("File Read/Write",
            Regex("""(?i)\b(load_file|into\s+outfile|into\s+dumpfile)\b"""),
            AlertSeverity.CRITICAL),

        Signature("xp_cmdshell",
            Regex("""(?i)\bxp_cmdshell\b"""),
            AlertSeverity.CRITICAL),

        Signature("Hex Encoding",
            Regex("""0x[0-9a-fA-F]{4,}"""),
            AlertSeverity.WARNING),

        Signature("CHAR() Obfuscation",
            Regex("""(?i)\bchar\s*\(\s*\d+"""),
            AlertSeverity.WARNING),

        Signature("CAST/CONVERT Injection",
            Regex("""(?i)\b(cast|convert)\s*\(.*\bselect\b"""),
            AlertSeverity.CRITICAL)
    )

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Passively scans a request URL + body for SQLi patterns.
     *
     * Called from the Netty IO thread — must not block.
     * [FIX MEDIUM-10] Body is capped at SCAN_BODY_LIMIT to keep regex O(N) bounded.
     *
     * @param url  Full request URL including query string.
     * @param body Raw request body; may be null.
     */
    fun scan(url: String, body: String?): ScanResult {
        val targets = mutableListOf<String>()

        // URL query params: always scan in full (query strings are short)
        extractQueryValues(url).forEach { targets.add(it) }

        // Body: scan only up to SCAN_BODY_LIMIT to prevent IO thread stall
        body?.let { raw ->
            val bounded = if (raw.length > SCAN_BODY_LIMIT) {
                Log.d(TAG, "Body truncated for scan: ${raw.length} → $SCAN_BODY_LIMIT chars")
                raw.substring(0, SCAN_BODY_LIMIT)
            } else raw

            if (bounded.contains('=') && !bounded.trimStart().startsWith('{')) {
                extractQueryValues("?$bounded").forEach { targets.add(it) }
            } else {
                targets.add(bounded)
            }
        }

        for (target in targets) {
            for (sig in signatures) {
                if (sig.pattern.containsMatchIn(target)) {
                    Log.w(TAG, "SQLi [${sig.name}]: ${target.take(80)}")
                    return ScanResult(
                        detected       = true,
                        severity       = sig.severity,
                        matchedPattern = sig.name,
                        detail         = "${sig.name} in: ${target.take(80)}"
                    )
                }
            }
        }
        return ScanResult(detected = false, severity = AlertSeverity.INFO, null, null)
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun extractQueryValues(url: String): List<String> {
        val qIdx = url.indexOf('?')
        if (qIdx == -1) return emptyList()
        val result = mutableListOf<String>()
        url.substring(qIdx + 1).split('&').forEach { pair ->
            val eqIdx = pair.indexOf('=')
            if (eqIdx >= 0) {
                val raw = pair.substring(eqIdx + 1)
                decode(raw)?.let { decoded ->
                    result.add(decoded)
                    // Double-decode: detect bypass attempts via nested URL encoding
                    decode(decoded)?.takeIf { it != decoded }?.let { result.add(it) }
                } ?: result.add(raw)
            }
        }
        return result
    }

    private fun decode(s: String): String? = try {
        URLDecoder.decode(s, StandardCharsets.UTF_8.name())
    } catch (_: Exception) { null }
}
