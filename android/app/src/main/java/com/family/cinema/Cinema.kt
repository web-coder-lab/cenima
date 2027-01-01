package com.family.cinema

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil

@Composable
fun Chip(
    text: String,
    on: Boolean = false,
    enabled: Boolean = true,
    icon: String? = null,
    danger: Boolean = false,
    onClick: () -> Unit = {}
) = Box(
    Modifier.height(38.dp).defaultMinSize(minWidth = 38.dp).alpha(if (enabled) 1f else .4f)
        .clip(RoundedCornerShape(12.dp))
        .background(when { on -> Amber; else -> Panel })
        .border(1.dp, if (on) Amber else PanelLine, RoundedCornerShape(12.dp))
        .clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = if (text.isEmpty()) 11.dp else 12.dp),
    Alignment.Center
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (icon != null) Glyph(icon, Modifier.size(16.dp), if (on) Color(0xFF21172A) else Ink)
        if (text.isNotEmpty()) Label(text, color = when { on -> Color(0xFF21172A); danger -> Red; else -> Ink }, bold = true)
    }
}

private fun clock(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val seconds = ms / 1000
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val rest = seconds % 60
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:${rest.toString().padStart(2, '0')}"
    else "$minutes:${rest.toString().padStart(2, '0')}"
}

private fun target(playback: Playback): Long {
    val passed = if (playback.playing) {
        (SystemClock.elapsedRealtime() - playback.receivedAt) / 1000.0 * playback.rate
    } else 0.0
    return ((playback.position + passed) * 1000).toLong().coerceAtLeast(0L)
}

private fun mediaItem(context: android.content.Context, playback: Playback, subtitleVtt: String?): MediaItem {
    val builder = MediaItem.Builder().setUri(playback.url!!)
    if (playback.type == "hls") builder.setMimeType(MimeTypes.APPLICATION_M3U8)
    if (!subtitleVtt.isNullOrBlank()) {
        val subtitleFile = File(context.cacheDir, "cenima-subtitles-${playback.subId ?: 0L}.vtt")
        subtitleFile.writeText(subtitleVtt, Charsets.UTF_8)
        val subtitle = MediaItem.SubtitleConfiguration.Builder(Uri.fromFile(subtitleFile))
            .setMimeType(MimeTypes.TEXT_VTT)
            .setLanguage("en")
            .setLabel("English")
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        builder.setSubtitleConfigurations(listOf(subtitle))
    }
    return builder.build()
}

@Composable
private fun CountdownCurtains(playback: Playback?) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var visible by remember { mutableStateOf(false) }
    val current = playback
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(100)
        }
    }
    LaunchedEffect(current?.receivedAt, current?.countdownMs) {
        if (current != null && current.countdownMs > 0L) {
            visible = true
            delay(current.countdownMs)
            delay(1050)
            visible = false
        } else if (visible) {
            delay(1050)
            visible = false
        }
    }
    val remaining = current?.let {
        (it.countdownMs - (now - it.receivedAt)).coerceAtLeast(0L)
    } ?: 0L
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + scaleIn(initialScale = 1.02f),
        exit = fadeOut()
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xEE090912)), Alignment.Center) {
            Row(Modifier.fillMaxSize()) {
                Image(
                    painterResource(R.drawable.asset_features_countdown_curtain_left),
                    "Opening curtain", Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.FillBounds
                )
                Image(
                    painterResource(R.drawable.asset_features_countdown_curtain_right),
                    "Opening curtain", Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.FillBounds
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Starting together", color = Color(0xFFFFE3A2), size = 12, bold = true)
                Text(
                    if (remaining > 0L) ceil(remaining / 1000.0).toInt().toString() else "▶",
                    color = Amber, fontSize = 72.sp, fontWeight = FontWeight.Black
                )
            }
        }
    }
}

@Composable
fun Cinema(net: Net) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val player = remember { ExoPlayer.Builder(context).build() }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var full by remember { mutableStateOf(false) }
    var muted by remember { mutableStateOf(false) }
    var volume by remember { mutableFloatStateOf(1f) }
    var quality by remember { mutableIntStateOf(0) }
    var loadedSignature by remember { mutableStateOf<String?>(null) }
    val playback = net.playback
    var voicesOn by remember { mutableStateOf(true) }
    var voicesVolume by remember { mutableFloatStateOf(1f) }
    var sliderForVoices by remember { mutableStateOf(false) }
    var subtitlesOn by remember { mutableStateOf(true) }
    var askMic by remember { mutableStateOf(false) }
    var chatOpen by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var youtubeAutoplayBlocked by remember { mutableStateOf(false) }
    var youtubeStatus by remember { mutableStateOf<String?>(null) }
    var youtubePlayGesture by remember { mutableStateOf<(() -> Unit)?>(null) }
    var allowed by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = granted
        net.micOn = granted
    }

    // Recreate the voice mesh after connectivity or microphone permission changes.
    val voice = remember(allowed, net.connected) {
        if (net.connected) Voice(context, net, allowed) else null
    }
    DisposableEffect(voice) { onDispose { voice?.close() } }
    LaunchedEffect(voice, net.micOn, net.connected) {
        voice?.setMic(net.micOn)
        if (net.connected) net.link?.emit("voice:mic", net.micOn)
    }
    LaunchedEffect(voice, voicesOn, voicesVolume, net.volumes.toMap()) {
        while (true) {
            voice?.apply(if (voicesOn) voicesVolume else 0f)
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) net.micOn = false
            voice?.poll()
            delay(500)
        }
    }

    var elapsedMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (true) {
            elapsedMs = player.currentPosition.coerceAtLeast(0L)
            durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            delay(500)
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(value: Tracks) { tracks = value }
            override fun onPlayerError(error: PlaybackException) {
                net.toast = "The movie could not be played. Check the stream URL or try again."
            }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }

    // Load V4 server media, including a signed relative URL resolved against the configured host.
    LaunchedEffect(playback?.url, playback?.type, playback?.subId, net.subtitleVtt) {
        val current = playback ?: return@LaunchedEffect
        if (current.type == "youtube") {
            player.playWhenReady = false
            player.pause()
            player.clearMediaItems()
            loadedSignature = null
            return@LaunchedEffect
        }
        val url = current.url ?: return@LaunchedEffect
        val signature = "${current.url}|${current.type}|${current.subId}|${net.subtitleVtt?.hashCode()}"
        if (signature != loadedSignature) {
            val resumeAt = if (loadedSignature?.startsWith("${current.url}|") == true) {
                player.currentPosition.coerceAtLeast(0L)
            } else target(current)
            loadedSignature = signature
            quality = 0
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesOn)
                .build()
            player.setMediaItem(mediaItem(context, current, net.subtitleVtt), resumeAt)
            player.prepare()
        }
    }
    LaunchedEffect(playback) {
        val current = playback ?: return@LaunchedEffect
        if (current.type == "youtube") {
            player.playWhenReady = false
            player.pause()
            return@LaunchedEffect
        }
        if (current.url == null) return@LaunchedEffect
        player.setPlaybackSpeed(current.rate.coerceIn(.5f, 2f))
        val expected = target(current)
        if (current.playing && player.playbackState == Player.STATE_READY && abs(player.currentPosition - expected) > 1500L) {
            player.seekTo(expected)
        }
        player.playWhenReady = current.playing && current.countdownMs <= 0L &&
            activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        while (true) {
            val visible = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            player.playWhenReady = current.playing && current.countdownMs <= 0L && visible
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            delay(500)
        }
    }
    LaunchedEffect(player, subtitlesOn) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !subtitlesOn)
            .build()
    }

    val options = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) && group.getTrackFormat(it).height > 0 }
            .map { Triple(group.getTrackFormat(it).height, group, it) }
    }.distinctBy { it.first }.sortedByDescending { it.first }

    val ducking = voicesOn && (net.speaking.isNotEmpty() || net.localSpeaking)
    LaunchedEffect(muted, volume, ducking) {
        val targetVolume = if (muted) 0f else volume * if (ducking) .3f else 1f
        while (abs(player.volume - targetVolume) > .015f) {
            player.volume += (targetVolume - player.volume) * .32f
            delay(45)
        }
        player.volume = targetVolume
    }

    val screen: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.clip(RoundedCornerShape(if (full) 0.dp else 17.dp)).background(Color.Black), Alignment.Center) {
            if (playback?.url == null) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Image(painterResource(R.drawable.asset_decor_film_reel), "Cenima", Modifier.size(58.dp))
                    Label("Your cinema is ready", size = 20, bold = true)
                    Label("The owner will start the movie for everyone.", color = Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        net.members.filter { it.seat > 0 }.sortedBy { it.seat }.forEach {
                            Avatar(it.name, it.dp, 22, it.id, it.micOn)
                        }
                    }
                }
            } else if (playback?.type == "youtube" && playback?.videoId != null) {
                YouTubePlayerSurface(
                    playback = playback!!,
                    volume = volume,
                    muted = muted,
                    ducking = ducking,
                    onError = { youtubeStatus = it },
                    onAutoplayBlocked = { youtubeAutoplayBlocked = true },
                    onReady = { youtubeAutoplayBlocked = false; youtubeStatus = null },
                    onPlayAction = { action -> youtubePlayGesture = action },
                    modifier = Modifier.fillMaxSize().heightIn(min = 200.dp)
                )
                Label("● LIVE", Modifier.align(Alignment.TopStart).padding(10.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Red).padding(horizontal = 8.dp, vertical = 3.dp),
                    size = 10, bold = true)
                if (net.speaking.isNotEmpty() || net.localSpeaking) {
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(10.dp)
                            .clip(RoundedCornerShape(8.dp)).background(Color(0xCC1B1A2D))
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Label("🎤", size = 12)
                        Label(
                            if (net.localSpeaking) "You" else net.members.firstOrNull { it.id in net.speaking }?.name ?: "Voice",
                            size = 10, bold = true, color = Color(0xFFF2DDAF)
                        )
                    }
                }
                if (youtubeStatus != null) {
                    Label(youtubeStatus ?: "", Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0xCC1B1A2D))
                        .padding(12.dp), size = 12, color = Color.White)
                }
            } else {
                AndroidView(
                    { PlayerView(it).apply { useController = false; keepScreenOn = true; resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT } },
                    Modifier.fillMaxSize(), update = { it.player = player }, onRelease = { it.player = null }
                )
                Label("● LIVE", Modifier.align(Alignment.TopStart).padding(10.dp)
                    .clip(RoundedCornerShape(6.dp)).background(Red).padding(horizontal = 8.dp, vertical = 3.dp),
                    size = 10, bold = true)
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xD9090912))) {
                    Label(
                        "Cenima · ${clock(elapsedMs)} / ${if (durationMs > 0) clock(durationMs) else "--:--"}",
                        Modifier.padding(start = 12.dp, top = 6.dp, bottom = 5.dp), size = 11, bold = true
                    )
                    Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0xFF302B49))) {
                        Box(
                            Modifier.fillMaxWidth(if (durationMs > 0) (elapsedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f)
                                .fillMaxHeight().background(Amber)
                        )
                    }
                }
                CountdownCurtains(playback)
                if (ducking) {
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                            .clip(CircleShape).background(Color(0xE91B1A2D))
                            .border(1.dp, Purple.copy(alpha = .65f), CircleShape)
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Image(painterResource(R.drawable.asset_features_auto_duck), "Auto-duck", Modifier.size(20.dp))
                        Label("Voice detected · Movie volume lowered", size = 10, color = Color(0xFFF2DDAF), bold = true)
                    }
                }
            }
        }
    }

    val subtitleControl: @Composable RowScope.() -> Unit = {
        Chip(if (subtitlesOn) "CC On" else "CC Off", on = subtitlesOn, icon = null) {
            if (net.playback?.type == "youtube") {
                net.toast = "Use the YouTube CC control inside the official player."
            } else if (net.playback?.subId == null) {
                net.toast = "Subtitles are not available for this movie."
            } else if (net.subtitleLoading) {
                net.toast = "Subtitles are loading."
            } else {
                subtitlesOn = !subtitlesOn
            }
        }
    }

    val controls: @Composable RowScope.() -> Unit = {
        Box {
            Chip("Mic", on = net.micOn, icon = "mic") {
                if (allowed) net.micOn = !net.micOn
                else if (playback?.type == "youtube") permission.launch(Manifest.permission.RECORD_AUDIO)
                else askMic = true
            }
            if (askMic && playback?.type != "youtube") MicPopup({ askMic = false }) {
                askMic = false
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        Chip("Voices", on = sliderForVoices, icon = if (voicesOn) "headphones" else "headphones-off") {
            voicesOn = !voicesOn; sliderForVoices = true
        }
        Chip("Movie", on = !sliderForVoices, icon = if (muted) "volume-muted" else "volume") {
            muted = !muted; sliderForVoices = false
        }
        Slider(
            if (sliderForVoices) voicesVolume else volume,
            {
                if (sliderForVoices) {
                    voicesVolume = it
                    voice?.apply(if (voicesOn) it else 0f)
                } else volume = it
            },
            Modifier.weight(1f).height(38.dp),
            colors = SliderDefaults.colors(
                thumbColor = Amber, activeTrackColor = Amber, inactiveTrackColor = Color(0xFF343044),
                activeTickColor = Amber, inactiveTickColor = Color(0xFF343044)
            )
        )
        if (options.size > 1) Chip(if (quality == 0) "Auto" else "${quality}p") {
            val index = options.indexOfFirst { it.first == quality } + 1
            val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            val next = options.getOrNull(index)
            if (next != null) builder.addOverride(TrackSelectionOverride(next.second.mediaTrackGroup, next.third))
            quality = next?.first ?: 0
            player.trackSelectionParameters = builder.build()
        }
        subtitleControl()
        Chip("", icon = "fullscreen") { full = !full }
    }

    val fullControls: @Composable RowScope.() -> Unit = {
        Box {
            Chip("", on = net.micOn, icon = "mic") {
                if (allowed) net.micOn = !net.micOn else askMic = true
            }
            if (askMic) MicPopup({ askMic = false }) {
                askMic = false
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
        Chip("", on = sliderForVoices, icon = if (voicesOn) "headphones" else "headphones-off") {
            voicesOn = !voicesOn; sliderForVoices = true
        }
        Chip("", on = !sliderForVoices, icon = if (muted) "volume-muted" else "volume") {
            muted = !muted; sliderForVoices = false
        }
        Slider(
            if (sliderForVoices) voicesVolume else volume,
            {
                if (sliderForVoices) {
                    voicesVolume = it
                    voice?.apply(if (voicesOn) it else 0f)
                } else volume = it
            },
            Modifier.weight(1f).height(38.dp),
            colors = SliderDefaults.colors(thumbColor = Amber, activeTrackColor = Amber, inactiveTrackColor = Color(0xFF343044))
        )
        Chip(if (subtitlesOn) "CC" else "CC Off", on = subtitlesOn) {
            if (net.playback?.type == "youtube") net.toast = "Use the YouTube CC control inside the official player."
            else if (net.playback?.subId != null && !net.subtitleLoading) subtitlesOn = !subtitlesOn
            else net.toast = "Subtitles are not available yet."
        }
        Reactions(net, Modifier.width(176.dp), counts = false)
        Chip("", icon = "fullscreen") { full = false }
        Chip("", icon = "chat") { chatOpen = !chatOpen }
    }

    BackHandler(full) { if (chatOpen) chatOpen = false else full = false }
    if (full) {
        if (playback?.type == "youtube") {
            // The official YouTube player must remain completely unobstructed.
            Box(Modifier.fillMaxSize().background(Color.Black)) { screen(Modifier.fillMaxSize()) }
            return
        }
        Box(Modifier.fillMaxSize()) {
            screen(Modifier.fillMaxSize())
            Burst(net, Modifier.align(Alignment.BottomEnd).padding(end = 30.dp, bottom = 90.dp))
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xCC090912))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) { fullControls() }
            net.members.find { it.id in net.speaking }?.let { member ->
                Label(
                    "${member.name} is speaking",
                    Modifier.align(Alignment.TopStart).padding(12.dp).clip(CircleShape)
                        .background(Panel).border(1.dp, Purple, CircleShape)
                        .padding(horizontal = 14.dp, vertical = 8.dp), bold = true
                )
            }
            if (chatOpen) Column(
                Modifier.align(Alignment.CenterEnd).width(260.dp).fillMaxHeight()
                    .background(Color(0xF2141423)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row {
                    Label("Live chat", Modifier.weight(1f), bold = true)
                    Label("✕", Modifier.clickable { chatOpen = false }.padding(horizontal = 8.dp))
                }
                Chat(net, Modifier.weight(1f))
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Image(painterResource(R.drawable.asset_brand_cenima_mark_128), "Cenima", Modifier.size(32.dp))
            Label("Cenima", color = Amber, size = 18, bold = true)
            Spacer(Modifier.weight(1f))
            Label("Private room", color = Muted)
            Label("${net.members.count { it.seat > 0 }} / 8", bold = true)
            Box {
                Chip("Leave", danger = true, icon = "logout") { leaving = true }
                if (leaving && playback?.type != "youtube") LeavePopup({ leaving = false }) { leaving = false; net.leaveSeat() }
            }
        }
        if (leaving && playback?.type == "youtube") {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Panel).padding(7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Label("Leave the room? The movie will continue for everyone else.", Modifier.weight(1f), color = Muted, size = 10)
                Chip("Stay") { leaving = false }
                Chip("Leave", on = true, danger = true) { leaving = false; net.leaveSeat() }
            }
        }
        if (playback?.type == "youtube") {
            val statusText = youtubeStatus ?: net.toast ?: if (!net.connected) "Cenima connection lost. The YouTube player remains unobstructed." else if (playback.countdownMs > 0L) "YouTube starts in ${ceil(playback.countdownMs / 1000.0).toInt()} seconds." else if (youtubeAutoplayBlocked && playback.playing) "Tap Start YouTube to join the current room position." else if (!playback.playing) "Waiting for the owner to start YouTube playback." else null
            if (!statusText.isNullOrBlank()) Label(statusText, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Panel).padding(horizontal = 12.dp, vertical = 7.dp), color = Muted, size = 10)
            if (youtubeAutoplayBlocked && playback?.playing == true && playback?.stopped == false) Chip("Start YouTube", on = true, enabled = true) {
                youtubePlayGesture?.invoke()
                youtubeAutoplayBlocked = false
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoomSeatPanel(net)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    screen(Modifier.fillMaxSize())
                    if (playback?.type != "youtube") Burst(net, Modifier.align(Alignment.BottomEnd).padding(14.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp), content = controls)
            }
            Column(Modifier.width(216.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Reactions(net, Modifier.fillMaxWidth())
                Column(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel)
                        .border(1.dp, PanelLine, RoundedCornerShape(16.dp)).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Label("Live chat", bold = true)
                    Chat(net, Modifier.weight(1f))
                }
            }
        }
    }
}


@Composable
private fun RoomSeatPanel(net: Net) {
    var openSeat by remember { mutableIntStateOf(0) }
    var openMember by remember { mutableIntStateOf(0) }
    Column(
        Modifier.width(150.dp).fillMaxHeight().clip(RoundedCornerShape(17.dp))
            .background(Panel).border(1.dp, PanelLine, RoundedCornerShape(17.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("Your people", bold = true, size = 11)
            Spacer(Modifier.weight(1f))
            Label("8 seats", color = Muted, size = 9)
        }
        listOf(1..2, 3..4, 5..6, 7..8).forEach { rowSeats ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                rowSeats.forEach { seatNumber ->
                    val member = net.members.find { it.seat == seatNumber }
                    Column(
                        Modifier.weight(1f).height(65.dp).clip(RoundedCornerShape(13.dp))
                            .background(if (member == null) Color(0xFF211F35) else Color(0xFF29243B))
                            .border(
                                1.dp,
                                when {
                                    member != null && member.id in net.speaking -> Green
                                    member?.id == net.myId -> Amber
                                    else -> Color(0xFF39334F)
                                },
                                RoundedCornerShape(13.dp)
                            )
                            .clickable {
                                if (member == null) openSeat = seatNumber
                                else if (member.id != net.myId) openMember = member.id
                            }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (member != null) {
                            Avatar(member.name, member.dp, 28, member.id, member.micOn, member.id in net.speaking)
                            Label(member.name, color = Ink, size = 8, bold = member.id == net.myId)
                        } else {
                            Box(Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF3A3154)), Alignment.Center) {
                                Label("+", color = Amber, size = 17, bold = true)
                            }
                            Label("Open seat", color = Muted, size = 8)
                        }
                    }
                }
            }
        }
        Label("${net.members.count { it.seat > 0 }} / 8 members seated", color = Muted, size = 9)
        if (openSeat > 0) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF211F35)).padding(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Label("Seat $openSeat is available", bold = true, size = 10)
                Chip("Join seat", on = true) { net.takeSeat(openSeat); openSeat = 0 }
                Chip("Cancel") { openSeat = 0 }
            }
        }
        if (openMember > 0) {
            net.members.find { it.id == openMember }?.let { member ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF211F35)).padding(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Label("${member.name} · Personal volume", bold = true, size = 10)
                    MemberVolume(net, member.id)
                    Chip("Done") { openMember = 0 }
                }
            }
        }
        Spacer(Modifier.weight(1f))
    }
}
