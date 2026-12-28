package com.example.velaportable

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/* ───────────────────────── Theme ───────────────────────── */

private object VelaColors {
    val BgTop = Color(0xFF2A0006)
    val BgMid = Color(0xFF7A0C14)
    val BgBottom = Color(0xFF1E0004)
    val Glass = Color(0x22FFFFFF)
    val GlassBorder = Color(0x1AFFFFFF)
    val Purple = Color(0xFF8B5CF6)
    val PurpleDeep = Color(0xFF6D3FDB)
    val PurpleSoft = Color(0xFFC4B5FD)
    val Blue = Color(0xFF2563EB)
    val TrackInactive = Color(0xFF4A4560)
    val TextDim = Color(0xB3FFFFFF)
}

/* ───────────────────────── Model ───────────────────────── */

private data class VelaTrack(
    val uri: Uri,
    val title: String,
    val isVideo: Boolean,
    val id: Long = System.nanoTime()
)

private fun resolveTitle(context: Context, uri: Uri): String {
    val name = runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: "Unknown"
    return name.substringBeforeLast('.', name)
}

private fun formatTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

/* ───────────────────────── Public entry points ───────────────────────── */

/** Full music/video library screen. Same signature as before. */
@Composable
fun VelaMediaScreen(modifier: Modifier = Modifier) {
    VelaPlayerHost(initialTracks = emptyList(), modifier = modifier)
}

/** Kept for compatibility: opens the new player with a single item loaded. */
@Composable
fun VelaMediaPlayer(
    mediaUri: Uri,
    isVideo: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val track = remember(mediaUri, isVideo) {
        VelaTrack(mediaUri, resolveTitle(context, mediaUri), isVideo)
    }
    VelaPlayerHost(initialTracks = listOf(track), modifier = modifier)
}

/* ───────────────────────── Host ───────────────────────── */

@Composable
private fun VelaPlayerHost(
    initialTracks: List<VelaTrack>,
    modifier: Modifier
) {
    val context = LocalContext.current

    val exo = remember {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    val tracks = remember { mutableStateListOf<VelaTrack>() }
    var currentIndex by remember { mutableStateOf(-1) }
    var isPlaying by remember { mutableStateOf(false) }
    var duration by remember { mutableStateOf(0L) }
    var position by remember { mutableStateOf(0L) }
    var shuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableStateOf(Player.REPEAT_MODE_OFF) }
    var volume by remember { mutableStateOf(1f) }

    val addTrack: (VelaTrack) -> Unit = { track ->
        tracks.add(track)
        exo.addMediaItem(MediaItem.fromUri(track.uri))
        if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
    }

    // Keep Compose state in sync with ExoPlayer
    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onEvents(p: Player, events: Player.Events) {
                isPlaying = p.isPlaying
                currentIndex = if (p.mediaItemCount == 0) -1 else p.currentMediaItemIndex
                duration = p.duration.coerceAtLeast(0L)
                shuffle = p.shuffleModeEnabled
                repeatMode = p.repeatMode
            }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            exo.release()
        }
    }

    LaunchedEffect(Unit) { initialTracks.forEach(addTrack) }

    LaunchedEffect(exo) {
        while (true) {
            position = exo.currentPosition.coerceAtLeast(0L)
            delay(250)
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        uris.forEach { addTrack(VelaTrack(it, resolveTitle(context, it), false)) }
    }
    val videoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) addTrack(VelaTrack(uri, resolveTitle(context, uri), true))
    }

    val current = tracks.getOrNull(currentIndex)

    Box(modifier.fillMaxSize()) {
        VelaBackground(Modifier.matchParentSize())

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                HeaderSection(
                    onAddMusic = { audioPicker.launch("audio/mpeg") },
                    onAddVideo = { videoPicker.launch("video/mp4") }
                )
            }

            item { NowPlayingCard(current = current, exo = exo) }

            item {
                ControlsCard(
                    isPlaying = isPlaying,
                    hasTrack = current != null,
                    position = position,
                    duration = duration,
                    shuffle = shuffle,
                    repeatMode = repeatMode,
                    volume = volume,
                    onSeek = { exo.seekTo(it) },
                    onTogglePlay = { if (exo.isPlaying) exo.pause() else exo.play() },
                    onPrev = { exo.seekToPrevious() },
                    onNext = { exo.seekToNext() },
                    onShuffle = { exo.shuffleModeEnabled = !exo.shuffleModeEnabled },
                    onRepeat = {
                        exo.repeatMode = when (exo.repeatMode) {
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                            else -> Player.REPEAT_MODE_OFF
                        }
                    },
                    onVolume = { volume = it; exo.volume = it }
                )
            }

            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("PLAYLIST", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${tracks.size} ${if (tracks.size == 1) "TRACK" else "TRACKS"}",
                        color = VelaColors.TextDim, fontSize = 12.sp, letterSpacing = 1.sp
                    )
                }
            }

            if (tracks.isEmpty()) {
                item {
                    Text(
                        "No tracks yet. Tap + MUSIC or + VIDEO to add files.",
                        color = VelaColors.TextDim, fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            }

            itemsIndexed(tracks, key = { _, t -> t.id }) { index, track ->
                PlaylistRow(
                    index = index,
                    track = track,
                    selected = index == currentIndex,
                    playing = index == currentIndex && isPlaying,
                    onClick = {
                        exo.seekTo(index, 0L)
                        exo.play()
                    },
                    onRemove = {
                        exo.removeMediaItem(index)
                        tracks.removeAt(index)
                        currentIndex = if (exo.mediaItemCount == 0) -1 else exo.currentMediaItemIndex
                    }
                )
            }
        }
    }
}

/* ───────────────────────── Sections ───────────────────────── */

@Composable
private fun HeaderSection(onAddMusic: () -> Unit, onAddVideo: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("VELA MEDIA", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("Your MP3 & MP4 library", color = VelaColors.TextDim, fontSize = 14.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("+ MUSIC", filled = true, onClick = onAddMusic)
            PillButton("+ VIDEO", filled = false, onClick = onAddVideo)
        }
    }
}

@Composable
private fun NowPlayingCard(current: VelaTrack?, exo: ExoPlayer) {
    GlassCard {
        if (current?.isVideo == true) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        player = exo
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
            )
            Spacer(Modifier.height(12.dp))
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (current?.isVideo != true) {
                Box(
                    Modifier
                        .size(88.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.linearGradient(listOf(VelaColors.PurpleDeep, VelaColors.Blue))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text("♫", color = Color.White, fontSize = 40.sp)
                }
                Spacer(Modifier.width(16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    "NOW PLAYING", color = VelaColors.Purple,
                    fontSize = 12.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    current?.title ?: "Nothing playing",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    when {
                        current == null -> "ADD A FILE TO START"
                        current.isVideo -> "LOCAL VIDEO • MP4"
                        else -> "LOCAL MUSIC • MP3"
                    },
                    color = VelaColors.TextDim, fontSize = 12.sp, letterSpacing = 1.sp
                )
            }
        }
    }
}

@Composable
private fun ControlsCard(
    isPlaying: Boolean,
    hasTrack: Boolean,
    position: Long,
    duration: Long,
    shuffle: Boolean,
    repeatMode: Int,
    volume: Float,
    onSeek: (Long) -> Unit,
    onTogglePlay: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onVolume: (Float) -> Unit
) {
    val sliderColors = SliderDefaults.colors(
        thumbColor = VelaColors.Purple,
        activeTrackColor = VelaColors.Purple,
        inactiveTrackColor = VelaColors.TrackInactive
    )

    GlassCard {
        VelaVisualizer(
            isPlaying = isPlaying,
            modifier = Modifier.fillMaxWidth().height(72.dp)
        )

        Spacer(Modifier.height(8.dp))

        // Seek bar
        var dragFraction by remember { mutableStateOf<Float?>(null) }
        val fraction = dragFraction
            ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        val shownPosition = dragFraction?.let { (it * duration).toLong() } ?: position

        Slider(
            value = fraction,
            onValueChange = { dragFraction = it },
            onValueChangeFinished = {
                dragFraction?.let { onSeek((it * duration).toLong()) }
                dragFraction = null
            },
            enabled = hasTrack && duration > 0,
            colors = sliderColors
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(shownPosition), color = VelaColors.TextDim, fontSize = 12.sp)
            Text(formatTime(duration), color = VelaColors.TextDim, fontSize = 12.sp)
        }

        Spacer(Modifier.height(8.dp))

        // Transport
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ModeChip("SHUFFLE", if (shuffle) "ON" else "OFF", shuffle, onShuffle)
            GlyphButton(Glyph.PREV, 48.dp, Color.White, onClick = onPrev)
            Box(
                Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(VelaColors.PurpleDeep, VelaColors.Purple)))
                    .clickable(enabled = hasTrack, onClick = onTogglePlay),
                contentAlignment = Alignment.Center
            ) {
                Canvas(Modifier.size(34.dp)) {
                    drawGlyph(if (isPlaying) Glyph.PAUSE else Glyph.PLAY, Color.White)
                }
            }
            GlyphButton(Glyph.NEXT, 48.dp, Color.White, onClick = onNext)
            ModeChip(
                "REPEAT",
                when (repeatMode) {
                    Player.REPEAT_MODE_ALL -> "ALL"
                    Player.REPEAT_MODE_ONE -> "ONE"
                    else -> "OFF"
                },
                repeatMode != Player.REPEAT_MODE_OFF,
                onRepeat
            )
        }

        Spacer(Modifier.height(4.dp))

        // Volume
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("VOL", color = VelaColors.TextDim, fontSize = 12.sp, letterSpacing = 1.sp)
            Slider(
                value = volume,
                onValueChange = onVolume,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                colors = sliderColors
            )
        }
    }
}

@Composable
private fun PlaylistRow(
    index: Int,
    track: VelaTrack,
    selected: Boolean,
    playing: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) VelaColors.Purple.copy(alpha = 0.35f) else VelaColors.Glass)
            .border(1.dp, if (selected) VelaColors.Purple.copy(alpha = 0.6f) else VelaColors.GlassBorder, shape)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "%02d".format(index + 1),
            color = VelaColors.PurpleSoft, fontSize = 16.sp,
            modifier = Modifier.width(36.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                track.title, color = Color.White, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                if (track.isVideo) "MP4 • LOCAL FILE" else "MP3 • LOCAL FILE",
                color = VelaColors.TextDim, fontSize = 11.sp, letterSpacing = 1.sp
            )
        }
        if (selected) {
            Canvas(Modifier.size(18.dp)) {
                drawGlyph(if (playing) Glyph.PAUSE else Glyph.PLAY, VelaColors.PurpleSoft)
            }
        }
        GlyphButton(Glyph.CLOSE, 44.dp, VelaColors.TextDim, onClick = onRemove)
    }
}

/* ───────────────────────── Visualizer ───────────────────────── */

/**
 * Mirrored spectrum bars. Animated for style: it is not driven by real audio data.
 */
@Composable
private fun VelaVisualizer(isPlaying: Boolean, modifier: Modifier = Modifier) {
    var time by remember { mutableStateOf(0f) }
    val level by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0.06f,
        animationSpec = tween(500),
        label = "visualizerLevel"
    )

    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            while (true) withFrameNanos { time = it / 1_000_000_000f }
        }
    }

    Canvas(modifier) {
        val bars = 40
        val gap = 3.dp.toPx()
        val barW = (size.width - gap * (bars - 1)) / bars
        val midY = size.height / 2f
        val pi = PI.toFloat()

        for (i in 0 until bars) {
            val pos = i / (bars - 1f)
            val envelope = 0.3f + 0.7f * sin(pos * pi)
            val wave = abs(sin(time * 2.3f + i * 0.55f)) * 0.6f +
                    abs(sin(time * 1.4f + i * 0.23f)) * 0.4f
            val half = max(midY * envelope * wave * level, 2.dp.toPx())

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(VelaColors.PurpleSoft, VelaColors.Purple, VelaColors.PurpleSoft),
                    startY = midY - half,
                    endY = midY + half
                ),
                topLeft = Offset(i * (barW + gap), midY - half),
                size = Size(barW, half * 2f),
                cornerRadius = CornerRadius(barW / 2f)
            )
        }
    }
}

/* ───────────────────────── Background ───────────────────────── */

@Composable
private fun VelaBackground(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "bg")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing)),
        label = "bgShift"
    )

    Canvas(
        modifier.background(
            Brush.verticalGradient(listOf(VelaColors.BgTop, VelaColors.BgMid, VelaColors.BgBottom))
        )
    ) {
        val pi = PI.toFloat()
        for (layer in 0 until 3) {
            val amp = size.height * (0.05f + 0.02f * layer)
            val base = size.height * (0.50f + 0.14f * layer)
            val path = Path()
            path.moveTo(0f, size.height)
            var x = 0f
            while (x <= size.width) {
                val y = base + amp * sin(x / size.width * (2f + layer) * pi + shift * (layer + 1))
                path.lineTo(x, y)
                x += 12f
            }
            path.lineTo(size.width, size.height)
            path.close()

            drawPath(path, Color.White.copy(alpha = 0.04f))
            drawPath(path, Color.White.copy(alpha = 0.10f), style = Stroke(width = 2f))
        }
    }
}

/* ───────────────────────── Small building blocks ───────────────────────── */

@Composable
private fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(VelaColors.Glass)
            .border(1.dp, VelaColors.GlassBorder, shape)
            .padding(16.dp),
        content = content
    )
}

@Composable
private fun PillButton(text: String, filled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .clip(shape)
            .then(
                if (filled) Modifier.background(
                    Brush.horizontalGradient(listOf(VelaColors.PurpleDeep, VelaColors.Purple))
                ) else Modifier.border(1.dp, VelaColors.Purple, shape)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)
    }
}

@Composable
private fun ModeChip(label: String, value: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .width(64.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) VelaColors.Purple.copy(alpha = 0.35f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            label, fontSize = 10.sp, letterSpacing = 1.sp, textAlign = TextAlign.Center,
            color = if (active) Color.White else VelaColors.TextDim
        )
        Text(
            value, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            color = if (active) VelaColors.PurpleSoft else VelaColors.TextDim
        )
    }
}

private enum class Glyph { PLAY, PAUSE, PREV, NEXT, CLOSE }

@Composable
private fun GlyphButton(glyph: Glyph, size: Dp, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(size * 0.5f)) { drawGlyph(glyph, tint) }
    }
}

/** Draws transport icons with plain Canvas paths, so no icon library is needed. */
private fun DrawScope.drawGlyph(glyph: Glyph, color: Color) {
    val w = size.width
    val h = size.height
    when (glyph) {
        Glyph.PLAY -> drawPath(
            Path().apply {
                moveTo(w * 0.28f, h * 0.18f)
                lineTo(w * 0.84f, h * 0.5f)
                lineTo(w * 0.28f, h * 0.82f)
                close()
            }, color
        )
        Glyph.PAUSE -> {
            drawRoundRect(color, Offset(w * 0.22f, h * 0.18f), Size(w * 0.20f, h * 0.64f), CornerRadius(w * 0.05f))
            drawRoundRect(color, Offset(w * 0.58f, h * 0.18f), Size(w * 0.20f, h * 0.64f), CornerRadius(w * 0.05f))
        }
        Glyph.NEXT -> {
            drawPath(
                Path().apply {
                    moveTo(w * 0.12f, h * 0.2f)
                    lineTo(w * 0.62f, h * 0.5f)
                    lineTo(w * 0.12f, h * 0.8f)
                    close()
                }, color
            )
            drawRoundRect(color, Offset(w * 0.70f, h * 0.2f), Size(w * 0.14f, h * 0.6f), CornerRadius(w * 0.04f))
        }
        Glyph.PREV -> {
            drawPath(
                Path().apply {
                    moveTo(w * 0.88f, h * 0.2f)
                    lineTo(w * 0.38f, h * 0.5f)
                    lineTo(w * 0.88f, h * 0.8f)
                    close()
                }, color
            )
            drawRoundRect(color, Offset(w * 0.16f, h * 0.2f), Size(w * 0.14f, h * 0.6f), CornerRadius(w * 0.04f))
        }
        Glyph.CLOSE -> {
            val s = w * 0.12f
            val stroke = w * 0.10f
            drawLine(color, Offset(s, s), Offset(w - s, h - s), stroke, StrokeCap.Round)
            drawLine(color, Offset(w - s, s), Offset(s, h - s), stroke, StrokeCap.Round)
        }
    }
}