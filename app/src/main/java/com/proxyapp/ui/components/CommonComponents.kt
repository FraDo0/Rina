package com.proxyapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Extension modifier to dismiss keyboard / clear focus when tapping blank space outside input fields. */
@Composable
fun Modifier.clearFocusOnTap(): Modifier {
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    return this.pointerInput(Unit) {
        detectTapGestures(onTap = {
            focusManager.clearFocus()
        })
    }
}

/** Format IP address respecting user privacy preference (e.g. 192.168.•••.••• or full IP). */
fun formatIp(ip: String, hide: Boolean): String {
    if (!hide || ip.isBlank() || ip == "0.0.0.0" || ip == "Disabled") return ip
    val parts = ip.split(":")
    val rawIp = parts[0]
    val portSuffix = if (parts.size > 1) ":${parts[1]}" else ""

    val octets = rawIp.split(".")
    if (octets.size == 4) {
        return "${octets[0]}.${octets[1]}.•••.•••$portSuffix"
    }
    return "•••.•••.•••.•••$portSuffix"
}

/** A small "metric" card showing a label + a large value + optional subtitle. */
@Composable
fun MetricCard(
    title: String,
    value: String,
    subtitle: String? = null,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = accentColor
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** A small status chip showing running/stopped/starting. */
@Composable
fun StatusChip(running: Boolean, starting: Boolean = false) {
    val (color, label) = when {
        starting -> com.proxyapp.ui.theme.StatusConnecting to "Starting…"
        running  -> com.proxyapp.ui.theme.StatusActive to "Running"
        else     -> com.proxyapp.ui.theme.StatusStopped to "Stopped"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(RoundedCornerShape(50))
                .background(color)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Section header used to group related UI on a screen. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    )
}

/** Format a byte count as a human-readable string. */
fun formatBytes(bytes: Long): String = when {
    bytes < 1024                 -> "$bytes B"
    bytes < 1024 * 1024          -> String.format("%.1f KB", bytes / 1024.0)
    bytes < 1024 * 1024 * 1024   -> String.format("%.1f MB", bytes / (1024.0 * 1024))
    else                         -> String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024))
}

/** Format a byte-per-second rate as a human-readable speed. */
fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

/** Format epoch millis as HH:mm:ss. */
fun formatTime(epoch: Long): String {
    val sdf = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.getDefault())
    return sdf.format(java.util.Date(epoch))
}

/** Format epoch millis as elapsed "5m 12s ago". */
fun formatAgo(epoch: Long, now: Long = System.currentTimeMillis()): String {
    val delta = (now - epoch) / 1000
    val h = delta / 3600
    val m = (delta % 3600) / 60
    val s = delta % 60
    return when {
        h > 0 -> "${h}h ${m}m"
        m > 0 -> "${m}m ${s}s"
        else  -> "${s}s"
    }
}

/** Render a live sparkline curve for bandwidth graphs. */
@Composable
fun SparklineGraph(
    dataPoints: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    if (dataPoints.size < 2) return
    val maxVal = (dataPoints.maxOrNull() ?: 1f).coerceAtLeast(1f)

    androidx.compose.foundation.Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val stepX = width / (dataPoints.size - 1)

        val path = androidx.compose.ui.graphics.Path()
        val fillPath = androidx.compose.ui.graphics.Path()

        dataPoints.forEachIndexed { index, value ->
            val x = index * stepX
            val y = height - ((value / maxVal) * height * 0.85f)
            if (index == 0) {
                path.moveTo(x, y)
                fillPath.moveTo(x, height)
                fillPath.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            if (index == dataPoints.size - 1) {
                fillPath.lineTo(x, height)
                fillPath.close()
            }
        }

        drawPath(
            path = fillPath,
            brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                colors = listOf(lineColor.copy(alpha = 0.35f), Color.Transparent)
            )
        )
        drawPath(
            path = path,
            color = lineColor,
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 2.dp.toPx(),
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        )
    }
}
