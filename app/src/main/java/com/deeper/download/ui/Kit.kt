package com.deeper.download.ui

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.input.ImeAction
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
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

/** Toolbar shared by the Downloads and Torrent tabs: brand mark, wordmark, actions, then the screen title. */
@Composable
fun AppHeader(title: String, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val c = Deeper.colors
    Column(modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(heroBrush()),
                contentAlignment = Alignment.Center,
            ) { DeeperLogo(26.dp) }
            Spacer(Modifier.size(10.dp))
            Text("Deeper", style = MaterialTheme.typography.titleMedium, color = c.textSecondary)
            Spacer(Modifier.weight(1f))
            actions()
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineLarge,
            color = c.textPrimary,
            modifier = Modifier.padding(top = Spacing.sm, end = Spacing.sm),
        )
    }
}

/** A state label. The text always carries the meaning; the tint and optional icon only support it. */
@Composable
fun StatusPill(text: String, color: Color, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(CircleShape).background(color.copy(alpha = TintAlpha.normal)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(IconSizes.sm))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Same role as [StatusPill]; the name used by new code. */
@Composable
fun StatusBadge(text: String, color: Color, modifier: Modifier = Modifier, icon: ImageVector? = null) = StatusPill(text, color, icon, modifier)

/** Section title with an optional trailing action label ("See all"). */
@Composable
fun SectionHeader(text: String, modifier: Modifier = Modifier, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val c = Deeper.colors
    Row(modifier.fillMaxWidth().padding(horizontal = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelLarge,
                color = c.primary,
                modifier = Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onAction).padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            )
        }
    }
}

/**
 * Determinate progress bar with the brand gradient. [progress] is 0..1; the value animates unless the user asked for reduced motion
 * (animation scale 0), in which case it snaps.
 */
@Composable
fun DeeperProgress(progress: Float, modifier: Modifier = Modifier, color: Color? = null, height: Dp = 6.dp) {
    val c = Deeper.colors
    val target = progress.coerceIn(0f, 1f)
    val shown by animateFloatAsState(target, animationSpec = tween(350), label = "progress")
    val fill = if (color != null) androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(color, color)) else brandBrush(angled = false)
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(c.surfaceVariant)) {
        if (shown > 0f) Box(Modifier.fillMaxWidth(shown).height(height).clip(CircleShape).background(fill))
    }
}

/** Outlined secondary action, same size and radius as [PrimaryButton]. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = Deeper.colors
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.medium,
        border = androidx.compose.foundation.BorderStroke(BorderWidth.hairline, if (enabled) c.primary.copy(alpha = 0.55f) else c.border),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = c.primary, disabledContentColor = c.textMuted),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Rounded search / URL input with a leading icon and a clear action. Uses the same height and radius everywhere. */
@Composable
fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector = Icons.Rounded.Search,
    clearDescription: String? = null,
    onSearch: (() -> Unit)? = null,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    val c = Deeper.colors
    val shape = RoundedCornerShape(Radii.lg)
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(c.surfaceVariant).border(BorderWidth.hairline, c.border, shape).padding(start = Spacing.md, end = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(leadingIcon, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(IconSizes.md))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = c.textMuted, maxLines = 1)
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.textPrimary),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch?.invoke() }),
                modifier = if (focusRequester != null) Modifier.fillMaxWidth().focusRequester(focusRequester) else Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty() && clearDescription != null) {
            IconButton(onClick = { onValueChange("") }) {
                Icon(Icons.Rounded.Close, contentDescription = clearDescription, tint = c.textSecondary, modifier = Modifier.size(IconSizes.md))
            }
        }
        if (trailing != null) trailing()
    }
}

/** One destination of [DeeperBottomBar]. */
class BottomBarItem(val label: String, val icon: ImageVector, val selectedIcon: ImageVector = icon)

/** Bottom navigation: a pill indicator behind the selected icon, brand-tinted label, system-inset aware. */
@Composable
fun DeeperBottomBar(items: List<BottomBarItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Deeper.colors
    Column(modifier.background(c.surface)) {
        HorizontalDivider(color = c.border)
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).heightIn(min = 64.dp).padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { i, item ->
                val on = i == selected
                val tint by animateColorAsState(if (on) c.primary else c.textSecondary, tween(200), label = "tab-tint")
                val pill by animateColorAsState(if (on) c.primary.copy(alpha = TintAlpha.strong) else Color.Transparent, tween(200), label = "tab-pill")
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.medium).selectable(selected = on, role = Role.Tab, onClick = { onSelect(i) }).padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Box(Modifier.width(56.dp).height(30.dp).clip(CircleShape).background(pill), contentAlignment = Alignment.Center) {
                        Icon(if (on) item.selectedIcon else item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(IconSizes.lg))
                    }
                    Text(item.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Confirmation dialog in the app's style: destructive actions are tinted with the error colour. */
@Composable
fun ConfirmationDialog(
    title: String,
    body: String,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    val c = Deeper.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.elevated,
        shape = RoundedCornerShape(Radii.xl),
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = c.textPrimary) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium, color = c.textSecondary) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = if (destructive) c.error else c.primary, style = MaterialTheme.typography.labelLarge) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel, color = c.textSecondary, style = MaterialTheme.typography.labelLarge) } },
    )
}

/** A feature panel with the brand wash: used once per screen for the headline summary. */
@Composable
fun HeroPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = Deeper.colors
    val shape = RoundedCornerShape(Radii.xl)
    Column(
        modifier.fillMaxWidth().clip(shape).background(heroBrush()).border(BorderWidth.hairline, c.primary.copy(alpha = 0.28f), shape).padding(Spacing.lg),
        content = content,
    )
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
            Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(c.primary.copy(alpha = TintAlpha.strong)),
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
        containerColor = c.elevated,
        contentColor = c.textPrimary,
        shape = RoundedCornerShape(topStart = Radii.xl, topEnd = Radii.xl),
        dragHandle = { androidx.compose.material3.BottomSheetDefaults.DragHandle(color = c.border) },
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
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (enabled) brandBrush() else androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.surfaceVariant, c.surfaceVariant)))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.xl, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (enabled) Color.White else c.textMuted
        if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        Text(text, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Dp helper so call sites read as intent. */
val MinTouch: Dp = 48.dp


/**
 * App-wide replacements for Material's Button and OutlinedButton. Declared in this package so every existing call site
 * (same parameters, same trailing content) picks up the Deeper look without an edit: brand-gradient fill for Button,
 * accent outline for OutlinedButton, one minimum height, one radius.
 */
@Composable
fun Button(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val c = Deeper.colors
    val fg = if (enabled) Color.White else c.textMuted
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(if (enabled) brandBrush() else androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.surfaceVariant, c.surfaceVariant)))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides fg,
            androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.labelLarge,
        ) { content() }
    }
}

@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.medium,
    colors: androidx.compose.material3.ButtonColors = ButtonDefaults.outlinedButtonColors(contentColor = Deeper.colors.primary, disabledContentColor = Deeper.colors.textMuted),
    border: androidx.compose.foundation.BorderStroke? = androidx.compose.foundation.BorderStroke(BorderWidth.hairline, if (enabled) Deeper.colors.primary.copy(alpha = 0.55f) else Deeper.colors.border),
    content: @Composable RowScope.() -> Unit,
) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        enabled = enabled,
        shape = shape,
        colors = colors,
        border = border,
        content = content,
    )
}
