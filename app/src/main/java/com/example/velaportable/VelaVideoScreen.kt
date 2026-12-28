package com.example.velaportable

// =============================================================================
// VELA VIDEO: Movies, TV Shows and Anime library with a full-screen player.
//
// HOW TO USE
//   1. Add this file to the same folder as MainActivity.kt.
//   2. In MainActivity.kt, in VelaHome, in the  "MEDIA" -> when (opened) { ... }
//      block, change
//          "Video" -> VelaVideoScreen(
//      to
//          "Video" -> VelaVideoLibraryScreen(
//      (the old VelaVideoScreen is no longer used; you can delete it).
//
// Nothing else is needed: this file only uses compose, material3 and the media3
// ExoPlayer you already have, and it keeps its own data (SharedPreferences "vela_video").
// =============================================================================

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

// ---------------------------------------------------------------------------
// Data
// ---------------------------------------------------------------------------

private const val VIDEO_PREFS = "vela_video"
private const val VIDEO_ITEMS_KEY = "videos"

private enum class VideoCategory(val label: String, val key: String) {
    MOVIES("Movies", "MOVIE"),
    TV("TV Shows", "TV"),
    ANIME("Anime", "ANIME")
}

private data class VideoItem(
    val uri: String,
    val name: String,
    val category: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val lastPlayed: Long = 0L
) {
    val finished: Boolean get() = durationMs > 0 && positionMs >= durationMs * 0.95
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val resumeAt: Long get() = if (positionMs > 5_000 && !finished) positionMs else 0L
}

private class VideoPlayRequest(val queue: List<VideoItem>, val startIndex: Int)

private val videoShadow = TextStyle(
    shadow = Shadow(
        color = Color.Black.copy(alpha = 0.5f),
        offset = Offset(1.5f, 2.5f),
        blurRadius = 6f
    )
)

private object VideoStore {
    val items = mutableStateListOf<VideoItem>()
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val raw = context.applicationContext
            .getSharedPreferences(VIDEO_PREFS, Context.MODE_PRIVATE)
            .getString(VIDEO_ITEMS_KEY, "[]") ?: "[]"
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                items.add(
                    VideoItem(
                        uri = o.getString("uri"),
                        name = o.getString("name"),
                        category = o.optString("category", VideoCategory.MOVIES.key),
                        positionMs = o.optLong("pos", 0L),
                        durationMs = o.optLong("dur", 0L),
                        lastPlayed = o.optLong("last", 0L)
                    )
                )
            }
        } catch (_: Exception) {
            // Unreadable data: start with an empty library.
        }
    }

    fun save(context: Context) {
        val array = JSONArray()
        items.forEach { v ->
            array.put(
                JSONObject().apply {
                    put("uri", v.uri)
                    put("name", v.name)
                    put("category", v.category)
                    put("pos", v.positionMs)
                    put("dur", v.durationMs)
                    put("last", v.lastPlayed)
                }
            )
        }
        context.applicationContext.getSharedPreferences(VIDEO_PREFS, Context.MODE_PRIVATE)
            .edit { putString(VIDEO_ITEMS_KEY, array.toString()) }
    }

    fun update(context: Context, uri: String, change: (VideoItem) -> VideoItem) {
        val index = items.indexOfFirst { it.uri == uri }
        if (index >= 0) {
            items[index] = change(items[index])
            save(context)
        }
    }

    fun saveProgress(context: Context, uri: String, positionMs: Long, durationMs: Long) {
        update(context, uri) {
            it.copy(
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = if (durationMs > 0) durationMs else it.durationMs,
                lastPlayed = System.currentTimeMillis()
            )
        }
    }
}

private fun videoFileName(context: Context, uri: Uri): String {
    var name = uri.lastPathSegment ?: "Video"
    try {
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) name = cursor.getString(index) ?: name
            }
        }
    } catch (_: Exception) {
    }
    return name
}

// ---------------------------------------------------------------------------
// Names: clean titles, years and episode numbers from file names
// ---------------------------------------------------------------------------

private val videoNoise = Regex(
    "(?i)\\b(2160p|1080p|720p|480p|4k|uhd|bluray|blu-ray|brrip|bdrip|web-?dl|webrip|hdtv|dvdrip|" +
            "x264|x265|h\\.?264|h\\.?265|hevc|aac|ac3|dts|10bit|remux|proper|repack|multi|dual)\\b.*"
)

private fun cleanVideoTitle(raw: String): String {
    var s = raw.substringBeforeLast('.', raw)
    s = s.replace(Regex("\\[[^\\]]*\\]"), " ")                 // [Group] [1080p]
    s = s.replace(Regex("\\((?:[^)]*)\\)"), " ")                // (2010)
    s = s.replace('.', ' ').replace('_', ' ')
    s = s.replace(videoNoise, "")
    s = s.replace(Regex("\\s+"), " ").trim(' ', '-', '_')
    return s.ifBlank { raw.substringBeforeLast('.', raw) }
}

private fun videoYear(raw: String): String? =
    Regex("(?<!\\d)(19|20)\\d{2}(?!\\d)").find(raw.substringBeforeLast('.', raw))?.value

private class EpisodeInfo(val series: String, val season: Int, val episode: Int)

private fun parseEpisode(name: String): EpisodeInfo? {
    val base = name.substringBeforeLast('.', name)

    // Show.Name.S01E02
    Regex("""(?i)^(.*?)[\s._\-]*\bs(\d{1,2})[\s._\-]*e(\d{1,3})""").find(base)?.let {
        return EpisodeInfo(cleanVideoTitle(it.groupValues[1]), it.groupValues[2].toInt(), it.groupValues[3].toInt())
    }
    // Show Name 1x02
    Regex("""(?i)^(.*?)[\s._\-]+(\d{1,2})x(\d{1,3})\b""").find(base)?.let {
        return EpisodeInfo(cleanVideoTitle(it.groupValues[1]), it.groupValues[2].toInt(), it.groupValues[3].toInt())
    }
    // [Group] Anime Name - 05
    Regex("""^(?:\[[^\]]*]\s*)?(.*?)\s+-\s+(\d{1,3})(?:v\d)?\b""").find(base)?.let {
        return EpisodeInfo(cleanVideoTitle(it.groupValues[1]), 1, it.groupValues[2].toInt())
    }
    // Name Episode 5 / Name Ep05 / Name E05
    Regex("""(?i)^(.*?)[\s._\-]*(?:episode|ep|e)[\s._\-]*(\d{1,3})\b""").find(base)?.let {
        return EpisodeInfo(cleanVideoTitle(it.groupValues[1]), 1, it.groupValues[2].toInt())
    }
    return null
}

private fun episodeLabel(item: VideoItem): String {
    val info = parseEpisode(item.name)
    return when {
        info == null -> cleanVideoTitle(item.name)
        info.season > 1 || item.category == VideoCategory.TV.key -> "S${info.season} • E${info.episode}"
        else -> "Episode ${info.episode}"
    }
}

private class VideoSeries(val name: String, val episodes: List<VideoItem>)

private fun groupSeries(items: List<VideoItem>): List<VideoSeries> =
    items
        .groupBy { (parseEpisode(it.name)?.series ?: cleanVideoTitle(it.name)).lowercase() }
        .map { (_, list) ->
            val sorted = list.sortedWith(
                compareBy<VideoItem>(
                    { parseEpisode(it.name)?.season ?: 1 },
                    { parseEpisode(it.name)?.episode ?: 0 },
                    { it.name.lowercase() }
                )
            )
            val title = parseEpisode(sorted.first().name)?.series ?: cleanVideoTitle(sorted.first().name)
            VideoSeries(title, sorted)
        }
        .sortedBy { it.name.lowercase() }

private fun formatVideoTime(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

// ---------------------------------------------------------------------------
// Small drawn pieces
// ---------------------------------------------------------------------------

@Composable
private fun VideoIcon(kind: String, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val sw = s * 0.09f
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        val line = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        fun triangle(a: Offset, b: Offset, c: Offset) = Path().apply {
            moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c.x, c.y); close()
        }

        when (kind) {
            "play" -> drawPath(triangle(p(0.30f, 0.16f), p(0.84f, 0.50f), p(0.30f, 0.84f)), tint)
            "pause" -> {
                drawRoundRect(tint, p(0.24f, 0.16f), Size(0.20f * s, 0.68f * s), CornerRadius(0.05f * s))
                drawRoundRect(tint, p(0.56f, 0.16f), Size(0.20f * s, 0.68f * s), CornerRadius(0.05f * s))
            }
            "prev" -> {
                drawRoundRect(tint, p(0.16f, 0.20f), Size(0.10f * s, 0.60f * s), CornerRadius(0.03f * s))
                drawPath(triangle(p(0.84f, 0.20f), p(0.34f, 0.50f), p(0.84f, 0.80f)), tint)
            }
            "next" -> {
                drawRoundRect(tint, p(0.74f, 0.20f), Size(0.10f * s, 0.60f * s), CornerRadius(0.03f * s))
                drawPath(triangle(p(0.16f, 0.20f), p(0.66f, 0.50f), p(0.16f, 0.80f)), tint)
            }
            "back10" -> {
                drawArc(
                    tint, startAngle = -50f, sweepAngle = -290f, useCenter = false,
                    topLeft = p(0.14f, 0.18f), size = Size(0.72f * s, 0.72f * s), style = line
                )
                drawPath(triangle(p(0.30f, 0.04f), p(0.30f, 0.34f), p(0.10f, 0.19f)), tint)
            }
            "fwd10" -> {
                drawArc(
                    tint, startAngle = -130f, sweepAngle = 290f, useCenter = false,
                    topLeft = p(0.14f, 0.18f), size = Size(0.72f * s, 0.72f * s), style = line
                )
                drawPath(triangle(p(0.70f, 0.04f), p(0.70f, 0.34f), p(0.90f, 0.19f)), tint)
            }
            "close" -> {
                drawLine(tint, p(0.26f, 0.26f), p(0.74f, 0.74f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, p(0.74f, 0.26f), p(0.26f, 0.74f), strokeWidth = sw, cap = StrokeCap.Round)
            }
            "film" -> {
                drawRoundRect(tint, p(0.14f, 0.20f), Size(0.72f * s, 0.60f * s), CornerRadius(0.06f * s), style = line)
                for (i in 0 until 3) {
                    drawRect(tint, p(0.20f, 0.28f + i * 0.17f), Size(0.07f * s, 0.07f * s))
                    drawRect(tint, p(0.73f, 0.28f + i * 0.17f), Size(0.07f * s, 0.07f * s))
                }
            }
        }
    }
}

/** A thin glass bar with a round handle (seek bar). Tap or drag. */
@Composable
private fun VideoSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {}
) {
    var width by remember { mutableIntStateOf(1) }

    Canvas(
        modifier = modifier
            .height(32.dp)
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    onValueChange((offset.x / width).coerceIn(0f, 1f))
                    onFinished()
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = { onFinished() },
                    onDragCancel = { onFinished() }
                ) { change, _ ->
                    change.consume()
                    onValueChange((change.position.x / width).coerceIn(0f, 1f))
                }
            }
    ) {
        val trackHeight = 5.dp.toPx()
        val handle = 8.dp.toPx()
        val cy = size.height / 2f
        val x = size.width * value.coerceIn(0f, 1f)
        drawRoundRect(
            Color.White.copy(alpha = 0.25f),
            topLeft = Offset(0f, cy - trackHeight / 2f),
            size = Size(size.width, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f)
        )
        drawRoundRect(
            Color.White,
            topLeft = Offset(0f, cy - trackHeight / 2f),
            size = Size(x, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f)
        )
        drawCircle(Color.White, radius = handle, center = Offset(x.coerceIn(handle, size.width - handle), cy))
    }
}

/** A generated "poster": a colour from the title, the first letter and a film mark. */
@Composable
private fun VideoPoster(title: String, category: String, modifier: Modifier = Modifier) {
    val palette = listOf(
        Color(0xFF5B8CFF), Color(0xFFFF6B6B), Color(0xFF3DDC84), Color(0xFFFFB84D),
        Color(0xFFB57BFF), Color(0xFFFF7BC5), Color(0xFF39D0D8)
    )
    val color = palette[abs(title.lowercase().hashCode()) % palette.size]
    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(listOf(color.copy(alpha = 0.95f), Color(0xFF14122B))),
                RoundedCornerShape(8.dp)
            )
            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        VideoIcon("film", Color.White.copy(alpha = 0.18f), Modifier.fillMaxSize(0.8f))
        Text(
            title.trim().take(1).uppercase().ifEmpty { "?" },
            color = Color.White,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            style = videoShadow
        )
        Text(
            when (category) {
                VideoCategory.TV.key -> "TV"
                VideoCategory.ANIME.key -> "ANIME"
                else -> "FILM"
            },
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp)
        )
    }
}

@Composable
private fun VideoProgressBar(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(4.dp)
            .background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(4.dp)
                .background(Color.White, RoundedCornerShape(50))
        )
    }
}

@Composable
private fun VideoChip(text: String, strong: Boolean = false) {
    Text(
        text,
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier
            .background(
                Color.White.copy(alpha = if (strong) 0.26f else 0.12f),
                RoundedCornerShape(50)
            )
            .padding(horizontal = 9.dp, vertical = 3.dp)
    )
}

// ---------------------------------------------------------------------------
// Library screen
// ---------------------------------------------------------------------------

@Composable
fun VelaVideoLibraryScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    remember(context) {
        VideoStore.load(context)
        true
    }

    // The home pad music would play over the movie, so it rests while this screen is open.
    DisposableEffect(Unit) {
        HomeMusic.stop()
        onDispose { HomeMusic.start() }
    }

    var tab by remember { mutableIntStateOf(0) }
    var expandedSeries by remember { mutableStateOf<String?>(null) }
    var request by remember { mutableStateOf<VideoPlayRequest?>(null) }
    var menuUri by remember { mutableStateOf<String?>(null) }
    val category = VideoCategory.values()[tab]

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        var added = 0
        uris.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            if (VideoStore.items.none { it.uri == uri.toString() }) {
                VideoStore.items.add(VideoItem(uri.toString(), videoFileName(context, uri), category.key))
                added++
            }
        }
        VideoStore.save(context)
        Toast.makeText(context, "$added video(s) added to ${category.label}", Toast.LENGTH_SHORT).show()
    }

    val inCategory = VideoStore.items.filter { it.category == category.key }
    val continueItem = VideoStore.items
        .filter { it.positionMs > 5_000 && !it.finished }
        .maxByOrNull { it.lastPlayed }

    @Composable
    fun ItemMenu(item: VideoItem) {
        Box {
            Text(
                "⋯",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clickable {
                        XmbSounds.move()
                        menuUri = item.uri
                    }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            )
            DropdownMenu(
                expanded = menuUri == item.uri,
                onDismissRequest = { menuUri = null }
            ) {
                VideoCategory.values().filter { it.key != item.category }.forEach { target ->
                    DropdownMenuItem(
                        text = { Text("Move to ${target.label}") },
                        onClick = {
                            VideoStore.update(context, item.uri) { it.copy(category = target.key) }
                            menuUri = null
                        }
                    )
                }
                if (item.positionMs > 0) {
                    DropdownMenuItem(
                        text = { Text("Mark as not watched") },
                        onClick = {
                            VideoStore.update(context, item.uri) { it.copy(positionMs = 0L) }
                            menuUri = null
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Remove from library") },
                    onClick = {
                        XmbSounds.back()
                        VideoStore.items.removeAll { it.uri == item.uri }
                        VideoStore.save(context)
                        menuUri = null
                    }
                )
            }
        }
    }

    @Composable
    fun EpisodeRow(item: VideoItem, queue: List<VideoItem>) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(10.dp))
                .clickable {
                    XmbSounds.select()
                    request = VideoPlayRequest(queue, queue.indexOf(item))
                }
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        episodeLabel(item),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(8.dp))
                    if (item.finished) VideoChip("WATCHED")
                    else if (item.resumeAt > 0) VideoChip("RESUME ${formatVideoTime(item.resumeAt)}", strong = true)
                }
                if (item.progress > 0f && !item.finished) {
                    Spacer(Modifier.height(5.dp))
                    VideoProgressBar(item.progress, Modifier.padding(end = 10.dp))
                }
            }
            ItemMenu(item)
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "VELA VIDEO",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    style = videoShadow
                )
                Text(
                    "Movies, TV shows and anime from your device",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
            }
            Text(
                "+ ADD",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .clickable {
                        XmbSounds.select()
                        picker.launch(arrayOf("video/*"))
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }

        // Category tabs
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            VideoCategory.values().forEachIndexed { index, cat ->
                val selected = index == tab
                val count = VideoStore.items.count { it.category == cat.key }
                Text(
                    "${cat.label}  $count",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier
                        .background(
                            Color.White.copy(alpha = if (selected) 0.28f else 0.10f),
                            RoundedCornerShape(50)
                        )
                        .border(
                            1.dp,
                            Color.White.copy(alpha = if (selected) 0.9f else 0.3f),
                            RoundedCornerShape(50)
                        )
                        .clickable {
                            XmbSounds.move()
                            tab = index
                            expandedSeries = null
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp)
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Continue watching
            if (continueItem != null) {
                item(key = "continue") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f))
                                ),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable {
                                XmbSounds.select()
                                request = VideoPlayRequest(listOf(continueItem), 0)
                            }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VideoPoster(
                            cleanVideoTitle(continueItem.name),
                            continueItem.category,
                            Modifier.size(width = 46.dp, height = 64.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "CONTINUE WATCHING",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp
                            )
                            Text(
                                cleanVideoTitle(continueItem.name),
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = videoShadow
                            )
                            Spacer(Modifier.height(5.dp))
                            VideoProgressBar(continueItem.progress)
                        }
                        Box(
                            modifier = Modifier
                                .padding(start = 12.dp)
                                .size(44.dp)
                                .background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(50))
                                .border(1.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center
                        ) {
                            VideoIcon("play", Color.White, Modifier.size(22.dp))
                        }
                    }
                }
            }

            if (inCategory.isEmpty()) {
                item(key = "empty-$tab") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        VideoIcon("film", Color.White.copy(alpha = 0.7f), Modifier.size(64.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "No ${category.label.lowercase()} yet",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Tap + ADD to pick video files. They are added to ${category.label}.",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (category == VideoCategory.MOVIES) {
                // Movies: one row per film
                items(inCategory.sortedBy { it.name.lowercase() }, key = { it.uri }) { movie ->
                    val title = cleanVideoTitle(movie.name)
                    val year = videoYear(movie.name)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.04f))
                                ),
                                RoundedCornerShape(14.dp)
                            )
                            .clickable {
                                XmbSounds.select()
                                request = VideoPlayRequest(listOf(movie), 0)
                            }
                            .padding(start = 10.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VideoPoster(title, movie.category, Modifier.size(width = 54.dp, height = 76.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                title,
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = videoShadow
                            )
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (year != null) VideoChip(year)
                                if (movie.finished) VideoChip("WATCHED")
                                else if (movie.resumeAt > 0) VideoChip("RESUME ${formatVideoTime(movie.resumeAt)}", strong = true)
                            }
                            if (movie.progress > 0f && !movie.finished) {
                                Spacer(Modifier.height(6.dp))
                                VideoProgressBar(movie.progress, Modifier.padding(end = 6.dp))
                            }
                        }
                        ItemMenu(movie)
                    }
                }
            } else {
                // TV shows and anime: grouped into series with their episodes
                val seriesList = groupSeries(inCategory)
                items(seriesList, key = { "${category.key}-${it.name.lowercase()}" }) { series ->
                    val open = expandedSeries == series.name
                    val watched = series.episodes.count { it.finished }
                    val next = series.episodes.firstOrNull { !it.finished } ?: series.episodes.first()

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.04f))
                                ),
                                RoundedCornerShape(14.dp)
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    XmbSounds.move()
                                    expandedSeries = if (open) null else series.name
                                }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VideoPoster(series.name, category.key, Modifier.size(width = 54.dp, height = 76.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    series.name,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = videoShadow
                                )
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    VideoChip("${series.episodes.size} episode(s)")
                                    if (watched > 0) VideoChip("$watched watched")
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "▶  PLAY ${episodeLabel(next).uppercase()}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                        .clickable {
                                            XmbSounds.select()
                                            request = VideoPlayRequest(series.episodes, series.episodes.indexOf(next))
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            Text(
                                if (open) "▾" else "▸",
                                color = Color.White,
                                fontSize = 22.sp,
                                modifier = Modifier.padding(horizontal = 10.dp)
                            )
                        }

                        if (open) {
                            Column(
                                modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                series.episodes.forEach { episode ->
                                    EpisodeRow(episode, series.episodes)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    request?.let { current ->
        VideoPlayerDialog(
            request = current,
            onClose = { request = null }
        )
    }
}

// ---------------------------------------------------------------------------
// Full-screen player
// ---------------------------------------------------------------------------

@Composable
private fun VideoPlayerDialog(request: VideoPlayRequest, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false
        )
    ) {
        VideoPlayerContent(request, onClose)
    }
}

@Composable
private fun VideoPlayerContent(request: VideoPlayRequest, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current

    // Hide the status and navigation bars, and keep the screen on while watching
    val dialogWindow = (view.parent as? DialogWindowProvider)?.window
    SideEffect {
        dialogWindow?.let { window ->
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).apply {
                hide(WindowInsetsCompat.Type.systemBars())
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
    }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                androidx.media3.common.AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true
            )
            setMediaItems(
                request.queue.map { MediaItem.Builder().setUri(it.uri).setMediaId(it.uri).build() },
                request.startIndex,
                request.queue[request.startIndex].resumeAt
            )
            prepare()
            playWhenReady = true
        }
    }

    var currentIndex by remember { mutableIntStateOf(request.startIndex) }
    var isPlaying by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    var videoRatio by remember { mutableFloatStateOf(16f / 9f) }
    var fillScreen by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var controlsVisible by remember { mutableStateOf(true) }
    var touchTick by remember { mutableIntStateOf(0) }
    var seekHint by remember { mutableStateOf<String?>(null) }

    val currentItem = request.queue.getOrNull(currentIndex) ?: request.queue.first()

    fun showControls() {
        controlsVisible = true
        touchTick++
    }

    fun saveCurrent() {
        val item = request.queue.getOrNull(player.currentMediaItemIndex) ?: return
        val pos = player.currentPosition
        val dur = player.duration.takeIf { it > 0 } ?: 0L
        if (dur > 0 || pos > 0) VideoStore.saveProgress(context, item.uri, pos, dur)
    }

    fun seekBy(deltaMs: Long) {
        val target = (player.currentPosition + deltaMs).coerceIn(0L, (player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
        player.seekTo(target)
        position = target
        seekHint = if (deltaMs > 0) "+${deltaMs / 1000}s" else "−${-deltaMs / 1000}s"
        showControls()
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) saveCurrent()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // A finished episode counts as watched
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    request.queue.getOrNull(currentIndex)?.let { previous ->
                        VideoStore.saveProgress(context, previous.uri, previous.durationMs.coerceAtLeast(1L), previous.durationMs.coerceAtLeast(1L))
                    }
                }
                currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
                position = 0L
                duration = player.duration.coerceAtLeast(0L)
            }

            override fun onPlaybackStateChanged(state: Int) {
                duration = player.duration.coerceAtLeast(0L)
                if (state == Player.STATE_ENDED) {
                    request.queue.getOrNull(player.currentMediaItemIndex)?.let {
                        val dur = player.duration.coerceAtLeast(1L)
                        VideoStore.saveProgress(context, it.uri, dur, dur)
                    }
                    showControls()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0 && videoSize.width > 0) {
                    videoRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                Toast.makeText(context, "This video can't be played on this device.", Toast.LENGTH_LONG).show()
            }
        }
        player.addListener(listener)
        onDispose {
            saveCurrent()
            player.removeListener(listener)
            player.release()
        }
    }

    // Keep the time bar moving and save the position now and then
    LaunchedEffect(player) {
        var ticks = 0
        while (true) {
            kotlinx.coroutines.delay(500)
            if (!seeking) {
                position = player.currentPosition.coerceAtLeast(0L)
                duration = player.duration.coerceAtLeast(0L)
            }
            ticks++
            if (ticks % 10 == 0 && player.isPlaying) saveCurrent()
        }
    }

    // Hide the controls after a few seconds of playing
    LaunchedEffect(controlsVisible, isPlaying, touchTick) {
        if (controlsVisible && isPlaying) {
            kotlinx.coroutines.delay(3500)
            controlsVisible = false
        }
    }
    LaunchedEffect(seekHint) {
        if (seekHint != null) {
            kotlinx.coroutines.delay(700)
            seekHint = null
        }
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    val title = if (request.queue.size > 1) {
        parseEpisode(currentItem.name)?.series ?: cleanVideoTitle(currentItem.name)
    } else {
        cleanVideoTitle(currentItem.name)
    }
    val subtitle = if (request.queue.size > 1) episodeLabel(currentItem) else videoYear(currentItem.name) ?: ""

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionCenter, Key.ButtonA, Key.Enter, Key.Spacebar -> {
                        if (player.isPlaying) player.pause() else player.play()
                        showControls()
                        true
                    }
                    Key.DirectionRight -> { seekBy(10_000); true }
                    Key.DirectionLeft -> { seekBy(-10_000); true }
                    Key.ButtonR1 -> { if (player.hasNextMediaItem()) player.seekToNextMediaItem(); showControls(); true }
                    Key.ButtonL1 -> { if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem(); showControls(); true }
                    Key.ButtonB, Key.Escape -> { onClose(); true }
                    else -> false
                }
            },
        contentAlignment = Alignment.Center
    ) {
        // The picture
        AndroidView(
            factory = { ctx ->
                android.view.SurfaceView(ctx).also { player.setVideoSurfaceView(it) }
            },
            modifier = if (fillScreen) Modifier.fillMaxSize() else Modifier.aspectRatio(videoRatio)
        )

        // Taps: show / hide the controls; double tap the left or right half to skip 10 s
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            controlsVisible = !controlsVisible
                            if (controlsVisible) touchTick++
                        },
                        onDoubleTap = { offset ->
                            if (offset.x < size.width / 2f) seekBy(-10_000) else seekBy(10_000)
                        }
                    )
                }
        )

        // "+10s" feedback
        seekHint?.let { hint ->
            Text(
                hint,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                style = videoShadow,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            )
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                // Dark bands at the top and bottom so the buttons are easy to read
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                        .align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                )

                // Top bar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                            .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
                            .clickable { onClose() },
                        contentAlignment = Alignment.Center
                    ) {
                        VideoIcon("close", Color.White, Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            title,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = videoShadow
                        )
                        if (subtitle.isNotBlank()) {
                            Text(subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                        }
                    }
                    Text(
                        if (fillScreen) "FILL" else "FIT",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                            .clickable {
                                fillScreen = !fillScreen
                                showControls()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (speed == 1f) "1x" else "${speed}x",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                            .clickable {
                                val options = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
                                speed = options[(options.indexOf(speed) + 1) % options.size]
                                player.setPlaybackSpeed(speed)
                                showControls()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }

                // Centre buttons
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VideoIcon(
                        "prev",
                        if (request.queue.size > 1) Color.White else Color.White.copy(alpha = 0.3f),
                        Modifier
                            .size(48.dp)
                            .clickable(enabled = request.queue.size > 1) {
                                if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
                                showControls()
                            }
                            .padding(10.dp)
                    )
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clickable { seekBy(-10_000) },
                        contentAlignment = Alignment.Center
                    ) {
                        VideoIcon("back10", Color.White, Modifier.fillMaxSize())
                        Text("10", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Box(
                        modifier = Modifier
                            .size(76.dp)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.16f))
                                ),
                                RoundedCornerShape(50)
                            )
                            .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(50))
                            .clickable {
                                XmbSounds.select()
                                if (player.playbackState == Player.STATE_ENDED) {
                                    player.seekTo(0L)
                                    player.play()
                                } else if (player.isPlaying) {
                                    player.pause()
                                } else {
                                    player.play()
                                }
                                showControls()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VideoIcon(if (isPlaying) "pause" else "play", Color.White, Modifier.size(38.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clickable { seekBy(10_000) },
                        contentAlignment = Alignment.Center
                    ) {
                        VideoIcon("fwd10", Color.White, Modifier.fillMaxSize())
                        Text("10", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    VideoIcon(
                        "next",
                        if (request.queue.size > 1) Color.White else Color.White.copy(alpha = 0.3f),
                        Modifier
                            .size(48.dp)
                            .clickable(enabled = request.queue.size > 1) {
                                if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                                showControls()
                            }
                            .padding(10.dp)
                    )
                }

                // Time bar
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    VideoSlider(
                        value = if (duration > 0L) position.toFloat() / duration.toFloat() else 0f,
                        onValueChange = {
                            seeking = true
                            position = (it * duration).toLong()
                            touchTick++
                        },
                        onFinished = {
                            if (duration > 0L) player.seekTo(position)
                            seeking = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatVideoTime(position), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
                        Text(
                            "-" + formatVideoTime((duration - position).coerceAtLeast(0L)),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}