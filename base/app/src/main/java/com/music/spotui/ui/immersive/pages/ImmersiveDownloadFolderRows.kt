package com.music.spotui.ui.immersive.pages

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.myspoti.engine.R
import com.music.spotui.data.offline.OfflineStore
import com.music.spotui.data.offline.SafDownloadDir
import com.music.spotui.data.preferences.DownloadFolderPref
import com.music.spotui.ui.components.downloadFolderDetail
import com.music.spotui.ui.components.rememberSafFolderPicker
import com.music.spotui.ui.components.resetCustomDownloadFolder

/** Immersive Settings group for selecting a custom SAF/SD-card download folder or resetting to default. */
internal fun LazyListScope.immersiveDownloadFolderGroup() {
    immersiveGroup("download-folder", footerRes = R.string.settings_download_folder_footer) {
        row {
            val ctx = LocalContext.current
            val customUri = DownloadFolderPref.treeUri
            val pickFolder = rememberSafFolderPicker(ctx)
            val badge = when {
                customUri == null -> stringResource(R.string.settings_download_folder_badge_default)
                OfflineStore.hasCustomTreeAccess(ctx) -> stringResource(R.string.settings_download_folder_badge_ready)
                else -> stringResource(R.string.settings_download_folder_badge_lost)
            }
            ImmersiveGroupRow(
                title = stringResource(R.string.settings_download_folder_title),
                detail = downloadFolderDetail(ctx),
                value = badge,
                chevron = true,
                onClick = pickFolder,
            )
        }
        if (DownloadFolderPref.treeUri != null) {
            row {
                val ctx = LocalContext.current
                val label = SafDownloadDir.formatTreeLabel(DownloadFolderPref.treeUri.orEmpty())
                ImmersiveGroupRow(
                    title = stringResource(R.string.settings_download_folder_reset_title),
                    detail = if (label.isNotBlank()) {
                        stringResource(R.string.settings_download_folder_reset_from, label)
                    } else {
                        stringResource(R.string.settings_download_folder_reset_detail)
                    },
                    onClick = { resetCustomDownloadFolder(ctx) },
                )
            }
        }
    }
}
