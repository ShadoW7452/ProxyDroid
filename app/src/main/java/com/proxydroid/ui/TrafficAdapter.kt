package com.proxydroid.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.proxydroid.R
import com.proxydroid.state.AlertSeverity
import com.proxydroid.state.TrafficEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ─────────────────────────────────────────────────────────────────────────────
//  TrafficAdapter – displays intercepted HTTP/HTTPS traffic entries
// ─────────────────────────────────────────────────────────────────────────────

class TrafficAdapter : ListAdapter<TrafficEntry, TrafficAdapter.TrafficViewHolder>(DIFF_CALLBACK) {

    companion object {
        private val DIFF_CALLBACK = object : DiffUtil.ItemCallback<TrafficEntry>() {
            override fun areItemsTheSame(a: TrafficEntry, b: TrafficEntry) = a.id == b.id
            override fun areContentsTheSame(a: TrafficEntry, b: TrafficEntry) = a == b
        }
        private val TIME_FORMAT = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())
    }

    inner class TrafficViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvMethod: TextView     = view.findViewById(R.id.tvMethod)
        val tvHost: TextView       = view.findViewById(R.id.tvHost)
        val tvPath: TextView       = view.findViewById(R.id.tvPath)
        val tvStatus: TextView     = view.findViewById(R.id.tvStatus)
        val tvTime: TextView       = view.findViewById(R.id.tvTime)
        val tvSize: TextView       = view.findViewById(R.id.tvSize)
        val tvAlert: TextView      = view.findViewById(R.id.tvAlert)
        val tvDuration: TextView   = view.findViewById(R.id.tvDuration)
        val tvHttps: TextView      = view.findViewById(R.id.tvHttps)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TrafficViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_traffic, parent, false)
        return TrafficViewHolder(view)
    }

    override fun onBindViewHolder(holder: TrafficViewHolder, position: Int) {
        val entry = getItem(position)

        holder.tvMethod.text = entry.method
        holder.tvHost.text   = entry.host
        holder.tvPath.text   = entry.path.take(60)
        holder.tvStatus.text = if (entry.statusCode > 0) entry.statusCode.toString() else "—"
        holder.tvTime.text   = TIME_FORMAT.format(Date(entry.timestamp))
        holder.tvSize.text   = formatBytes(entry.responseSize)
        holder.tvDuration.text = "${entry.durationMs}ms"
        holder.tvHttps.text  = if (entry.isHttps) "HTTPS" else "HTTP"
        holder.tvHttps.setTextColor(if (entry.isHttps) Color.parseColor("#4CAF50") else Color.parseColor("#9E9E9E"))

        // Method colour
        holder.tvMethod.setTextColor(
            when (entry.method) {
                "GET"    -> Color.parseColor("#64B5F6")
                "POST"   -> Color.parseColor("#81C784")
                "PUT"    -> Color.parseColor("#FFB74D")
                "DELETE" -> Color.parseColor("#E57373")
                else     -> Color.parseColor("#CE93D8")
            }
        )

        // Status colour
        holder.tvStatus.setTextColor(
            when {
                entry.statusCode in 200..299 -> Color.parseColor("#81C784")
                entry.statusCode in 300..399 -> Color.parseColor("#FFB74D")
                entry.statusCode in 400..499 -> Color.parseColor("#E57373")
                entry.statusCode >= 500      -> Color.parseColor("#CF6679")
                else                         -> Color.parseColor("#9E9E9E")
            }
        )

        // SQLi alert
        if (entry.sqliDetected) {
            holder.tvAlert.visibility = View.VISIBLE
            holder.tvAlert.text = "⚠ ${entry.alertDetail ?: "SQLi Detected"}"
            holder.tvAlert.setTextColor(
                when (entry.alertSeverity) {
                    AlertSeverity.CRITICAL -> Color.parseColor("#FF5252")
                    AlertSeverity.WARNING  -> Color.parseColor("#FFD740")
                    AlertSeverity.INFO     -> Color.parseColor("#69F0AE")
                }
            )
            holder.itemView.setBackgroundColor(Color.parseColor("#1A1A2E"))
        } else {
            holder.tvAlert.visibility = View.GONE
            holder.itemView.setBackgroundColor(Color.TRANSPARENT)
        }
    }

    private fun formatBytes(bytes: Long): String = when {
        bytes < 1024           -> "${bytes}B"
        bytes < 1024 * 1024    -> "${"%.1f".format(bytes / 1024.0)}KB"
        else                   -> "${"%.1f".format(bytes / (1024.0 * 1024))}MB"
    }
}
