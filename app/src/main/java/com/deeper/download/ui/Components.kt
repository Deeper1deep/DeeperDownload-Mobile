package com.deeper.download.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FilePresent
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
        Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(bg),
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
    Box(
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
        DeeperLogo(72.dp)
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
        style = MaterialTheme.typography.titleSmall,
        color = Deeper.colors.textSecondary,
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

// ---- Deeper Premium UI shared components (Phase 2a) ----
// New screens and sheets should build from these instead of hand-rolling the
// same row, chip or banner again. Every component takes its text as a String
// from the caller, so no user-visible literal lives here.

/** The tone of a status chip or banner: the text always carries the meaning, the colour only supports it. */
enum class DeeperStatusTone { Info, Success, Warning, Error, Neutral }

/** The palette colour for a [DeeperStatusTone]. Neutral is secondary text, never an accent. */
@Composable
private fun deeperToneColor(tone: DeeperStatusTone): Color {
    val c = Deeper.colors
    return when (tone) {
        DeeperStatusTone.Info -> c.info
        DeeperStatusTone.Success -> c.success
        DeeperStatusTone.Warning -> c.warning
        DeeperStatusTone.Error -> c.error
        DeeperStatusTone.Neutral -> c.textSecondary
    }
}

/**
 * A card on the Panel pattern (colour + hairline border, never a shadow).
 * [tonal] switches the surface to surfaceVariant for cards sitting on a
 * surface; [onClick] makes the whole card the touch target (at least 48dp
 * tall). Non-clickable cards keep their natural height.
 */
@Composable
fun DeeperCard(
    onClick: (() -> Unit)? = null,
    tonal: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val c = Deeper.colors
    val shape = MaterialTheme.shapes.large
    val base = modifier
        .clip(shape)
        .background(if (tonal) c.surfaceVariant else c.surface)
        .border(DeeperTokens.Hairline, c.border, shape)
    val withClick = if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base
    val sized = if (onClick != null) withClick.heightIn(min = MinTouch) else withClick
    Box(sized) { content() }
}

/**
 * A small status pill: the [text] is always present and carries the meaning,
 * the [tone] colour and optional [icon] only support it. Unlike StatusChip
 * (DownloadDisplay.kt), which is bound to DownloadStatus, this one is generic:
 * use it for torrent phases, protection states and sheet statuses.
 */
@Composable
fun DeeperStatusChip(text: String, tone: DeeperStatusTone, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val color = deeperToneColor(tone)
    Row(
        modifier
            .clip(DeeperTokens.RadiusFull)
            .background(color.copy(alpha = DeeperTokens.TintMedium))
            .padding(horizontal = DeeperTokens.Space8, vertical = DeeperTokens.Space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space4),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(DeeperTokens.IconSmall))
        Text(text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The back + title row duplicated across the detail, files, library and tabs
 * screens: AutoMirrored back arrow, title, trailing [actions], 16dp start
 * padding. Pass [onBack] = null for a header with no back affordance.
 */
@Composable
fun DeeperHeader(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = MinTouch)
            .padding(start = DeeperTokens.Space16, end = DeeperTokens.Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = Deeper.colors.textPrimary,
                )
            }
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = Deeper.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
}

/** The title + close row at the top of every DeeperSheet: title once, one close button, nothing else. */
@Composable
fun SheetHeader(title: String, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().heightIn(min = MinTouch), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = Deeper.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClose) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.action_close),
                tint = Deeper.colors.textSecondary,
            )
        }
    }
}

/**
 * The consolidated info banner (the hand-rolled copies in the settings and
 * browser screens should migrate to this): a soft tone fill, a hairline tone
 * border, an icon and the [text], which always carries the meaning. [icon]
 * overrides the per-tone default icon.
 */
@Composable
fun DeeperInfoBanner(
    text: String,
    tone: DeeperStatusTone = DeeperStatusTone.Info,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val c = Deeper.colors
    val color = deeperToneColor(tone)
    val resolvedIcon = icon ?: when (tone) {
        DeeperStatusTone.Info, DeeperStatusTone.Neutral -> Icons.Rounded.Info
        DeeperStatusTone.Success -> Icons.Rounded.CheckCircle
        DeeperStatusTone.Warning -> Icons.Rounded.WarningAmber
        DeeperStatusTone.Error -> Icons.Rounded.ErrorOutline
    }
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier
            .clip(shape)
            .background(color.copy(alpha = DeeperTokens.TintSoft))
            .border(DeeperTokens.Hairline, color.copy(alpha = DeeperTokens.TintStrong), shape)
            .padding(horizontal = DeeperTokens.Space12, vertical = DeeperTokens.Space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8),
    ) {
        Icon(resolvedIcon, contentDescription = null, tint = color, modifier = Modifier.size(DeeperTokens.IconMedium))
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
    }
}

/**
 * The animated progress bar: [progress] is 0f..1f and eases to each new value.
 * Pass null ONLY when the caller genuinely has no total (unknown-size
 * download): the bar then runs indeterminate instead of faking a percentage.
 */
@Composable
fun DeeperProgressBar(progress: Float?, modifier: Modifier = Modifier, height: Dp = 4.dp) {
    val c = Deeper.colors
    val animated by animateFloatAsState(
        targetValue = (progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = DeeperTokens.ProgressTween,
        label = "deeperProgress",
    )
    val barModifier = modifier.fillMaxWidth().height(height).clip(DeeperTokens.RadiusFull)
    if (progress != null) {
        LinearProgressIndicator(progress = { animated }, modifier = barModifier, color = c.primary, trackColor = c.surfaceVariant)
    } else {
        LinearProgressIndicator(modifier = barModifier, color = c.primary, trackColor = c.surfaceVariant)
    }
}

/**
 * The pre-styled text field: surfaceVariant container, medium shape, Deeper
 * border and label colours. No equivalent wrapper existed (call sites used
 * raw OutlinedTextField); migrate them to this in later phases.
 */
@Composable
fun DeeperTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    val c = Deeper.colors
    val labelContent: @Composable (() -> Unit)? = label?.let { text -> { Text(text) } }
    val placeholderContent: @Composable (() -> Unit)? = placeholder?.let { text -> { Text(text) } }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = labelContent,
        placeholder = placeholderContent,
        singleLine = singleLine,
        enabled = enabled,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        trailingIcon = trailingIcon,
        shape = MaterialTheme.shapes.medium,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = c.surfaceVariant,
            unfocusedContainerColor = c.surfaceVariant,
            disabledContainerColor = c.surfaceVariant,
            focusedTextColor = c.textPrimary,
            unfocusedTextColor = c.textPrimary,
            disabledTextColor = c.textMuted,
            cursorColor = c.primary,
            focusedBorderColor = c.primary,
            unfocusedBorderColor = c.border,
            disabledBorderColor = c.border,
            focusedLabelColor = c.primary,
            unfocusedLabelColor = c.textSecondary,
            focusedPlaceholderColor = c.textMuted,
            unfocusedPlaceholderColor = c.textMuted,
        ),
    )
}

/**
 * A horizontally scrolling row of FilterChip-style options for filters: each
 * option is a label plus an optional count string (already formatted by the
 * caller, shown in tabular numerals). [selected] is the chosen index, or -1
 * for none; [onSelect] receives the tapped index.
 */
@Composable
fun DeeperSegmentedRow(
    options: List<Pair<String, String?>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Deeper.colors
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8),
    ) {
        options.forEachIndexed { index, (label, count) ->
            FilterChip(
                selected = index == selected,
                onClick = { onSelect(index) },
                label = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, maxLines = 1)
                        if (count != null) {
                            Spacer(Modifier.size(DeeperTokens.Space4))
                            Text(count, style = MaterialTheme.typography.labelMedium.merge(NumberStyle), maxLines = 1)
                        }
                    }
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = c.primaryContainer,
                    selectedLabelColor = c.onPrimaryContainer,
                    labelColor = c.textSecondary,
                ),
            )
        }
    }
}
