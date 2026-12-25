package app.nochnik

import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.text.NumberFormat
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
internal fun NightPlayerMenu(
    panel: NightPlayerPanel,
    player: ExoPlayer,
    playback: NightPlayback,
    scale: NightVideoScale,
    setScale: (NightVideoScale) -> Unit,
    adjustmentsEnabled: Boolean,
    setAdjustmentsEnabled: (Boolean) -> Unit,
    requestedPlay: Boolean,
    onOpenPanel: (NightPlayerPanel) -> Unit,
    onTogglePlayback: () -> Unit,
    onSkip: (Long) -> Unit,
    onPictureInPicture: (() -> Unit)?,
    onClose: () -> Unit,
    onDismiss: () -> Unit,
) {
    val title = stringResource(panel.label)
    val bitrate = player.videoFormat?.bitrate
    val currentSpeed = player.playbackParameters.speed
    val scroll = key(panel) { rememberScrollState() }
    val dismiss by rememberUpdatedState(onDismiss)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).safeDrawingPadding(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF151514))
                .semantics { paneTitle = title }
                .verticalScroll(scroll).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BasicText(
                title, Modifier.padding(horizontal = 8.dp, vertical = 6.dp).semantics { heading() },
                style = TextStyle(Cream, fontSize = 18.sp, fontWeight = FontWeight.SemiBold),
            )
            when (panel) {
                NightPlayerPanel.Menu -> {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                    ) {
                        NightIconButton(
                            NightPlayerIcon.Rewind, stringResource(R.string.rewind), 48.dp, true, playback.seekable,
                            NightControlSurface,
                        ) { onSkip(-NightSkipMs) }
                        NightIconButton(
                            if (requestedPlay) NightPlayerIcon.Pause else NightPlayerIcon.Play,
                            stringResource(if (requestedPlay) R.string.pause else R.string.play),
                            48.dp, true, background = NightControlSurface, onClick = onTogglePlayback,
                        )
                        NightIconButton(
                            NightPlayerIcon.Forward, stringResource(R.string.forward), 48.dp, true, playback.seekable,
                            NightControlSurface,
                        ) { onSkip(NightSkipMs) }
                    }
                    NightScaleChoices(scale, setScale)
                    if (onPictureInPicture != null) MenuItem(stringResource(R.string.night_player_pip), onClick = onPictureInPicture)
                    MenuItem(stringResource(R.string.night_player_statistics)) { onOpenPanel(NightPlayerPanel.Statistics) }
                    MenuItem(stringResource(R.string.night_player_close), onClick = onClose)
                }
                NightPlayerPanel.Settings -> {
                    NightScaleChoices(scale, setScale)
                    val state = stringResource(if (adjustmentsEnabled) R.string.night_player_enabled else R.string.night_player_disabled)
                    MenuItem(
                        stringResource(R.string.night_player_adjustments), state,
                        action = Modifier.toggleable(adjustmentsEnabled, role = Role.Switch, onValueChange = setAdjustmentsEnabled),
                    )
                    MenuItem(stringResource(R.string.night_player_speed)) { onOpenPanel(NightPlayerPanel.Speed) }
                    MenuItem(stringResource(R.string.night_player_statistics)) { onOpenPanel(NightPlayerPanel.Statistics) }
                }
                NightPlayerPanel.Audio, NightPlayerPanel.Subtitles -> {
                    val type = if (panel == NightPlayerPanel.Audio) C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
                    NightTrackChoices(type, player, playback, onDismiss)
                }
                NightPlayerPanel.Speed -> {
                    val format = NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
                    for (speed in listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)) {
                        MenuItem(
                            stringResource(R.string.night_player_speed_value, format.format(speed.toDouble())),
                            choice = currentSpeed == speed,
                        ) {
                            player.setPlaybackSpeed(speed)
                            onDismiss()
                        }
                    }
                }
                NightPlayerPanel.Statistics -> {
                    val size = playback.videoSize
                    if (size.width > 0 && size.height > 0) {
                        MenuItem(stringResource(R.string.night_player_resolution), "${size.width} × ${size.height}")
                    }
                    MenuItem(
                        stringResource(R.string.night_player_buffered),
                        nightFormatPosition((player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)),
                    )
                    if (bitrate != null && bitrate > 0) {
                        MenuItem(stringResource(R.string.night_player_bitrate),
                            stringResource(R.string.night_player_bitrate_value, bitrate / 1_000))
                    }
                }
            }
            MenuItem(stringResource(android.R.string.cancel), onClick = onDismiss)
        }
    }
}

@Composable
private fun NightScaleChoices(current: NightVideoScale, setScale: (NightVideoScale) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF222220))
            .selectableGroup().padding(3.dp),
    ) {
        for (scale in NightVideoScale.entries) {
            val label = when (scale) {
                NightVideoScale.Fit -> R.string.night_player_fit
                NightVideoScale.Crop -> R.string.night_player_crop
                NightVideoScale.Stretch -> R.string.night_player_stretch
            }
            val selected = current == scale
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (selected) Clay.copy(alpha = 0.14f) else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { setScale(scale) }.padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(stringResource(label), style = TextStyle(
                    if (selected) Clay else Cream, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                ))
            }
        }
    }
}

@Composable
private fun NightTrackChoices(type: Int, player: ExoPlayer, playback: NightPlayback, onDismiss: () -> Unit) {
    val parameters = player.trackSelectionParameters
    val disabled = type in parameters.disabledTrackTypes
    fun select(override: TrackSelectionOverride?, disable: Boolean) {
        val updated = parameters.buildUpon().setTrackTypeDisabled(type, disable).clearOverridesOfType(type)
        if (override != null) updated.setOverrideForType(override)
        player.trackSelectionParameters = updated.build()
        onDismiss()
    }

    val locale = LocalConfiguration.current.locales[0]
    val groups = playback.tracks.groups.filter { it.type == type }
    if (type == C.TRACK_TYPE_TEXT) {
        MenuItem(stringResource(R.string.night_player_disabled), choice = disabled) { select(null, true) }
    }
    MenuItem(
        stringResource(R.string.night_player_auto),
        choice = !disabled && parameters.overrides.values.none { it.type == type },
    ) { select(null, false) }
    var number = 0
    for (group in groups) {
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            number++
            val format = group.getTrackFormat(index)
            val groupOverride = parameters.overrides[group.mediaTrackGroup]
            val language = format.language?.takeIf { it.isNotBlank() && it != "und" }?.let {
                Locale.forLanguageTag(it).getDisplayLanguage(locale).takeIf(String::isNotBlank)
            }
            val name = format.label?.takeIf(String::isNotBlank)
                ?: language ?: stringResource(R.string.night_player_track_number, number)
            MenuItem(
                name,
                detail = language?.takeUnless { name.equals(it, ignoreCase = true) },
                choice = !disabled && groupOverride?.trackIndices?.contains(index) == true,
            ) { select(TrackSelectionOverride(group.mediaTrackGroup, index), false) }
        }
    }
}

@Composable
private fun MenuItem(
    label: String,
    detail: String? = null,
    choice: Boolean? = null,
    action: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val interaction = when {
        choice != null && onClick != null -> Modifier.selectable(choice, role = Role.RadioButton, onClick = onClick)
        onClick != null -> Modifier.clickable(role = Role.Button, onClick = onClick)
        else -> action
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
            .background(if (choice == true) Clay.copy(alpha = 0.14f) else Color.Transparent)
            .then(interaction).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BasicText(label, Modifier.weight(1f),
            style = TextStyle(if (choice == true) Clay else Cream, fontSize = 15.sp))
        if (detail != null) BasicText(detail, style = TextStyle(Cream.copy(alpha = .7f), fontSize = 13.sp))
    }
}

@get:StringRes
private val NightPlayerPanel.label: Int
    get() = when (this) {
        NightPlayerPanel.Menu -> R.string.night_player_menu
        NightPlayerPanel.Settings -> R.string.night_player_settings
        NightPlayerPanel.Audio -> R.string.night_player_audio
        NightPlayerPanel.Subtitles -> R.string.night_player_subtitles
        NightPlayerPanel.Speed -> R.string.night_player_speed
        NightPlayerPanel.Statistics -> R.string.night_player_statistics
    }
