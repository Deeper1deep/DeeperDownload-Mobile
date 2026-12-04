package com.deeper.download.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Icons the Material set does not have. Drawn here so they stay crisp and tint like any other icon. */
object DeeperIcons {
    /** A horseshoe magnet: used for the Torrent tab and magnet links. */
    val Magnet: ImageVector by lazy {
        ImageVector.Builder("Magnet", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(4f, 7.5f)
                horizontalLineToRelative(4f)
                verticalLineToRelative(4.5f)
                arcToRelative(4f, 4f, 0f, false, false, 8f, 0f)
                verticalLineTo(7.5f)
                horizontalLineToRelative(4f)
                verticalLineToRelative(4.5f)
                arcToRelative(8f, 8f, 0f, false, true, -16f, 0f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(4f, 3f)
                horizontalLineToRelative(4f)
                verticalLineToRelative(3f)
                horizontalLineTo(4f)
                close()
                moveTo(16f, 3f)
                horizontalLineToRelative(4f)
                verticalLineToRelative(3f)
                horizontalLineToRelative(-4f)
                close()
            }
        }.build()
    }
}

/** Toolbar shared by the Downloads and Torrent tabs: logo, wordmark, actions, then the big page title. */
@Composable
fun AppHeader(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val c = Deeper.colors
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeeperLogo(32.dp)
            Spacer(Modifier.size(10.dp))
            Text("Deeper", style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
            Spacer(Modifier.weight(1f))
            actions()
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            color = c.textPrimary,
            modifier = Modifier.padding(top = 4.dp, end = 8.dp),
        )
    }
}

/** A state label. The text always carries the meaning; the colour and optional icon only support it. */
@Composable
fun StatusPill(text: String, color: Color, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun LoadingState(text: String, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Deeper.colors.primary, trackColor = Deeper.colors.surfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Deeper.colors.textSecondary, textAlign = TextAlign.Center)
    }
}

@Composable
fun ErrorState(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Rounded.ErrorOutline,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = Deeper.colors
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = c.error, modifier = Modifier.size(48.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, color = c.textPrimary, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            OutlinedButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** A slim notice shown above content while the device has no connection. */
@Composable
fun OfflineBanner(text: String, modifier: Modifier = Modifier) {
    val c = Deeper.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(c.warning.copy(alpha = 0.14f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Rounded.WifiOff, contentDescription = null, tint = c.warning, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
    }
}

// ---- Settings building blocks ----

/** A titled group of rows on one card. */
@Composable
fun SettingGroup(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        Panel(Modifier.fillMaxWidth()) { Column(content = content) }
    }
}

@Composable
fun SettingDivider() {
    HorizontalDivider(color = Deeper.colors.border, modifier = Modifier.padding(start = 68.dp))
}

/**
 * One row: icon badge, title, optional explanation, and a trailing control or value.
 * The whole row is the touch target when [onClick] is set.
 */
@Composable
fun SettingRow(
    icon: ImageVector,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    chevron: Boolean = onClick != null && value == null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val c = Deeper.colors
    val base = modifier.fillMaxWidth().heightIn(min = 64.dp)
    Row(
        (if (onClick != null) base.clickable(role = Role.Button, onClick = onClick) else base)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(c.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = c.primary, modifier = Modifier.size(20.dp)) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
        if (value != null) {
            Spacer(Modifier.width(8.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium.merge(NumberStyle), color = c.primary, maxLines = 1)
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
        if (chevron) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = c.textMuted)
        }
    }
}

/** A radio line used inside choice dialogs and sheets. */
@Composable
fun ChoiceLine(label: String, selected: Boolean, onClick: () -> Unit, hint: String? = null) {
    val c = Deeper.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = c.primary, unselectedColor = c.textMuted),
        )
        Column(Modifier.padding(start = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        }
    }
}

/** A selectable media quality line: what the file is, how big it is, and which one is chosen. */
@Composable
fun MediaOptionRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Deeper.colors
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) c.primaryContainer else c.surfaceVariant)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(selectedColor = c.primary, unselectedColor = c.textMuted),
        )
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A small count with a label, used by the browser protection card. Values are real events, never estimates. */
@Composable
fun ProtectionCounter(value: Int, label: String, icon: ImageVector, modifier: Modifier = Modifier) {
    val c = Deeper.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Icon(icon, contentDescription = null, tint = c.secondary, modifier = Modifier.size(20.dp))
        Text(value.toString(), style = MaterialTheme.typography.titleLarge.merge(NumberStyle), color = c.textPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.textSecondary, textAlign = TextAlign.Center)
    }
}

/** A round icon with a count, as in the Downloads summary (active / waiting / done). */
@Composable
fun SummaryCounter(value: Int, label: String, icon: ImageVector, tint: Color, modifier: Modifier = Modifier) {
    val c = Deeper.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier.size(28.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp)) }
        Text(value.toString(), style = MaterialTheme.typography.titleLarge.merge(NumberStyle), color = c.textPrimary)
        Text(label, style = MaterialTheme.typography.labelSmall, color = c.textSecondary, textAlign = TextAlign.Center)
    }
}

/** The app's bottom sheet: themed container, drag handle, content padded consistently. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeeperSheet(onDismiss: () -> Unit, skipPartial: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = Deeper.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = skipPartial),
        containerColor = c.surface,
        contentColor = c.textPrimary,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = Deeper.colors
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
        shape = MaterialTheme.shapes.medium,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text)
    }
}

/** Dp helper so call sites read as intent. */
val MinTouch: Dp = 48.dp
