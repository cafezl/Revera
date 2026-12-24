package com.music.spotui.ui.components

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import app.myspoti.engine.R
import app.myspoti.extensions.Action
import com.music.spotui.data.offline.DownloadFailureDiagnostics
import com.music.spotui.data.offline.DownloadQualityText
import com.music.spotui.data.offline.OfflineDownloader
import com.music.spotui.data.offline.OfflineStatus
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.offline.TriedDownloadSource
import com.music.spotui.extensions.Extensions
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.installedRoute
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone

/** Enabled download-source extensions in the user's configured priority order. */
internal fun enabledDownloadSources(): List<TriedDownloadSource> =
    Extensions.sources(Action.DOWNLOAD_SOURCE)
        .filter { it.enabled }
        .map { TriedDownloadSource(it.id, it.name) }

/** Extracts the tried sources attached to a failed/unavailable status. */
internal fun triedSourcesOf(status: OfflineStatus?): List<TriedDownloadSource> = when (status) {
    is OfflineStatus.Failed -> status.triedSources
    is OfflineStatus.Unavailable -> status.triedSources
    else -> emptyList()
}

/** Formats the diagnostic line shown directly beneath a failed or unavailable download row. */
@Composable
internal fun failureReasonText(trackId: String, status: OfflineStatus?): String = when (status) {
    is OfflineStatus.Unavailable ->
        status.reason?.takeIf { it.isNotBlank() } ?: stringResource(R.string.download_unavailable)
    is OfflineStatus.Failed ->
        status.reason?.takeIf { it.isNotBlank() }
            ?: OfflineStore.qualityFailures[trackId]?.let {
                stringResource(R.string.download_quality_unavailable, stringResource(DownloadQualityText.name(it)))
            }
            ?: OfflineStore.notAnswering[trackId]?.let {
                stringResource(R.string.download_source_not_answering, it)
            }
            ?: stringResource(R.string.download_badge_error_content_description)
    else -> stringResource(R.string.download_notification_downloading)
}

/** Navigates directly to the failing download extension's log page (or Extensions list if none installed). */
internal fun openExtensionLogs(
    navController: NavController,
    status: OfflineStatus?,
    lastSourceId: String?,
) {
    val extId = DownloadFailureDiagnostics.primaryLogSourceId(
        triedSources = triedSourcesOf(status),
        lastUsedSourceId = lastSourceId,
        enabledSources = enabledDownloadSources(),
    )
    if (!extId.isNullOrBlank()) {
        navController.navigate(installedRoute(extId))
    } else {
        navController.navigate(Routes.Extensions.route)
    }
}

/**
 * Compact one-tap action pills shown under a failed or unavailable track in both Classic and
 * Immersive Downloads screens:
 * - Retry with another source (switches to another enabled `download-source` and calls `redownload`)
 * - Open extension logs (jumps straight to the extension's detail/log view)
 */
@Composable
internal fun FailedDownloadActionChips(
    request: OfflineDownloader.Request,
    status: OfflineStatus?,
    navController: NavController,
    context: Context,
    pillBackground: Color = tone(0xFF2A2A2A),
    pillTextColor: Color = AppText,
    accentColor: Color = AppAccent,
    modifier: Modifier = Modifier,
) {
    val enabled = enabledDownloadSources()
    val alt = DownloadFailureDiagnostics.pickAlternateSource(
        enabledSources = enabled,
        triedSources = triedSourcesOf(status),
        lastUsedSourceId = request.sourceId.ifBlank { null },
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
    ) {
        if (alt != null) {
            ActionChip(
                icon = Icons.Rounded.SwapHoriz,
                label = stringResource(R.string.download_retry_other_source, alt.name),
                background = accentColor.copy(alpha = 0.16f),
                contentColor = accentColor,
                onClick = {
                    OfflineDownloader.retryWithSource(request.trackId, alt.id)
                    Toast.makeText(
                        context,
                        context.getString(R.string.download_retrying_with_source, alt.name),
                        Toast.LENGTH_SHORT,
                    ).show()
                },
            )
        } else {
            ActionChip(
                icon = Icons.Rounded.Refresh,
                label = stringResource(R.string.download_retry),
                background = accentColor.copy(alpha = 0.16f),
                contentColor = accentColor,
                onClick = { OfflineDownloader.retry(request.trackId) },
            )
        }
        ActionChip(
            icon = Icons.Outlined.Description,
            label = stringResource(R.string.download_open_extension_logs),
            background = pillBackground,
            contentColor = pillTextColor,
            onClick = {
                openExtensionLogs(
                    navController = navController,
                    status = status,
                    lastSourceId = request.sourceId.ifBlank { null },
                )
            },
        )
    }
}

@Composable
private fun ActionChip(
    icon: ImageVector,
    label: String,
    background: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(background)
            .pressable(0.95f, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
