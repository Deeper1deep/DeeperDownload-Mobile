package com.deeper.download.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deeper.download.R

// ---------------------------------------------------------------------------
// Design tokens. New and redesigned UI takes its spacing, radii, icon sizes and
// tints from here instead of scattering literals through individual screens.
// Colours stay in Theme.kt (Deeper.colors) so the accent system keeps working.
// ---------------------------------------------------------------------------

/** Spacing scale (4-pt grid). */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** Corner radii. Material shapes in Theme.kt use the same values. */
object Radii {
    val sm = 10.dp
    val md = 14.dp
    val lg = 18.dp
    val xl = 24.dp
}

/** Icon sizes. */
object IconSizes {
    val sm = 16.dp
    val md = 20.dp
    val lg = 24.dp
    val xl = 48.dp
}

/** Border widths. */
object BorderWidth {
    val hairline = 1.dp
    val selected = 1.5.dp
}

/** Alpha values for coloured tints laid over a surface. */
object TintAlpha {
    const val subtle = 0.10f
    const val normal = 0.14f
    const val strong = 0.18f
}

/** Selected/unselected colours shared by every filter chip in the app. */
@Composable
fun deeperChipColors(): SelectableChipColors {
    val c = Deeper.colors
    return FilterChipDefaults.filterChipColors(
        selectedContainerColor = c.primaryContainer,
        selectedLabelColor = c.onPrimaryContainer,
        labelColor = c.textSecondary,
    )
}

/**
 * The app's card: a surface with a hairline border. [selected] adds the accent container colour
 * and a stronger accent border (used by multi-select). When [onClick] is set the whole card is the target.
 */
@Composable
fun DeeperCard(
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val c = Deeper.colors
    val shape = MaterialTheme.shapes.large
    val base = modifier
        .clip(shape)
        .background(if (selected) c.primaryContainer else c.surface)
        .border(if (selected) BorderWidth.selected else BorderWidth.hairline, if (selected) c.primary else c.border, shape)
    Box(if (onClick != null) base.clickable(onClick = onClick) else base) { content() }
}

enum class BannerTone { INFO, SUCCESS, WARNING, ERROR }

/** An inline notice. The text carries the meaning; icon and tint only support it. */
@Composable
fun InfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    tone: BannerTone = BannerTone.INFO,
    icon: ImageVector? = null,
    action: @Composable (RowScope.() -> Unit)? = null,
) {
    val c = Deeper.colors
    val color: Color = when (tone) {
        BannerTone.INFO -> c.info
        BannerTone.SUCCESS -> c.success
        BannerTone.WARNING -> c.warning
        BannerTone.ERROR -> c.error
    }
    val glyph = icon ?: when (tone) {
        BannerTone.INFO -> Icons.Rounded.Info
        BannerTone.SUCCESS -> Icons.Rounded.CheckCircle
        BannerTone.WARNING -> Icons.Rounded.WarningAmber
        BannerTone.ERROR -> Icons.Rounded.ErrorOutline
    }
    Row(
        modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(color.copy(alpha = TintAlpha.normal))
            .padding(horizontal = Spacing.md, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(glyph, contentDescription = null, tint = color, modifier = Modifier.size(IconSizes.md))
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
        )
        if (action != null) action()
    }
}

/** Header for full-screen pages: back arrow (mirrors in RTL), title, optional actions. */
@Composable
fun ScreenHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = Deeper.colors
    Row(
        modifier.fillMaxWidth().padding(horizontal = Spacing.xs, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.action_back), tint = c.textPrimary)
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            color = c.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = Spacing.xs),
        )
        actions()
    }
}
