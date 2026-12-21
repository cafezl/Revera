package com.music.spotui.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.engine.R
import app.myspoti.extensions.Action
import app.myspoti.extensions.Area
import com.music.spotui.extensions.Extensions
import com.music.spotui.extensions.InstalledExtension
import com.music.spotui.extensions.ACCOUNT_SOURCE
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText

/** The colours and type a source list is drawn with: the classic look's or the Immersive one's. */
internal class SourceLook(
    val text: Color, val muted: Color, val accent: Color,
    val name: TextStyle, val line: TextStyle,
) {
    companion object {
        val Classic = SourceLook(AppText, AppMuted, AppAccent,
            TextStyle(color = AppText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold), TextStyle(color = AppMuted, fontSize = 12.sp))
    }
}

/**
 * The order the source [action] (audio or downloads) asks in, for Settings: one row per
 * extension with only what matters (its place, name and whether it answers) and arrows to
 * reorder; its version, author, reason and last use open under it on demand. [withAccount]: the
 * audio order, where the account's player has a row of its own that moves too (the sources under it are not
 * asked).
 */
@Composable
internal fun rememberSpotifySignedIn(): Boolean {
    val loginRequired by app.myspoti.host.android.MyspotiRuntime.loginRequired.collectAsState()
    val ready by app.myspoti.host.android.MyspotiRuntime.spotify.ready.collectAsState()
    val accounts by app.myspoti.host.android.MyspotiRuntime.host.accounts.list.collectAsState()
    val plan by app.myspoti.spotify.AccountPlan.premium.collectAsState()
    return remember(loginRequired, ready, accounts, plan) {
        com.music.spotui.data.catalog.CatalogRuntime.signedIn()
    }
}

@Composable
internal fun SourceOrderList(action: Action, withAccount: Boolean, look: SourceLook, onOpen: (String) -> Unit, rowPadding: Modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
    val registry by Extensions.registry.collectAsState()
    val errors by Extensions.errors.collectAsState()
    val statuses by Extensions.statuses.collectAsState()
    val activity by Extensions.activity.state.collectAsState()
    val spotifySignedIn = rememberSpotifySignedIn()
    // The order the user set: a source picked in the player for this session is only said above it.
    val line = remember(registry, action, com.music.spotui.data.preferences.SpotifyAudioSourcePref.on, com.music.spotui.data.preferences.YtmAudioSourcePref.on, com.music.spotui.data.preferences.AccountProviderPref.id) { Extensions.savedSourceLine(action).filter { withAccount || it != ACCOUNT_SOURCE } }
    val lead by Extensions.sessionSource.collectAsState()
    val accountAt = line.indexOf(ACCOUNT_SOURCE)
    Column(Modifier.fillMaxWidth()) {
        if (action == Action.AUDIO_SOURCE) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            val spotify = com.music.spotui.data.preferences.SpotifyAudioSourcePref.on
            Row(Modifier.fillMaxWidth().then(rowPadding), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.spotify_audio_source_title), style = look.name)
                    Text(stringResource(R.string.spotify_audio_source_detail), style = look.line)
                }
                androidx.compose.material3.Switch(checked = spotify, onCheckedChange = {
                    com.music.spotui.data.preferences.SpotifyAudioSourcePref.set(ctx, it)
                })
            }
            if (spotify && !spotifySignedIn) TextButton(onClick = { AccountBrowser.openSourceLogin(ctx) }, modifier = rowPadding) {
                Text(stringResource(R.string.spotify_audio_source_sign_in), color = look.accent)
            }
            val enabled = com.music.spotui.data.preferences.YtmAudioSourcePref.on
            Row(Modifier.fillMaxWidth().then(rowPadding), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ytm_audio_source_title), style = look.name)
                    Text(stringResource(R.string.ytm_audio_source_detail), style = look.line)
                }
                androidx.compose.material3.Switch(checked = enabled, onCheckedChange = {
                    com.music.spotui.data.preferences.YtmAudioSourcePref.set(ctx, it)
                })
            }
            if (enabled) {
                val ytm = com.music.spotui.di.YtmRuntime
                var signingIn by remember { mutableStateOf(false) }
                TextButton(onClick = { if (ytm.signedIn) ytm.signOut() else signingIn = true }, modifier = rowPadding) {
                    Text(stringResource(if (ytm.signedIn) R.string.settings_ytm_sign_out else R.string.settings_ytm_account_title), color = look.accent)
                }
                if (signingIn) com.music.spotui.ui.components.YtmSignInDialog { signingIn = false }
            }
        }
        lead?.takeIf { action == Action.AUDIO_SOURCE }?.let { id ->
            val name = if (id == ACCOUNT_SOURCE) stringResource(R.string.sources_account) else com.music.spotui.extensions.BuiltinAudioSources.name(id) ?: registry.find(id)?.name ?: id
            Column(Modifier.fillMaxWidth().then(rowPadding)) {
                Text(stringResource(R.string.source_pick_active, name), style = look.line.copy(color = look.accent))
                TextButton(onClick = { Extensions.setSessionSource(null) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(stringResource(R.string.source_pick_reset), color = look.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        val primaryAccount = com.music.spotui.data.preferences.AccountProviderPref.id
        val primaryRoleText = stringResource(R.string.sources_primary_player)
        val secondaryRoleText = stringResource(R.string.sources_secondary_player)
        fun rolePrefix(id: String): String = when (com.music.spotui.extensions.BuiltinAudioSources.playerRole(id, primaryAccount)) {
            com.music.spotui.extensions.BuiltinAudioSources.PlayerRole.PRIMARY -> "$primaryRoleText · "
            com.music.spotui.extensions.BuiltinAudioSources.PlayerRole.SECONDARY -> "$secondaryRoleText · "
            com.music.spotui.extensions.BuiltinAudioSources.PlayerRole.NONE -> ""
        }
        line.forEachIndexed { i, id ->
            val arrows: @Composable () -> Unit = { MoveArrows(action, id, i, line.size, look) }
            val e = registry.find(id)
            if (id == ACCOUNT_SOURCE) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().then(rowPadding)) {
                Rank(i + 1, look)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sources_account), style = look.name, maxLines = 1)
                    Text(rolePrefix(id) + stringResource(if (spotifySignedIn) R.string.sources_account_detail else R.string.accounts_not_signed_in), style = look.line, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                arrows()
            } else if (id == com.music.spotui.extensions.BuiltinAudioSources.YTM) {
                Row(Modifier.fillMaxWidth().then(rowPadding), verticalAlignment = Alignment.CenterVertically) {
                    Rank(i + 1, look)
                    Column(Modifier.weight(1f)) {
                        Text("YouTube Music", style = look.name)
                        Text(rolePrefix(id) + stringResource(if (!com.music.spotui.di.YtmRuntime.signedIn) R.string.settings_ytm_signed_out else if (accountAt in 0 until i) R.string.sources_below_account else R.string.sources_ready), style = look.line)
                    }
                    arrows()
                }
            } else if (e != null) {
                SourceRow(e, i, action, errors[e.id], statuses[e.id], activity.lastOrNull { it.extensionId == e.id && it.area == Area.AUDIO },
                    below = accountAt in 0 until i, look, rowPadding, arrows) { onOpen(e.id) }
            }
        }
        if (line.isEmpty()) Text(stringResource(R.string.downloads_source_row_off), style = look.line, modifier = rowPadding)
    }
}

@Composable
private fun MoveArrows(action: Action, id: String, i: Int, count: Int, look: SourceLook) {
    if (count < 2) return
    IconButton(onClick = { Extensions.moveSource(action, id, -1) }, enabled = i > 0, modifier = Modifier.size(34.dp)) {
        Icon(Icons.Default.KeyboardArrowUp, stringResource(R.string.extensions_move_up), tint = if (i > 0) look.text else look.muted.copy(alpha = 0.3f))
    }
    IconButton(onClick = { Extensions.moveSource(action, id, 1) }, enabled = i < count - 1, modifier = Modifier.size(34.dp)) {
        Icon(Icons.Default.KeyboardArrowDown, stringResource(R.string.extensions_move_down), tint = if (i < count - 1) look.text else look.muted.copy(alpha = 0.3f))
    }
}

@Composable
private fun Rank(n: Int, look: SourceLook) =
    Text("$n", color = look.muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 22.dp))

@Composable
private fun SourceRow(
    e: InstalledExtension, i: Int, action: Action, error: String?, status: app.myspoti.extensions.ExtensionStatus?,
    last: app.myspoti.extensions.ActivityLog.Entry?, below: Boolean, look: SourceLook, rowPadding: Modifier, arrows: @Composable () -> Unit, onOpen: () -> Unit,
) {
    var open by rememberSaveable(e.id, action.key) { mutableStateOf(false) }
    val pkg = remember(e.id, e.sha256) { Extensions.pkg(e.id) }
    val problem = stateLine(e, error, status)
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clickable { open = !open }.then(rowPadding)) {
            Rank(i + 1, look)
            ExtIcon(e.id, e.name, null, pkg?.icon, size = 34.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(e.name, style = look.name.copy(color = if (e.enabled && !below) look.text else look.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
                when {
                    problem != null -> Text(problem.first, style = look.line.copy(color = problem.second), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    !e.enabled -> Text(stringResource(R.string.extension_off), style = look.line, maxLines = 1)
                    below -> Text(stringResource(R.string.sources_below_account), style = look.line, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    else -> Text(stringResource(R.string.sources_ready), style = look.line.copy(color = look.accent), maxLines = 1)
                }
            }
            Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                stringResource(if (open) R.string.sources_details_hide else R.string.sources_details_show), tint = look.muted, modifier = Modifier.size(20.dp))
            arrows()
        }
        // What is only useful now and then, behind the row's chevron.
        AnimatedVisibility(open) {
            Column(Modifier.fillMaxWidth().padding(start = 86.dp, end = 20.dp, bottom = 6.dp)) {
                Text(stringResource(R.string.sources_detail_version, e.version, e.author.ifBlank { "—" }), style = look.line)
                pkg?.manifest?.let { m -> m.declared().firstOrNull { it.name == action.key }?.let(m::whyShown) }?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = look.line, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                last?.let {
                    val ago = android.text.format.DateUtils.getRelativeTimeSpanString(it.at, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS).toString()
                    Text(stringResource(R.string.sources_last_used, it.text, ago), style = look.line, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onOpen, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(stringResource(R.string.sources_open), color = look.accent, fontSize = 13.sp)
                }
            }
        }
    }
}

/**
 * The order of the source [action] in one line ("Tidal › Spotify"), for a row that leads to it;
 * null with no extension in it.
 */
@Composable
internal fun sourceLineSummary(action: Action): String? {
    val registry by Extensions.registry.collectAsState()
    val line = remember(registry, action, com.music.spotui.data.preferences.SpotifyAudioSourcePref.on, com.music.spotui.data.preferences.YtmAudioSourcePref.on, com.music.spotui.data.preferences.AccountProviderPref.id) { Extensions.sourceLine(action) }
    if (line.none { it != ACCOUNT_SOURCE }) return null
    val account = stringResource(R.string.sources_account)
    val names = line.take(3).map { if (it == ACCOUNT_SOURCE) account else registry.find(it)?.name ?: it }
    return names.joinToString(" › ") + if (line.size > 3) " …" else ""
}
