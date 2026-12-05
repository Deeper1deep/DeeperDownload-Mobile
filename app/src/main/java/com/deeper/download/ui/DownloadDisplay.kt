package com.deeper.download.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.deeper.download.R
import com.deeper.download.core.Format
import com.deeper.download.engine.DownloadStatus

/** The five states the downloads list shows as a chip; the seven engine statuses fold into these. */
enum class StatusChipKind { ACTIVE, QUEUED, PAUSED, COMPLETED, FAILED }

/** Folds an engine status into its chip: downloading/saving/waiting-for-network are all "active". */
fun statusChipFor(status: DownloadStatus): StatusChipKind = when (status) {
    DownloadStatus.DOWNLOADING, DownloadStatus.SAVING, DownloadStatus.WAITING_NETWORK -> StatusChipKind.ACTIVE
    DownloadStatus.QUEUED -> StatusChipKind.QUEUED
    DownloadStatus.PAUSED -> StatusChipKind.PAUSED
    DownloadStatus.COMPLETED -> StatusChipKind.COMPLETED
    DownloadStatus.FAILED -> StatusChipKind.FAILED
}

/**
 * The speed-and-ETA text shown next to the chip on an active row, like
 * "3.2 MB/s · 4:05". Empty when there is no speed to report; the ETA is
 * dropped when it cannot be known (unknown total or size).
 */
fun progressMetaText(downloadedBytes: Long, totalBytes: Long, speedBps: Long): String {
    if (speedBps <= 0) return ""
    val eta = Format.etaSeconds(downloadedBytes, totalBytes, speedBps)
    return Format.speed(speedBps) + if (eta >= 0) " · " + Format.eta(eta) else ""
}

/** A small pill with the download's status, coloured like the status text it replaces. */
@Composable
fun StatusChip(status: DownloadStatus) {
    val c = Deeper.colors
    val kind = statusChipFor(status)
    val label = stringResource(
        when (kind) {
            StatusChipKind.ACTIVE -> R.string.summary_active
            StatusChipKind.QUEUED -> R.string.summary_queued
            StatusChipKind.PAUSED -> R.string.status_paused
            StatusChipKind.COMPLETED -> R.string.summary_completed
            StatusChipKind.FAILED -> R.string.status_failed
        },
    )
    val color = statusColor(status)
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}
