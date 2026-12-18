package com.mischief.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mischief.launcher.notifications.NowPlaying
import com.mischief.launcher.notifications.Track

/** The playing song or podcast: art, title and artist, and back / play-pause / skip. Tap to open the player. */
@Composable
fun NowPlayingCard(track: Track, accent: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val art = remember(track.art) { track.art?.asImageBitmap() }
    Row(
        modifier
            .widthIn(max = 360.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable { NowPlaying.open(context) }
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            if (art != null) Image(art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(44.dp))
            else Canvas(Modifier.size(18.dp)) { drawNote(Color.White) }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(track.title, style = TextStyle(color = Color.White, fontSize = 14.sp, shadow = TextShadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (track.artist.isNotBlank()) {
                Text(track.artist, style = TextStyle(color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (track.canGoBack) PlayerButton("Previous", 36.dp, onClick = { NowPlaying.previous() }) { drawSkip(Color.White, forward = false) }
        PlayerButton(if (track.playing) "Pause" else "Play", 40.dp, background = accent, onClick = { NowPlaying.playPause() }) {
            if (track.playing) drawPause(Color.Black) else drawPlay(Color.Black)
        }
        if (track.canSkip) PlayerButton("Next", 36.dp, onClick = { NowPlaying.next() }) { drawSkip(Color.White, forward = true) }
    }
}

@Composable
private fun PlayerButton(label: String, size: Dp, background: Color = Color.Transparent, onClick: () -> Unit, draw: DrawScope.() -> Unit) {
    Box(
        Modifier
            .padding(start = 2.dp)
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size * 0.4f), onDraw = draw)
    }
}

private fun DrawScope.drawPlay(color: Color) {
    val w = size.width
    val h = size.height
    drawPath(Path().apply { moveTo(w * 0.18f, 0f); lineTo(w, h / 2); lineTo(w * 0.18f, h); close() }, color)
}

private fun DrawScope.drawPause(color: Color) {
    val bar = size.width * 0.32f
    val r = CornerRadius(bar * 0.25f)
    drawRoundRect(color, Offset(size.width * 0.08f, 0f), Size(bar, size.height), r)
    drawRoundRect(color, Offset(size.width * 0.92f - bar, 0f), Size(bar, size.height), r)
}

private fun DrawScope.drawSkip(color: Color, forward: Boolean) {
    val w = size.width
    val h = size.height
    val tri = Path().apply {
        if (forward) { moveTo(0f, 0f); lineTo(w * 0.78f, h / 2); lineTo(0f, h) } else { moveTo(w, 0f); lineTo(w * 0.22f, h / 2); lineTo(w, h) }
        close()
    }
    drawPath(tri, color)
    val barX = if (forward) w * 0.8f else 0f
    drawRect(color, Offset(barX, 0f), Size(w * 0.2f, h))
}

private fun DrawScope.drawNote(color: Color) {
    val w = size.width
    val h = size.height
    drawCircle(color, radius = w * 0.22f, center = Offset(w * 0.3f, h * 0.78f))
    drawRect(color, Offset(w * 0.46f, 0f), Size(w * 0.1f, h * 0.78f))
    drawRect(color, Offset(w * 0.46f, 0f), Size(w * 0.42f, h * 0.14f))
}
