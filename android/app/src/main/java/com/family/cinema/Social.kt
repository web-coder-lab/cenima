package com.family.cinema

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val reactionDrawables = listOf(
    R.drawable.asset_reactions_laugh,
    R.drawable.asset_reactions_love,
    R.drawable.asset_reactions_popcorn,
    R.drawable.asset_reactions_clap
)
private val reactionNames = listOf("Laugh", "Love", "Popcorn", "Clap")

@Composable
fun Reactions(net: Net, modifier: Modifier, counts: Boolean = true) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        reactionDrawables.forEachIndexed { index, drawable ->
            Column(
                Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                    .background(Panel).clickable { net.react(index) }.padding(vertical = 3.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Image(painterResource(drawable), reactionNames[index], Modifier.size(25.dp))
                if (counts) Label("${net.reactions.getOrElse(index) { 0 }}", color = Muted, size = 8)
            }
        }
    }

@Composable
fun Burst(net: Net, modifier: Modifier) {
    var visible by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(net.burst) {
        val (nextIndex, at) = net.burst
        if (at > 0L && nextIndex in reactionDrawables.indices) {
            index = nextIndex
            visible = true
            delay(1150)
            visible = false
        }
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + scaleIn(initialScale = .55f),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { -it * 2 })
    ) {
        Image(painterResource(reactionDrawables[index]), reactionNames[index], Modifier.size(58.dp))
    }
}

@Composable
fun Chat(net: Net, modifier: Modifier) {
    var draft by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    val clock = remember { SimpleDateFormat("h:mm a", Locale.US) }
    LaunchedEffect(net.messages.lastOrNull()?.id) {
        if (net.messages.isNotEmpty()) list.scrollToItem(net.messages.lastIndex)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            items(net.messages, key = { it.id }) { message ->
                val member = net.members.find { it.name == message.name }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    Avatar(message.name, member?.dp, 24, member?.id)
                    Column {
                        Label("${message.name} · ${clock.format(Date(message.at))}", color = Muted, size = 10)
                        Label(message.text)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { Field(draft, "Write a message…") { draft = it.take(300) } }
            Chip("", on = true, icon = "send") {
                val text = draft.trim()
                if (text.isNotEmpty()) net.sendChat(text) { if (draft.trim() == text) draft = "" }
            }
        }
    }
}

@Composable
fun LeavePopup(close: () -> Unit, leave: () -> Unit) {
    val density = LocalDensity.current
    val below = with(density) { 44.dp.roundToPx() }
    Popup(Alignment.TopEnd, IntOffset(0, below), onDismissRequest = close, properties = PopupProperties(focusable = true)) {
        CompositionLocalProvider(LocalDensity provides density) {
            Column(
                Modifier.width(250.dp).clip(RoundedCornerShape(17.dp)).background(Panel)
                    .border(1.dp, PanelLine, RoundedCornerShape(17.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Label("Leave the room?", bold = true)
                Label("The movie will continue for everyone else.", color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Stay here", onClick = close)
                    Chip("Leave room", on = true, danger = true, onClick = leave)
                }
            }
        }
    }
}

@Composable
fun MemberVolume(net: Net, id: Int) {
    val volume = net.volumes[id] ?: 1f
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Label("Personal volume", color = Muted, size = 10, bold = true)
        Slider(
            volume, { net.volumes[id] = it },
            colors = SliderDefaults.colors(
                thumbColor = Amber, activeTrackColor = Amber, inactiveTrackColor = Color(0xFF343044)
            )
        )
        Chip(if (volume == 0f) "Unmute for me" else "Mute for me") {
            net.volumes[id] = if (volume == 0f) 1f else 0f
        }
    }
}

@Composable
private fun Card(close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    Popup(Alignment.Center, onDismissRequest = close, properties = PopupProperties(focusable = true)) {
        CompositionLocalProvider(LocalDensity provides density) {
            Column(
                Modifier.width(250.dp).clip(RoundedCornerShape(17.dp)).background(Panel)
                    .border(1.dp, PanelLine, RoundedCornerShape(17.dp)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp), content = content
            )
        }
    }
}

@Composable
fun MemberPopup(net: Net, member: Member, close: () -> Unit) = Card(close) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Avatar(member.name, member.dp, 30, member.id, member.micOn)
        Column {
            Label(member.name, bold = true)
            Label("Adjust audio on this device only", color = Muted, size = 9)
        }
    }
    MemberVolume(net, member.id)
    Chip("Done", on = true, onClick = close)
}

@Composable
fun MicPopup(close: () -> Unit, allow: () -> Unit) = Card(close) {
    Label("Allow microphone access?", bold = true)
    Label("Your microphone is used for live voice chat in this room.", color = Muted)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Not now", onClick = close)
        Chip("Allow", on = true, onClick = allow)
    }
}
