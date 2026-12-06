package com.deeper.download.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.browser.DetectedMedia
import com.deeper.download.core.Format
import com.deeper.download.core.SheetChoice
import com.deeper.download.core.layoutYouTubeSheet
import com.deeper.download.core.qualitySizeText
import com.deeper.download.core.sheetFormatLine
import com.deeper.download.core.streamQualityLabel

private enum class YouTubeTab { VIDEO, AUDIO }

private fun StreamVariant.toSheetChoice() = SheetChoice(
    height = height,
    fps = fps,
    container = mergeContainer ?: extension,
    videoCodec = videoCodec,
    isAudioOnly = isAudioOnly,
    isDirectFile = isDirectFile,
    isDownloadable = !(separateAudio && audioUrl == null),
)

/**
 * A YouTube video in the media sheet: the title once, Video and Audio tabs,
 * one compact row per quality, and the less common choices folded away.
 */
@Composable
internal fun YouTubeMediaEntry(
    media: DetectedMedia,
    info: MediaInfo.Stream,
    vm: BrowserViewModel,
    onAdded: () -> Unit,
    onPreview: () -> Unit,
    thumbnail: @Composable () -> Unit,
) {
    val c = Deeper.colors
    val drafts by vm.nameDrafts.collectAsState()
    var editing by rememberSaveable(media.url) { mutableStateOf(false) }
    var tabName by rememberSaveable(media.url) { mutableStateOf(YouTubeTab.VIDEO.name) }
    var showMore by rememberSaveable(media.url) { mutableStateOf(false) }

    val layout = layoutYouTubeSheet(info.variants) { it.toSheetChoice() }
    val hasVideo = layout.recommended.isNotEmpty() || layout.advanced.isNotEmpty()
    val hasAudio = layout.audio.isNotEmpty()
    val tab = when {
        !hasVideo -> YouTubeTab.AUDIO
        !hasAudio -> YouTubeTab.VIDEO
        else -> YouTubeTab.valueOf(tabName)
    }
    // With no direct video the HLS stream is the only picture, so it starts open.
    var showAdvanced by rememberSaveable(media.url) { mutableStateOf(layout.recommended.isEmpty()) }

    val download: (StreamVariant) -> Unit = { variant -> if (vm.download(media, variant)) onAdded() }
    val title = drafts[fileNameDraftKey(media.url, null)]?.takeIf { it.isNotBlank() }
        ?: vm.defaultBaseName(media)
        ?: media.label

    Column(Modifier.fillMaxWidth().padding(vertical = DeeperTokens.Space8)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space12)) {
            Box(Modifier.clickable(onClick = onPreview)) { thumbnail() }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                // The kind, duration and source are laid out as separate
                // values, never joined into one meta string. The duration
                // is omitted entirely when it is unknown, never guessed.
                Row(horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                    Text(
                        stringResource(if (info.audioOnly) R.string.media_kind_audio else R.string.media_kind_video),
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                    info.durationSeconds.takeIf { it > 0 }?.let {
                        Text(
                            Format.eta(it.toLong()),
                            style = MaterialTheme.typography.bodySmall.merge(NumberStyle),
                            color = c.textSecondary,
                        )
                    }
                    Text("YouTube", style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                }
            }
            IconButton(onClick = { editing = !editing }) {
                Icon(Icons.Rounded.Edit, contentDescription = stringResource(R.string.media_filename_edit), tint = c.primary)
            }
        }
        if (editing) YouTubeNameEditor(media, vm)

        Row(Modifier.padding(top = DeeperTokens.Space4), horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
            if (hasVideo) TabChip(R.string.media_tab_video, layout.videoCount, tab == YouTubeTab.VIDEO) { tabName = YouTubeTab.VIDEO.name }
            if (hasAudio) TabChip(R.string.media_tab_audio, layout.audio.size, tab == YouTubeTab.AUDIO) { tabName = YouTubeTab.AUDIO.name }
        }

        if (tab == YouTubeTab.AUDIO) {
            layout.audio.forEach { variant ->
                val kbps = variant.bandwidth.takeIf { it >= 1000 }?.let { "${it / 1000} kbps" }
                QualityRow(
                    title = stringResource(R.string.media_kind_audio),
                    format = listOfNotNull(sheetFormatLine(variant.extension, null).ifEmpty { null }, kbps).joinToString(" · "),
                    variant = variant,
                    onDownload = download,
                )
            }
        } else {
            layout.recommended.forEachIndexed { index, variant ->
                VideoQualityRow(variant, recommended = index == 0, onDownload = download)
            }
            if (layout.moreFormats.isNotEmpty()) {
                FoldHeader(stringResource(R.string.media_more_formats, layout.moreFormats.size), showMore) { showMore = !showMore }
                if (showMore) layout.moreFormats.forEach { VideoQualityRow(it, recommended = false, onDownload = download) }
            }
            if (layout.advanced.isNotEmpty()) {
                FoldHeader(stringResource(R.string.media_advanced_sources), showAdvanced) { showAdvanced = !showAdvanced }
                if (showAdvanced) layout.advanced.forEach { variant ->
                    QualityRow(
                        title = stringResource(R.string.media_kind_stream),
                        format = (if (info.fragmented) "MP4" else "TS") + " · " + stringResource(R.string.media_no_reencoding),
                        variant = variant,
                        onDownload = download,
                    )
                }
            }
        }
    }
}

/** The one file name field of a YouTube entry; the downloaded quality supplies the extension. */
@Composable
internal fun YouTubeNameEditor(media: DetectedMedia, vm: BrowserViewModel) {
    val drafts by vm.nameDrafts.collectAsState()
    val key = fileNameDraftKey(media.url, null)
    DeeperTextField(
        value = drafts[key] ?: vm.defaultBaseName(media).orEmpty(),
        onValueChange = { vm.setNameDraft(key, it) },
        label = stringResource(R.string.media_filename_hint),
        modifier = Modifier.fillMaxWidth().padding(top = DeeperTokens.Space8),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TabChip(label: Int, count: Int, selected: Boolean, onClick: () -> Unit) {
    val c = Deeper.colors
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(stringResource(label) + " (" + count + ")") },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = c.primaryContainer,
            selectedLabelColor = c.onPrimaryContainer,
            labelColor = c.textSecondary,
        ),
    )
}

@Composable
private fun VideoQualityRow(variant: StreamVariant, recommended: Boolean, onDownload: (StreamVariant) -> Unit) {
    val quality = streamQualityLabel(variant.height, variant.fps, variant.bandwidth, variant.mimeType, variant.extension, false)
    QualityRow(
        title = quality.ifBlank { variant.label.ifBlank { stringResource(R.string.media_kind_video) } },
        format = sheetFormatLine(variant.mergeContainer ?: variant.extension, variant.videoCodec),
        variant = variant,
        recommended = recommended,
        onDownload = onDownload,
    )
}

@Composable
private fun QualityRow(
    title: String,
    format: String,
    variant: StreamVariant,
    onDownload: (StreamVariant) -> Unit,
    recommended: Boolean = false,
) {
    val c = Deeper.colors
    // The recommended row is the one bold moment of the sheet: a tonal
    // surface with a hairline border. Every other row stays plain, and
    // the height stays a minimum (68–76dp) so large font sizes are not
    // clipped. The whole row and the button download the same variant
    // with the same call, exactly as before.
    val rowModifier = if (recommended) {
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clip(RoundedCornerShape(DeeperTokens.RadiusMedium))
            .background(c.surfaceVariant).border(DeeperTokens.Hairline, c.border, RoundedCornerShape(DeeperTokens.RadiusMedium))
            .clickable { onDownload(variant) }.padding(horizontal = DeeperTokens.Space12, vertical = DeeperTokens.Space8)
    } else {
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable { onDownload(variant) }.padding(vertical = DeeperTokens.Space4)
    }
    Row(
        rowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space12),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8)) {
                Text(title, style = MaterialTheme.typography.titleSmall.merge(NumberStyle), color = c.textPrimary, modifier = Modifier.weight(1f, fill = false))
                if (recommended) {
                    Text(
                        stringResource(R.string.media_recommended),
                        style = MaterialTheme.typography.labelSmall,
                        color = c.onPrimaryContainer,
                        maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(DeeperTokens.RadiusSmall)).background(c.primaryContainer).padding(horizontal = DeeperTokens.Space6, vertical = DeeperTokens.Space2),
                    )
                }
            }
            if (format.isNotEmpty()) Text(format, style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
            qualitySizeText(variant.estimatedBytes)?.let {
                Text("≈ $it", style = MaterialTheme.typography.bodySmall.merge(NumberStyle), color = c.textMuted)
            }
        }
        OutlinedButton(onClick = { onDownload(variant) }, modifier = Modifier.widthIn(min = 112.dp)) {
            Text(stringResource(R.string.media_download), maxLines = 1)
        }
    }
}

@Composable
private fun FoldHeader(text: String, open: Boolean, onToggle: () -> Unit) {
    val c = Deeper.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = MinTouch).clickable(onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(DeeperTokens.Space8),
    ) {
        Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null, tint = c.primary)
        Text(text, style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
    }
}
