package com.deeper.download.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FilePresent
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.core.FileCategory
import com.deeper.download.core.HOLD_REASON_WIFI_ONLY
import com.deeper.download.engine.DownloadStatus

@Composable
fun DeeperLogo(size: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.deeper_logo), contentDescription = null, modifier = modifier.size(size))
}

fun categoryIcon(category: FileCategory): ImageVector = when (category) {
    FileCategory.VIDEO -> Icons.Rounded.Movie
    FileCategory.AUDIO -> Icons.Rounded.MusicNote
    FileCategory.DOCUMENT -> Icons.Rounded.Description
    FileCategory.IMAGE -> Icons.Rounded.Image
    FileCategory.ARCHIVE -> Icons.Rounded.Archive
    FileCategory.APK -> Icons.Rounded.Android
    FileCategory.TORRENT -> Icons.Rounded.SwapVert
    FileCategory.OTHER -> Icons.Rounded.FilePresent
}

fun categoryLabel(category: FileCategory): Int = when (category) {
    FileCategory.VIDEO -> R.string.cat_video
    FileCategory.AUDIO -> R.string.cat_audio
    FileCategory.DOCUMENT -> R.string.cat_document
    FileCategory.IMAGE -> R.string.cat_image
    FileCategory.ARCHIVE -> R.string.cat_archive
    FileCategory.APK -> R.string.cat_apk
    FileCategory.TORRENT -> R.string.cat_torrent
    FileCategory.OTHER -> R.string.cat_other
}

/** A square badge with the file-type icon. Colour is restrained: only video/torrent and audio carry an accent. */
@Composable
fun FileTypeBadge(category: FileCategory, size: Dp = 44.dp) {
    val c = Deeper.colors
    val (bg, fg) = when (category) {
        FileCategory.VIDEO, FileCategory.TORRENT -> c.primaryContainer to c.primary
        FileCategory.AUDIO -> c.secondaryContainer to c.secondary
        else -> c.surfaceVariant to c.textSecondary
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Brush.linearGradient(listOf(bg, bg.copy(alpha = 0.55f)))).border(BorderWidth.hairline, fg.copy(alpha = 0.18f), RoundedCornerShape(size * 0.28f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(categoryIcon(category), contentDescription = stringResource(categoryLabel(category)), tint = fg, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun statusColor(status: DownloadStatus): Color {
    val c = Deeper.colors
    return when (status) {
        DownloadStatus.DOWNLOADING -> c.primary
        DownloadStatus.COMPLETED -> c.success
        DownloadStatus.FAILED -> c.error
        DownloadStatus.WAITING_NETWORK -> c.warning
        DownloadStatus.SAVING -> c.info
        DownloadStatus.PAUSED, DownloadStatus.QUEUED -> c.textSecondary
    }
}

fun statusLabel(status: DownloadStatus): Int = when (status) {
    DownloadStatus.DOWNLOADING -> R.string.status_downloading
    DownloadStatus.PAUSED -> R.string.status_paused
    DownloadStatus.QUEUED -> R.string.status_queued
    DownloadStatus.COMPLETED -> R.string.status_completed
    DownloadStatus.FAILED -> R.string.status_failed
    DownloadStatus.WAITING_NETWORK -> R.string.status_waiting_network
    DownloadStatus.SAVING -> R.string.status_saving
}

/** Label explaining why a setting holds a download back, or null when it is not held. */
fun holdReasonLabel(holdReason: String?): Int? = when (holdReason) {
    HOLD_REASON_WIFI_ONLY -> R.string.hold_wifi_only
    else -> null
}

/** Draws recent speed as a soft line with a faint fill. A flat baseline when nothing is moving. */
@Composable
fun Sparkline(samples: List<Long>, modifier: Modifier = Modifier, height: Dp = 56.dp) {
    val c = Deeper.colors
    val line = c.primary
    val fill = c.primary.copy(alpha = 0.16f)
    val baseline = c.border
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w = size.width
        val h = size.height
        val pad = 3.dp.toPx()
        val max = (samples.maxOrNull() ?: 0L).coerceAtLeast(1L).toFloat()
        if (samples.size < 2 || samples.all { it == 0L }) {
            drawLine(baseline, Offset(0f, h - pad), Offset(w, h - pad), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            return@Canvas
        }
        val step = w / (samples.size - 1)
        fun y(v: Long) = h - pad - (v / max) * (h - pad * 2)
        val path = Path()
        samples.forEachIndexed { i, v ->
            val x = i * step
            if (i == 0) path.moveTo(x, y(v)) else path.lineTo(x, y(v))
        }
        val area = Path().apply {
            addPath(path)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(fill, Color.Transparent)))
        drawPath(path, line, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Rounded surface used for cards: separated by colour and a hairline border instead of shadows. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val c = Deeper.colors
    Column(
        modifier
            .clip(MaterialTheme.shapes.large)
            .background(c.surface)
            .border(1.dp, c.border, MaterialTheme.shapes.large),
    ) { content() }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, action: @Composable (() -> Unit)? = null) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(112.dp).clip(androidx.compose.foundation.shape.CircleShape).background(heroBrush()), contentAlignment = Alignment.Center) { DeeperLogo(64.dp) }
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = Deeper.colors.textPrimary, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Deeper.colors.textSecondary, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(4.dp))
            action()
        }
    }
}

/** A smaller empty state for bottom sheets: logo, title and body, without taking the whole screen. */
@Composable
fun EmptyStateCompact(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        DeeperLogo(48.dp)
        Text(title, style = MaterialTheme.typography.titleMedium, color = Deeper.colors.textPrimary, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = Deeper.colors.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = Deeper.colors.primary,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

@Composable
fun ComingSoonScreen(title: String, body: String) {
    EmptyState(title = title, body = body)
}

@Composable
fun LabeledValue(label: String, value: String, modifier: Modifier = Modifier, numeric: Boolean = true) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Deeper.colors.textSecondary)
        Text(
            value,
            style = if (numeric) MaterialTheme.typography.titleMedium.merge(NumberStyle) else MaterialTheme.typography.titleMedium,
            color = Deeper.colors.textPrimary,
        )
    }
}
