package com.example.velaportable
import android.content.Context
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.text.format.DateFormat
import java.util.Date
import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import org.json.JSONObject
import android.view.View
import androidx.core.content.edit
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import org.ppsspp.ppsspp.PpssppActivity
import org.ppsspp.ppsspp.NativeSurfaceView
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ppsspp.ppsspp.NativeApp
import coil.compose.AsyncImage
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.produceState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.clip
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.example.velaportable.ui.theme.VELAPortableTheme

private const val PREFS_NAME = "vela_library"
private const val GAMES_KEY = "saved_games"
private const val METADATA_KEY = "game_metadata"
private const val RECENTLY_PLAYED_KEY = "recently_played"

private fun loadGameMetadata(context: Context, gameUri: String): JSONObject {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val allMetadata = try {
        JSONObject(prefs.getString(METADATA_KEY, "{}") ?: "{}")
    } catch (_: Exception) {
        JSONObject()
    }
    return allMetadata.optJSONObject(gameUri) ?: JSONObject()
}

private fun saveGameMetadata(context: Context, gameUri: String, metadata: JSONObject) {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val allMetadata = try {
        JSONObject(prefs.getString(METADATA_KEY, "{}") ?: "{}")
    } catch (_: Exception) {
        JSONObject()
    }
    allMetadata.put(gameUri, metadata)
    prefs.edit {
        putString(METADATA_KEY, allMetadata.toString())
    }
}

private fun loadRecentlyPlayed(context: Context): List<String> {
    val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(RECENTLY_PLAYED_KEY, "[]") ?: "[]"
    return try {
        val array = org.json.JSONArray(raw)
        List(array.length()) { index -> array.optString(index) }
            .filter { it.isNotBlank() }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveRecentlyPlayed(context: Context, gameUri: String) {
    val updated = (listOf(gameUri) + loadRecentlyPlayed(context).filterNot { it == gameUri })
        .take(20)
    val array = org.json.JSONArray()
    updated.forEach(array::put)
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit { putString(RECENTLY_PLAYED_KEY, array.toString()) }
}

private val supportedExtensions = setOf(
    "iso", "cso", "pbp", "chd",
)

data class GameFile(
    val uri: String,
    val name: String,
    val title: String = name.substringBeforeLast("."),
    val gameId: String = "",
    val region: String = "",
    val developer: String = "",
    val publisher: String = "",
    val genre: String = "",
    val releaseDate: String = "",
    val description: String = "",
    val coverUri: String = ""
)

private suspend fun readPpssppMetadata(
    context: Context,
    gameUri: String
): JSONObject? = withContext(Dispatchers.IO) {
    try {
        val result = NativeApp.queryGameMetadata(gameUri) ?: return@withContext null

        val title = cleanGameTitle(result[0] as? String ?: "")
        val gameId = result[1] as? String ?: ""
        val region = result[2] as? String ?: ""
        val iconBytes = result[3] as? ByteArray

        var coverUri = ""

        if (iconBytes != null && iconBytes.isNotEmpty()) {
            val iconFile = File(
                context.filesDir,
                "game_icons/${gameUri.hashCode()}.png"
            )
            iconFile.parentFile?.mkdirs()
            iconFile.writeBytes(iconBytes)
            coverUri = Uri.fromFile(iconFile).toString()
        }

        JSONObject().apply {
            put("title", title)
            put("gameId", gameId)
            put("region", region)
            put("coverUri", coverUri)
        }
    } catch (e: Exception) {
        null
    }
}

class MainActivity : PpssppActivity() {
    private var playingGame by mutableStateOf<GameFile?>(null)
    private var gamePaused by mutableStateOf(false)

    private fun setGameImmersiveMode(enabled: Boolean) {
        window.decorView.systemUiVisibility =
            if (enabled) {
                (
                        View.SYSTEM_UI_FLAG_FULLSCREEN
                                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        )
            } else {
                View.SYSTEM_UI_FLAG_VISIBLE
            }
    }

    override fun onStop() {
        super.onStop()
        // Don't keep playing the pad music while the app is in the background.
        HomeMusic.setBackgrounded(true)
        GameMusic.setBackgrounded(true)
        PauseMusic.setBackgrounded(true)
    }

    override fun onStart() {
        super.onStart()
        HomeMusic.setBackgrounded(false)
        GameMusic.setBackgrounded(false)
        PauseMusic.setBackgrounded(false)
    }

    // Controller input for VELA's own menus. During a game the buttons go to the game.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (ControllerNav.handleKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        if (ControllerNav.handleMotion(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation =
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_USER

        setContent {
            VELAPortableTheme {
                MaterialTheme(
                    colorScheme = darkColorScheme(
                        primary = Color(0xFF8B5CF6),
                        onPrimary = Color.White,
                        secondary = Color(0xFF3B82F6),
                        onSecondary = Color.White,
                        background = Color(0xFF080516),
                        onBackground = Color.White,
                        surface = Color(0xFF17102D),
                        onSurface = Color.White,
                        surfaceVariant = Color(0xFF241744),
                        onSurfaceVariant = Color(0xFFD5CCF2)
                    )
                ) {
                    VelaHome(
                        playingGame = playingGame,
                        gamePaused = gamePaused,
                        onPauseGame = { gamePaused = true },
                        onResumeGame = { gamePaused = false },
                        onLaunchGame = { game ->
                            try {
                                saveRecentlyPlayed(this@MainActivity, game.uri)
                                launchGameFromUri(game.uri)
                                playingGame = game
                                gamePaused = false
                                setGameImmersiveMode(true)
                            } catch (e: Exception) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Could not start PPSSPP: ${e.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        },
                        onReadGameMetadata = { game ->
                            readPpssppMetadata(this@MainActivity, game.uri)
                        },
                        onExitGame = {
                            gamePaused = false
                            playingGame = null
                            setGameImmersiveMode(false)
                        },
                        createPpssppSurface = { context ->
                            NativeSurfaceView(context).also {
                                attachPpssppSurface(it)
                            }
                        }
                    )
                }
            }
        }
    }
}

private fun getFileName(context: Context, uri: Uri): String {
    var name = uri.lastPathSegment ?: "Unknown game"

    try {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(
                    OpenableColumns.DISPLAY_NAME
                )
                if (index >= 0) {
                    name = cursor.getString(index) ?: name
                }
            }
        }
    } catch (_: Exception) {
        // Use the fallback name if the provider cannot return one.
    }

    return name
}

/** Turns full-width letters into normal ones (e.g. "ＳＰＥＣＩＡＬ" -> "SPECIAL") and tidies spaces. */
private fun cleanGameTitle(raw: String): String =
    java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFKC)
        .replace(Regex("\\s+"), " ")
        .trim()

/** Two entries are the same game when the file name and game ID match. */
private fun gameKey(game: GameFile): String = game.name.lowercase() + "|" + game.gameId

private fun loadGames(context: Context): List<GameFile> {
    val prefs = context.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    return prefs.getStringSet(GAMES_KEY, emptySet())
        ?.mapNotNull { savedUri ->
            try {
                val uri = Uri.parse(savedUri)
                val name = getFileName(context, uri)
                val extension = name.substringAfterLast(
                    ".",
                    ""
                ).lowercase()

                if (extension in supportedExtensions) {
                    val metadata = loadGameMetadata(context, savedUri)
                    GameFile(
                        uri = savedUri,
                        name = name,
                        title = cleanGameTitle(metadata.optString("title", name.substringBeforeLast("."))),
                        gameId = metadata.optString("gameId", ""),
                        region = metadata.optString("region", ""),
                        developer = metadata.optString("developer", ""),
                        publisher = metadata.optString("publisher", ""),
                        genre = metadata.optString("genre", ""),
                        releaseDate = metadata.optString("releaseDate", ""),
                        description = metadata.optString("description", ""),
                        coverUri = metadata.optString("coverUri", "")
                    )
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
        }
        ?.sortedBy { it.name.lowercase() }
        ?: emptyList()
}

private const val FAVORITES_KEY = "favorites"

private fun saveGames(context: Context, games: List<GameFile>) {
    context.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    ).edit {
        putStringSet(
            GAMES_KEY,
            games.map { it.uri }.toSet()
        )
    }
}

private fun saveFavorites(context: Context, favorites: Set<String>) {
    context.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    ).edit {
        putStringSet(
            FAVORITES_KEY,
            favorites
        )
    }
}

// ---------------------------------------------------------------------------
// XMB menu sounds (generated in code, plus your own custom sound files)
// ---------------------------------------------------------------------------

private const val SOUNDS_PREF_KEY = "xmb_sounds"
private const val SOUNDS_VOLUME_KEY = "xmb_sounds_volume"
private const val SOUNDS_STYLE_KEY = "xmb_sounds_style"
private const val MAX_CUSTOM_SOUND_BYTES = 1_500_000L
private const val MAX_CUSTOM_SOUND_PLAY_MS = 3000L

object XmbSounds {
    enum class Style(val label: String, val hint: String) {
        CLASSIC("Classic", "Clean, round blips"),
        SOFT("Soft", "Low and mellow"),
        CRYSTAL("Crystal", "Bright, glassy chimes"),
        RETRO("Retro", "8-bit square-wave beeps"),
        CUSTOM("Custom", "Your own sound files"),
        XMB("XMB", "Soft watery bloops with a little echo"),
        SPACE("Space", "Airy, floating tones with a long echo")
    }

    enum class Kind(val label: String, val hint: String) {
        MOVE("Move", "When you move in the menu"),
        SELECT("Select", "When you open something"),
        BACK("Back", "When you go back"),
        START("Startup", "When VELA opens"),
        LAUNCH("Game start", "When a game launches"),
        PAUSE("Pause", "When a game is paused"),
        RESUME("Resume", "When a game continues")
    }

    private var pool: android.media.SoundPool? = null
    private var appContext: Context? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val ids = mutableMapOf<Pair<Style, Kind>, Int>()
    private val customIds = mutableMapOf<Kind, Int>()
    private val ready = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    var enabled: Boolean = true
        private set
    var volume: Float = 0.7f
        private set
    var style: Style = Style.XMB
        private set

    private fun customFileKey(kind: Kind) = "xmb_custom_${kind.name.lowercase()}_file"
    private fun customNameKey(kind: Kind) = "xmb_custom_${kind.name.lowercase()}_name"

    fun init(context: Context) {
        if (pool != null) return
        val app = context.applicationContext
        appContext = app
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(SOUNDS_PREF_KEY, true)
        volume = prefs.getFloat(SOUNDS_VOLUME_KEY, 0.7f).coerceIn(0f, 1f)
        style = Style.values().getOrElse(prefs.getInt(SOUNDS_STYLE_KEY, Style.XMB.ordinal)) { Style.XMB }

        val soundPool = android.media.SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_GAME)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                ready.add(sampleId)
            } else if (sampleId in customIds.values) {
                handler.post {
                    Toast.makeText(
                        app,
                        "That sound could not be loaded. Try a shorter MP3, WAV or OGG file.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        // Generated styles are tiny, so all of them are loaded and switching is instant.
        for (s in Style.values()) {
            if (s == Style.CUSTOM) continue
            for (kind in Kind.values()) {
                try {
                    val file = java.io.File(
                        app.cacheDir,
                        "xmb_${s.name.lowercase()}_${kind.name.lowercase()}.wav"
                    )
                    file.writeBytes(buildWav(s, kind))
                    ids[s to kind] = soundPool.load(file.absolutePath, 1)
                } catch (_: Exception) {
                    // No sound for this effect; the menu still works.
                }
            }
        }

        // Custom sounds the user added earlier.
        for (kind in Kind.values()) {
            val fileName = prefs.getString(customFileKey(kind), null) ?: continue
            val file = java.io.File(app.filesDir, fileName)
            if (file.exists()) {
                customIds[kind] = soundPool.load(file.absolutePath, 1)
            }
        }

        pool = soundPool
    }

    fun release() {
        pool?.release()
        pool = null
        ids.clear()
        customIds.clear()
        ready.clear()
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(SOUNDS_PREF_KEY, value) }
    }

    fun setVolume(context: Context, value: Float) {
        volume = value.coerceIn(0f, 1f)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putFloat(SOUNDS_VOLUME_KEY, volume) }
    }

    fun setStyle(context: Context, value: Style) {
        style = value
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(SOUNDS_STYLE_KEY, value.ordinal) }
    }

    /** Name of the custom file for this slot, or null if the default sound is used. */
    fun customName(context: Context, kind: Kind): String? {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val fileName = prefs.getString(customFileKey(kind), null) ?: return null
        if (!java.io.File(app.filesDir, fileName).exists()) return null
        return prefs.getString(customNameKey(kind), fileName)
    }

    /** Copies the picked audio file into the app and loads it. Returns an error message or null. */
    fun setCustom(context: Context, kind: Kind, uri: Uri, displayName: String): String? {
        val app = context.applicationContext
        val extension = displayName.substringAfterLast('.', "snd")
            .lowercase()
            .filter { it.isLetterOrDigit() }
            .take(5)
            .ifEmpty { "snd" }
        val fileName = "xmb_custom_${kind.name.lowercase()}.$extension"
        val target = java.io.File(app.filesDir, fileName)

        try {
            val input = app.contentResolver.openInputStream(uri)
                ?: return "Could not open that file."
            input.use { source ->
                target.outputStream().use { output -> source.copyTo(output) }
            }
        } catch (_: Exception) {
            target.delete()
            return "Could not read that file."
        }

        if (target.length() > MAX_CUSTOM_SOUND_BYTES) {
            target.delete()
            return "That file is too large. Use a short sound under 1.5 MB."
        }

        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val oldFile = prefs.getString(customFileKey(kind), null)
        if (oldFile != null && oldFile != fileName) {
            java.io.File(app.filesDir, oldFile).delete()
        }
        prefs.edit {
            putString(customFileKey(kind), fileName)
            putString(customNameKey(kind), displayName)
        }

        pool?.let { soundPool ->
            customIds.remove(kind)?.let { old ->
                ready.remove(old)
                soundPool.unload(old)
            }
            customIds[kind] = soundPool.load(target.absolutePath, 1)
        }
        return null
    }

    fun clearCustom(context: Context, kind: Kind) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getString(customFileKey(kind), null)?.let { java.io.File(app.filesDir, it).delete() }
        prefs.edit {
            remove(customFileKey(kind))
            remove(customNameKey(kind))
        }
        customIds.remove(kind)?.let { old ->
            ready.remove(old)
            pool?.unload(old)
        }
    }

    /** "loaded/total" sound samples, shown in the Sounds screen to help find problems. */
    fun loadedSummary(): String {
        val total = ids.size + customIds.size
        val loaded = (ids.values + customIds.values).count { it in ready }
        return "$loaded/$total"
    }

    fun move(rate: Float = 1f) = play(Kind.MOVE, rate)
    fun select() = play(Kind.SELECT)
    fun back() = play(Kind.BACK)
    fun start() = play(Kind.START)
    fun launch() = play(Kind.LAUNCH)
    fun pause() = play(Kind.PAUSE)
    fun resume() = play(Kind.RESUME)

    /** Plays the sound of this event in the current style (used by the preview buttons). */
    fun preview(kind: Kind) = play(kind)

    /** Plays only the custom file for this slot (used by the Add Sounds list). */
    fun previewCustom(kind: Kind) {
        if (!enabled || volume <= 0f) return
        playId(customIds[kind], 1f, limitLength = true)
    }

    private fun play(kind: Kind, rate: Float = 1f) {
        if (!enabled || volume <= 0f) return
        if (style == Style.CUSTOM) {
            val custom = customIds[kind]
            if (custom != null && custom in ready) {
                playId(custom, rate, limitLength = true)
            } else {
                playId(ids[Style.CLASSIC to kind], rate)   // slot not set: use the default sound
            }
        } else {
            playId(ids[style to kind], rate)
        }
    }

    private fun playId(id: Int?, rate: Float, limitLength: Boolean = false) {
        val soundPool = pool ?: return
        if (id == null || id !in ready) return
        val streamId = soundPool.play(id, volume, volume, 1, 0, rate.coerceIn(0.5f, 2f))
        if (limitLength && streamId != 0) {
            handler.postDelayed({ soundPool.stop(streamId) }, MAX_CUSTOM_SOUND_PLAY_MS)
        }
    }

    private enum class Wave { ROUND, SINE, BELL, SQUARE, BUBBLE, TRI }

    private class Voice(
        val wave: Wave,
        val decay: Double,
        val pitch: Double,
        val length: Double,
        val echoMs: Int = 0,
        val echoGain: Double = 0.0,
        val lowpass: Double = 0.0,
        val glide: Double = 0.0,
        val vibrato: Double = 0.0
    )

    private class Note(
        val freq: Double,
        val endFreq: Double,
        val startMs: Int,
        val lengthMs: Int,
        val gain: Double = 1.0
    )

    private fun voiceFor(style: Style): Voice = when (style) {
        Style.CLASSIC, Style.CUSTOM -> Voice(Wave.ROUND, decay = 4.0, pitch = 1.0, length = 1.0)
        Style.SOFT -> Voice(Wave.SINE, decay = 3.0, pitch = 0.7, length = 1.3, lowpass = 0.3)
        Style.CRYSTAL -> Voice(
            Wave.BELL, decay = 3.0, pitch = 1.6, length = 2.2,
            echoMs = 110, echoGain = 0.35
        )
        Style.RETRO -> Voice(Wave.SQUARE, decay = 2.0, pitch = 1.0, length = 0.8)
        // Watery "bloop" with a little echo, in the spirit of the PSP menu.
        Style.XMB -> Voice(
            Wave.BUBBLE, decay = 5.0, pitch = 0.9, length = 1.3,
            echoMs = 95, echoGain = 0.3, lowpass = 0.6, glide = 0.35
        )
        // Airy floating tones with vibrato and a long echo.
        Style.SPACE -> Voice(
            Wave.TRI, decay = 2.5, pitch = 1.0, length = 1.8,
            echoMs = 150, echoGain = 0.42, lowpass = 0.45, vibrato = 0.008
        )
    }

    private fun notesFor(kind: Kind): List<Note> = when (kind) {
        Kind.MOVE -> listOf(Note(1150.0, 1000.0, 0, 70))
        Kind.SELECT -> listOf(
            Note(700.0, 700.0, 0, 70, 0.9),
            Note(1050.0, 1050.0, 60, 130)
        )
        Kind.BACK -> listOf(Note(820.0, 520.0, 0, 120))
        // Rising four-note arpeggio (C5 E5 G5 C6)
        Kind.START -> listOf(
            Note(523.25, 523.25, 0, 320, 0.7),
            Note(659.25, 659.25, 120, 320, 0.7),
            Note(783.99, 783.99, 240, 320, 0.8),
            Note(1046.5, 1046.5, 360, 500)
        )
        // Upward sweep that lands on a bright chord
        Kind.LAUNCH -> listOf(
            Note(440.0, 880.0, 0, 220, 0.7),
            Note(783.99, 783.99, 200, 350, 0.8),
            Note(1046.5, 1046.5, 200, 350, 0.8),
            Note(1318.5, 1318.5, 200, 350, 0.5)
        )
        Kind.PAUSE -> listOf(
            Note(880.0, 880.0, 0, 90),
            Note(587.33, 587.33, 80, 160)
        )
        Kind.RESUME -> listOf(
            Note(587.33, 587.33, 0, 90),
            Note(880.0, 880.0, 80, 160)
        )
    }

    private fun waveSample(wave: Wave, phase: Double): Double = when (wave) {
        Wave.ROUND -> (sin(phase) + 0.3 * sin(2.0 * phase)) / 1.3
        Wave.SINE -> sin(phase)
        Wave.BELL -> (sin(phase) + 0.5 * sin(2.76 * phase) + 0.25 * sin(5.4 * phase)) / 1.75
        Wave.SQUARE -> if (sin(phase) >= 0.0) 0.5 else -0.5
        Wave.BUBBLE -> (sin(phase) + 0.2 * sin(3.0 * phase)) / 1.2
        Wave.TRI -> 2.0 / PI * kotlin.math.asin(sin(phase))
    }

    // Mixes the notes of one sound, adds echo / softening, and returns a 16-bit mono WAV.
    private fun buildWav(style: Style, kind: Kind): ByteArray {
        val sampleRate = 22050
        val voice = voiceFor(style)
        val notes = notesFor(kind)

        val tailMs = if (voice.echoMs > 0) voice.echoMs * 5 else 20
        val endMs = notes.maxOf { it.startMs + (it.lengthMs * voice.length).toInt() } + tailMs
        val total = sampleRate * endMs / 1000
        val mix = DoubleArray(total)

        for (note in notes) {
            val start = sampleRate * note.startMs / 1000
            val count = (sampleRate * note.lengthMs * voice.length / 1000.0).toInt()
            var phase = 0.0
            for (i in 0 until count) {
                val index = start + i
                if (index >= total) break
                val t = i / sampleRate.toDouble()
                val p = i / count.toDouble()
                var freq = (note.freq + (note.endFreq - note.freq) * p) * voice.pitch
                freq *= 1.0 + voice.glide * kotlin.math.exp(-t / 0.02)
                if (voice.vibrato > 0.0) freq *= 1.0 + voice.vibrato * sin(2.0 * PI * 6.0 * t)
                phase += 2.0 * PI * freq / sampleRate

                val attack = kotlin.math.min(1.0, i / (sampleRate * 0.004))
                val release = kotlin.math.min(1.0, (1.0 - p) * 20.0)
                val envelope = attack * release * kotlin.math.exp(-voice.decay * p)
                mix[index] += waveSample(voice.wave, phase) * envelope * note.gain
            }
        }

        if (voice.echoMs > 0) {
            val delay = sampleRate * voice.echoMs / 1000
            for (i in delay until total) mix[i] += mix[i - delay] * voice.echoGain
        }
        if (voice.lowpass > 0.0) {
            var y = 0.0
            for (i in 0 until total) {
                y += voice.lowpass * (mix[i] - y)
                mix[i] = y
            }
        }

        var peak = 0.0
        for (value in mix) peak = kotlin.math.max(peak, kotlin.math.abs(value))
        val scale = if (peak > 0.0) 0.7 / peak else 0.0

        val dataLength = total * 2
        val buffer = java.nio.ByteBuffer
            .allocate(44 + dataLength)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buffer.put("RIFF".toByteArray())
        buffer.putInt(36 + dataLength)
        buffer.put("WAVE".toByteArray())
        buffer.put("fmt ".toByteArray())
        buffer.putInt(16)
        buffer.putShort(1)                    // PCM
        buffer.putShort(1)                    // mono
        buffer.putInt(sampleRate)
        buffer.putInt(sampleRate * 2)         // byte rate
        buffer.putShort(2)                    // block align
        buffer.putShort(16)                   // bits per sample
        buffer.put("data".toByteArray())
        buffer.putInt(dataLength)
        for (value in mix) buffer.putShort((value * scale * Short.MAX_VALUE).toInt().toShort())
        return buffer.array()
    }
}

@Composable
fun XmbSoundSettings(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var enabled by remember { mutableStateOf(XmbSounds.enabled) }
    var volume by remember { mutableFloatStateOf(XmbSounds.volume) }
    var style by remember { mutableStateOf(XmbSounds.style) }
    var customNames by remember {
        mutableStateOf(XmbSounds.Kind.values().associateWith { XmbSounds.customName(context, it) })
    }
    var pendingKind by remember { mutableStateOf<XmbSounds.Kind?>(null) }
    var musicOn by remember { mutableStateOf(PauseMusic.enabled) }
    var musicVolume by remember { mutableFloatStateOf(PauseMusic.volume) }
    var homeMusicOn by remember { mutableStateOf(HomeMusic.enabled) }
    var homeMusicVolume by remember { mutableFloatStateOf(HomeMusic.volume) }
    var gameMusicOn by remember { mutableStateOf(GameMusic.enabled) }
    var gameMusicVolume by remember { mutableFloatStateOf(GameMusic.volume) }
    var gamePreview by remember { mutableStateOf<GameGenre?>(null) }
    val homePausedForPreview = remember { booleanArrayOf(false) }
    val dim = if (enabled) 1f else 0.4f

    // Stop the pause-pad preview when leaving this screen and bring the home pad back.
    DisposableEffect(Unit) {
        onDispose {
            PauseMusic.stop()
            GameMusic.stop()
            if (homePausedForPreview[0]) {
                homePausedForPreview[0] = false
                HomeMusic.start()
            }
        }
    }

    val soundPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val kind = pendingKind
        pendingKind = null
        if (uri != null && kind != null) {
            val error = XmbSounds.setCustom(context, kind, uri, getFileName(context, uri))
            if (error != null) {
                Toast.makeText(context, error, Toast.LENGTH_LONG).show()
            } else {
                customNames = XmbSounds.Kind.values()
                    .associateWith { XmbSounds.customName(context, it) }
                // Switch to the Custom style so the new sound is used right away.
                style = XmbSounds.Style.CUSTOM
                XmbSounds.setStyle(context, XmbSounds.Style.CUSTOM)
                scope.launch {
                    kotlinx.coroutines.delay(500)   // give SoundPool a moment to load it
                    XmbSounds.previewCustom(kind)
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header card with a live equalizer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                    ),
                    RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SoundBars(
                active = enabled,
                modifier = Modifier.size(width = 46.dp, height = 36.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Menu Sounds",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    style = xmbShadow
                )
                Text(
                    if (enabled) "On  •  ${style.label}" else "Off",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
                Text(
                    "Loaded sounds: ${XmbSounds.loadedSummary()}",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 10.sp
                )
            }
            androidx.compose.material3.Switch(
                checked = enabled,
                onCheckedChange = {
                    enabled = it
                    XmbSounds.setEnabled(context, it)
                    if (it) XmbSounds.select()
                }
            )
        }

        SoundSectionLabel("VOLUME")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("♪", color = Color.White.copy(alpha = dim), fontSize = 18.sp)
            androidx.compose.material3.Slider(
                value = volume,
                onValueChange = {
                    volume = it
                    XmbSounds.setVolume(context, it)
                },
                onValueChangeFinished = { XmbSounds.move() },
                enabled = enabled,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            Text(
                "${(volume * 100).toInt()}%",
                color = Color.White.copy(alpha = dim),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(44.dp),
                textAlign = TextAlign.End
            )
        }

        Text(
            "Menu sounds use your media volume. If you hear nothing, turn the media volume up.",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 11.sp
        )

        SoundSectionLabel("HOME MUSIC")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Home pad", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Soft background music on the home screen",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.sp
                )
            }
            androidx.compose.material3.Switch(
                checked = homeMusicOn,
                onCheckedChange = {
                    homeMusicOn = it
                    HomeMusic.setEnabled(context, it)
                    if (it) HomeMusic.start()
                }
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("♫", color = Color.White.copy(alpha = if (homeMusicOn) 1f else 0.4f), fontSize = 18.sp)
            androidx.compose.material3.Slider(
                value = homeMusicVolume,
                onValueChange = {
                    homeMusicVolume = it
                    HomeMusic.setVolume(context, it)
                },
                enabled = homeMusicOn,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            Text(
                "${(homeMusicVolume * 100).toInt()}%",
                color = Color.White.copy(alpha = if (homeMusicOn) 1f else 0.4f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(44.dp),
                textAlign = TextAlign.End
            )
        }

        SoundSectionLabel("PAUSE SCREEN MUSIC")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Ambient pad", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Soft background music while a game is paused",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.sp
                )
            }
            androidx.compose.material3.Switch(
                checked = musicOn,
                onCheckedChange = {
                    musicOn = it
                    PauseMusic.setEnabled(context, it)
                }
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("♫", color = Color.White.copy(alpha = if (musicOn) 1f else 0.4f), fontSize = 18.sp)
            androidx.compose.material3.Slider(
                value = musicVolume,
                onValueChange = {
                    musicVolume = it
                    PauseMusic.setVolume(context, it)
                },
                enabled = musicOn,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            Text(
                "${(musicVolume * 100).toInt()}%",
                color = Color.White.copy(alpha = if (musicOn) 1f else 0.4f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(44.dp),
                textAlign = TextAlign.End
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    homePausedForPreview[0] = true
                    HomeMusic.stop()
                    PauseMusic.start(force = true)
                },
                shape = RoundedCornerShape(50)
            ) { Text("▶ Preview pad", color = Color.White) }
            OutlinedButton(
                onClick = {
                    PauseMusic.stop()
                    if (homePausedForPreview[0]) {
                        homePausedForPreview[0] = false
                        HomeMusic.start()
                    }
                },
                shape = RoundedCornerShape(50)
            ) { Text("■ Stop", color = Color.White) }
        }

        SoundSectionLabel("GAME MUSIC (BY GENRE)")
        PrefSwitchRow(
            title = "Game music",
            hint = "Music that fits the game's genre on its details screen",
            checked = gameMusicOn
        ) {
            gameMusicOn = it
            GameMusic.setEnabled(context, it)
            if (!it) gamePreview = null
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("♫", color = Color.White.copy(alpha = if (gameMusicOn) 1f else 0.4f), fontSize = 18.sp)
            androidx.compose.material3.Slider(
                value = gameMusicVolume,
                onValueChange = {
                    gameMusicVolume = it
                    GameMusic.setVolume(context, it)
                },
                enabled = gameMusicOn,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
            )
            Text(
                "${(gameMusicVolume * 100).toInt()}%",
                color = Color.White.copy(alpha = if (gameMusicOn) 1f else 0.4f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(44.dp),
                textAlign = TextAlign.End
            )
        }
        Text(
            "Tap a genre to hear its music:",
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 11.sp
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            GameGenre.values().forEach { genre ->
                val selected = gamePreview == genre
                Text(
                    (if (selected) "■ " else "▶ ") + genre.label,
                    color = Color.White,
                    fontSize = 12.sp,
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
                            if (selected) {
                                GameMusic.stop()
                                gamePreview = null
                            } else {
                                PauseMusic.stop()
                                GameMusic.play(genre, force = true)
                                gamePreview = genre
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        SoundSectionLabel("SOUND STYLE")
        XmbSounds.Style.values().sortedBy { it == XmbSounds.Style.CUSTOM }.forEach { option ->
            SoundStyleRow(
                option = option,
                selected = option == style,
                dim = dim
            ) {
                style = option
                XmbSounds.setStyle(context, option)
                XmbSounds.select()
            }
        }

        SoundSectionLabel("ADD YOUR OWN SOUNDS")
        Text(
            "Pick a short MP3, WAV or OGG file (under 1.5 MB) for each action. " +
                    "Sounds longer than 3 seconds are cut off.",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 11.sp
        )
        XmbSounds.Kind.values().forEach { kind ->
            val fileName = customNames[kind]
            CustomSoundSlot(
                kind = kind,
                fileName = fileName,
                onAdd = {
                    pendingKind = kind
                    soundPicker.launch(arrayOf("audio/*"))
                },
                onClear = {
                    XmbSounds.clearCustom(context, kind)
                    customNames = XmbSounds.Kind.values()
                        .associateWith { XmbSounds.customName(context, it) }
                },
                onPlay = { XmbSounds.previewCustom(kind) }
            )
        }

        SoundSectionLabel("PREVIEW")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            XmbSounds.Kind.values().forEach { kind ->
                OutlinedButton(
                    onClick = { XmbSounds.preview(kind) },
                    shape = RoundedCornerShape(50)
                ) { Text("▶ ${kind.label}", color = Color.White.copy(alpha = dim)) }
            }
        }
    }
}

@Composable
private fun SoundSectionLabel(text: String) {
    Text(
        text,
        color = Color.White.copy(alpha = 0.7f),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp,
        modifier = Modifier.padding(top = 4.dp)
    )
}

@Composable
private fun SoundStyleRow(
    option: XmbSounds.Style,
    selected: Boolean,
    dim: Float,
    onClick: () -> Unit
) {
    val glyph = when (option) {
        XmbSounds.Style.CLASSIC -> "♪"
        XmbSounds.Style.SOFT -> "≈"
        XmbSounds.Style.CRYSTAL -> "✦"
        XmbSounds.Style.RETRO -> "▦"
        XmbSounds.Style.CUSTOM -> "+"
        XmbSounds.Style.XMB -> "◍"
        XmbSounds.Style.SPACE -> "✧"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) {
                    Brush.horizontalGradient(
                        listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.04f))
                    )
                } else {
                    androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = 0.06f))
                },
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                .border(
                    1.5.dp,
                    Color.White.copy(alpha = if (selected) 0.9f else 0.45f),
                    RoundedCornerShape(10.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(glyph, color = Color.White.copy(alpha = dim), fontSize = 18.sp)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                option.label,
                color = Color.White.copy(alpha = if (selected) 1f else 0.8f),
                fontSize = 16.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                style = xmbShadow
            )
            Text(
                option.hint,
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 11.sp
            )
        }
        if (selected) {
            Text("✓", color = Color.White, fontSize = 18.sp)
        }
    }
}

/** One "add a sound" slot: shows the chosen file, with play, remove and add/change controls. */
@Composable
private fun CustomSoundSlot(
    kind: XmbSounds.Kind,
    fileName: String?,
    onAdd: () -> Unit,
    onClear: () -> Unit,
    onPlay: () -> Unit
) {
    val hasSound = fileName != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (hasSound) 0.30f else 0.12f),
                            Color.White.copy(alpha = 0.06f)
                        )
                    ),
                    RoundedCornerShape(12.dp)
                )
                .border(
                    1.5.dp,
                    Color.White.copy(alpha = if (hasSound) 0.9f else 0.4f),
                    RoundedCornerShape(12.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                if (hasSound) "♫" else "+",
                color = Color.White,
                fontSize = if (hasSound) 20.sp else 24.sp
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                kind.label,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                style = xmbShadow
            )
            Text(
                fileName ?: "Default sound  •  ${kind.hint}",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }

        if (hasSound) {
            Text(
                "▶",
                color = Color.White,
                fontSize = 16.sp,
                modifier = Modifier
                    .clickable(onClick = onPlay)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
            Text(
                "✕",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 16.sp,
                modifier = Modifier
                    .clickable(onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }

        Text(
            if (hasSound) "CHANGE" else "ADD",
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                .clickable(onClick = onAdd)
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun SoundBars(active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "soundBars")
    val levels = listOf(520, 780, 640, 900, 700).mapIndexed { index, duration ->
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(duration, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar$index"
        )
    }

    Canvas(modifier) {
        val count = levels.size
        val gap = size.width * 0.08f
        val barWidth = (size.width - gap * (count - 1)) / count
        levels.forEachIndexed { index, level ->
            val fraction = if (active) level.value else 0.15f
            val barHeight = size.height * fraction
            drawRoundRect(
                color = Color.White.copy(alpha = if (active) 0.9f else 0.35f),
                topLeft = Offset(index * (barWidth + gap), size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Pause screen background music: a soft ambient pad, generated in code
// ---------------------------------------------------------------------------

private const val PAUSE_MUSIC_PREF_KEY = "xmb_pause_music"
private const val PAUSE_MUSIC_VOLUME_KEY = "xmb_pause_music_volume"
private const val HOME_MUSIC_PREF_KEY = "xmb_home_music"
private const val HOME_MUSIC_VOLUME_KEY = "xmb_home_music_volume"

/**
 * A looping ambient pad built from slow chords. Every chord is a list of frequencies:
 * the first is the bass, the rest form the pad. Used for both the pause and home music.
 */
class PadPlayer(
    private val prefKey: String,
    private val volumeKey: String,
    private val defaultVolume: Float,
    private val chords: List<DoubleArray>,
    private val loopSeconds: Int,
    private val tremoloCycles: Int,
    private val sparkleCycles: Int,
    private val brightness: Double,
    private val shimmerGain: Double,
    private val render: (() -> ShortArray)? = null
) {
    private class Playing(val track: android.media.AudioTrack) {
        var generation = 0
        var volume = 0f
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var samples: ShortArray? = null
    private var generating = false
    private var wanted = false
    private var playing: Playing? = null
    private var resumeAfterBackground = false

    var enabled: Boolean = true
        private set
    var volume: Float = defaultVolume
        private set

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(prefKey, true)
        volume = prefs.getFloat(volumeKey, defaultVolume).coerceIn(0f, 1f)
    }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(prefKey, value) }
        if (!value) stop()
    }

    fun setVolume(context: Context, value: Float) {
        volume = value.coerceIn(0f, 1f)
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putFloat(volumeKey, volume) }
        playing?.let { fadeTo(it, volume, 150) }
    }

    /** Starts the pad (fades in). The first start builds the loop in the background. */
    fun start(force: Boolean = false) {
        if (!enabled && !force) return
        wanted = true

        val current = playing
        if (current != null) {
            fadeTo(current, volume, 400)
            return
        }

        val data = samples
        if (data != null) {
            begin(data)
            return
        }

        if (generating) return
        generating = true
        Thread {
            val built = generate()
            handler.post {
                samples = built
                generating = false
                if (wanted && playing == null) begin(built)
            }
        }.start()
    }

    /** Fades the pad out and releases the audio track. */
    fun stop() {
        wanted = false
        val current = playing ?: return
        playing = null
        fadeTo(current, 0f, 500) {
            try { current.track.stop() } catch (_: Exception) {}
            current.track.release()
        }
    }

    /** Called when the app goes to / returns from the background. */
    fun setBackgrounded(value: Boolean) {
        if (value) {
            if (wanted) {
                resumeAfterBackground = true
                stop()
            }
        } else if (resumeAfterBackground) {
            resumeAfterBackground = false
            start()
        }
    }

    /** Stops right away (app is closing). */
    fun release() {
        wanted = false
        val current = playing ?: return
        playing = null
        current.generation++
        try { current.track.stop() } catch (_: Exception) {}
        current.track.release()
    }

    private fun begin(data: ShortArray) {
        try {
            val track = android.media.AudioTrack.Builder()
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_GAME)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    android.media.AudioFormat.Builder()
                        .setSampleRate(PAD_SAMPLE_RATE)
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(data.size * 2)
                .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                .build()
            track.write(data, 0, data.size)
            track.setLoopPoints(0, data.size / 2, -1)   // seamless loop over the whole pad
            track.setVolume(0f)
            track.play()

            val newPlaying = Playing(track)
            playing = newPlaying
            fadeTo(newPlaying, volume, 1500)
        } catch (_: Exception) {
            playing = null
        }
    }

    private fun fadeTo(target: Playing, to: Float, durationMs: Int, onDone: (() -> Unit)? = null) {
        val generation = ++target.generation
        val from = target.volume
        val steps = kotlin.math.max(1, durationMs / 40)
        var step = 0

        val runnable = object : Runnable {
            override fun run() {
                if (generation != target.generation) return   // a newer fade took over
                step++
                target.volume = from + (to - from) * (step / steps.toFloat())
                try { target.track.setVolume(target.volume) } catch (_: Exception) {}
                if (step < steps) handler.postDelayed(this, 40) else onDone?.invoke()
            }
        }
        handler.post(runnable)
    }

    // Four slow chords (Cmaj7, Am7, Fmaj7, Gsus2) that melt into each other.
    // Every frequency is snapped to a whole number of cycles per loop and the chord
    // windows wrap around, so the end of the loop joins its start without a click.
    private fun generate(): ShortArray {
        render?.let { return it() }
        val seconds = loopSeconds.toDouble()
        val frames = PAD_SAMPLE_RATE * loopSeconds
        val twoPi = 2.0 * PI

        val segment = seconds / chords.size

        fun snap(f: Double) = Math.round(f * seconds) / seconds

        // Per chord: left/right frequencies (slightly detuned for width) and gains.
        val left = chords.map { chord -> chord.mapIndexed { i, f -> snap(if (i == 0) f else f * 0.9985) } }
        val right = chords.map { chord -> chord.mapIndexed { i, f -> snap(if (i == 0) f else f * 1.0015) } }
        val gains = chords.map { chord ->
            chord.indices.map { i -> if (i == 0) 0.9 else 0.55 - 0.04 * i }
        }

        val mix = DoubleArray(frames * 2)

        for (n in 0 until frames) {
            val t = n / PAD_SAMPLE_RATE.toDouble()
            val tremolo = 1.0 + 0.12 * sin(twoPi * tremoloCycles * t / seconds)        // 6 slow swells per loop
            val sparkle = 0.5 + 0.5 * sin(twoPi * sparkleCycles * t / seconds)         // faint high shimmer
            var l = 0.0
            var r = 0.0

            for (k in chords.indices) {
                var d = t - (k + 0.5) * segment
                if (d > seconds / 2) d -= seconds else if (d < -seconds / 2) d += seconds
                if (kotlin.math.abs(d) >= segment) continue

                val window = cos(PI * d / (2.0 * segment)).let { it * it }   // Hann crossfade
                val chordLeft = left[k]
                val chordRight = right[k]
                val chordGain = gains[k]

                for (j in chordLeft.indices) {
                    val sl = sin(twoPi * chordLeft[j] * t)
                    val sr = sin(twoPi * chordRight[j] * t)
                    // sine plus a gentle third harmonic = warm, hollow pad tone
                    val toneL = sl + brightness * (3.0 * sl - 4.0 * sl * sl * sl)
                    val toneR = sr + brightness * (3.0 * sr - 4.0 * sr * sr * sr)
                    l += toneL * chordGain[j] * window
                    r += toneR * chordGain[j] * window
                }

                // High shimmer: top note one octave up, fading in and out
                val top = chordLeft.last() * 2.0
                val shimmer = sin(twoPi * snap(top) * t) * shimmerGain * sparkle * window
                l += shimmer
                r += shimmer * 0.8
            }

            mix[n * 2] = l * tremolo
            mix[n * 2 + 1] = r * tremolo
        }

        var peak = 0.0
        for (value in mix) peak = kotlin.math.max(peak, kotlin.math.abs(value))
        val scale = if (peak > 0.0) 0.6 * Short.MAX_VALUE / peak else 0.0

        return ShortArray(mix.size) { (mix[it] * scale).toInt().toShort() }
    }
}

private const val PAD_SAMPLE_RATE = 16000

/** Pause screen pad: Cmaj7 - Am7 - Fmaj7 - Gsus2, slow and warm. */
val PauseMusic = PadPlayer(
    prefKey = PAUSE_MUSIC_PREF_KEY,
    volumeKey = PAUSE_MUSIC_VOLUME_KEY,
    defaultVolume = 0.5f,
    chords = listOf(
        doubleArrayOf(65.41, 130.81, 164.81, 196.00, 246.94, 329.63),
        doubleArrayOf(55.00, 110.00, 164.81, 196.00, 261.63, 329.63),
        doubleArrayOf(43.65, 87.31, 220.00, 261.63, 329.63, 440.00),
        doubleArrayOf(49.00, 98.00, 146.83, 196.00, 220.00, 293.66)
    ),
    loopSeconds = 24,
    tremoloCycles = 6,
    sparkleCycles = 9,
    brightness = 0.22,
    shimmerGain = 0.10
)

/** Home pad (new): Dmaj9 - Bm7 - Gmaj7 - Asus4, brighter and more open, with a longer loop. */
val HomeMusic = PadPlayer(
    prefKey = HOME_MUSIC_PREF_KEY,
    volumeKey = HOME_MUSIC_VOLUME_KEY,
    defaultVolume = 0.35f,
    chords = listOf(
        doubleArrayOf(73.42, 146.83, 185.00, 220.00, 277.18, 329.63),
        doubleArrayOf(61.74, 123.47, 185.00, 220.00, 293.66, 369.99),
        doubleArrayOf(49.00, 98.00, 246.94, 293.66, 369.99, 493.88),
        doubleArrayOf(55.00, 110.00, 164.81, 293.66, 329.63, 440.00)
    ),
    loopSeconds = 32,
    tremoloCycles = 4,
    sparkleCycles = 12,
    brightness = 0.30,
    shimmerGain = 0.16
)

// ---------------------------------------------------------------------------
// Local users (profiles stored on this device only)
// ---------------------------------------------------------------------------

private const val USERS_PREF_KEY = "vela_local_users"
private const val ACTIVE_USER_PREF_KEY = "vela_active_user"

data class LocalUser(
    val id: String,
    val name: String,
    val glyph: String,          // "initial" or a symbol
    val colorIndex: Int,
    val playSeconds: Long = 0L,
    val launches: Int = 0,
    val githubUsername: String = "",
    val useGithubImage: Boolean = false
)

private val userColors = listOf(
    Color(0xFF5B8CFF), Color(0xFFFF6B6B), Color(0xFF3DDC84), Color(0xFFFFB84D),
    Color(0xFFB57BFF), Color(0xFFFF7BC5), Color(0xFF39D0D8), Color(0xFFC7CCD6)
)
private val userGlyphs = listOf("initial", "★", "♪", "♥", "☾", "✦", "♣", "⚑")
private const val MAX_USER_NAME = 16

object LocalUsers {
    val users = mutableStateListOf<LocalUser>()
    var activeId by mutableStateOf<String?>(null)
        private set

    val active: LocalUser?
        get() = users.firstOrNull { it.id == activeId }

    fun init(context: Context) {
        if (users.isNotEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        try {
            val array = org.json.JSONArray(prefs.getString(USERS_PREF_KEY, "[]"))
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                users.add(
                    LocalUser(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        glyph = o.optString("glyph", "initial"),
                        colorIndex = o.optInt("color", 0),
                        playSeconds = o.optLong("playSeconds", 0L),
                        launches = o.optInt("launches", 0)
                    )
                )
            }
        } catch (_: Exception) {
            // Unreadable data: start with no users.
        }
        val saved = prefs.getString(ACTIVE_USER_PREF_KEY, null)
        activeId = if (users.any { it.id == saved }) saved else users.firstOrNull()?.id
    }

    private fun save(context: Context) {
        val array = org.json.JSONArray()
        users.forEach { u ->
            array.put(
                JSONObject().apply {
                    put("id", u.id)
                    put("name", u.name)
                    put("glyph", u.glyph)
                    put("color", u.colorIndex)
                    put("playSeconds", u.playSeconds)
                    put("launches", u.launches)
                }
            )
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(USERS_PREF_KEY, array.toString())
            putString(ACTIVE_USER_PREF_KEY, activeId)
        }
    }

    /** Returns an error message, or null when the name can be used. */
    fun validateName(name: String): String? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> "Enter a name for the user."
            trimmed.length > MAX_USER_NAME -> "Use $MAX_USER_NAME characters or fewer."
            users.any { it.name.equals(trimmed, ignoreCase = true) } -> "That name is already used."
            else -> null
        }
    }

    fun create(context: Context, name: String, glyph: String, colorIndex: Int): LocalUser {
        val user = LocalUser(
            id = java.util.UUID.randomUUID().toString(),
            name = name.trim(),
            glyph = glyph,
            colorIndex = colorIndex
        )
        users.add(user)
        activeId = user.id
        save(context)
        return user
    }

    fun switchTo(context: Context, id: String) {
        if (users.any { it.id == id }) {
            activeId = id
            save(context)
        }
    }

    fun delete(context: Context, id: String) {
        users.removeAll { it.id == id }
        if (activeId == id) activeId = users.firstOrNull()?.id
        save(context)
    }

    private fun updateActive(context: Context, change: (LocalUser) -> LocalUser) {
        val index = users.indexOfFirst { it.id == activeId }
        if (index >= 0) {
            users[index] = change(users[index])
            save(context)
        }
    }

    fun addPlayTime(context: Context, seconds: Long) =
        updateActive(context) { it.copy(playSeconds = it.playSeconds + seconds) }

    fun addLaunch(context: Context) =
        updateActive(context) { it.copy(launches = it.launches + 1) }
}

private fun formatPlayTime(seconds: Long): String {
    val minutes = seconds / 60
    return when {
        minutes < 1 -> "No play time yet"
        minutes < 60 -> "$minutes min played"
        else -> "${minutes / 60} h ${minutes % 60} min played"
    }
}

@Composable
fun UserAvatar(user: LocalUser?, size: Dp, modifier: Modifier = Modifier) {
    val color = if (user == null) Color(0xFF6B7280) else userColors[user.colorIndex.coerceIn(0, userColors.lastIndex)]
    val glyph = when {
        user == null -> "?"
        user.glyph == "initial" -> user.name.take(1).uppercase()
        else -> user.glyph
    }
    // The active user (or the guest) shows my GitHub profile image, if that is switched on.
    val showGithub = AccountPrefs.useGithubAvatar &&
            AccountPrefs.githubUser.isNotBlank() &&
            (user == null || user.id == LocalUsers.activeId)

    Box(
        modifier = modifier
            .size(size)
            .background(
                Brush.verticalGradient(listOf(color, color.copy(alpha = 0.65f))),
                RoundedCornerShape(50)
            )
            .clip(RoundedCornerShape(50))
            .border(1.5.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center
    ) {
        // The letter stays underneath, so there is something to see until the image loads
        Text(
            glyph,
            color = Color.White,
            fontSize = (size.value * 0.46f).sp,
            fontWeight = FontWeight.Bold
        )
        if (showGithub) {
            AsyncImage(
                model = githubAvatarUrl(AccountPrefs.githubUser, size),
                contentDescription = "GitHub profile image",
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
fun XmbUsersScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var creating by remember { mutableStateOf(false) }
    var confirmDeleteId by remember { mutableStateOf<String?>(null) }

    if (creating) {
        UserCreateForm(
            modifier = modifier,
            onDone = { creating = false },
            onCancel = {
                XmbSounds.back()
                creating = false
            }
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "LOCAL USERS",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )
        Text(
            "Profiles are saved on this device only. Tap a user to switch.",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 12.sp
        )
        Spacer(Modifier.height(4.dp))

        XmbListRow(
            title = "Create User",
            subtitle = "Add a new local profile",
            onClick = {
                XmbSounds.select()
                creating = true
            }
        ) {
            Text("+", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light)
        }

        LocalUsers.users.forEach { user ->
            val isActive = user.id == LocalUsers.activeId
            val confirming = confirmDeleteId == user.id

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (isActive) {
                            Brush.horizontalGradient(
                                listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f))
                            )
                        } else {
                            androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = 0.07f))
                        },
                        RoundedCornerShape(12.dp)
                    )
                    .clickable {
                        if (!isActive) {
                            XmbSounds.select()
                            LocalUsers.switchTo(context, user.id)
                        }
                    }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UserAvatar(user, 48.dp)
                Spacer(Modifier.width(14.dp))

                if (confirming) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Delete ${user.name}?",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "Their play time will be removed.",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        "CANCEL",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable {
                                XmbSounds.back()
                                confirmDeleteId = null
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                    Text(
                        "DELETE",
                        color = Color(0xFFFF8A8A),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clickable {
                                XmbSounds.select()
                                LocalUsers.delete(context, user.id)
                                confirmDeleteId = null
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            user.name,
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            style = xmbShadow
                        )
                        Text(
                            "${formatPlayTime(user.playSeconds)}  •  ${user.launches} launch(es)",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 11.sp
                        )
                    }
                    if (isActive) {
                        Text(
                            "ACTIVE",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            modifier = Modifier
                                .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                    Text(
                        "✕",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 16.sp,
                        modifier = Modifier
                            .clickable { confirmDeleteId = user.id }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        if (LocalUsers.users.isEmpty()) {
            Text(
                "No users yet. Create one to get started.",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}

@Composable
private fun UserCreateForm(
    modifier: Modifier = Modifier,
    onDone: () -> Unit,
    onCancel: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var name by remember { mutableStateOf("") }
    var glyph by remember { mutableStateOf("initial") }
    var colorIndex by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    val preview = LocalUser(
        id = "preview",
        name = name.trim().ifEmpty { "?" },
        glyph = glyph,
        colorIndex = colorIndex
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "CREATE USER",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            UserAvatar(preview, 72.dp)
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        if (it.length <= MAX_USER_NAME) {
                            name = it
                            error = null
                        }
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = error != null,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    error ?: "${name.trim().length}/$MAX_USER_NAME",
                    color = if (error != null) Color(0xFFFF8A8A) else Color.White.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        SoundSectionLabel("AVATAR")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            userGlyphs.forEach { option ->
                val selected = option == glyph
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .background(
                            Color.White.copy(alpha = if (selected) 0.28f else 0.10f),
                            RoundedCornerShape(50)
                        )
                        .border(
                            1.5.dp,
                            Color.White.copy(alpha = if (selected) 0.95f else 0.3f),
                            RoundedCornerShape(50)
                        )
                        .clickable {
                            XmbSounds.move()
                            glyph = option
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (option == "initial") "Aa" else option,
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        SoundSectionLabel("COLOR")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            userColors.forEachIndexed { index, color ->
                val selected = index == colorIndex
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(color, RoundedCornerShape(50))
                        .border(
                            if (selected) 3.dp else 1.dp,
                            Color.White.copy(alpha = if (selected) 1f else 0.4f),
                            RoundedCornerShape(50)
                        )
                        .clickable {
                            XmbSounds.move()
                            colorIndex = index
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (selected) Text("✓", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onCancel, shape = RoundedCornerShape(50)) {
                Text("CANCEL", color = Color.White)
            }
            Button(
                onClick = {
                    val problem = LocalUsers.validateName(name)
                    if (problem != null) {
                        error = problem
                    } else {
                        val created = LocalUsers.create(context, name, glyph, colorIndex)
                        XmbSounds.select()
                        Toast.makeText(context, "Welcome, ${created.name}!", Toast.LENGTH_SHORT).show()
                        onDone()
                    }
                },
                shape = RoundedCornerShape(50)
            ) {
                Text("CREATE USER")
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Gameplay options + FPS counter
// ---------------------------------------------------------------------------

private const val FPS_SHOW_KEY = "gameplay_show_fps"
private const val FPS_CORNER_KEY = "gameplay_fps_corner"
private const val FPS_GRAPH_KEY = "gameplay_fps_graph"

object GameplayPrefs {
    var showFps by mutableStateOf(false)
        private set
    var fpsCorner by mutableIntStateOf(1)      // 0 top-left, 1 top-right, 2 bottom-left, 3 bottom-right
        private set
    var fpsGraph by mutableStateOf(true)
        private set

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        showFps = prefs.getBoolean(FPS_SHOW_KEY, false)
        fpsCorner = prefs.getInt(FPS_CORNER_KEY, 1).coerceIn(0, 3)
        fpsGraph = prefs.getBoolean(FPS_GRAPH_KEY, true)
    }

    fun setShowFps(context: Context, value: Boolean) {
        showFps = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(FPS_SHOW_KEY, value) }
    }

    fun setFpsCorner(context: Context, value: Int) {
        fpsCorner = value.coerceIn(0, 3)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(FPS_CORNER_KEY, fpsCorner) }
    }

    fun setFpsGraph(context: Context, value: Boolean) {
        fpsGraph = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(FPS_GRAPH_KEY, value) }
    }
}

private fun fpsCornerAlignment(corner: Int): Alignment = when (corner) {
    0 -> Alignment.TopStart
    2 -> Alignment.BottomStart
    3 -> Alignment.BottomEnd
    else -> Alignment.TopEnd
}

/**
 * A small FPS counter: frames per second, frame time and an optional graph of the last
 * few seconds. It measures how often the screen is updated (Choreographer), so it shows
 * the display's frame rate rather than PPSSPP's internal emulation speed.
 */
@Composable
fun FpsOverlay(showGraph: Boolean, modifier: Modifier = Modifier) {
    var fps by remember { mutableIntStateOf(0) }
    var frameMs by remember { mutableFloatStateOf(0f) }
    val history = remember { mutableStateListOf<Float>() }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            val metrics = runCatching {
                NativeApp.getGameFps()
            }.getOrNull()

            val actualFps = metrics
                ?.getOrNull(2)
                ?.takeIf { it.isFinite() && it > 0f } ?: 0f

            fps = actualFps.toInt()
            frameMs = if (actualFps > 0f) 1000f / actualFps else 0f

            history.add(actualFps)
            while (history.size > 24) {
                history.removeAt(0)
            }

            kotlinx.coroutines.delay(500)
        }
    }

    val color = when {
        fps >= 55 -> Color(0xFF6BFF9A)
        fps >= 30 -> Color(0xFFFFD166)
        else -> Color(0xFFFF6B6B)
    }

    Column(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "$fps",
                color = color,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(4.dp))
            Text(
                "FPS",
                color = Color.White.copy(alpha = 0.8f),
                fontSize = 10.sp,
                modifier = Modifier.padding(bottom = 3.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                String.format(java.util.Locale.US, "%.1f ms", frameMs),
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 10.sp,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }

        if (showGraph) {
            Canvas(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .size(width = 96.dp, height = 22.dp)
            ) {
                val top = kotlin.math.max(60f, history.maxOrNull() ?: 60f)
                val count = history.size

                if (count >= 2) {
                    val path = Path()
                    history.forEachIndexed { i, v ->
                        val x = size.width * i / (24 - 1).toFloat()
                        val y = size.height * (1f - (v / top).coerceIn(0f, 1f))
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path,
                        color,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = 1.5.dp.toPx(),
                            cap = androidx.compose.ui.graphics.StrokeCap.Round,
                            join = androidx.compose.ui.graphics.StrokeJoin.Round
                        )
                    )
                }
            }
        }
    }
}

@Composable
fun XmbGameplaySettings(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val corners = listOf("Top left", "Top right", "Bottom left", "Bottom right")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            "GAMEPLAY",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )

        @Composable
        fun SwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(hint, color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
                }
                androidx.compose.material3.Switch(checked = checked, onCheckedChange = onChange)
            }
        }

        SwitchRow(
            title = "FPS counter",
            hint = "Show frames per second while playing",
            checked = GameplayPrefs.showFps
        ) {
            XmbSounds.select()
            GameplayPrefs.setShowFps(context, it)
        }

        SoundSectionLabel("POSITION")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            corners.forEachIndexed { index, label ->
                val selected = GameplayPrefs.fpsCorner == index
                Text(
                    label,
                    color = Color.White,
                    fontSize = 12.sp,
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
                            GameplayPrefs.setFpsCorner(context, index)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        SwitchRow(
            title = "Frame graph",
            hint = "Draw a small graph of the last few seconds",
            checked = GameplayPrefs.fpsGraph
        ) {
            XmbSounds.select()
            GameplayPrefs.setFpsGraph(context, it)
        }

        SoundSectionLabel("PREVIEW")
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(8.dp)
        ) {
            if (GameplayPrefs.showFps) {
                FpsOverlay(
                    showGraph = GameplayPrefs.fpsGraph,
                    modifier = Modifier.align(fpsCornerAlignment(GameplayPrefs.fpsCorner))
                )
            } else {
                Text(
                    "FPS counter is off",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        Text(
            "The counter shows how often the screen updates (the display frame rate). " +
                    "It is not PPSSPP's internal game speed, so a slow game can still show a high number.",
            color = Color.White.copy(alpha = 0.55f),
            fontSize = 11.sp
        )
    }
}

// ---------------------------------------------------------------------------
// Wi-Fi: status, nearby networks and a signal icon
// ---------------------------------------------------------------------------

data class WifiNetwork(
    val ssid: String,
    val level: Int,           // 0..4
    val secured: Boolean,
    val band: String,
    val connected: Boolean
)

data class WifiStatus(
    val available: Boolean = true,
    val enabled: Boolean = false,
    val connected: Boolean = false,
    val ssid: String? = null,
    val level: Int = 0,        // 0..4
    val rssi: Int = 0,
    val linkSpeedMbps: Int = 0,
    val frequencyMhz: Int = 0,
    val ip: String? = null,
    val networks: List<WifiNetwork> = emptyList(),
    val needsPermission: Boolean = false
)

private fun wifiBandName(frequencyMhz: Int): String = when {
    frequencyMhz in 2400..2500 -> "2.4 GHz"
    frequencyMhz in 4900..5899 -> "5 GHz"
    frequencyMhz >= 5900 -> "6 GHz"
    else -> "—"
}

private fun wifiSignalLabel(level: Int): String = when (level) {
    4 -> "Excellent"
    3 -> "Good"
    2 -> "Fair"
    1 -> "Weak"
    else -> "Very weak"
}

@Suppress("DEPRECATION")
private fun wifiLevelFor(wm: android.net.wifi.WifiManager, rssi: Int): Int =
    if (Build.VERSION.SDK_INT >= 30) {
        wm.calculateSignalLevel(rssi).coerceIn(0, 4)
    } else {
        android.net.wifi.WifiManager.calculateSignalLevel(rssi, 5).coerceIn(0, 4)
    }

/** Reads the current Wi-Fi state. Never throws: missing permissions just give less detail. */
@Suppress("DEPRECATION")
private fun readWifiStatus(context: Context, includeScan: Boolean = true): WifiStatus {
    val app = context.applicationContext
    val wm = app.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
        ?: return WifiStatus(available = false)

    val hasLocation = androidx.core.content.ContextCompat.checkSelfPermission(
        app, android.Manifest.permission.ACCESS_FINE_LOCATION
    ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    return try {
        val enabled = wm.isWifiEnabled

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val onWifi = caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
        val connected = enabled && onWifi

        val info = wm.connectionInfo
        val currentSsid = info?.ssid
            ?.removeSurrounding("\"")
            ?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }

        val ipInt = info?.ipAddress ?: 0
        val ip = if (connected && ipInt != 0) {
            "${ipInt and 0xff}.${(ipInt shr 8) and 0xff}.${(ipInt shr 16) and 0xff}.${(ipInt shr 24) and 0xff}"
        } else {
            null
        }

        var networks = emptyList<WifiNetwork>()
        if (includeScan && enabled && hasLocation) {
            try {
                networks = wm.scanResults
                    .filter { !it.SSID.isNullOrBlank() }
                    .groupBy { it.SSID }
                    .map { (ssid, results) ->
                        val best = results.maxByOrNull { it.level }!!
                        val security = best.capabilities ?: ""
                        WifiNetwork(
                            ssid = ssid,
                            level = wifiLevelFor(wm, best.level),
                            secured = listOf("WEP", "PSK", "EAP", "SAE", "OWE").any { security.contains(it) },
                            band = wifiBandName(best.frequency),
                            connected = connected && ssid == currentSsid
                        )
                    }
                    .sortedWith(
                        compareByDescending<WifiNetwork> { it.connected }.thenByDescending { it.level }
                    )
            } catch (_: SecurityException) {
                // Scan results are not allowed right now.
            }
        }

        WifiStatus(
            enabled = enabled,
            connected = connected,
            ssid = if (connected) currentSsid else null,
            level = if (connected && info != null) wifiLevelFor(wm, info.rssi) else 0,
            rssi = info?.rssi ?: 0,
            linkSpeedMbps = if (connected) (info?.linkSpeed ?: 0) else 0,
            frequencyMhz = if (connected) (info?.frequency ?: 0) else 0,
            ip = ip,
            networks = networks,
            needsPermission = !hasLocation
        )
    } catch (_: SecurityException) {
        WifiStatus(needsPermission = !hasLocation)
    } catch (_: Exception) {
        WifiStatus(available = false)
    }
}

/** Signal level 0..4 when on Wi-Fi, or -1 when not connected (used by the status bar). */
private fun readWifiLevel(context: Context): Int {
    val status = readWifiStatus(context, includeScan = false)
    return if (status.connected) status.level else -1
}

private fun openWifiSettings(context: Context) {
    try {
        val intent = if (Build.VERSION.SDK_INT >= 29) {
            Intent(android.provider.Settings.Panel.ACTION_WIFI)
        } else {
            Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
        }
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        try {
            context.startActivity(
                Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            Toast.makeText(context, "Could not open Wi-Fi settings.", Toast.LENGTH_SHORT).show()
        }
    }
}

/** The classic Wi-Fi fan: a dot and three arcs. [level] 0..4 lights the arcs. */
@Composable
fun WifiSignalIcon(
    level: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    off: Boolean = false
) {
    Canvas(modifier) {
        val s = size.minDimension
        val strokeWidth = s * 0.09f
        val cx = size.width / 2f
        val cy = size.height * 0.86f
        val litArcs = if (off) 0 else ((level + 1) * 3 / 5).coerceIn(0, 3)
        val dim = tint.copy(alpha = tint.alpha * 0.25f)

        for (i in 0 until 3) {
            val r = s * (0.25f + 0.20f * i)
            drawArc(
                color = if (i < litArcs) tint else dim,
                startAngle = 225f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(cx - r, cy - r),
                size = Size(2f * r, 2f * r),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        drawCircle(
            color = if (off) dim else tint,
            radius = strokeWidth * 0.9f,
            center = Offset(cx, cy)
        )
        if (off) {
            drawLine(
                color = tint,
                start = Offset(size.width * 0.15f, size.height * 0.1f),
                end = Offset(size.width * 0.85f, size.height * 0.9f),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun XmbWifiScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var status by remember { mutableStateOf(readWifiStatus(context)) }
    var scanning by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        status = readWifiStatus(context)
        if (!granted) {
            Toast.makeText(
                context,
                "Without location access, Android hides network names.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // Keep the screen up to date while it is open.
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(4000)
            status = readWifiStatus(context)
        }
    }

    @Suppress("DEPRECATION")
    fun scanNow() {
        scope.launch {
            scanning = true
            try {
                val wm = context.applicationContext
                    .getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
                wm?.startScan()
            } catch (_: Exception) {
                // Scans are throttled by Android; the cached results are still shown.
            }
            kotlinx.coroutines.delay(2500)
            status = readWifiStatus(context)
            scanning = false
        }
    }

    val headline = when {
        !status.available -> "Wi-Fi not available"
        !status.enabled -> "Wi-Fi is off"
        status.connected -> status.ssid ?: "Connected"
        else -> "Not connected"
    }
    val subline = when {
        !status.available -> "This device has no Wi-Fi."
        !status.enabled -> "Turn Wi-Fi on to connect."
        status.connected -> "${wifiSignalLabel(status.level)} signal  •  ${wifiBandName(status.frequencyMhz)}"
        else -> "Choose a network to connect."
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                    ),
                    RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WifiSignalIcon(
                level = status.level,
                tint = Color.White,
                off = !status.enabled || !status.connected,
                modifier = Modifier.size(54.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    headline,
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = xmbShadow
                )
                Text(subline, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            }
            Text(
                if (status.enabled) "ON" else "OFF",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // Connection details
        if (status.connected) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                @Composable
                fun DetailRow(label: String, value: String) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                DetailRow("Signal", "${wifiSignalLabel(status.level)} (${status.rssi} dBm)")
                DetailRow("Speed", if (status.linkSpeedMbps > 0) "${status.linkSpeedMbps} Mbps" else "—")
                DetailRow("Band", wifiBandName(status.frequencyMhz))
                DetailRow("IP address", status.ip ?: "—")
            }
        }

        // Actions
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    XmbSounds.select()
                    openWifiSettings(context)
                },
                shape = RoundedCornerShape(50)
            ) { Text("WI-FI SETTINGS") }
            OutlinedButton(
                onClick = {
                    XmbSounds.move()
                    scanNow()
                },
                enabled = !scanning && status.enabled,
                shape = RoundedCornerShape(50)
            ) { Text(if (scanning) "SCANNING…" else "SCAN", color = Color.White) }
        }

        // Permission hint
        if (status.needsPermission && status.available) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Network names are hidden", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Android needs location access to show the Wi-Fi name and nearby networks.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                }
                Text(
                    "ALLOW",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                        .clickable {
                            XmbSounds.select()
                            permissionLauncher.launch(android.Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // Nearby networks
        if (status.enabled && !status.needsPermission) {
            SoundSectionLabel("NEARBY NETWORKS")
            if (status.networks.isEmpty()) {
                Text(
                    "No networks found. Tap Scan, and make sure location is switched on in Android.",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.sp
                )
            }
            status.networks.forEach { network ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (network.connected) {
                                Brush.horizontalGradient(
                                    listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.04f))
                                )
                            } else {
                                androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = 0.07f))
                            },
                            RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            XmbSounds.select()
                            Toast.makeText(
                                context,
                                "Connect to ${network.ssid} in Android's Wi-Fi settings.",
                                Toast.LENGTH_SHORT
                            ).show()
                            openWifiSettings(context)
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WifiSignalIcon(
                        level = network.level,
                        tint = Color.White,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            network.ssid,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            style = xmbShadow
                        )
                        Text(
                            "${network.band}  •  ${if (network.secured) "Secured" else "Open"}",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 11.sp
                        )
                    }
                    if (network.connected) {
                        Text(
                            "CONNECTED",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp,
                            modifier = Modifier
                                .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        Text(
            "Android decides which network is used. Pick or change it in Wi-Fi settings.",
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp
        )
    }
}

// ---------------------------------------------------------------------------
// Preferences (Configure VELA Portable)
// ---------------------------------------------------------------------------

private const val PREF_SHOW_CLOCK = "pref_show_clock"
private const val PREF_SHOW_BATTERY = "pref_show_battery"
private const val PREF_SHOW_WIFI = "pref_show_wifi"
private const val PREF_SHOW_USER = "pref_show_user_chip"
private const val PREF_KEEP_SCREEN_ON = "pref_keep_screen_on"
private const val PREF_HAPTICS = "pref_haptics"
private const val PREF_CONFIRM_EXIT = "pref_confirm_exit"
private const val PREF_SHOW_BOOT = "pref_show_boot"
private const val PREF_START_CATEGORY = "pref_start_category"

object AppPrefs {
    var showClock by mutableStateOf(true)
        private set
    var showBattery by mutableStateOf(true)
        private set
    var showWifi by mutableStateOf(true)
        private set
    var showUserChip by mutableStateOf(true)
        private set
    var keepScreenOn by mutableStateOf(false)
        private set
    var haptics by mutableStateOf(false)
        private set
    var confirmExit by mutableStateOf(true)
        private set
    var showBoot by mutableStateOf(true)
        private set
    var startCategory by mutableStateOf("HOME")
        private set

    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        showClock = prefs.getBoolean(PREF_SHOW_CLOCK, true)
        showBattery = prefs.getBoolean(PREF_SHOW_BATTERY, true)
        showWifi = prefs.getBoolean(PREF_SHOW_WIFI, true)
        showUserChip = prefs.getBoolean(PREF_SHOW_USER, true)
        keepScreenOn = prefs.getBoolean(PREF_KEEP_SCREEN_ON, false)
        haptics = prefs.getBoolean(PREF_HAPTICS, false)
        confirmExit = prefs.getBoolean(PREF_CONFIRM_EXIT, true)
        showBoot = prefs.getBoolean(PREF_SHOW_BOOT, true)
        startCategory = prefs.getString(PREF_START_CATEGORY, "HOME") ?: "HOME"
    }

    /** Changes one on/off preference and saves it. */
    fun set(context: Context, key: String, value: Boolean) {
        when (key) {
            PREF_SHOW_CLOCK -> showClock = value
            PREF_SHOW_BATTERY -> showBattery = value
            PREF_SHOW_WIFI -> showWifi = value
            PREF_SHOW_USER -> showUserChip = value
            PREF_KEEP_SCREEN_ON -> keepScreenOn = value
            PREF_HAPTICS -> haptics = value
            PREF_CONFIRM_EXIT -> confirmExit = value
            PREF_SHOW_BOOT -> showBoot = value
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(key, value) }
    }

    fun setStartCategory(context: Context, value: String) {
        startCategory = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(PREF_START_CATEGORY, value) }
    }

    fun resetAll(context: Context) {
        showClock = true
        showBattery = true
        showWifi = true
        showUserChip = true
        keepScreenOn = false
        haptics = false
        confirmExit = true
        showBoot = true
        startCategory = "HOME"
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            remove(PREF_SHOW_CLOCK)
            remove(PREF_SHOW_BATTERY)
            remove(PREF_SHOW_WIFI)
            remove(PREF_SHOW_USER)
            remove(PREF_KEEP_SCREEN_ON)
            remove(PREF_HAPTICS)
            remove(PREF_CONFIRM_EXIT)
            remove(PREF_SHOW_BOOT)
            remove(PREF_START_CATEGORY)
        }
    }
}

@Composable
private fun PrefSwitchRow(
    title: String,
    hint: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(hint, color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
        }
        androidx.compose.material3.Switch(
            checked = checked,
            onCheckedChange = {
                XmbSounds.select()
                onChange(it)
            }
        )
    }
}

@Composable
fun XmbPreferencesScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var confirmReset by remember { mutableStateOf(false) }

    val startOptions = listOf(
        "HOME" to "Home",
        "GAMES" to "Games",
        "MEDIA" to "Media",
        "RECENT" to "Recent",
        "FAVORITES" to "Favorites",
        "SETTINGS" to "Settings"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "PREFERENCES",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )
        Text(
            "Configure VELA Portable",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 12.sp
        )

        SoundSectionLabel("STATUS BAR")
        PrefSwitchRow("Clock", "Show the date and time", AppPrefs.showClock) {
            AppPrefs.set(context, PREF_SHOW_CLOCK, it)
        }
        PrefSwitchRow("Battery", "Show the battery icon", AppPrefs.showBattery) {
            AppPrefs.set(context, PREF_SHOW_BATTERY, it)
        }
        PrefSwitchRow("Wi-Fi", "Show the Wi-Fi signal icon", AppPrefs.showWifi) {
            AppPrefs.set(context, PREF_SHOW_WIFI, it)
        }
        PrefSwitchRow("Active user", "Show the user name on the home screen", AppPrefs.showUserChip) {
            AppPrefs.set(context, PREF_SHOW_USER, it)
        }

        SoundSectionLabel("BEHAVIOR")
        PrefSwitchRow("Boot screen", "Show the VELA logo animation when the app starts", AppPrefs.showBoot) {
            AppPrefs.set(context, PREF_SHOW_BOOT, it)
        }
        OutlinedButton(
            onClick = {
                XmbSounds.select()
                BootState.replayRequest++
            },
            shape = RoundedCornerShape(50)
        ) { Text("▶ PREVIEW BOOT SCREEN", color = Color.White) }
        PrefSwitchRow("Keep screen on", "Stop the screen from turning off while VELA is open", AppPrefs.keepScreenOn) {
            AppPrefs.set(context, PREF_KEEP_SCREEN_ON, it)
        }
        PrefSwitchRow("Haptic feedback", "A light tick when you move in the menu", AppPrefs.haptics) {
            AppPrefs.set(context, PREF_HAPTICS, it)
        }
        PrefSwitchRow("Confirm before exiting a game", "Ask before leaving a paused game", AppPrefs.confirmExit) {
            AppPrefs.set(context, PREF_CONFIRM_EXIT, it)
        }

        SoundSectionLabel("START ON")
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            startOptions.forEach { (id, label) ->
                val selected = AppPrefs.startCategory == id
                Text(
                    label,
                    color = Color.White,
                    fontSize = 12.sp,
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
                            AppPrefs.setStartCategory(context, id)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
        Text(
            "The category that is selected when VELA starts.",
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp
        )

        SoundSectionLabel("RESET")
        if (!confirmReset) {
            OutlinedButton(
                onClick = {
                    XmbSounds.select()
                    confirmReset = true
                },
                shape = RoundedCornerShape(50)
            ) { Text("RESET PREFERENCES", color = Color.White) }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Reset all preferences on this page?",
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "CANCEL",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable {
                            XmbSounds.back()
                            confirmReset = false
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
                Text(
                    "RESET",
                    color = Color(0xFFFF8A8A),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable {
                            XmbSounds.select()
                            AppPrefs.resetAll(context)
                            confirmReset = false
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
        Text(
            "Your games, users, theme and sounds are not changed.",
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp
        )
    }
}

// ---------------------------------------------------------------------------
// System Information
// ---------------------------------------------------------------------------

private class SystemInfo(
    val sections: List<Pair<String, List<Pair<String, String>>>>,
    val ramFraction: Float,
    val ramText: String,
    val storageFraction: Float,
    val storageText: String
)

private fun formatBytes(bytes: Long): String {
    val gb = bytes / 1_073_741_824.0
    return if (gb >= 1.0) {
        String.format(java.util.Locale.US, "%.1f GB", gb)
    } else {
        String.format(java.util.Locale.US, "%d MB", bytes / 1_048_576)
    }
}

private fun formatDuration(millis: Long): String {
    val minutes = millis / 60_000
    val days = minutes / (60 * 24)
    val hours = (minutes / 60) % 24
    val mins = minutes % 60
    return when {
        days > 0 -> "$days d $hours h"
        hours > 0 -> "$hours h $mins min"
        else -> "$mins min"
    }
}

@Suppress("DEPRECATION")
private fun readSystemInfo(context: Context): SystemInfo {
    val app = context.applicationContext

    // Memory
    val activityManager = app.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
    val mem = android.app.ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }
    val ramUsed = (mem.totalMem - mem.availMem).coerceAtLeast(0L)

    // Storage
    var storageTotal = 0L
    var storageFree = 0L
    try {
        val stat = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        storageTotal = stat.totalBytes
        storageFree = stat.availableBytes
    } catch (_: Exception) {
    }

    // Battery
    val battery = try {
        app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    } catch (_: Exception) {
        null
    }
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) level * 100 / scale else -1
    val status = battery?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
    val statusText = when (status) {
        BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
        BatteryManager.BATTERY_STATUS_FULL -> "Full"
        BatteryManager.BATTERY_STATUS_DISCHARGING, BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
        else -> "Unknown"
    }
    val healthText = when (battery?.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
        BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
        BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheated"
        BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
        BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
        else -> "Unknown"
    }
    val temperature = (battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0

    // Display
    val metrics = context.resources.displayMetrics
    val refresh: Float? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            context.display?.refreshRate
        } else {
            (context.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager)
                .defaultDisplay.refreshRate
        }
    } catch (_: Exception) {
        null
    }

    // App
    var versionName = "—"
    var versionCode = 0L
    try {
        val pkg = app.packageManager.getPackageInfo(app.packageName, 0)
        versionName = pkg.versionName ?: "—"
        versionCode = if (Build.VERSION.SDK_INT >= 28) pkg.longVersionCode else pkg.versionCode.toLong()
    } catch (_: Exception) {
    }

    val prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val gameCount = try { loadGames(context).size } catch (_: Exception) { 0 }
    val favoriteCount = prefs.getStringSet("favorites", emptySet())?.size ?: 0
    val totalPlay = LocalUsers.users.sumOf { it.playSeconds }

    val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""

    val sections = listOf(
        "Device" to listOf(
            "Model" to "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            "Codename" to Build.DEVICE,
            "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Security patch" to (Build.VERSION.SECURITY_PATCH ?: "—"),
            "Device uptime" to formatDuration(android.os.SystemClock.elapsedRealtime())
        ),
        "Processor" to listOfNotNull(
            "Architecture" to (Build.SUPPORTED_ABIS.firstOrNull() ?: "—"),
            "Cores" to Runtime.getRuntime().availableProcessors().toString(),
            "Hardware" to Build.HARDWARE,
            if (soc.isNotBlank() && soc != "unknown") "SoC" to soc else null
        ),
        "Display" to listOf(
            "Resolution" to "${metrics.widthPixels} × ${metrics.heightPixels}",
            "Density" to "${metrics.densityDpi} dpi",
            "Refresh rate" to (refresh?.let { String.format(java.util.Locale.US, "%.0f Hz", it) } ?: "—")
        ),
        "Battery" to listOf(
            "Level" to if (percent >= 0) "$percent%" else "—",
            "Status" to statusText,
            "Health" to healthText,
            "Temperature" to String.format(java.util.Locale.US, "%.1f °C", temperature)
        ),
        "VELA Portable" to listOf(
            "Version" to "$versionName ($versionCode)",
            "Package" to app.packageName,
            "Games in library" to gameCount.toString(),
            "Favorites" to favoriteCount.toString(),
            "Local users" to LocalUsers.users.size.toString(),
            "Total play time" to formatPlayTime(totalPlay)
        )
    )

    return SystemInfo(
        sections = sections,
        ramFraction = if (mem.totalMem > 0) ramUsed.toFloat() / mem.totalMem else 0f,
        ramText = "${formatBytes(ramUsed)} of ${formatBytes(mem.totalMem)} used",
        storageFraction = if (storageTotal > 0) (storageTotal - storageFree).toFloat() / storageTotal else 0f,
        storageText = "${formatBytes(storageTotal - storageFree)} of ${formatBytes(storageTotal)} used"
    )
}

@Composable
private fun UsageBar(title: String, detail: String, fraction: Float) {
    val clamped = fraction.coerceIn(0f, 1f)
    val barColor = if (clamped > 0.9f) Color(0xFFFF8A8A) else Color.White

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("${(clamped * 100).toInt()}%", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(8.dp)
                    .background(barColor.copy(alpha = 0.9f), RoundedCornerShape(50))
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(detail, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
    }
}

@Composable
fun XmbSystemInfoScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var info by remember { mutableStateOf(readSystemInfo(context)) }

    // Memory and battery change, so refresh every few seconds.
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(3000)
            info = readSystemInfo(context)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "SYSTEM INFORMATION",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    style = xmbShadow
                )
                Text(
                    "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
            }
            Text(
                "COPY",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                    .clickable {
                        XmbSounds.select()
                        val text = buildString {
                            info.sections.forEach { (title, rows) ->
                                appendLine(title)
                                rows.forEach { (label, value) -> appendLine("  $label: $value") }
                            }
                            appendLine("Memory: ${info.ramText}")
                            appendLine("Storage: ${info.storageText}")
                        }
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("System information", text))
                        Toast.makeText(context, "System information copied", Toast.LENGTH_SHORT).show()
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }

        UsageBar("Memory", info.ramText, info.ramFraction)
        UsageBar("Storage", info.storageText, info.storageFraction)

        info.sections.forEach { (title, rows) ->
            SoundSectionLabel(title.uppercase())
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rows.forEach { (label, value) ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            label,
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            value,
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VelaAboutScreen(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(
            "ABOUT & DEVELOPERS",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )

        Text(
            "VELA PORTABLE",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )

        Text(
            "Developed by JellexGXAlen0210",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp,
            style = xmbShadow
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.3f))

        Text(
            "PPSSPP",
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )

        Text(
            "Created by Henrik Rydgård and contributors.",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp,
            style = xmbShadow
        )

        HorizontalDivider(color = Color.White.copy(alpha = 0.3f))

        Text(
            "OPEN-SOURCE LICENSE",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )

        Text(
            text = "GNU General Public License v2 or later (GPLv2+)",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = 15.sp,
            style = xmbShadow,
            modifier = Modifier.clickable {
                XmbSounds.select()
                try {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://opensource.org/license/GPL-2.0")
                    )
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not open link.", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

// ---------------------------------------------------------------------------
// Boot screen: the VELA Portable startup animation (PSP style)
// ---------------------------------------------------------------------------

private object BootState {
    /** The boot screen is shown once per app launch (not again after rotating the phone). */
    var shown = false

    /** Increase this to play the boot screen again (used by the preview button). */
    var replayRequest by mutableIntStateOf(0)

    /** How many replay requests were already played. */
    var replayHandled = 0

    /** The startup chime plays once per app launch. */
    var chimePlayed = false
}

/**
 * Black screen, a glow and silk waves fade in, the VELA logo opens up, the startup
 * chime plays, then everything fades into the home menu. Tap to skip.
 */
@Composable
fun VelaBootScreen(
    theme: XmbTheme,
    wallpaperChoice: Int = 0,
    customWallpaperUri: String? = null,
    onFinished: () -> Unit
) {
    val logo = remember { Animatable(0f) }
    val overlay = remember { Animatable(1f) }
    var skipped by remember { mutableStateOf(false) }

    // Back skips the animation instead of closing the app.
    BackHandler(enabled = true) { skipped = true }

    LaunchedEffect(skipped) {
        if (!skipped) {
            kotlinx.coroutines.delay(300)
            launch {
                kotlinx.coroutines.delay(300)
                BootState.chimePlayed = true
                XmbSounds.start()
            }
            logo.animateTo(1f, tween(1800, easing = FastOutSlowInEasing))
            kotlinx.coroutines.delay(1200)
        }
        overlay.animateTo(0f, tween(if (skipped) 250 else 800))
        onFinished()
    }

    val p = logo.value

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = overlay.value }
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { skipped = true },
        contentAlignment = Alignment.Center
    ) {
        when (wallpaperChoice) {
            1 -> {
                Image(
                    painter = painterResource(R.drawable.vela_abstract_waves),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            }

            2 -> {
                if (customWallpaperUri != null) {
                    VelaCustomWallpaper(customWallpaperUri)
                }
            }
        }

        // Soft glow behind the logo
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.radialGradient(
                    colors = listOf(theme.mid.copy(alpha = 0.6f * p), Color.Transparent),
                    center = center,
                    radius = size.maxDimension * (0.35f + 0.35f * p)
                )
            )
        }

        // Silk waves fade in with the logo
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.85f * logo.value }
        ) {
            VelaWaves(theme)
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "VELA",
                color = Color.White.copy(alpha = p),
                fontSize = 60.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (22f - 16f * p).sp,   // the letters draw together as it appears
                style = TextStyle(
                    shadow = Shadow(
                        color = Color.White.copy(alpha = 0.55f * p),
                        offset = Offset.Zero,
                        blurRadius = 30f
                    )
                )
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .width((170f * p).dp)
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.8f * p), RoundedCornerShape(50))
            )
            Spacer(Modifier.height(12.dp))
            Text(
                "PORTABLE",
                color = Color.White.copy(alpha = ((p - 0.5f) * 2f).coerceIn(0f, 1f) * 0.85f),
                fontSize = 15.sp,
                letterSpacing = 10.sp
            )
        }
    }
}

// ---------------------------------------------------------------------------
// My Account: GitHub profile (name, profile image, repositories)
// ---------------------------------------------------------------------------

private const val ACCOUNT_USER_KEY = "github_user"
private const val ACCOUNT_AVATAR_KEY = "github_avatar_on"
private const val ACCOUNT_CACHE_KEY = "github_cache"
private const val DEFAULT_GITHUB_USER = "JellexGXAlen0210"

data class GithubRepo(
    val name: String,
    val description: String,
    val language: String,
    val stars: Int,
    val url: String
)

data class GithubInfo(
    val login: String,
    val name: String,
    val bio: String,
    val publicRepos: Int,
    val followers: Int,
    val following: Int,
    val repos: List<GithubRepo>
)

object AccountPrefs {
    var githubUser by mutableStateOf(DEFAULT_GITHUB_USER)
        private set
    var useGithubAvatar by mutableStateOf(true)
        private set
    var info by mutableStateOf<GithubInfo?>(null)
        private set

    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        githubUser = prefs.getString(ACCOUNT_USER_KEY, DEFAULT_GITHUB_USER) ?: DEFAULT_GITHUB_USER
        useGithubAvatar = prefs.getBoolean(ACCOUNT_AVATAR_KEY, true)
        // Show the last loaded profile right away (works offline too).
        try {
            val cached = prefs.getString(ACCOUNT_CACHE_KEY, null)
            if (cached != null) {
                val o = JSONObject(cached)
                if (o.getString("login").equals(githubUser, ignoreCase = true)) {
                    val repos = o.getJSONArray("repos")
                    info = GithubInfo(
                        login = o.getString("login"),
                        name = o.optString("name"),
                        bio = o.optString("bio"),
                        publicRepos = o.optInt("publicRepos"),
                        followers = o.optInt("followers"),
                        following = o.optInt("following"),
                        repos = (0 until repos.length()).map { i ->
                            val r = repos.getJSONObject(i)
                            GithubRepo(
                                r.getString("name"), r.optString("description"),
                                r.optString("language"), r.optInt("stars"), r.getString("url")
                            )
                        }
                    )
                }
            }
        } catch (_: Exception) {
            info = null
        }
    }

    fun setUser(context: Context, value: String) {
        githubUser = value
        info = null
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putString(ACCOUNT_USER_KEY, value)
            remove(ACCOUNT_CACHE_KEY)
        }
    }

    fun setUseAvatar(context: Context, value: Boolean) {
        useGithubAvatar = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(ACCOUNT_AVATAR_KEY, value) }
    }

    fun saveInfo(context: Context, value: GithubInfo) {
        info = value
        val json = JSONObject().apply {
            put("login", value.login)
            put("name", value.name)
            put("bio", value.bio)
            put("publicRepos", value.publicRepos)
            put("followers", value.followers)
            put("following", value.following)
            put("repos", org.json.JSONArray().also { array ->
                value.repos.forEach { r ->
                    array.put(
                        JSONObject().apply {
                            put("name", r.name)
                            put("description", r.description)
                            put("language", r.language)
                            put("stars", r.stars)
                            put("url", r.url)
                        }
                    )
                }
            })
        }
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(ACCOUNT_CACHE_KEY, json.toString()) }
    }
}

/** The GitHub profile picture of a user: https://github.com/<name>.png */
private fun githubAvatarUrl(user: String, size: Dp): String =
    "https://github.com/$user.png?size=${if (size.value > 60f) 400 else 120}"

private fun JSONObject.text(key: String): String =
    if (isNull(key)) "" else optString(key, "")

private fun githubGet(url: String): String {
    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
    connection.connectTimeout = 8000
    connection.readTimeout = 8000
    connection.setRequestProperty("User-Agent", "VELA-Portable")
    connection.setRequestProperty("Accept", "application/vnd.github+json")
    try {
        if (connection.responseCode !in 200..299) {
            throw java.io.IOException("HTTP ${connection.responseCode}")
        }
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

/** Loads the public profile and the most recently updated repositories. Run off the main thread. */
private fun loadGithubInfo(user: String): GithubInfo {
    val profile = JSONObject(githubGet("https://api.github.com/users/$user"))
    val repoArray = org.json.JSONArray(
        githubGet("https://api.github.com/users/$user/repos?per_page=12&sort=updated")
    )
    val repos = (0 until repoArray.length()).map { i ->
        val r = repoArray.getJSONObject(i)
        GithubRepo(
            name = r.getString("name"),
            description = r.text("description"),
            language = r.text("language"),
            stars = r.optInt("stargazers_count"),
            url = r.getString("html_url")
        )
    }
    return GithubInfo(
        login = profile.getString("login"),
        name = profile.text("name"),
        bio = profile.text("bio"),
        publicRepos = profile.optInt("public_repos"),
        followers = profile.optInt("followers"),
        following = profile.optInt("following"),
        repos = repos
    )
}

private fun openWebUrl(context: Context, url: String) {
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        Toast.makeText(context, "No app can open this link.", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun XmbAccountScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var nameField by remember { mutableStateOf(AccountPrefs.githubUser) }
    var nameError by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        val user = AccountPrefs.githubUser
        scope.launch {
            loading = true
            error = null
            try {
                val loaded = withContext(Dispatchers.IO) { loadGithubInfo(user) }
                if (user == AccountPrefs.githubUser) AccountPrefs.saveInfo(context, loaded)
            } catch (_: Exception) {
                error = "Could not load GitHub info. Check your internet connection and the username."
            }
            loading = false
        }
    }

    LaunchedEffect(AccountPrefs.githubUser) { refresh() }

    val info = AccountPrefs.info
    val user = AccountPrefs.githubUser
    val activeUser = LocalUsers.active

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Profile card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                    ),
                    RoundedCornerShape(16.dp)
                )
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
                    .clip(RoundedCornerShape(50))
                    .border(2.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    user.take(1).uppercase(),
                    color = Color.White,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold
                )
                AsyncImage(
                    model = githubAvatarUrl(user, 84.dp),
                    contentDescription = "GitHub profile image",
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    info?.name?.ifBlank { null } ?: user,
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = xmbShadow
                )
                Text("@$user", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                if (!info?.bio.isNullOrBlank()) {
                    Text(
                        info?.bio ?: "",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                        maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Stats
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(
                "Repositories" to (info?.publicRepos?.toString() ?: "—"),
                "Followers" to (info?.followers?.toString() ?: "—"),
                "Following" to (info?.following?.toString() ?: "—")
            ).forEach { (label, value) ->
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(value, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }
            }
        }

        // Actions
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = {
                    XmbSounds.select()
                    openWebUrl(context, "https://github.com/$user")
                },
                shape = RoundedCornerShape(50)
            ) { Text("OPEN PROFILE") }
            OutlinedButton(
                onClick = {
                    XmbSounds.select()
                    openWebUrl(context, "https://github.com/$user?tab=repositories")
                },
                shape = RoundedCornerShape(50)
            ) { Text("REPOSITORIES", color = Color.White) }
        }

        PrefSwitchRow(
            title = "Use my GitHub image",
            hint = "Show it as the profile picture of the active user",
            checked = AccountPrefs.useGithubAvatar
        ) { AccountPrefs.setUseAvatar(context, it) }

        // This device's active local user
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UserAvatar(activeUser, 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    activeUser?.name ?: "No local user yet",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Active user on this device (see Home → Users)",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp
                )
            }
        }

        // Change the GitHub account
        SoundSectionLabel("GITHUB ACCOUNT")
        OutlinedTextField(
            value = nameField,
            onValueChange = {
                nameField = it.trim()
                nameError = null
            },
            label = { Text("GitHub username") },
            singleLine = true,
            isError = nameError != null,
            modifier = Modifier.fillMaxWidth()
        )
        if (nameError != null) {
            Text(nameError ?: "", color = Color(0xFFFF8A8A), fontSize = 11.sp)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    if (!Regex("^[A-Za-z0-9-]{1,39}$").matches(nameField)) {
                        nameError = "Use 1–39 letters, numbers or hyphens."
                    } else {
                        XmbSounds.select()
                        AccountPrefs.setUser(context, nameField)
                    }
                },
                enabled = nameField != user,
                shape = RoundedCornerShape(50)
            ) { Text("SAVE", color = Color.White) }
            OutlinedButton(
                onClick = {
                    XmbSounds.move()
                    refresh()
                },
                enabled = !loading,
                shape = RoundedCornerShape(50)
            ) { Text(if (loading) "LOADING…" else "REFRESH", color = Color.White) }
        }

        if (error != null) {
            Text(error ?: "", color = Color(0xFFFF8A8A), fontSize = 12.sp)
        }

        // Repositories
        val repos = info?.repos.orEmpty()
        if (repos.isNotEmpty()) {
            SoundSectionLabel("RECENT REPOSITORIES")
            repos.forEach { repo ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(12.dp))
                        .clickable {
                            XmbSounds.select()
                            openWebUrl(context, repo.url)
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            repo.name,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (repo.stars > 0) {
                            Text("★ ${repo.stars}", color = Color(0xFFFFD700), fontSize = 12.sp)
                        }
                    }
                    if (repo.description.isNotBlank()) {
                        Text(
                            repo.description,
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                    }
                    if (repo.language.isNotBlank()) {
                        Text(repo.language, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
                    }
                }
            }
        }

        Text(
            "Only public GitHub information is used. No password or token is stored.",
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp
        )
    }
}

// ---------------------------------------------------------------------------
// Bluetooth: status, paired devices, game controllers and nearby devices
// ---------------------------------------------------------------------------

private class BtDevice(
    val name: String,
    val address: String,
    val kind: String,
    val connected: Boolean
)

private class BtStatus(
    val available: Boolean = true,
    val enabled: Boolean = false,
    val adapterName: String? = null,
    val paired: List<BtDevice> = emptyList(),
    val controllers: List<String> = emptyList(),
    val needsPermission: Boolean = false
)

private fun btHasConnectPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < 31 ||
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.BLUETOOTH_CONNECT
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

private fun btHasScanPermission(context: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 31) {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.BLUETOOTH_SCAN
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

private fun btPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(android.Manifest.permission.BLUETOOTH_CONNECT, android.Manifest.permission.BLUETOOTH_SCAN)
    } else {
        arrayOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
    }

@Suppress("MissingPermission")
private fun btKind(device: android.bluetooth.BluetoothDevice): String = try {
    when (device.bluetoothClass?.majorDeviceClass) {
        android.bluetooth.BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio"
        android.bluetooth.BluetoothClass.Device.Major.PERIPHERAL -> "Controller / input"
        android.bluetooth.BluetoothClass.Device.Major.PHONE -> "Phone"
        android.bluetooth.BluetoothClass.Device.Major.COMPUTER -> "Computer"
        android.bluetooth.BluetoothClass.Device.Major.WEARABLE -> "Wearable"
        else -> "Device"
    }
} catch (_: Exception) {
    "Device"
}

/** Android has no public "is this device connected" call, so this is best effort. */
private fun btIsConnected(device: android.bluetooth.BluetoothDevice): Boolean = try {
    android.bluetooth.BluetoothDevice::class.java.getMethod("isConnected").invoke(device) as? Boolean ?: false
} catch (_: Throwable) {
    false
}

@Suppress("MissingPermission", "DEPRECATION")
private fun readBtStatus(context: Context): BtStatus {
    val app = context.applicationContext
    val manager = app.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
    val adapter = manager?.adapter ?: return BtStatus(available = false)

    // Game controllers that are connected right now (Bluetooth or USB)
    val controllers = try {
        android.view.InputDevice.getDeviceIds()
            .toList()
            .mapNotNull { deviceId -> android.view.InputDevice.getDevice(deviceId) }
            .filter { !it.isVirtual }
            .filter { device ->
                (device.sources and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD ||
                        (device.sources and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
            }
            .map { it.name }
            .distinct()
    } catch (_: Exception) {
        emptyList()
    }

    if (!btHasConnectPermission(app)) {
        return BtStatus(
            enabled = try { adapter.isEnabled } catch (_: Exception) { false },
            controllers = controllers,
            needsPermission = true
        )
    }

    return try {
        val enabled = adapter.isEnabled
        BtStatus(
            enabled = enabled,
            adapterName = if (enabled) adapter.name else null,
            paired = if (enabled) {
                adapter.bondedDevices.orEmpty()
                    .map { d ->
                        BtDevice(
                            name = d.name ?: d.address,
                            address = d.address,
                            kind = btKind(d),
                            connected = btIsConnected(d)
                        )
                    }
                    .sortedWith(compareByDescending<BtDevice> { it.connected }.thenBy { it.name.lowercase() })
            } else {
                emptyList()
            },
            controllers = controllers
        )
    } catch (_: SecurityException) {
        BtStatus(controllers = controllers, needsPermission = true)
    } catch (_: Exception) {
        BtStatus(available = false)
    }
}

private fun openBluetoothSettings(context: Context) {
    try {
        context.startActivity(
            Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Exception) {
        Toast.makeText(context, "Could not open Bluetooth settings.", Toast.LENGTH_SHORT).show()
    }
}

/** The Bluetooth rune. */
@Composable
fun BluetoothIcon(tint: Color, modifier: Modifier = Modifier, off: Boolean = false) {
    Canvas(modifier) {
        val s = size.minDimension
        val stroke = Stroke(width = s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val color = if (off) tint.copy(alpha = tint.alpha * 0.4f) else tint
        val path = Path().apply {
            moveTo(s * 0.25f, s * 0.32f)
            lineTo(s * 0.75f, s * 0.68f)
            lineTo(s * 0.50f, s * 0.90f)
            lineTo(s * 0.50f, s * 0.10f)
            lineTo(s * 0.75f, s * 0.32f)
            lineTo(s * 0.25f, s * 0.68f)
        }
        drawPath(path, color, style = stroke)
        if (off) {
            drawLine(
                tint,
                Offset(s * 0.15f, s * 0.12f), Offset(s * 0.85f, s * 0.88f),
                strokeWidth = s * 0.09f, cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun XmbBluetoothScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var status by remember { mutableStateOf(readBtStatus(context)) }
    var scanning by remember { mutableStateOf(false) }
    var nearby by remember { mutableStateOf(listOf<BtDevice>()) }

    val adapter = remember {
        (context.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE)
                as? android.bluetooth.BluetoothManager)?.adapter
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { status = readBtStatus(context) }

    val enableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { status = readBtStatus(context) }

    // Keep the screen up to date while it is open.
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(3000)
            status = readBtStatus(context)
        }
    }

    // Listen for devices found by a scan.
    DisposableEffect(Unit) {
        val receiver = object : android.content.BroadcastReceiver() {
            @Suppress("DEPRECATION", "MissingPermission")
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    android.bluetooth.BluetoothDevice.ACTION_FOUND -> {
                        val device = intent.getParcelableExtra<android.bluetooth.BluetoothDevice>(
                            android.bluetooth.BluetoothDevice.EXTRA_DEVICE
                        ) ?: return
                        val name = try { device.name } catch (_: Exception) { null }
                        if (!name.isNullOrBlank() && nearby.none { it.address == device.address }) {
                            nearby = nearby + BtDevice(name, device.address, btKind(device), false)
                        }
                    }
                    android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> scanning = false
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(android.bluetooth.BluetoothDevice.ACTION_FOUND)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
        }
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_EXPORTED
        )
        onDispose {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            try {
                @Suppress("MissingPermission")
                adapter?.cancelDiscovery()
            } catch (_: Exception) {}
        }
    }

    @Suppress("MissingPermission")
    fun startScan() {
        if (!btHasConnectPermission(context) || !btHasScanPermission(context)) {
            permissionLauncher.launch(btPermissions())
            return
        }
        try {
            nearby = emptyList()
            scanning = adapter?.startDiscovery() == true
        } catch (_: SecurityException) {
            scanning = false
        }
    }

    val headline = when {
        !status.available -> "Bluetooth not available"
        !status.enabled -> "Bluetooth is off"
        else -> status.adapterName ?: "Bluetooth is on"
    }
    val subline = when {
        !status.available -> "This device has no Bluetooth."
        !status.enabled -> "Turn Bluetooth on to connect controllers and headphones."
        else -> "${status.paired.size} paired  •  ${status.controllers.size} controller(s) connected"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                    ),
                    RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BluetoothIcon(
                tint = Color.White,
                off = !status.enabled,
                modifier = Modifier.size(50.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    headline,
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    style = xmbShadow
                )
                Text(subline, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
            }
            Text(
                if (status.enabled) "ON" else "OFF",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // Actions
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    XmbSounds.select()
                    openBluetoothSettings(context)
                },
                shape = RoundedCornerShape(50)
            ) { Text("BLUETOOTH SETTINGS") }
            if (status.available && !status.enabled) {
                OutlinedButton(
                    onClick = {
                        XmbSounds.select()
                        if (!btHasConnectPermission(context)) {
                            permissionLauncher.launch(btPermissions())
                        } else {
                            try {
                                enableLauncher.launch(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
                            } catch (_: Exception) {
                                openBluetoothSettings(context)
                            }
                        }
                    },
                    shape = RoundedCornerShape(50)
                ) { Text("TURN ON", color = Color.White) }
            }
            if (status.enabled) {
                OutlinedButton(
                    onClick = {
                        XmbSounds.move()
                        startScan()
                    },
                    enabled = !scanning,
                    shape = RoundedCornerShape(50)
                ) { Text(if (scanning) "SCANNING…" else "SCAN", color = Color.White) }
            }
        }

        // Permission hint
        if (status.needsPermission && status.available) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Paired devices are hidden", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Allow Bluetooth access so VELA can show your paired devices.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                }
                Text(
                    "ALLOW",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                        .clickable {
                            XmbSounds.select()
                            permissionLauncher.launch(btPermissions())
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        @Composable
        fun DeviceRow(name: String, detail: String, connected: Boolean, onClick: () -> Unit) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (connected) {
                            Brush.horizontalGradient(
                                listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.04f))
                            )
                        } else {
                            androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = 0.07f))
                        },
                        RoundedCornerShape(12.dp)
                    )
                    .clickable(onClick = onClick)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BluetoothIcon(tint = Color.White, modifier = Modifier.size(26.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        name,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = xmbShadow
                    )
                    Text(detail, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }
                if (connected) {
                    Text(
                        "CONNECTED",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // Game controllers connected right now
        SoundSectionLabel("GAME CONTROLLERS")
        if (status.controllers.isEmpty()) {
            Text(
                "No controller connected. Pair one in Bluetooth settings, then it shows up here.",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 12.sp
            )
        }
        status.controllers.forEach { controller ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VelaGamepadIcon(
                    tint = Color.White,
                    modifier = Modifier
                        .width(30.dp)
                        .aspectRatio(64f / 42f)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    controller,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text("READY", color = Color(0xFF80FFB0), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
        }

        // Paired devices
        if (status.enabled && !status.needsPermission) {
            SoundSectionLabel("PAIRED DEVICES")
            if (status.paired.isEmpty()) {
                Text(
                    "No paired devices yet.",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.sp
                )
            }
            status.paired.forEach { device ->
                DeviceRow(device.name, device.kind, device.connected) {
                    XmbSounds.select()
                    openBluetoothSettings(context)
                }
            }
        }

        // Nearby devices from a scan
        if (nearby.isNotEmpty() || scanning) {
            SoundSectionLabel("NEARBY DEVICES")
            if (nearby.isEmpty()) {
                Text("Looking for devices…", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            }
            nearby.forEach { device ->
                DeviceRow(device.name, "${device.kind}  •  Tap to pair in Bluetooth settings", false) {
                    XmbSounds.select()
                    openBluetoothSettings(context)
                }
            }
        }

        Text(
            "Pairing and connecting are done by Android. Tap a device to open Bluetooth settings.",
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp
        )
    }
}

// ---------------------------------------------------------------------------
// Game music for every genre (generated in code, plays on the game details screen)
// ---------------------------------------------------------------------------

private const val GAME_MUSIC_PREF_KEY = "xmb_game_music"
private const val GAME_MUSIC_VOLUME_KEY = "xmb_game_music_volume"

enum class GameGenre(val label: String) {
    AMBIENT("Ambient"),
    HORROR("Horror"),
    ACTION("Action"),
    RACING("Racing"),
    RPG("RPG / Adventure"),
    FIGHTING("Fighting"),
    SPORTS("Sports"),
    PUZZLE("Puzzle"),
    SHOOTER("Shooter"),
    STRATEGY("Strategy / Story"),
    RHYTHM("Music / Rhythm"),
    PLATFORM("Platformer / Arcade")
}

/** Guesses the music style from the game's genre field, then from its title. */
private fun detectGenre(game: GameFile): GameGenre {
    fun match(text: String, table: List<Pair<GameGenre, List<String>>>): GameGenre? {
        val lower = text.lowercase()
        return table.firstOrNull { (_, words) -> words.any { lower.contains(it) } }?.first
    }

    val byGenre = listOf(
        GameGenre.HORROR to listOf("horror", "survival", "thriller", "terror"),
        GameGenre.RACING to listOf("racing", "race", "driving"),
        GameGenre.FIGHTING to listOf("fight", "brawl", "versus"),
        GameGenre.SHOOTER to listOf("shoot", "fps", "gun"),
        GameGenre.SPORTS to listOf("sport", "football", "soccer", "baseball", "golf", "tennis", "basketball", "wrestling"),
        GameGenre.RPG to listOf("rpg", "role", "adventure"),
        GameGenre.STRATEGY to listOf("strategy", "tactic", "simulation", "sim", "novel", "management"),
        GameGenre.PUZZLE to listOf("puzzle", "brain", "card", "board", "party"),
        GameGenre.RHYTHM to listOf("music", "rhythm", "dance"),
        GameGenre.PLATFORM to listOf("platform", "arcade", "kids", "family"),
        GameGenre.ACTION to listOf("action", "hack", "beat")
    )
    match(game.genre, byGenre)?.let { return it }

    val byTitle = listOf(
        GameGenre.HORROR to listOf("silent hill", "resident evil", "fatal frame", "clock tower"),
        GameGenre.RACING to listOf("gran turismo", "need for speed", "ridge racer", "burnout", "midnight club", "wipeout", "race", "mario kart"),
        GameGenre.FIGHTING to listOf("tekken", "street fighter", "soulcalibur", "dissidia", "king of fighters", "smackdown"),
        GameGenre.SHOOTER to listOf("socom", "syphon", "killzone", "call of duty"),
        GameGenre.SPORTS to listOf("fifa", "pro evolution", "madden", "nba", "tiger woods", "wwe", "winning eleven"),
        GameGenre.RPG to listOf("final fantasy", "persona", "tales of", "kingdom hearts", "dragon quest", "monster hunter", "crisis core"),
        GameGenre.STRATEGY to listOf("chaos;head", "steins", "phoenix wright", "tactics"),
        GameGenre.RHYTHM to listOf("lumines", "patapon", "guitar hero", "gitaroo", "taiko", "project diva"),
        GameGenre.PUZZLE to listOf("tetris", "puzzle", "layton", "echochrome", "bejeweled"),
        GameGenre.PLATFORM to listOf("daxter", "ratchet", "jak", "sonic", "mega man", "lego", "crash"),
        GameGenre.ACTION to listOf("god of war", "assassin", "prince of persia", "onechanbara", "devil may cry", "metal gear")
    )
    return match(game.title, byTitle) ?: match(game.name, byTitle) ?: GameGenre.AMBIENT
}

private class GenreStyle(
    val bpm: Int,
    val chords: List<DoubleArray>,          // 4 chords, 4 beats each; first note is the bass
    val padGain: Double,
    val padBright: Double,
    val arpDiv: Int = 0,                    // 0 none, 1 quarter, 2 eighth, 4 sixteenth notes
    val arpWave: Int = 3,
    val arpGain: Double = 0.5,
    val arpOctave: Double = 2.0,
    val bassDiv: Int = 0,
    val bassWave: Int = 1,
    val bassGain: Double = 0.6,
    val kick: Int = 0,                      // 0 none, 1 beats 1 and 3, 2 every beat
    val snare: Boolean = false,
    val hat: Boolean = false,
    val heartbeat: Boolean = false,
    val tremoloCycles: Int = 4,
    val shimmerGain: Double = 0.08
)

private fun genreStyle(genre: GameGenre): GenreStyle = when (genre) {
    GameGenre.AMBIENT -> GenreStyle(
        bpm = 75,
        chords = listOf(
            doubleArrayOf(73.42, 146.83, 185.00, 220.00, 277.18, 329.63),
            doubleArrayOf(61.74, 123.47, 185.00, 220.00, 293.66, 369.99),
            doubleArrayOf(49.00, 98.00, 246.94, 293.66, 369.99, 493.88),
            doubleArrayOf(55.00, 110.00, 164.81, 293.66, 329.63, 440.00)
        ),
        padGain = 1.0, padBright = 0.25, arpDiv = 1, arpWave = 4, arpGain = 0.25, shimmerGain = 0.12
    )
    // Dissonant clusters, a low heartbeat and nothing sweet
    GameGenre.HORROR -> GenreStyle(
        bpm = 60,
        chords = listOf(
            doubleArrayOf(55.00, 110.00, 130.81, 164.81, 174.61, 207.65),
            doubleArrayOf(73.42, 146.83, 174.61, 207.65, 220.00, 311.13),
            doubleArrayOf(43.65, 87.31, 130.81, 155.56, 174.61, 207.65),
            doubleArrayOf(41.20, 82.41, 123.47, 146.83, 155.56, 233.08)
        ),
        padGain = 1.2, padBright = 0.10, heartbeat = true, tremoloCycles = 7, shimmerGain = 0.05
    )
    GameGenre.ACTION -> GenreStyle(
        bpm = 128,
        chords = listOf(
            doubleArrayOf(55.00, 110.00, 220.00, 261.63, 329.63, 440.00),
            doubleArrayOf(43.65, 87.31, 174.61, 220.00, 261.63, 349.23),
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00),
            doubleArrayOf(49.00, 98.00, 196.00, 246.94, 293.66, 392.00)
        ),
        padGain = 0.5, padBright = 0.30, arpDiv = 4, arpWave = 2, arpGain = 0.18,
        bassDiv = 2, bassWave = 2, bassGain = 0.5, kick = 2, snare = true, hat = true
    )
    GameGenre.RACING -> GenreStyle(
        bpm = 150,
        chords = listOf(
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00),
            doubleArrayOf(49.00, 98.00, 196.00, 246.94, 293.66, 392.00),
            doubleArrayOf(55.00, 110.00, 220.00, 261.63, 329.63, 440.00),
            doubleArrayOf(43.65, 87.31, 174.61, 220.00, 261.63, 349.23)
        ),
        padGain = 0.45, padBright = 0.35, arpDiv = 4, arpWave = 3, arpGain = 0.22,
        bassDiv = 2, bassWave = 2, bassGain = 0.45, kick = 2, snare = true, hat = true
    )
    GameGenre.RPG -> GenreStyle(
        bpm = 75,
        chords = listOf(
            doubleArrayOf(73.42, 146.83, 220.00, 293.66, 369.99, 440.00),
            doubleArrayOf(61.74, 123.47, 185.00, 246.94, 293.66, 369.99),
            doubleArrayOf(49.00, 98.00, 196.00, 246.94, 293.66, 392.00),
            doubleArrayOf(55.00, 110.00, 220.00, 277.18, 329.63, 440.00)
        ),
        padGain = 1.0, padBright = 0.22, arpDiv = 2, arpWave = 3, arpGain = 0.3,
        bassDiv = 1, bassWave = 0, bassGain = 0.45
    )
    GameGenre.FIGHTING -> GenreStyle(
        bpm = 120,
        chords = listOf(
            doubleArrayOf(82.41, 164.81, 196.00, 246.94, 329.63, 392.00),
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00),
            doubleArrayOf(73.42, 146.83, 220.00, 293.66, 369.99, 440.00),
            doubleArrayOf(61.74, 123.47, 185.00, 246.94, 293.66, 369.99)
        ),
        padGain = 0.6, padBright = 0.40, bassDiv = 2, bassWave = 2, bassGain = 0.55,
        kick = 2, snare = true, hat = true
    )
    GameGenre.SPORTS -> GenreStyle(
        bpm = 120,
        chords = listOf(
            doubleArrayOf(49.00, 98.00, 196.00, 246.94, 293.66, 392.00),
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00),
            doubleArrayOf(73.42, 146.83, 220.00, 293.66, 369.99, 440.00),
            doubleArrayOf(82.41, 164.81, 196.00, 246.94, 329.63, 392.00)
        ),
        padGain = 0.5, padBright = 0.30, arpDiv = 2, arpWave = 3, arpGain = 0.28,
        bassDiv = 1, bassWave = 1, bassGain = 0.5, kick = 1, snare = true, hat = true
    )
    GameGenre.PUZZLE -> GenreStyle(
        bpm = 96,
        chords = listOf(
            doubleArrayOf(65.41, 130.81, 164.81, 196.00, 246.94, 329.63),
            doubleArrayOf(55.00, 110.00, 164.81, 196.00, 261.63, 329.63),
            doubleArrayOf(43.65, 87.31, 220.00, 261.63, 329.63, 440.00),
            doubleArrayOf(49.00, 98.00, 146.83, 196.00, 246.94, 293.66)
        ),
        padGain = 0.5, padBright = 0.15, arpDiv = 2, arpWave = 4, arpGain = 0.3,
        bassDiv = 1, bassWave = 0, bassGain = 0.35
    )
    GameGenre.SHOOTER -> GenreStyle(
        bpm = 128,
        chords = listOf(
            doubleArrayOf(73.42, 146.83, 174.61, 220.00, 293.66, 349.23),
            doubleArrayOf(58.27, 116.54, 174.61, 233.08, 293.66, 349.23),
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00),
            doubleArrayOf(55.00, 110.00, 164.81, 220.00, 277.18, 329.63)
        ),
        padGain = 0.55, padBright = 0.25, arpDiv = 4, arpWave = 2, arpGain = 0.12,
        bassDiv = 2, bassWave = 2, bassGain = 0.55, kick = 1, snare = true, hat = true
    )
    GameGenre.STRATEGY -> GenreStyle(
        bpm = 75,
        chords = listOf(
            doubleArrayOf(65.41, 130.81, 164.81, 196.00, 246.94, 329.63),
            doubleArrayOf(55.00, 110.00, 164.81, 196.00, 261.63, 329.63),
            doubleArrayOf(43.65, 87.31, 220.00, 261.63, 329.63, 440.00),
            doubleArrayOf(49.00, 98.00, 146.83, 196.00, 220.00, 293.66)
        ),
        padGain = 1.0, padBright = 0.20, arpDiv = 1, arpWave = 3, arpGain = 0.28,
        bassDiv = 1, bassWave = 0, bassGain = 0.35
    )
    GameGenre.RHYTHM -> GenreStyle(
        bpm = 120,
        chords = listOf(
            doubleArrayOf(87.31, 174.61, 220.00, 261.63, 329.63, 440.00),
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00),
            doubleArrayOf(73.42, 146.83, 220.00, 261.63, 349.23, 440.00),
            doubleArrayOf(58.27, 116.54, 174.61, 233.08, 293.66, 349.23)
        ),
        padGain = 0.4, padBright = 0.30, arpDiv = 4, arpWave = 4, arpGain = 0.2,
        bassDiv = 2, bassWave = 1, bassGain = 0.5, kick = 2, snare = true, hat = true
    )
    GameGenre.PLATFORM -> GenreStyle(
        bpm = 160,
        chords = listOf(
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00),
            doubleArrayOf(87.31, 174.61, 220.00, 261.63, 349.23, 440.00),
            doubleArrayOf(49.00, 98.00, 196.00, 246.94, 293.66, 392.00),
            doubleArrayOf(65.41, 130.81, 196.00, 261.63, 329.63, 392.00)
        ),
        padGain = 0.35, padBright = 0.30, arpDiv = 4, arpWave = 2, arpGain = 0.16,
        bassDiv = 2, bassWave = 2, bassGain = 0.4, hat = true
    )
}

private fun genreOsc(wave: Int, ph: Double): Double = when (wave) {
    0 -> sin(ph)
    1 -> (sin(ph) + 0.3 * sin(2.0 * ph)) / 1.3
    2 -> if (sin(ph) >= 0.0) 0.45 else -0.45
    3 -> (sin(ph) + 0.35 * sin(2.0 * ph) + 0.15 * sin(3.0 * ph)) / 1.5
    else -> (sin(ph) + 0.5 * sin(2.76 * ph) + 0.25 * sin(5.4 * ph)) / 1.75
}

/**
 * Builds one seamless stereo loop (16 beats): a slow chord pad, plus bass, arpeggio and
 * drums depending on the genre. Runs on a background thread.
 */
private fun renderGenreLoop(genre: GameGenre): ShortArray {
    val st = genreStyle(genre)
    val sr = PAD_SAMPLE_RATE
    val beats = 16
    val seconds = beats * 60.0 / st.bpm
    val frames = Math.round(seconds * sr).toInt()
    val beatFrames = sr * 60.0 / st.bpm
    val twoPi = 2.0 * PI
    val left = DoubleArray(frames)
    val right = DoubleArray(frames)
    val rnd = java.util.Random(genre.ordinal + 1L)

    fun snap(f: Double) = Math.round(f * seconds) / seconds

    // ---- Pad: chords that melt into each other and wrap around the loop ----
    val segment = seconds / st.chords.size
    val padLeft = st.chords.map { chord -> chord.mapIndexed { i, f -> snap(if (i == 0) f else f * 0.9985) } }
    val padRight = st.chords.map { chord -> chord.mapIndexed { i, f -> snap(if (i == 0) f else f * 1.0015) } }
    val padGains = st.chords.map { chord -> chord.indices.map { i -> if (i == 0) 0.9 else 0.55 - 0.04 * i } }
    val padScale = 0.15 * st.padGain

    for (n in 0 until frames) {
        val t = n / sr.toDouble()
        val tremolo = 1.0 + 0.12 * sin(twoPi * st.tremoloCycles * t / seconds)
        val sparkle = 0.5 + 0.5 * sin(twoPi * (st.tremoloCycles + 5) * t / seconds)
        var l = 0.0
        var r = 0.0
        for (k in st.chords.indices) {
            var d = t - (k + 0.5) * segment
            if (d > seconds / 2) d -= seconds else if (d < -seconds / 2) d += seconds
            if (kotlin.math.abs(d) >= segment) continue
            val window = cos(PI * d / (2.0 * segment)).let { it * it }
            for (j in padLeft[k].indices) {
                val sl = sin(twoPi * padLeft[k][j] * t)
                val sr2 = sin(twoPi * padRight[k][j] * t)
                val toneL = sl + st.padBright * (3.0 * sl - 4.0 * sl * sl * sl)
                val toneR = sr2 + st.padBright * (3.0 * sr2 - 4.0 * sr2 * sr2 * sr2)
                l += toneL * padGains[k][j] * window
                r += toneR * padGains[k][j] * window
            }
            val shimmer = sin(twoPi * snap(padLeft[k].last() * 2.0) * t) * st.shimmerGain * sparkle * window
            l += shimmer
            r += shimmer * 0.8
        }
        left[n] += l * tremolo * padScale
        right[n] += r * tremolo * padScale
    }

    // ---- Event helpers: tones and noise bursts, wrapping around the loop end ----
    fun tone(startF: Double, lenF: Int, f0: Double, f1: Double, gain: Double, decay: Double, wave: Int, pan: Double) {
        val start = Math.round(startF).toInt()
        val gl = gain * (1.0 - 0.5 * pan)
        val gr = gain * (1.0 + 0.5 * pan)
        var phase = 0.0
        for (i in 0 until lenF) {
            val p = i / lenF.toDouble()
            phase += twoPi * (f0 + (f1 - f0) * p) / sr
            val env = kotlin.math.min(1.0, i / (sr * 0.003)) *
                    kotlin.math.min(1.0, (1.0 - p) * 30.0) * kotlin.math.exp(-decay * p)
            val v = genreOsc(wave, phase) * env
            val idx = (start + i) % frames
            left[idx] += v * gl
            right[idx] += v * gr
        }
    }

    fun noise(startF: Double, lenF: Int, gain: Double, decay: Double, highpass: Boolean) {
        val start = Math.round(startF).toInt()
        var prev = 0.0
        for (i in 0 until lenF) {
            val p = i / lenF.toDouble()
            val n = rnd.nextDouble() * 2.0 - 1.0
            val v = if (highpass) (n - prev) * 0.5 else n
            prev = n
            val env = kotlin.math.exp(-decay * p) * kotlin.math.min(1.0, (1.0 - p) * 30.0)
            val idx = (start + i) % frames
            left[idx] += v * env * gain
            right[idx] += v * env * gain
        }
    }

    val chordBeats = beats / st.chords.size

    // Bass notes
    if (st.bassDiv > 0) {
        for (k in st.chords.indices) {
            val root = st.chords[k][0]
            for (j in 0 until chordBeats * st.bassDiv) {
                val octave = if (st.bassDiv == 2 && j % 2 == 1) 2.0 else 1.0
                val startF = (k * chordBeats + j.toDouble() / st.bassDiv) * beatFrames
                tone(startF, (beatFrames / st.bassDiv * 0.85).toInt(), root * octave, root * octave, st.bassGain, 3.5, st.bassWave, 0.0)
            }
        }
    }

    // Arpeggio: up and down through the chord notes
    if (st.arpDiv > 0) {
        val order = intArrayOf(0, 1, 2, 3, 2, 1)
        for (k in st.chords.indices) {
            val notes = st.chords[k].drop(1)
            for (j in 0 until chordBeats * st.arpDiv) {
                val f = notes[order[j % order.size] % notes.size] * st.arpOctave
                val startF = (k * chordBeats + j.toDouble() / st.arpDiv) * beatFrames
                tone(startF, (beatFrames / st.arpDiv * 1.6).toInt(), f, f, st.arpGain, 5.0, st.arpWave, if (j % 2 == 0) -0.5 else 0.5)
            }
        }
    }

    // Drums
    if (st.kick > 0) {
        for (b in 0 until beats) {
            if (st.kick == 2 || b % 2 == 0) tone(b * beatFrames, (0.14 * sr).toInt(), 130.0, 45.0, 1.0, 4.0, 0, 0.0)
        }
    }
    if (st.snare) {
        for (b in 1 until beats step 2) {
            noise(b * beatFrames, (0.12 * sr).toInt(), 0.45, 5.0, false)
            tone(b * beatFrames, (0.08 * sr).toInt(), 190.0, 150.0, 0.35, 6.0, 0, 0.0)
        }
    }
    if (st.hat) {
        for (h in 0 until beats * 2) {
            noise(h * 0.5 * beatFrames, (0.03 * sr).toInt(), if (h % 2 == 1) 0.30 else 0.15, 6.0, true)
        }
    }
    if (st.heartbeat) {
        for (b in 0 until beats step 2) {
            tone(b * beatFrames, (0.18 * sr).toInt(), 70.0, 45.0, 0.9, 5.0, 0, 0.0)
            tone((b + 0.45) * beatFrames, (0.16 * sr).toInt(), 65.0, 42.0, 0.6, 5.0, 0, 0.0)
        }
    }

    var peak = 0.0
    for (i in 0 until frames) peak = kotlin.math.max(peak, kotlin.math.max(kotlin.math.abs(left[i]), kotlin.math.abs(right[i])))
    val scale = if (peak > 0.0) 0.6 * Short.MAX_VALUE / peak else 0.0

    return ShortArray(frames * 2) { index ->
        val value = if (index % 2 == 0) left[index / 2] else right[index / 2]
        (value * scale).toInt().toShort()
    }
}

/** Plays the genre music of a game. Every genre has its own loop; one plays at a time. */
object GameMusic {
    private val players: Map<GameGenre, PadPlayer> = GameGenre.values().associateWith { genre ->
        PadPlayer(
            prefKey = GAME_MUSIC_PREF_KEY,
            volumeKey = GAME_MUSIC_VOLUME_KEY,
            defaultVolume = 0.45f,
            chords = emptyList(),
            loopSeconds = 0,
            tremoloCycles = 0,
            sparkleCycles = 0,
            brightness = 0.0,
            shimmerGain = 0.0,
            render = { renderGenreLoop(genre) }
        )
    }

    var enabled by mutableStateOf(true)
        private set
    var volume by mutableFloatStateOf(0.45f)
        private set

    /** True while some genre music is playing (the home pad stays quiet meanwhile). */
    var active by mutableStateOf(false)
        private set

    private var current: GameGenre? = null
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        initialized = true
        players.values.forEach { it.init(context) }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        enabled = prefs.getBoolean(GAME_MUSIC_PREF_KEY, true)
        volume = prefs.getFloat(GAME_MUSIC_VOLUME_KEY, 0.45f).coerceIn(0f, 1f)
    }

    fun play(genre: GameGenre, force: Boolean = false) {
        if (!enabled && !force) return
        val previous = current
        if (previous != null && previous != genre) players[previous]?.stop()
        current = genre
        players[genre]?.start(force = true)
        active = true
    }

    fun stop() {
        current?.let { players[it]?.stop() }
        current = null
        active = false
    }

    fun release() {
        players.values.forEach { it.release() }
        current = null
        active = false
    }

    fun setBackgrounded(value: Boolean) = players.values.forEach { it.setBackgrounded(value) }

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(GAME_MUSIC_PREF_KEY, value) }
        if (!value) stop()
    }

    fun setVolume(context: Context, value: Float) {
        volume = value.coerceIn(0f, 1f)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putFloat(GAME_MUSIC_VOLUME_KEY, volume) }
        players.values.forEach { it.setVolume(context, volume) }
    }
}

private fun musicOverrideKey(game: GameFile) = "game_music_" + game.uri.hashCode()

private fun loadMusicOverride(context: Context, game: GameFile): String =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(musicOverrideKey(game), "auto") ?: "auto"

private fun saveMusicOverride(context: Context, game: GameFile, value: String) {
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit { putString(musicOverrideKey(game), value) }
}

// ---------------------------------------------------------------------------
// Controllers: Xbox One S / X (and Series), PlayStation 4 and PlayStation 5
// ---------------------------------------------------------------------------

private const val CTRL_NAV_KEY = "ctrl_nav_enabled"
private const val CTRL_HOME_PAUSES_KEY = "ctrl_home_pauses"
private const val CTRL_STYLE_KEY = "ctrl_hint_style"
private const val CTRL_HINTS_KEY = "ctrl_show_hints"

enum class ControllerType(val label: String, val shortName: String, val family: String) {
    XBOX_ONE("Xbox One / One S / One X controller", "Xbox One controller", "Xbox"),
    XBOX_SERIES("Xbox Series X|S controller", "Xbox Series controller", "Xbox"),
    DUALSHOCK4("PlayStation 4 DualShock 4", "DualShock 4", "PlayStation"),
    DUALSENSE("PlayStation 5 DualSense", "DualSense", "PlayStation"),
    GENERIC("Game controller", "Game controller", "Generic")
}

class ControllerInfo(
    val id: Int,
    val name: String,
    val type: ControllerType,
    val vendorId: Int,
    val productId: Int,
    val battery: Int?,
    val charging: Boolean,
    val canRumble: Boolean
)

/** Works out the model from the USB vendor and product ID (names alone are not reliable). */
private fun controllerTypeFor(vendor: Int, product: Int, name: String): ControllerType {
    val lower = name.lowercase()
    return when {
        vendor == 0x054C && product in intArrayOf(0x0CE6, 0x0DF2) -> ControllerType.DUALSENSE
        vendor == 0x054C && product in intArrayOf(0x05C4, 0x09CC, 0x0BA0) -> ControllerType.DUALSHOCK4
        vendor == 0x045E && product in intArrayOf(0x0B12, 0x0B13, 0x0B20, 0x0B21) -> ControllerType.XBOX_SERIES
        vendor == 0x045E -> ControllerType.XBOX_ONE      // One, One S, One X, Elite
        lower.contains("dualsense") -> ControllerType.DUALSENSE
        lower.contains("dualshock") || lower.contains("ps4") -> ControllerType.DUALSHOCK4
        lower.contains("xbox") -> ControllerType.XBOX_ONE
        vendor == 0x054C -> ControllerType.DUALSHOCK4
        else -> ControllerType.GENERIC
    }
}

enum class NavKey { UP, DOWN, LEFT, RIGHT, SELECT, BACK, PREV, NEXT, PAUSE }

/**
 * Controller input for VELA's own menus. The activity feeds key and stick events in here;
 * the screens listen to [events]. While a game runs the controller belongs to the game.
 */
object ControllerNav {
    val events = kotlinx.coroutines.flow.MutableSharedFlow<NavKey>(extraBufferCapacity = 32)

    /** Set by the home screen: true on menus and the pause screen, false while a game runs. */
    @Volatile
    var inMenu = true

    val devices = mutableStateListOf<ControllerInfo>()

    var lastType by mutableStateOf<ControllerType?>(null)
        private set
    var navEnabled by mutableStateOf(true)
        private set
    var homePausesGame by mutableStateOf(true)
        private set
    var showHints by mutableStateOf(true)
        private set

    /** 0 = automatic, 1 = Xbox, 2 = PlayStation */
    var hintStyle by mutableIntStateOf(0)
        private set

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val lastEmit = LongArray(NavKey.values().size)
    private var held: NavKey? = null
    private val typeCache = mutableMapOf<Int, ControllerType>()

    private val repeat = object : Runnable {
        override fun run() {
            held?.let {
                emit(it)
                handler.postDelayed(this, 140)
            }
        }
    }

    fun init(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        navEnabled = prefs.getBoolean(CTRL_NAV_KEY, true)
        homePausesGame = prefs.getBoolean(CTRL_HOME_PAUSES_KEY, true)
        showHints = prefs.getBoolean(CTRL_HINTS_KEY, true)
        hintStyle = prefs.getInt(CTRL_STYLE_KEY, 0).coerceIn(0, 2)
    }

    fun setNavEnabled(context: Context, value: Boolean) {
        navEnabled = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(CTRL_NAV_KEY, value) }
    }

    fun setHomePauses(context: Context, value: Boolean) {
        homePausesGame = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(CTRL_HOME_PAUSES_KEY, value) }
    }

    fun setShowHints(context: Context, value: Boolean) {
        showHints = value
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(CTRL_HINTS_KEY, value) }
    }

    fun setHintStyle(context: Context, value: Int) {
        hintStyle = value.coerceIn(0, 2)
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putInt(CTRL_STYLE_KEY, hintStyle) }
    }

    /** "Xbox" or "PlayStation": which button symbols to show in hints. */
    fun family(): String = when (hintStyle) {
        1 -> "Xbox"
        2 -> "PlayStation"
        else -> {
            val family = lastType?.family ?: devices.firstOrNull()?.type?.family
            if (family == "PlayStation") "PlayStation" else "Xbox"
        }
    }

    fun emit(key: NavKey) {
        val now = android.os.SystemClock.uptimeMillis()
        val index = key.ordinal
        // Some controllers send both a D-pad key and a hat movement: only count one of them.
        if (now - lastEmit[index] < 60) return
        lastEmit[index] = now
        events.tryEmit(key)
    }

    private fun isPad(device: android.view.InputDevice): Boolean =
        (device.sources and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD ||
                (device.sources and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK

    @Suppress("DEPRECATION")
    private fun describe(device: android.view.InputDevice): ControllerInfo {
        var battery: Int? = null
        var charging = false
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                val state = device.batteryState
                if (state.isPresent) {
                    val capacity = state.capacity
                    if (!capacity.isNaN()) battery = (capacity * 100).toInt()
                    charging = state.status == android.hardware.BatteryState.STATUS_CHARGING
                }
            } catch (_: Exception) {
            }
        }
        val canRumble = try {
            if (Build.VERSION.SDK_INT >= 31) device.vibratorManager.vibratorIds.isNotEmpty()
            else device.vibrator.hasVibrator()
        } catch (_: Exception) {
            false
        }
        return ControllerInfo(
            id = device.id,
            name = device.name,
            type = controllerTypeFor(device.vendorId, device.productId, device.name),
            vendorId = device.vendorId,
            productId = device.productId,
            battery = battery,
            charging = charging,
            canRumble = canRumble
        )
    }

    /** Reads the connected controllers. [announce] shows a message for new ones. */
    fun refreshDevices(context: Context, announce: Boolean = false) {
        val found = try {
            android.view.InputDevice.getDeviceIds()
                .toList()
                .mapNotNull { deviceId -> android.view.InputDevice.getDevice(deviceId) }
                .filter { !it.isVirtual && isPad(it) }
                .map { describe(it) }
        } catch (_: Exception) {
            emptyList()
        }
        val oldIds = devices.map { it.id }.toSet()
        devices.clear()
        devices.addAll(found)
        if (announce) {
            found.filter { it.id !in oldIds }.forEach {
                Toast.makeText(context, "${it.type.shortName} connected", Toast.LENGTH_SHORT).show()
            }
        }
        if (found.isEmpty()) lastType = null
    }

    fun rumble(deviceId: Int) {
        val device = android.view.InputDevice.getDevice(deviceId) ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                device.vibratorManager.defaultVibrator.vibrate(
                    android.os.VibrationEffect.createOneShot(350, 200)
                )
            } else {
                @Suppress("DEPRECATION")
                device.vibrator.vibrate(350)
            }
        } catch (_: Exception) {
        }
    }

    private fun noteDevice(deviceId: Int) {
        val type = typeCache.getOrPut(deviceId) {
            android.view.InputDevice.getDevice(deviceId)?.let {
                controllerTypeFor(it.vendorId, it.productId, it.name)
            } ?: ControllerType.GENERIC
        }
        if (lastType != type) lastType = type
    }

    /** Called by the activity for every key event. Returns true when VELA used it. */
    fun handleKey(event: android.view.KeyEvent): Boolean {
        val src = event.source
        val fromPad = (src and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD ||
                (src and android.view.InputDevice.SOURCE_DPAD) == android.view.InputDevice.SOURCE_DPAD ||
                (src and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
        if (!fromPad) return false
        noteDevice(event.deviceId)

        val code = event.keyCode
        if (!inMenu) {
            // During a game the controller belongs to the game, except the Home (Xbox / PS) button.
            if (code == android.view.KeyEvent.KEYCODE_BUTTON_MODE && homePausesGame && navEnabled) {
                if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) emit(NavKey.PAUSE)
                return true
            }
            return false
        }
        if (!navEnabled) return false

        val key = when (code) {
            android.view.KeyEvent.KEYCODE_DPAD_UP -> NavKey.UP
            android.view.KeyEvent.KEYCODE_DPAD_DOWN -> NavKey.DOWN
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> NavKey.LEFT
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> NavKey.RIGHT
            android.view.KeyEvent.KEYCODE_BUTTON_A, android.view.KeyEvent.KEYCODE_DPAD_CENTER -> NavKey.SELECT
            android.view.KeyEvent.KEYCODE_BUTTON_B -> NavKey.BACK
            android.view.KeyEvent.KEYCODE_BUTTON_L1 -> NavKey.PREV
            android.view.KeyEvent.KEYCODE_BUTTON_R1 -> NavKey.NEXT
            else -> return false
        }
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            val buttonKey = key == NavKey.SELECT || key == NavKey.BACK
            if (!buttonKey || event.repeatCount == 0) emit(key)
        }
        return true
    }

    /** Called by the activity for stick and D-pad (hat) movement. Returns true when VELA used it. */
    fun handleMotion(event: android.view.MotionEvent): Boolean {
        if (!inMenu || !navEnabled) {
            stopRepeat()
            return false
        }
        val joystick = (event.source and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
        if (!joystick || event.action != android.view.MotionEvent.ACTION_MOVE) return false
        noteDevice(event.deviceId)

        val hx = event.getAxisValue(android.view.MotionEvent.AXIS_HAT_X)
        val hy = event.getAxisValue(android.view.MotionEvent.AXIS_HAT_Y)
        val sx = event.getAxisValue(android.view.MotionEvent.AXIS_X)
        val sy = event.getAxisValue(android.view.MotionEvent.AXIS_Y)

        val direction: NavKey? = when {
            hx <= -0.5f -> NavKey.LEFT
            hx >= 0.5f -> NavKey.RIGHT
            hy <= -0.5f -> NavKey.UP
            hy >= 0.5f -> NavKey.DOWN
            kotlin.math.abs(sx) > kotlin.math.abs(sy) && kotlin.math.abs(sx) > 0.65f ->
                if (sx < 0) NavKey.LEFT else NavKey.RIGHT
            kotlin.math.abs(sy) > 0.65f -> if (sy < 0) NavKey.UP else NavKey.DOWN
            else -> null
        }

        if (direction != held) {
            handler.removeCallbacks(repeat)
            held = direction
            if (direction != null) {
                emit(direction)
                handler.postDelayed(repeat, 380)
            }
        }
        return true
    }

    private fun stopRepeat() {
        handler.removeCallbacks(repeat)
        held = null
    }
}

/** A round button symbol, in the colours of an Xbox or PlayStation controller. */
@Composable
private fun ButtonBadge(kind: String, playstation: Boolean, modifier: Modifier = Modifier) {
    val symbol: String
    val color: Color
    when {
        kind == "select" && playstation -> { symbol = "✕"; color = Color(0xFF5B8CFF) }
        kind == "back" && playstation -> { symbol = "○"; color = Color(0xFFFF6B6B) }
        kind == "square" && playstation -> { symbol = "□"; color = Color(0xFFFF7BC5) }
        kind == "triangle" && playstation -> { symbol = "△"; color = Color(0xFF3DDC84) }
        kind == "select" -> { symbol = "A"; color = Color(0xFF3DDC84) }
        kind == "back" -> { symbol = "B"; color = Color(0xFFFF6B6B) }
        kind == "square" -> { symbol = "X"; color = Color(0xFF5B8CFF) }
        kind == "triangle" -> { symbol = "Y"; color = Color(0xFFFFD166) }
        else -> { symbol = "✚"; color = Color(0xFF9AA3B5) }    // D-pad
    }
    Box(
        modifier = modifier
            .size(22.dp)
            .background(color.copy(alpha = 0.9f), RoundedCornerShape(50))
            .border(1.dp, Color.White.copy(alpha = 0.7f), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            symbol,
            color = if (!playstation && kind == "triangle") Color(0xFF2A2000) else Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** The little hint bar at the bottom of the menu when a controller is connected. */
@Composable
private fun ControllerHints(showBack: Boolean, modifier: Modifier = Modifier) {
    val playstation = ControllerNav.family() == "PlayStation"
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ButtonBadge("dpad", playstation)
            Spacer(Modifier.width(6.dp))
            Text("Move", color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            ButtonBadge("select", playstation)
            Spacer(Modifier.width(6.dp))
            Text("Select", color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
        }
        if (showBack) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ButtonBadge("back", playstation)
                Spacer(Modifier.width(6.dp))
                Text("Back", color = Color.White.copy(alpha = 0.9f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun XmbControllersScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current

    // Battery levels change, so read the controllers again every few seconds.
    LaunchedEffect(Unit) {
        while (true) {
            ControllerNav.refreshDevices(context)
            kotlinx.coroutines.delay(3000)
        }
    }

    val playstation = ControllerNav.family() == "PlayStation"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "CONTROLLERS",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            style = xmbShadow
        )
        Text(
            "Xbox One S / X, PlayStation 4 and PlayStation 5 controllers",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 12.sp
        )

        // Connected controllers
        SoundSectionLabel("CONNECTED")
        if (ControllerNav.devices.isEmpty()) {
            Text(
                "No controller connected. Pair one over Bluetooth, or plug it in with a USB cable.",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 12.sp
            )
        }
        ControllerNav.devices.forEach { controller ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.05f))
                        ),
                        RoundedCornerShape(14.dp)
                    )
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VelaGamepadIcon(
                        tint = Color.White,
                        modifier = Modifier
                            .width(44.dp)
                            .aspectRatio(64f / 42f)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            controller.type.label,
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            style = xmbShadow
                        )
                        Text(controller.name, color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
                    }
                    Text(
                        "READY",
                        color = Color(0xFF80FFB0),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
                val battery = controller.battery
                if (battery != null) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (controller.charging) "Battery (charging)" else "Battery",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 11.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text("$battery%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .background(Color.White.copy(alpha = 0.15f), RoundedCornerShape(50))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((battery / 100f).coerceIn(0f, 1f))
                                .height(6.dp)
                                .background(
                                    if (battery <= 20) Color(0xFFFF8A8A) else Color.White,
                                    RoundedCornerShape(50)
                                )
                        )
                    }
                }
                if (controller.canRumble) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "TEST RUMBLE",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(50))
                            .clickable {
                                XmbSounds.select()
                                ControllerNav.rumble(controller.id)
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Button(
            onClick = {
                XmbSounds.select()
                try {
                    val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                } catch (_: Exception) {
                    Toast.makeText(context, "Could not open Bluetooth settings.", Toast.LENGTH_SHORT).show()
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7650E8)),
            shape = RoundedCornerShape(50)
        ) {
            Text(
                "CONNECT CONTROLLER",
                color = Color.White,
                fontWeight = FontWeight.Bold
            )
        }

        // Using a controller in VELA
        SoundSectionLabel("USE IN VELA")
        PrefSwitchRow(
            title = "Control VELA with a controller",
            hint = "Move through the menus with the D-pad or left stick",
            checked = ControllerNav.navEnabled
        ) { ControllerNav.setNavEnabled(context, it) }
        PrefSwitchRow(
            title = "Home button pauses the game",
            hint = "The Xbox / PS button opens the VELA pause screen",
            checked = ControllerNav.homePausesGame
        ) { ControllerNav.setHomePauses(context, it) }
        PrefSwitchRow(
            title = "Button hints",
            hint = "Show the button symbols at the bottom of the menu",
            checked = ControllerNav.showHints
        ) { ControllerNav.setShowHints(context, it) }

        SoundSectionLabel("BUTTON SYMBOLS")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Auto", "Xbox", "PlayStation").forEachIndexed { index, label ->
                val selected = ControllerNav.hintStyle == index
                Text(
                    label,
                    color = Color.White,
                    fontSize = 12.sp,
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
                            ControllerNav.setHintStyle(context, index)
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        // Button layout
        SoundSectionLabel("BUTTONS")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            @Composable
            fun Row2(badge: String, label: String, detail: String) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ButtonBadge(badge, playstation)
                    Spacer(Modifier.width(10.dp))
                    Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(detail, color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                }
            }
            Row2("dpad", "Move", "D-pad or left stick")
            Row2("select", "Select", if (playstation) "Cross" else "A")
            Row2("back", "Back", if (playstation) "Circle" else "B")
            Row2("square", "Previous / next category", if (playstation) "L1 / R1" else "LB / RB")
            Row2("triangle", "Pause a running game", if (playstation) "PS button" else "Xbox button")
        }

        // How to pair
        SoundSectionLabel("HOW TO PAIR")
        listOf(
            Triple(
                "Xbox One S / X",
                "Hold the Pair button (top edge) until the Xbox logo flashes quickly, then choose \"Xbox Wireless Controller\" in Bluetooth settings. The original 2013 Xbox One controller has no Bluetooth: use a USB cable.",
                "Xbox Series controllers work the same way."
            ),
            Triple(
                "PlayStation 4 (DualShock 4)",
                "Hold PS and Share together until the light bar flashes, then choose \"Wireless Controller\" in Bluetooth settings.",
                ""
            ),
            Triple(
                "PlayStation 5 (DualSense)",
                "Hold PS and Create together until the light bar flashes, then choose \"DualSense Wireless Controller\" in Bluetooth settings.",
                ""
            )
        ).forEach { (title, text, extra) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.07f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                if (extra.isNotBlank()) {
                    Text(extra, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
                }
            }
        }
        Text(
            "Inside a game, PPSSPP reads the controller buttons itself.",
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp
        )
    }
}

// ---------------------------------------------------------------------------
// PSP XMB look: themes, helpers
// ---------------------------------------------------------------------------

private const val THEME_PREF_KEY = "xmb_theme"

data class XmbTheme(
    val name: String,
    val top: Color,
    val mid: Color,
    val bottom: Color,
    val ribbon: Color
)

val xmbThemes = listOf(
    XmbTheme("Green", Color(0xFF031A0E), Color(0xFF0B8A45), Color(0xFF04210F), Color(0xFFD2FFE2)),
    XmbTheme("Red", Color(0xFF1C0305), Color(0xFFB3141C), Color(0xFF2A0508), Color(0xFFFFD2D2)),
    XmbTheme("Blue", Color(0xFF020B1F), Color(0xFF1B63D6), Color(0xFF030F2C), Color(0xFFD6E8FF)),
    XmbTheme("Purple", Color(0xFF0B0620), Color(0xFF6840D8), Color(0xFF080516), Color(0xFFE6DCFF)),
    XmbTheme("Orange", Color(0xFF1F0E02), Color(0xFFE0760F), Color(0xFF2B1403), Color(0xFFFFE6C8)),
    XmbTheme("Pink", Color(0xFF200514), Color(0xFFD6368F), Color(0xFF2B0719), Color(0xFFFFD9EE)),
    XmbTheme("Silver", Color(0xFF0C0C0E), Color(0xFF7C8088), Color(0xFF141416), Color(0xFFFFFFFF))
)

// Like the real PSP, the automatic color follows the month (index 0 = January).
// Index values refer to xmbThemes: 0 Green, 1 Red, 2 Blue, 3 Purple, 4 Orange, 5 Pink, 6 Silver.
private val xmbMonthTheme = intArrayOf(6, 5, 0, 0, 2, 1, 4, 4, 0, 4, 3, 1)

private fun autoThemeIndex(): Int =
    xmbMonthTheme[java.util.Calendar.getInstance().get(java.util.Calendar.MONTH)]

private fun loadThemeChoice(context: Context): Int =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getInt(THEME_PREF_KEY, -1)

private fun saveThemeChoice(context: Context, choice: Int) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit { putInt(THEME_PREF_KEY, choice) }
}

private const val WALLPAPER_PREF_KEY = "xmb_wallpaper"

private fun loadWallpaperChoice(context: Context): Int =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getInt(WALLPAPER_PREF_KEY, 0)

private fun saveWallpaperChoice(context: Context, choice: Int) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit {
            putInt(WALLPAPER_PREF_KEY, choice)
        }
}

private const val CUSTOM_WALLPAPER_URI_KEY = "custom_wallpaper_uri"

private fun loadCustomWallpaperUri(context: Context): String? =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getString(CUSTOM_WALLPAPER_URI_KEY, null)

private fun saveCustomWallpaperUri(context: Context, uri: String) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit {
            putString(CUSTOM_WALLPAPER_URI_KEY, uri)
        }
}

private fun formatXmbClock(context: Context): String {
    val now = Date()
    val date = java.text.SimpleDateFormat("d/M", java.util.Locale.getDefault()).format(now)
    return "$date  ${DateFormat.getTimeFormat(context).format(now)}"
}

private val xmbShadow = TextStyle(
    shadow = Shadow(
        color = Color.Black.copy(alpha = 0.45f),
        offset = Offset(1.5f, 2.5f),
        blurRadius = 6f
    )
)

private fun categoryLabel(category: String): String = when (category) {
    "HOME" -> "Home"
    "GAMES" -> "Games"
    "MEDIA" -> "Media"
    "RECENT" -> "Recent"
    "FAVORITES" -> "Favorites"
    "BROWSER" -> "Browser"
    "SETTINGS" -> "Settings"
    else -> category
}

private fun xmbItemGlyph(label: String): String = when (label) {
    "Game Library" -> "▦"
    "Favorites", "Favorite Games" -> "★"
    "Music" -> "♫"
    "Video" -> "▶"
    "Welcome" -> "⌂"
    "Recently Played" -> "◷"
    "System Information" -> "i"
    "Preferences" -> "⚙"
    "Theme" -> "◐"
    "Sounds" -> "♪"
    "Users" -> "☺"
    "Wi-Fi" -> "≋"
    "Bluetooth" -> "◈"
    "Controllers" -> "✜"
    "Account" -> "@"
    "Gameplay" -> "◎"
    else -> "•"
}

private fun xmbItemHint(label: String): String = when (label) {
    "Game Library" -> "Browse and launch your PSP games"
    "Favorites", "Favorite Games" -> "Your favorite games"
    "Music" -> "Play MP3 files from your device"
    "Video" -> "Coming soon"
    "Welcome" -> "Welcome to VELA Portable"
    "Recently Played" -> "Jump back into a game"
    "System Information" -> "View device information"
    "Preferences" -> "Configure VELA Portable"
    "Theme" -> "Change the XMB color"
    "Sounds" -> "Menu sound effects"
    "Users" -> "Create and switch local users"
    "Wi-Fi" -> "View your connection and nearby networks"
    "Bluetooth" -> "Controllers, headphones and paired devices"
    "Controllers" -> "Xbox One S / X, PS4 and PS5 controllers"
    "Account" -> "My GitHub profile and profile image"
    "Gameplay" -> "FPS counter and play options"
    "Web Browser" -> "Browse the web inside VELA"
    else -> ""
}

@Composable
fun VelaHome(
    playingGame: GameFile?,
    gamePaused: Boolean,
    onPauseGame: () -> Unit,
    onResumeGame: () -> Unit,
    onLaunchGame: (GameFile) -> Unit,
    onReadGameMetadata: suspend (GameFile) -> JSONObject?,
    onExitGame: () -> Unit,
    createPpssppSurface: (Context) -> NativeSurfaceView
) {
    val context = LocalContext.current

    // Load preferences before the first screen is built (start category etc.).
    remember(context) {
        AppPrefs.init(context)
        true
    }
    val view = LocalView.current

    // Boot screen: once per app launch, if enabled in Preferences.
    val bootAtStart = remember {
        val show = AppPrefs.showBoot && !BootState.shown
        BootState.shown = true
        show
    }
    var booting by remember { mutableStateOf(bootAtStart) }
    LaunchedEffect(BootState.replayRequest) {
        if (BootState.replayRequest > BootState.replayHandled) {
            BootState.replayHandled = BootState.replayRequest
            booting = true
        }
    }

    var selectedCategory by remember { mutableStateOf(AppPrefs.startCategory) }
    var selectedSubmenu by remember { mutableStateOf(submenuItemsFor(AppPrefs.startCategory).first()) }
    var openedSubmenu by remember { mutableStateOf<String?>(null) }
    var themeChoice by remember { mutableIntStateOf(loadThemeChoice(context)) }
    var wallpaperChoice by remember {
        mutableIntStateOf(loadWallpaperChoice(context))
    }
    var customWallpaperUri by remember {
        mutableStateOf(loadCustomWallpaperUri(context))
    }

    val customWallpaperPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            }

            saveCustomWallpaperUri(context, uri.toString())
            customWallpaperUri = uri.toString()
            wallpaperChoice = 2
            saveWallpaperChoice(context, 2)
        }
    }

    // Keep the screen on, if the user chose that.
    DisposableEffect(AppPrefs.keepScreenOn) {
        view.keepScreenOn = AppPrefs.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }

    fun tick() {
        if (AppPrefs.haptics) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    // ---- Controllers: Xbox / PlayStation pads move through the menus ----
    SideEffect { ControllerNav.inMenu = playingGame == null || gamePaused }

    DisposableEffect(Unit) {
        val inputManager = context.getSystemService(Context.INPUT_SERVICE) as android.hardware.input.InputManager
        ControllerNav.init(context)
        ControllerNav.refreshDevices(context)
        val listener = object : android.hardware.input.InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) {
                ControllerNav.refreshDevices(context, announce = true)
            }

            override fun onInputDeviceRemoved(deviceId: Int) {
                ControllerNav.refreshDevices(context)
            }

            override fun onInputDeviceChanged(deviceId: Int) {
                ControllerNav.refreshDevices(context)
            }
        }
        inputManager.registerInputDeviceListener(listener, null)
        onDispose { inputManager.unregisterInputDeviceListener(listener) }
    }

    val categories = listOf("HOME", "GAMES", "MEDIA", "BROWSER", "RECENT", "FAVORITES", "SETTINGS")
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val currentPlaying by rememberUpdatedState(playingGame)
    val currentPaused by rememberUpdatedState(gamePaused)
    val currentOnPause by rememberUpdatedState(onPauseGame)

    fun moveCategoryBy(delta: Int) {
        val index = categories.indexOf(selectedCategory)
        val next = (index + delta).coerceIn(0, categories.lastIndex)
        if (next != index) {
            val category = categories[next]
            XmbSounds.move(0.85f)
            tick()
            selectedCategory = category
            selectedSubmenu = submenuItemsFor(category).first()
        }
    }

    fun moveItemBy(delta: Int) {
        val items = submenuItemsFor(selectedCategory)
        val index = items.indexOf(selectedSubmenu).coerceAtLeast(0)
        val next = (index + delta).coerceIn(0, items.lastIndex)
        if (next != index) {
            XmbSounds.move()
            tick()
            selectedSubmenu = items[next]
        }
    }

    LaunchedEffect(Unit) {
        ControllerNav.events.collect { key ->
            if (booting) return@collect
            if (currentPlaying != null) {
                // The Home button pauses a running game; the pause screen handles the rest itself.
                if (key == NavKey.PAUSE && !currentPaused) currentOnPause()
                return@collect
            }
            val opened = openedSubmenu
            if (opened == null) {
                when (key) {
                    NavKey.LEFT, NavKey.PREV -> moveCategoryBy(-1)
                    NavKey.RIGHT, NavKey.NEXT -> moveCategoryBy(1)
                    NavKey.UP -> moveItemBy(-1)
                    NavKey.DOWN -> moveItemBy(1)
                    NavKey.SELECT -> {
                        XmbSounds.select()
                        openedSubmenu = selectedSubmenu
                    }
                    else -> {}
                }
            } else {
                when (key) {
                    NavKey.BACK -> {
                        XmbSounds.back()
                        openedSubmenu = null
                    }
                    NavKey.UP -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                    NavKey.DOWN -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                    NavKey.LEFT -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Left)
                    NavKey.RIGHT -> focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                    NavKey.SELECT -> {
                        // "Press" the focused item, like a keyboard Enter
                        view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER))
                        view.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_CENTER))
                    }
                    else -> {}
                }
            }
        }
    }

    DisposableEffect(Unit) {
        XmbSounds.init(context)
        PauseMusic.init(context)
        HomeMusic.init(context)
        LocalUsers.init(context)
        AccountPrefs.init(context)
        GameMusic.init(context)
        GameplayPrefs.init(context)
        onDispose {
            XmbSounds.release()
            PauseMusic.release()
            HomeMusic.release()
            GameMusic.release()
        }
    }

    // Stop home music while Camera, Web Browser, Video, or Music is open.
    val cameraIsOpen =
        selectedCategory == "MEDIA" && openedSubmenu == "Camera"

    val browserIsOpen =
        selectedCategory == "BROWSER" &&
        openedSubmenu == "Web Browser"

    val videoIsOpen =
        selectedCategory == "MEDIA" &&
        openedSubmenu == "Video"

    val homePadWanted =
        playingGame == null &&
        openedSubmenu != "Music" &&
        !cameraIsOpen &&
        !browserIsOpen &&
        !videoIsOpen &&
        !booting &&
        !GameMusic.active

    DisposableEffect(homePadWanted) {
        if (homePadWanted) {
            HomeMusic.start()
        } else {
            HomeMusic.stop()
        }

        onDispose {
            HomeMusic.stop()
        }
    }

    // Startup chime (SoundPool needs a moment to load the samples first).
    LaunchedEffect(Unit) {
        // With the boot screen on, the chime is played by the boot screen itself.
        if (!bootAtStart && !BootState.chimePlayed) {
            BootState.chimePlayed = true
            kotlinx.coroutines.delay(900)
            XmbSounds.start()
        }
    }

    // Pause / resume sounds follow the game state, however the change was triggered.
    var wasPaused by remember { mutableStateOf(false) }
    LaunchedEffect(gamePaused, playingGame) {
        val paused = playingGame != null && gamePaused
        if (paused && !wasPaused) XmbSounds.pause()
        else if (!paused && wasPaused && playingGame != null) XmbSounds.resume()
        wasPaused = paused
    }

    val launchWithSound: (GameFile) -> Unit = { game ->
        XmbSounds.launch()
        LocalUsers.addLaunch(context)
        onLaunchGame(game)
    }

    // Count play time for the active user while a game is running (not paused).
    LaunchedEffect(playingGame, gamePaused) {
        if (playingGame != null && !gamePaused) {
            while (true) {
                kotlinx.coroutines.delay(10_000)
                LocalUsers.addPlayTime(context, 10)
            }
        }
    }



    val theme = xmbThemes.getOrElse(themeChoice) { xmbThemes[autoThemeIndex()] }
    val bgTop by animateColorAsState(theme.top, tween(700), label = "xmbBgTop")
    val bgMid by animateColorAsState(theme.mid, tween(700), label = "xmbBgMid")
    val bgBottom by animateColorAsState(theme.bottom, tween(700), label = "xmbBgBottom")

    BackHandler(enabled = playingGame != null) {
        if (gamePaused) onResumeGame() else onPauseGame()
    }
    BackHandler(enabled = playingGame == null && openedSubmenu != null) {
        XmbSounds.back()
        openedSubmenu = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to bgTop,
                    0.62f to bgMid,
                    1f to bgBottom
                )
            )
    ) {
        if (wallpaperChoice == 2 && customWallpaperUri != null) {
            VelaCustomWallpaper(customWallpaperUri!!)
        } else if (wallpaperChoice == 1) {
            Image(
                painter = painterResource(R.drawable.vela_abstract_waves),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        if (playingGame != null && gamePaused) {
            // This is a separate full-screen VELA page. The PPSSPP AndroidView
            // is not composed here, so no VELA controls are drawn over its surface.
            VelaPauseScreen(
                game = playingGame,
                onResume = onResumeGame,
                onExitGame = onExitGame,
                modifier = Modifier.fillMaxSize(),
                theme = theme
            )
        } else if (playingGame != null) {
            PpssppGameplayScreen(
                game = playingGame,
                onPauseGame = onPauseGame,
                onExitGame = onExitGame,
                createPpssppSurface = createPpssppSurface,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            VelaWaves(theme)

            val isVelaCamera =
                selectedCategory == "MEDIA" && openedSubmenu == "Camera"

            Box(
                Modifier
                    .fillMaxSize()
                    .then(
                        if (isVelaCamera) Modifier
                        else Modifier.safeDrawingPadding()
                    )
            ) {
                val opened = openedSubmenu

                if (opened == null && selectedCategory == "HOME") {
                    VelaWelcomeScreen(
                        onStart = {
                            selectedCategory = "GAMES"
                            selectedSubmenu = submenuItemsFor("GAMES").first()
                            openedSubmenu = null
                        },
                        onOpenCategory = { category ->
                            selectedCategory = category
                            selectedSubmenu = submenuItemsFor(category).first()
                            openedSubmenu = null
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (opened == null) {
                    // XMB browse mode: horizontal categories + vertical items.
                    XmbBrowser(
                        categories = categories,
                        selectedCategory = selectedCategory,
                        selectedSubmenu = selectedSubmenu,
                        onCategoryChange = { category ->
                            if (category != selectedCategory) {
                                XmbSounds.move(0.85f)
                                tick()
                            }
                            selectedCategory = category
                            selectedSubmenu = submenuItemsFor(category).first()
                        },
                        onSubmenuChange = {
                            if (it != selectedSubmenu) {
                                XmbSounds.move()
                                tick()
                            }
                            selectedSubmenu = it
                        },
                        onOpen = { item ->
                            XmbSounds.select()
                            selectedSubmenu = item
                            openedSubmenu = item
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    Column(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = 20.dp, top = 16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "VELA",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                style = xmbShadow
                            )
                            Text(
                                " PORTABLE",
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 10.sp,
                                style = xmbShadow
                            )
                        }
                        if (AppPrefs.showUserChip) {
                            Spacer(Modifier.height(6.dp))
                            // Active local user; tap to open the Users screen
                            Row(
                                modifier = Modifier
                                    .clickable {
                                        XmbSounds.select()
                                        selectedCategory = "HOME"
                                        selectedSubmenu = "Users"
                                        openedSubmenu = "Users"
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(LocalUsers.active, 22.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    LocalUsers.active?.name ?: "Create user",
                                    color = Color.White.copy(alpha = 0.85f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = xmbShadow,
                                    modifier = Modifier.widthIn(max = 140.dp)
                                )
                            }
                        }
                    }
                } else if (
                    selectedCategory == "BROWSER" &&
                    openedSubmenu == "Web Browser"
                ) {
                    VelaBrowserScreen(
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (
                    selectedCategory == "MEDIA" &&
                    openedSubmenu == "Camera"
                ) {
                    Box(Modifier.fillMaxSize()) {
                        VelaCameraScreen(
                            modifier = Modifier.fillMaxSize()
                        )

                        VelaStatusInfo(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 16.dp, end = 24.dp)
                        )
                    }
                } else {
                    // Opened section: leave the XMB and show its content.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "‹  BACK",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                style = xmbShadow,
                                modifier = Modifier
                                    .clickable {
                                        XmbSounds.back()
                                        openedSubmenu = null
                                    }
                                    .padding(vertical = 10.dp, horizontal = 4.dp)
                            )
                            Spacer(Modifier.width(16.dp))
                            Text(
                                opened.uppercase(),
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                style = xmbShadow
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .background(Color.Black.copy(alpha = 0.24f), RoundedCornerShape(16.dp))
                                .padding(12.dp)
                        ) {
                            when (selectedCategory) {
                                "GAMES" -> when (opened) {
                                    "Game Library" -> GameLibraryScreen(
                                        onLaunchGame = launchWithSound,
                                        onReadGameMetadata = onReadGameMetadata,
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Favorites" -> FavoritesScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    else -> Spacer(Modifier.weight(1f))
                                }

                                "MEDIA" -> when (opened) {
                                    "Music" -> VelaMusicScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Video" -> VelaVideoLibraryScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    else -> PlaceholderScreen(
                                        category = "VIDEO",
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                "HOME" -> when (opened) {
                                    "Recently Played" -> RecentGamesScreen(
                                        onLaunchGame = launchWithSound,
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Users" -> XmbUsersScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Account" -> XmbAccountScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    "GitHub" -> XmbAccountScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    else -> VelaWelcomeScreen(
                                        onStart = {
                                            openedSubmenu = null
                                        },
                                        onOpenCategory = { category ->
                                            selectedCategory = category
                                            selectedSubmenu = submenuItemsFor(category).first()
                                            openedSubmenu = null
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }

                                "BROWSER" -> when (opened) {
                                    "Web Browser" -> VelaBrowserScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    else -> Spacer(Modifier.weight(1f))
                                }

                                "RECENT" -> RecentGamesScreen(
                                    onLaunchGame = launchWithSound,
                                    modifier = Modifier.weight(1f)
                                )

                                "FAVORITES" -> FavoritesScreen(
                                    modifier = Modifier.weight(1f)
                                )

                                "SETTINGS" -> when (opened) {
                                    "Users" -> XmbUsersScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Account" -> XmbAccountScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    "GitHub" -> XmbAccountScreen(
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Theme" -> XmbThemePicker(
                                        selected = themeChoice,
                                        onSelect = {
                                            themeChoice = it
                                            saveThemeChoice(context, it)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Wallpapers" -> XmbWallpaperPicker(
                                        selected = wallpaperChoice,
                                        onSelect = {
                                            wallpaperChoice = it
                                            saveWallpaperChoice(context, it)
                                        },
                                        onChooseFromGallery = {
                                            customWallpaperPicker.launch(arrayOf("image/*"))
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    "Sounds" -> XmbSoundSettings(modifier = Modifier.weight(1f))
                                    "Gameplay" -> XmbGameplaySettings(modifier = Modifier.weight(1f))
                                    "Wi-Fi" -> XmbWifiScreen(modifier = Modifier.weight(1f))
                                    "Bluetooth" -> XmbBluetoothScreen(modifier = Modifier.weight(1f))
                                    "Controllers" -> XmbControllersScreen(modifier = Modifier.weight(1f))
                                    "System Information" -> XmbSystemInfoScreen(modifier = Modifier.weight(1f))
                                    "Preferences" -> XmbPreferencesScreen(modifier = Modifier.weight(1f))
                                    "About" -> VelaAboutScreen(modifier = Modifier.weight(1f))
                                    else -> PlaceholderScreen(
                                        category = selectedCategory,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                else -> PlaceholderScreen(
                                    category = selectedCategory,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                val isWelcomeScreen = (selectedCategory == "HOME" && openedSubmenu == null) || (selectedCategory == "HOME" && openedSubmenu == "Welcome")
                if (!isWelcomeScreen && !(selectedCategory == "MEDIA" && openedSubmenu == "Camera")) {
                    VelaStatusInfo(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 16.dp, end = 20.dp)
                    )
                }

                if (ControllerNav.showHints && ControllerNav.navEnabled && ControllerNav.devices.isNotEmpty() && !booting) {
                    ControllerHints(
                        showBack = openedSubmenu != null,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                    )
                }
            }
        }

        if (booting) {
            VelaBootScreen(
                theme = theme,
                wallpaperChoice = wallpaperChoice,
                customWallpaperUri = customWallpaperUri,
                onFinished = { booting = false }
            )
        }
    }
}

/**
 * The PSP cross media bar: categories scroll horizontally and the selected one
 * stays on a fixed anchor; its items are listed vertically under it.
 * Swipe left/right to change category, up/down to change item, tap to open.
 */
@Composable
private fun XmbBrowser(
    categories: List<String>,
    selectedCategory: String,
    selectedSubmenu: String,
    onCategoryChange: (String) -> Unit,
    onSubmenuChange: (String) -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = submenuItemsFor(selectedCategory)
    val catIndex = categories.indexOf(selectedCategory).coerceAtLeast(0)
    val itemIndex = items.indexOf(selectedSubmenu).coerceAtLeast(0)

    fun moveCategory(delta: Int) {
        val next = (catIndex + delta).coerceIn(0, categories.lastIndex)
        if (next != catIndex) onCategoryChange(categories[next])
    }

    fun moveItem(delta: Int) {
        val next = (itemIndex + delta).coerceIn(0, items.lastIndex)
        if (next != itemIndex) onSubmenuChange(items[next])
    }

    BoxWithConstraints(
        modifier = modifier.pointerInput(catIndex, itemIndex) {
            var dx = 0f
            var dy = 0f
            detectDragGestures(
                onDragStart = {
                    dx = 0f
                    dy = 0f
                },
                onDragEnd = {
                    val threshold = 36.dp.toPx()
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                        if (dx < -threshold) moveCategory(1)
                        else if (dx > threshold) moveCategory(-1)
                    } else {
                        if (dy < -threshold) moveItem(1)
                        else if (dy > threshold) moveItem(-1)
                    }
                },
                onDragCancel = {},
                onDrag = { change, drag ->
                    change.consume()
                    dx += drag.x
                    dy += drag.y
                }
            )
        }
    ) {
        val cellWidth = 92.dp
        val itemHeight = 66.dp
        val anchorX = maxWidth * 0.24f
        val categoryTop = maxHeight * 0.20f
        val focusTop = maxHeight * 0.52f

        val rowOffsetX by animateDpAsState(
            targetValue = anchorX - cellWidth / 2 - cellWidth * catIndex,
            animationSpec = tween(320),
            label = "xmbRowOffset"
        )
        val listOffsetY by animateDpAsState(
            targetValue = focusTop - itemHeight * itemIndex,
            animationSpec = tween(260),
            label = "xmbListOffset"
        )

        // Category row
        Row(
            modifier = Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset { IntOffset(rowOffsetX.roundToPx(), categoryTop.roundToPx()) }
        ) {
            categories.forEachIndexed { index, category ->
                key(category) {
                    val active = index == catIndex
                    val iconSize by animateDpAsState(
                        targetValue = if (active) 56.dp else 40.dp,
                        animationSpec = tween(250),
                        label = "xmbIconSize"
                    )
                    val alpha by animateFloatAsState(
                        targetValue = if (active) 1f else 0.6f,
                        animationSpec = tween(250),
                        label = "xmbIconAlpha"
                    )
                    val labelAlpha by animateFloatAsState(
                        targetValue = if (active) 1f else 0f,
                        animationSpec = tween(250),
                        label = "xmbLabelAlpha"
                    )

                    Column(
                        modifier = Modifier
                            .width(cellWidth)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onCategoryChange(category) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier.height(60.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            XmbCategoryIcon(
                                category = category,
                                tint = Color.White.copy(alpha = alpha),
                                modifier = Modifier.size(iconSize)
                            )
                        }
                        Text(
                            categoryLabel(category),
                            color = Color.White.copy(alpha = labelAlpha),
                            fontSize = 13.sp,
                            style = xmbShadow
                        )
                    }
                }
            }
        }

        // Item list under the selected category
        Column(
            modifier = Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset { IntOffset((anchorX - 24.dp).roundToPx(), listOffsetY.roundToPx()) }
        ) {
            items.forEachIndexed { index, label ->
                key(selectedCategory, label) {
                    val distance = index - itemIndex
                    val selected = distance == 0
                    val alpha by animateFloatAsState(
                        targetValue = when {
                            distance < 0 -> 0f
                            selected -> 1f
                            else -> 0.7f
                        },
                        animationSpec = tween(250),
                        label = "xmbItemAlpha"
                    )
                    val iconSize by animateDpAsState(
                        targetValue = if (selected) 48.dp else 38.dp,
                        animationSpec = tween(250),
                        label = "xmbItemIconSize"
                    )

                    Row(
                        modifier = Modifier
                            .height(itemHeight)
                            .then(
                                if (distance >= 0) {
                                    Modifier.clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { onOpen(label) }
                                } else {
                                    Modifier
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(iconSize)
                                    .background(
                                        Color.White.copy(alpha = 0.16f * alpha),
                                        RoundedCornerShape(10.dp)
                                    )
                                    .border(
                                        1.5.dp,
                                        Color.White.copy(alpha = alpha),
                                        RoundedCornerShape(10.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                XmbItemIcon(
                                    label = label,
                                    tint = Color.White.copy(alpha = alpha),
                                    selected = selected
                                )
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(
                                label,
                                color = Color.White.copy(alpha = alpha),
                                fontSize = if (selected) 20.sp else 16.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                style = xmbShadow
                            )
                            if (selected) {
                                Text(
                                    xmbItemHint(label),
                                    color = Color.White.copy(alpha = 0.7f),
                                    fontSize = 12.sp,
                                    style = xmbShadow
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A globe: circle, meridians and parallels. Used for the Browser category and the Web Browser item. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGlobeIcon(tint: Color) {
    val s = size.minDimension
    val sw = s * 0.08f
    val c = Offset(size.width / 2f, size.height / 2f)
    val r = s * 0.44f
    val thin = sw * 0.8f

    drawCircle(tint, radius = r, center = c, style = Stroke(width = sw, cap = StrokeCap.Round))
    // Meridian (the curved line from pole to pole)
    drawOval(
        tint,
        topLeft = Offset(c.x - r * 0.42f, c.y - r),
        size = Size(r * 0.84f, 2f * r),
        style = Stroke(width = thin)
    )
    // Centre line, equator and two parallels
    drawLine(tint, Offset(c.x, c.y - r), Offset(c.x, c.y + r), strokeWidth = thin, cap = StrokeCap.Round)
    drawLine(tint, Offset(c.x - r, c.y), Offset(c.x + r, c.y), strokeWidth = thin, cap = StrokeCap.Round)
    val half = r * 0.866f
    drawLine(tint, Offset(c.x - half, c.y - r * 0.5f), Offset(c.x + half, c.y - r * 0.5f), strokeWidth = thin, cap = StrokeCap.Round)
    drawLine(tint, Offset(c.x - half, c.y + r * 0.5f), Offset(c.x + half, c.y + r * 0.5f), strokeWidth = thin, cap = StrokeCap.Round)
}

/** A person: head and shoulders. Used for the Users item. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawUserIcon(tint: Color) {
    val s = size.minDimension
    val stroke = Stroke(width = s * 0.09f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val cx = size.width / 2f

    drawCircle(tint, radius = s * 0.19f, center = Offset(cx, s * 0.30f), style = stroke)

    val shoulders = Path().apply {
        moveTo(s * 0.12f, s * 0.92f)
        cubicTo(s * 0.12f, s * 0.66f, s * 0.28f, s * 0.58f, cx, s * 0.58f)
        cubicTo(s * 0.72f, s * 0.58f, s * 0.88f, s * 0.66f, s * 0.88f, s * 0.92f)
        close()
    }
    drawPath(shoulders, tint, style = stroke)
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCameraIcon(tint: Color) {
    val s = size.minDimension
    val stroke = Stroke(
        width = s * 0.08f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round
    )

    val bump = Path().apply {
        moveTo(0.30f * s, 0.30f * s)
        lineTo(0.38f * s, 0.17f * s)
        lineTo(0.62f * s, 0.17f * s)
        lineTo(0.70f * s, 0.30f * s)
    }

    drawPath(bump, tint, style = stroke)

    drawRoundRect(
        tint,
        topLeft = Offset(0.08f * s, 0.30f * s),
        size = Size(0.84f * s, 0.55f * s),
        cornerRadius = CornerRadius(0.09f * s),
        style = stroke
    )

    drawCircle(
        tint,
        radius = 0.17f * s,
        center = Offset(0.50f * s, 0.575f * s),
        style = stroke
    )

    drawCircle(
        tint.copy(alpha = tint.alpha * 0.45f),
        radius = 0.07f * s,
        center = Offset(0.50f * s, 0.575f * s)
    )

    drawCircle(
        tint,
        radius = 0.032f * s,
        center = Offset(0.80f * s, 0.42f * s)
    )
}

/** The icon inside an item's rounded square: drawn for some items, a symbol for the others. */
@Composable
private fun XmbItemIcon(label: String, tint: Color, selected: Boolean) {
    when (label) {
        "Users" -> Canvas(Modifier.fillMaxSize(0.62f)) { drawUserIcon(tint) }
        "Web Browser" -> Canvas(Modifier.fillMaxSize(0.62f)) { drawGlobeIcon(tint) }
        "Camera" -> Canvas(Modifier.fillMaxSize(0.62f)) { drawCameraIcon(tint) }
        else -> Text(
            xmbItemGlyph(label),
            color = tint,
            fontSize = if (selected) 22.sp else 17.sp
        )
    }
}

@Composable
fun XmbCategoryIcon(
    category: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    if (category == "GAMES") {
        Box(modifier, contentAlignment = Alignment.Center) {
            VelaGamepadIcon(
                tint = tint,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(64f / 42f)
            )
        }
        return
    }

    if (category == "NETWORK") {
        WifiSignalIcon(level = 4, tint = tint, modifier = modifier)
        return
    }

    if (category == "BROWSER") {
        Canvas(modifier) { drawGlobeIcon(tint) }
        return
    }

    Canvas(modifier) {
        val s = size.minDimension
        val sw = s * 0.075f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun o(x: Float, y: Float) = Offset(x * s, y * s)

        when (category) {
            "HOME" -> {
                val house = Path().apply {
                    moveTo(0.50f * s, 0.12f * s)
                    lineTo(0.93f * s, 0.50f * s)
                    lineTo(0.82f * s, 0.50f * s)
                    lineTo(0.82f * s, 0.88f * s)
                    lineTo(0.18f * s, 0.88f * s)
                    lineTo(0.18f * s, 0.50f * s)
                    lineTo(0.07f * s, 0.50f * s)
                    close()
                }
                drawPath(house, tint, style = stroke)
                drawRoundRect(
                    color = tint,
                    topLeft = o(0.42f, 0.62f),
                    size = Size(0.16f * s, 0.26f * s),
                    cornerRadius = CornerRadius(0.02f * s),
                    style = stroke
                )
            }

            "MEDIA" -> {
                drawCircle(tint, radius = 0.11f * s, center = o(0.28f, 0.76f))
                drawCircle(tint, radius = 0.11f * s, center = o(0.70f, 0.68f))
                drawLine(tint, o(0.38f, 0.74f), o(0.38f, 0.22f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, o(0.80f, 0.66f), o(0.80f, 0.14f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, o(0.38f, 0.22f), o(0.80f, 0.14f), strokeWidth = sw * 1.8f, cap = StrokeCap.Round)
            }

            "RECENT" -> {
                drawCircle(tint, radius = 0.38f * s, center = o(0.5f, 0.5f), style = stroke)
                drawLine(tint, o(0.5f, 0.5f), o(0.5f, 0.26f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, o(0.5f, 0.5f), o(0.67f, 0.60f), strokeWidth = sw, cap = StrokeCap.Round)
            }

            "FAVORITES" -> {
                val star = Path()
                for (i in 0 until 10) {
                    val angle = (-90.0 + i * 36.0) * PI / 180.0
                    val r = if (i % 2 == 0) 0.44f else 0.19f
                    val x = (0.5f + r * cos(angle).toFloat()) * s
                    val y = (0.53f + r * sin(angle).toFloat()) * s
                    if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                }
                star.close()
                drawPath(star, tint.copy(alpha = tint.alpha * 0.35f))
                drawPath(star, tint, style = stroke)
            }

            "SETTINGS" -> {
                drawCircle(tint, radius = 0.26f * s, center = o(0.5f, 0.5f), style = stroke)
                drawCircle(tint, radius = 0.09f * s, center = o(0.5f, 0.5f), style = stroke)
                for (i in 0 until 8) {
                    val angle = i * PI / 4.0
                    val c = cos(angle).toFloat()
                    val sn = sin(angle).toFloat()
                    drawLine(
                        tint,
                        o(0.5f + 0.31f * c, 0.5f + 0.31f * sn),
                        o(0.5f + 0.43f * c, 0.5f + 0.43f * sn),
                        strokeWidth = sw * 1.6f,
                        cap = StrokeCap.Round
                    )
                }
            }

            else -> drawCircle(tint, radius = 0.1f * s, center = o(0.5f, 0.5f))
        }
    }
}

@Composable
fun XmbThemePicker(
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    @Composable
    fun ThemeRow(name: String, swatch: Color, isSelected: Boolean, onClick: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (isSelected) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.06f),
                    RoundedCornerShape(10.dp)
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(22.dp)
                    .background(swatch, RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
            )
            Spacer(Modifier.width(14.dp))
            Text(
                name,
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f)
            )
            if (isSelected) Text("✓", color = Color.White, fontSize = 16.sp)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            "XMB COLOR",
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
        ThemeRow(
            name = "Automatic (changes by month)",
            swatch = xmbThemes[autoThemeIndex()].mid,
            isSelected = selected !in xmbThemes.indices,
            onClick = { onSelect(-1) }
        )
        xmbThemes.forEachIndexed { index, theme ->
            ThemeRow(
                name = theme.name,
                swatch = theme.mid,
                isSelected = selected == index,
                onClick = { onSelect(index) }
            )
        }
    }
}

@Composable
fun XmbWallpaperPicker(
    selected: Int,
    onSelect: (Int) -> Unit,
    onChooseFromGallery: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "WALLPAPERS",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        listOf(
            0 to "Original Gradient",
            1 to "Abstract Waves"
        ).forEach { (id, name) ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        if (selected == id)
                            Color.White.copy(alpha = 0.22f)
                        else Color.White.copy(alpha = 0.07f),
                        RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelect(id) }
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    name,
                    color = Color.White,
                    fontSize = 15.sp,
                    modifier = Modifier.weight(1f)
                )
                if (selected == id) {
                    Text("✓ SELECTED", color = Color.White, fontSize = 11.sp)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Color.White.copy(alpha = 0.12f),
                    RoundedCornerShape(12.dp)
                )
                .clickable { onChooseFromGallery() }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "＋ Add from Gallery",
                color = Color.White,
                fontSize = 16.sp
            )
        }
    }
}

@Composable
fun VelaCustomWallpaper(uri: String) {
    val context = LocalContext.current

    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(
        initialValue = null,
        key1 = uri
    ) {
        value = withContext(Dispatchers.IO) {
            try {
                context.contentResolver.openInputStream(Uri.parse(uri))
                    ?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            } catch (_: Exception) {
                null
            }
        }
    }

    bitmap?.let {
        Image(
            bitmap = it,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
    }
}

@Composable
fun GameLibraryScreen(
    onLaunchGame: (GameFile) -> Unit,
    onReadGameMetadata: suspend (GameFile) -> JSONObject?,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val games = remember {
        mutableStateListOf<GameFile>().apply {
            val loaded = loadGames(context)
            val unique = loaded.distinctBy { gameKey(it) }
            addAll(unique)
            // Clean up duplicates that were added by older versions.
            if (unique.size != loaded.size) saveGames(context, unique)
        }
    }

    LaunchedEffect(Unit) {
        games.forEachIndexed { index, game ->
            val existing = loadGameMetadata(context, game.uri)

            val needsMetadata =
                !existing.has("gameId") ||
                        !existing.has("region") ||
                        !existing.has("coverUri")

            if (needsMetadata) {
                val meta = onReadGameMetadata(game)

                if (meta != null) {
                    val merged = JSONObject(existing.toString())

                    listOf(
                        "title",
                        "gameId",
                        "region",
                        "coverUri"
                    ).forEach { key ->
                        if (merged.optString(key).isBlank()) {
                            val value = meta.optString(key)
                            if (value.isNotBlank()) {
                                merged.put(key, value)
                            }
                        }
                    }

                    saveGameMetadata(context, game.uri, merged)

                    games[index] = game.copy(
                        title = cleanGameTitle(merged.optString("title", game.title)),
                        gameId = merged.optString("gameId", game.gameId),
                        region = merged.optString("region", game.region),
                        coverUri = merged.optString("coverUri", game.coverUri)
                    )
                }
            }
        }
    }

    var selectedGame by remember {
        mutableStateOf<GameFile?>(null)
    }

    var editingGame by remember {
        mutableStateOf(false)
    }

    val favoriteGames = remember {
        mutableStateListOf<String>().apply {
            val saved = context.getSharedPreferences(
                "vela_library",
                Context.MODE_PRIVATE
            ).getStringSet("favorites", emptySet())

            addAll(saved ?: emptySet())
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { selectedUris ->

        var addedCount = 0
        var rejectedCount = 0
        var duplicateCount = 0

        selectedUris.forEach { uri ->
            try {
                val name = getFileName(context, uri)
                val extension = name.substringAfterLast(
                    ".",
                    ""
                ).lowercase()

                if (extension !in supportedExtensions) {
                    rejectedCount++
                    return@forEach
                }

                val alreadyAdded = games.any {
                    it.uri == uri.toString() || it.name.equals(name, ignoreCase = true)
                }

                if (alreadyAdded) {
                    duplicateCount++
                    return@forEach
                }

                context.contentResolver
                    .takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )

                val game = GameFile(
                    uri = uri.toString(),
                    name = name
                )

                games.add(game)
                addedCount++

                coroutineScope.launch {
                    val meta = onReadGameMetadata(game)
                    if (meta != null) {
                        saveGameMetadata(context, game.uri, meta)
                        val updated = game.copy(
                            title = cleanGameTitle(meta.optString("title", game.title)),
                            gameId = meta.optString("gameId", ""),
                            region = meta.optString("region", ""),
                            coverUri = meta.optString("coverUri", "")
                        )
                        val idx = games.indexOfFirst { it.uri == game.uri }
                        if (idx >= 0) games[idx] = updated
                    }
                }

            } catch (_: Exception) {
                rejectedCount++
            }
        }

        saveGames(context, games)

        val message = buildString {
            append("$addedCount game(s) added")
            if (duplicateCount > 0) {
                append(" • $duplicateCount already in library")
            }
            if (rejectedCount > 0) {
                append(" • $rejectedCount file(s) skipped")
            }
        }

        Toast.makeText(
            context,
            message,
            Toast.LENGTH_LONG
        ).show()
    }

    val listState = rememberLazyListState()

    // Like the PSP list: a soft "move" sound whenever the list focus moves to another row.
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .drop(1)
            .collect { XmbSounds.move() }
    }

    Column(
        modifier = modifier.fillMaxWidth()
    ) {
        if (selectedGame != null) {
            if (editingGame) {
                GameMetadataEditor(
                    game = selectedGame!!,
                    onSave = { updated ->
                        val metadata = JSONObject().apply {
                            put("title", updated.title)
                            put("gameId", updated.gameId)
                            put("region", updated.region)
                            put("developer", updated.developer)
                            put("publisher", updated.publisher)
                            put("genre", updated.genre)
                            put("releaseDate", updated.releaseDate)
                            put("description", updated.description)
                            put("coverUri", updated.coverUri)
                        }
                        saveGameMetadata(context, updated.uri, metadata)
                        val index = games.indexOfFirst { it.uri == updated.uri }
                        if (index >= 0) games[index] = updated
                        selectedGame = updated
                        editingGame = false
                    },
                    onCancel = {
                        XmbSounds.back()
                        editingGame = false
                    }
                )
            } else {
                GameDetailsScreen(
                    game = selectedGame!!,
                    onBack = {
                        XmbSounds.back()
                        selectedGame = null
                        editingGame = false
                    },
                    onLaunch = {
                        onLaunchGame(selectedGame!!)
                    },
                    onEdit = {
                        editingGame = true
                    },
                    isFavorite = favoriteGames.contains(selectedGame!!.uri),
                    onToggleFavorite = {
                        val uri = selectedGame!!.uri
                        if (favoriteGames.contains(uri)) {
                            favoriteGames.remove(uri)
                        } else {
                            favoriteGames.add(uri)
                        }
                        saveFavorites(context, favoriteGames.toSet())
                    }
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Your PSP games",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 14.sp,
                    style = xmbShadow
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${games.size} game(s)",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
            }

            Spacer(Modifier.height(10.dp))

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "import") {
                    XmbListRow(
                        title = "Import Games",
                        subtitle = "Add ISO, CSO, PBP or CHD files",
                        onClick = {
                            XmbSounds.select()
                            filePicker.launch(
                                arrayOf(
                                    "application/octet-stream",
                                    "application/x-iso9660-image"
                                )
                            )
                        }
                    ) {
                        Text("+", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light)
                    }
                }

                if (games.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            VelaGamepadIcon(
                                tint = Color.White.copy(alpha = 0.8f),
                                modifier = Modifier
                                    .width(64.dp)
                                    .aspectRatio(64f / 42f)
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Your library is empty",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                style = xmbShadow
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Choose Import Games to select your game files.",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    items(
                        items = games,
                        key = { it.uri }
                    ) { game ->
                        val extension = game.name.substringAfterLast(".", "").uppercase()
                        val subtitle = listOf(
                            extension,
                            game.region,
                            game.gameId
                        ).filter { it.isNotBlank() }.joinToString(" • ")

                        XmbListRow(
                            title = game.title,
                            subtitle = subtitle,
                            favorite = game.uri in favoriteGames,
                            onClick = {
                                XmbSounds.select()
                                selectedGame = game
                            }
                        ) {
                            if (game.coverUri.isNotBlank()) {
                                AsyncImage(
                                    model = game.coverUri,
                                    contentDescription = "${game.title} cover",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                VelaGamepadIcon(
                                    tint = Color.White.copy(alpha = 0.7f),
                                    modifier = Modifier
                                        .width(40.dp)
                                        .aspectRatio(64f / 42f)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                "Supported: ISO • CSO • PBP • CHD",
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 10.sp
            )
        }
    }
}

/**
 * One PSP-style list row: a 144x80 "ICON0" thumbnail on the left, title and info on the right,
 * with a soft highlight that fades out to the right like the XMB focus bar.
 */
@Composable
private fun XmbListRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    favorite: Boolean = false,
    thumbnail: @Composable BoxScope.() -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.04f)
                    )
                ),
                RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(108.dp)
                .aspectRatio(144f / 80f)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.35f))
                .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
            content = thumbnail
        )

        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                style = xmbShadow
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.sp
                )
            }
        }

        if (favorite) {
            Text("★", color = Color(0xFFFFD700), fontSize = 18.sp)
        }
    }
}

@Composable
fun VelaStatusInfo(
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var isCharging by remember { mutableStateOf(false) }
    var currentTime by remember {
        mutableStateOf(formatXmbClock(context))
    }
    var wifiLevel by remember { mutableIntStateOf(-1) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    batteryPercent = if (level >= 0 && scale > 0) {
                        (level * 100) / scale
                    } else {
                        -1
                    }

                    val status = intent.getIntExtra(
                        BatteryManager.EXTRA_STATUS,
                        -1
                    )
                    isCharging =
                        status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                }
            }
        }

        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }

        onDispose {
            try {
                context.unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
                // Receiver was already unregistered.
            }
        }
    }

    LaunchedEffect(context) {
        while (true) {
            currentTime = formatXmbClock(context)
            wifiLevel = readWifiLevel(context)
            kotlinx.coroutines.delay(30_000L)
        }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (AppPrefs.showWifi && wifiLevel >= 0) {
            WifiSignalIcon(
                level = wifiLevel,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
        if (AppPrefs.showClock) {
            Text(
                currentTime,
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                style = xmbShadow
            )
        }
        if (AppPrefs.showBattery && batteryPercent >= 0) {
            VelaBatteryIcon(
                percent = batteryPercent,
                tint = Color.White,
                modifier = Modifier.size(width = 24.dp, height = 13.dp),
                isCharging = isCharging
            )

            Text(
                text = "$batteryPercent%",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                style = xmbShadow
            )
        }
    }
}

@Composable
fun VelaBatteryIcon(
    percent: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    isCharging: Boolean = false
) {
    Canvas(modifier = modifier) {
        val strokeWidth = 1.5.dp.toPx()
        val bodyWidth = size.width * 0.86f
        val bodyHeight = size.height * 0.82f
        val top = (size.height - bodyHeight) / 2f

        drawRoundRect(
            color = tint,
            topLeft = androidx.compose.ui.geometry.Offset(0f, top),
            size = androidx.compose.ui.geometry.Size(bodyWidth, bodyHeight),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
            style = androidx.compose.ui.graphics.drawscope.Stroke(strokeWidth)
        )

        drawRoundRect(
            color = tint,
            topLeft = androidx.compose.ui.geometry.Offset(
                bodyWidth + 1f, size.height * 0.34f
            ),
            size = androidx.compose.ui.geometry.Size(
                size.width - bodyWidth - 1f, size.height * 0.32f
            ),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx())
        )

        val fillWidth =
            (bodyWidth - strokeWidth * 2f) *
            (percent.coerceIn(0, 100) / 100f)

        if (fillWidth > 0f) {
            drawRoundRect(
                color = when {
                    percent <= 15 -> Color(0xFFFF6B8A)
                    percent <= 30 -> Color(0xFFFFC857)
                    else -> Color.White
                },
                topLeft = androidx.compose.ui.geometry.Offset(
                    strokeWidth, top + strokeWidth
                ),
                size = androidx.compose.ui.geometry.Size(
                    fillWidth,
                    bodyHeight - strokeWidth * 2f
                ),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.dp.toPx())
            )
        }

        if (isCharging) {
            val cx = bodyWidth * 0.48f
            val cy = top + bodyHeight * 0.5f

            val bolt = androidx.compose.ui.graphics.Path().apply {
                moveTo(cx + 2.dp.toPx(), cy - 6.dp.toPx())
                lineTo(cx - 4.dp.toPx(), cy + 1.dp.toPx())
                lineTo(cx - 0.5.dp.toPx(), cy + 1.dp.toPx())
                lineTo(cx - 2.dp.toPx(), cy + 6.dp.toPx())
                lineTo(cx + 4.dp.toPx(), cy - 1.dp.toPx())
                lineTo(cx + 0.5.dp.toPx(), cy - 1.dp.toPx())
                close()
            }

            drawPath(
                path = bolt,
                color = Color(0xFFFFD54F)
            )
        }
    }
}

@Composable
fun VelaGamepadIcon(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val sx = size.width / 64f
        val sy = size.height / 42f
        fun p(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * sx, y * sy)
        val outline = Path().apply {
            moveTo(19f * sx, 10f * sy)
            cubicTo(12f * sx, 10f * sy, 9f * sx, 16f * sy, 7f * sx, 27f * sy)
            cubicTo(5f * sx, 37f * sy, 12f * sx, 40f * sy, 18f * sx, 34f * sy)
            lineTo(25f * sx, 28f * sy)
            lineTo(39f * sx, 28f * sy)
            lineTo(46f * sx, 34f * sy)
            cubicTo(52f * sx, 40f * sy, 59f * sx, 37f * sy, 57f * sx, 27f * sy)
            cubicTo(55f * sx, 16f * sy, 52f * sx, 10f * sy, 45f * sx, 10f * sy)
            close()
        }
        val stroke = androidx.compose.ui.graphics.drawscope.Stroke(
            width = 2.8f * ((sx + sy) / 2f),
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
            join = androidx.compose.ui.graphics.StrokeJoin.Round
        )
        drawPath(outline, tint, style = stroke)

        // D-pad
        drawLine(tint, p(16f, 17f), p(16f, 27f), strokeWidth = 2.8f * sx,
            cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(tint, p(11f, 22f), p(21f, 22f), strokeWidth = 2.8f * sx,
            cap = androidx.compose.ui.graphics.StrokeCap.Round)

        // Action buttons
        drawCircle(tint, radius = 2.3f * sx, center = p(45f, 18f))
        drawCircle(tint, radius = 2.3f * sx, center = p(51f, 23f))
        drawCircle(tint.copy(alpha = 0.7f), radius = 1.5f * sx, center = p(39f, 23f))
        drawCircle(tint.copy(alpha = 0.7f), radius = 1.5f * sx, center = p(45f, 28f))

        // Center touch-panel marks
        drawLine(tint.copy(alpha = 0.7f), p(27f, 17f), p(37f, 17f),
            strokeWidth = 1.6f * sx, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawLine(tint.copy(alpha = 0.7f), p(29f, 21f), p(35f, 21f),
            strokeWidth = 1.6f * sx, cap = androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
fun PpssppGameplayScreen(
    game: GameFile,
    onPauseGame: () -> Unit,
    onExitGame: () -> Unit,
    createPpssppSurface: (Context) -> NativeSurfaceView,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { context ->
                createPpssppSurface(context)
            },
            modifier = Modifier.fillMaxSize()
        )

        if (GameplayPrefs.showFps) {
            FpsOverlay(
                showGraph = GameplayPrefs.fpsGraph,
                modifier = Modifier
                    .align(fpsCornerAlignment(GameplayPrefs.fpsCorner))
                    .displayCutoutPadding()
                    .padding(10.dp)
            )
        }
    }
}

@Composable
fun VelaPauseScreen(
    game: GameFile,
    onResume: () -> Unit,
    onExitGame: () -> Unit,
    modifier: Modifier = Modifier,
    theme: XmbTheme = xmbThemes[3]
) {
    var focus by remember { mutableIntStateOf(0) }
    var confirmExit by remember { mutableStateOf(false) }
    var confirmFocus by remember { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    var musicOn by remember { mutableStateOf(PauseMusic.enabled) }

// Controller: up / down moves, A / Cross selects, B / Circle goes back.
    val resumeNow by rememberUpdatedState(onResume)
    val exitNow by rememberUpdatedState(onExitGame)
    LaunchedEffect(Unit) {
        ControllerNav.events.collect { key ->
            when (key) {
                NavKey.UP -> {
                    if (confirmExit) {
                        if (confirmFocus != 0) {
                            confirmFocus = 0
                            XmbSounds.move()
                        }
                    } else if (focus > 0) {
                        focus--
                        XmbSounds.move()
                    }
                }

                NavKey.DOWN -> {
                    if (confirmExit) {
                        if (confirmFocus != 1) {
                            confirmFocus = 1
                            XmbSounds.move()
                        }
                    } else if (focus < 4) {
                        focus++
                        XmbSounds.move()
                    }
                }

                NavKey.SELECT -> {
                    if (confirmExit) {
                        if (confirmFocus == 0) {
                            XmbSounds.back()
                            confirmExit = false
                        } else {
                            XmbSounds.select()
                            exitNow()
                        }
                    } else {
                        when (focus) {
                            0 -> resumeNow()
                            1 -> {
                                XmbSounds.select()
                                NativeApp.sendMessageFromJava("vela_save_state", "")
                            }
                            2 -> {
                                XmbSounds.select()
                                NativeApp.sendMessageFromJava("vela_load_state", "")
                            }
                            3 -> {
                                XmbSounds.select()
                                NativeApp.sendMessageFromJava("showSettings", "")
                            }
                            4 -> {
                                XmbSounds.select()
                                if (AppPrefs.confirmExit) {
                                    confirmFocus = 0
                                    confirmExit = true
                                } else {
                                    exitNow()
                                }
                            }
                        }
                    }
                }

                NavKey.BACK -> {
                    if (confirmExit) {
                        XmbSounds.back()
                        confirmExit = false
                    } else {
                        resumeNow()
                    }
                }

                else -> {}
            }
        }
    }

    // Ambient pad while the game is paused; it fades out when you leave this screen.
    DisposableEffect(Unit) {
        PauseMusic.start()
        onDispose { PauseMusic.stop() }
    }

    BackHandler(enabled = confirmExit) {
        XmbSounds.back()
        confirmExit = false
    }

    val transition = rememberInfiniteTransition(label = "pausePulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    0f to theme.top,
                    0.62f to theme.mid,
                    1f to theme.bottom
                )
            )
            .pointerInput(confirmExit, focus) {
                var dy = 0f
                detectDragGestures(
                    onDragStart = { dy = 0f },
                    onDragEnd = {
                        if (!confirmExit) {
                            val threshold = 30.dp.toPx()
                            val next = when {
                                dy < -threshold -> (focus + 1).coerceAtMost(4)
                                dy > threshold -> (focus - 1).coerceAtLeast(0)
                                else -> focus
                            }
                            if (next != focus) {
                                XmbSounds.move()
                                focus = next
                            }
                        }
                    },
                    onDragCancel = {},
                    onDrag = { change, drag ->
                        change.consume()
                        dy += drag.y
                    }
                )
            }
    ) {
        VelaWaves(theme)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 28.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.align(Alignment.TopStart),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "VELA",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    style = xmbShadow
                )
                Text(
                    " PORTABLE",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 10.sp,
                    style = xmbShadow
                )
            }

            VelaStatusInfo(modifier = Modifier.align(Alignment.TopEnd))

            // FPS counter on/off chip
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                    .clickable {
                        XmbSounds.select()
                        GameplayPrefs.setShowFps(context, !GameplayPrefs.showFps)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (GameplayPrefs.showFps) "FPS ON" else "FPS OFF",
                    color = Color.White.copy(alpha = if (GameplayPrefs.showFps) 1f else 0.6f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }

            // Music on/off chip
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                    .clickable {
                        musicOn = !musicOn
                        PauseMusic.setEnabled(context, musicOn)
                        if (musicOn) PauseMusic.start()
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SoundBars(
                    active = musicOn,
                    modifier = Modifier.size(width = 18.dp, height = 14.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (musicOn) "MUSIC ON" else "MUSIC OFF",
                    color = Color.White.copy(alpha = if (musicOn) 1f else 0.6f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
            }

            Column(
                modifier = Modifier.align(Alignment.CenterStart),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Game card: ICON0-style thumbnail + title
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(168.dp)
                            .aspectRatio(144f / 80f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.35f))
                            .border(
                                1.5.dp,
                                Color.White.copy(alpha = 0.35f + 0.35f * pulse),
                                RoundedCornerShape(8.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (game.coverUri.isNotBlank()) {
                            AsyncImage(
                                model = game.coverUri,
                                contentDescription = "${game.title} cover",
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            VelaGamepadIcon(
                                tint = Color.White.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .width(52.dp)
                                    .aspectRatio(64f / 42f)
                            )
                        }
                    }

                    Spacer(Modifier.width(18.dp))

                    Column {
                        Text(
                            "PAUSED",
                            color = Color.White.copy(alpha = 0.55f + 0.4f * pulse),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp,
                            style = xmbShadow
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            game.title,
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            style = xmbShadow,
                            modifier = Modifier.widthIn(max = 380.dp)
                        )
                        val info = listOf(
                            game.name.substringAfterLast(".", "").uppercase(),
                            game.region,
                            game.gameId
                        ).filter { it.isNotBlank() }.joinToString(" • ")
                        if (info.isNotBlank()) {
                            Text(
                                info,
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                // XMB-style vertical menu
                if (!confirmExit) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        PauseMenuRow("▶", "Continue", "Return to the game",
                            focus == 0, pulse) {
                            onResume()
                        }

                        PauseMenuRow("▣", "Save State", "Save your current game progress",
                            focus == 1, pulse) {
                            XmbSounds.select()
                            NativeApp.sendMessageFromJava("vela_save_state", "")
                        }

                        PauseMenuRow("↻", "Load State", "Load your current save slot",
                            focus == 2, pulse) {
                            XmbSounds.select()
                            NativeApp.sendMessageFromJava("vela_load_state", "")
                        }

                        PauseMenuRow("⚙", "Game Settings", "Configure PPSSPP gameplay settings",
                            focus == 3, pulse) {
                            XmbSounds.select()
                            NativeApp.sendMessageFromJava("showSettings", "")
                        }

                        PauseMenuRow("✕", "Exit to VELA",
                            "Quit the game and return to the menu",
                            focus == 4, pulse) {
                            XmbSounds.select()
                            focus = 4
                            if (AppPrefs.confirmExit) {
                                confirmExit = true
                            } else {
                                onExitGame()
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Quit this game?",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            style = xmbShadow
                        )
                        Text(
                            "Any unsaved progress will be lost.",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        PauseMenuRow(
                            glyph = "‹",
                            label = "No, go back",
                            hint = "",
                            focused = confirmFocus == 0,
                            pulse = pulse
                        ) {
                            XmbSounds.back()
                            confirmExit = false
                        }
                        PauseMenuRow(
                            glyph = "✓",
                            label = "Yes, exit to VELA",
                            hint = "",
                            focused = confirmFocus == 1,
                            pulse = pulse
                        ) {
                            XmbSounds.select()
                            onExitGame()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PauseMenuRow(
    glyph: String,
    label: String,
    hint: String,
    focused: Boolean,
    pulse: Float,
    onClick: () -> Unit
) {
    val alpha by animateFloatAsState(
        targetValue = if (focused) 1f else 0.65f,
        animationSpec = tween(200),
        label = "pauseRowAlpha"
    )
    val iconSize by animateDpAsState(
        targetValue = if (focused) 48.dp else 40.dp,
        animationSpec = tween(200),
        label = "pauseRowIcon"
    )

    Row(
        modifier = Modifier
            .widthIn(min = 300.dp, max = 440.dp)
            .then(
                if (focused) {
                    Modifier.background(
                        Brush.horizontalGradient(
                            listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0f))
                        ),
                        RoundedCornerShape(12.dp)
                    )
                } else {
                    Modifier
                }
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.width(52.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .background(Color.White.copy(alpha = 0.16f * alpha), RoundedCornerShape(10.dp))
                    .border(
                        1.5.dp,
                        Color.White.copy(alpha = if (focused) 0.6f + 0.4f * pulse else alpha),
                        RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    glyph,
                    color = Color.White.copy(alpha = alpha),
                    fontSize = if (focused) 22.sp else 18.sp
                )
            }
        }

        Spacer(Modifier.width(14.dp))

        Column {
            Text(
                label,
                color = Color.White.copy(alpha = alpha),
                fontSize = if (focused) 20.sp else 17.sp,
                fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Normal,
                style = xmbShadow
            )
            if (focused && hint.isNotBlank()) {
                Text(
                    hint,
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                    style = xmbShadow
                )
            }
        }
    }
}

@Composable
fun RecentGamesScreen(
    onLaunchGame: (GameFile) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var recentUris by remember {
        mutableStateOf(loadRecentlyPlayed(context))
    }
    val gamesByUri = remember {
        loadGames(context).associateBy { it.uri }
    }
    val recentGames = recentUris.mapNotNull { gamesByUri[it] }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "RECENTLY PLAYED",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            "Your last ${recentGames.size.coerceAtMost(20)} launched games",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 12.sp
        )

        if (recentGames.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No recently played games yet. Launch a game from your library to see it here.",
                    color = Color.White.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(recentGames, key = { it.uri }) { game ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Color.White.copy(alpha = 0.10f),
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { onLaunchGame(game) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                game.title,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            Text(
                                game.name,
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 11.sp
                            )
                        }
                        Text(
                            "▶ PLAY",
                            color = Color(0xFF9B8CFF),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val favoriteUris = remember {
        context.getSharedPreferences(
            "vela_library",
            Context.MODE_PRIVATE
        ).getStringSet("favorites", emptySet())
            ?.toList() ?: emptyList()
    }

    val favoriteGames = favoriteUris.mapNotNull { uriString ->
        try {
            val uri = Uri.parse(uriString)
            val name = getFileName(context, uri)
            GameFile(uriString, name)
        } catch (_: Exception) {
            null
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            "MY FAVORITES",
            color = Color.White,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(18.dp))

        if (favoriteGames.isEmpty()) {
            Text(
                "No favorite games yet. Add some from GAMES!",
                color = Color.White.copy(alpha = 0.7f)
            )
        } else {
            LazyColumn {
                items(favoriteGames) { game ->
                    Text(
                        "★  ${game.name}",
                        color = Color.White,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun WelcomeScreen(
    modifier: Modifier = Modifier,
    onOpenGames: () -> Unit = {}
) {
    VelaWelcomeScreen(
        onStart = onOpenGames,
        onOpenCategory = { _ -> onOpenGames() },
        modifier = modifier
    )
}

@Composable
fun PlaceholderScreen(
    category: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            category,
            color = Color.White,
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(10.dp))

        Text(
            "Coming soon",
            color = Color.White.copy(alpha = 0.65f),
            fontSize = 14.sp
        )
    }
}

@Composable
fun VelaWaves(theme: XmbTheme = xmbThemes[3]) {
    val transition = rememberInfiniteTransition(label = "velaWaves")

    // One full turn of the phase; every wave uses whole multiples of it, so the loop is seamless.
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "waveMotion"
    )

    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val t = phase
        val steps = 56
        val twoPi = (2.0 * PI).toFloat()

        // A silk ribbon: a band between two flowing curves, like the PSP XMB wave.
        fun ribbon(
            base: Float,
            amp: Float,
            thick: Float,
            f1: Float,
            f2: Float,
            shift: Float,
            direction: Float,
            alphaMid: Float
        ) {
            val topY = FloatArray(steps + 1)
            val botY = FloatArray(steps + 1)
            for (i in 0..steps) {
                val u = i / steps.toFloat()
                val y = h * (
                        base +
                                amp * sin(twoPi * f1 * u + t * direction + shift) +
                                amp * 0.5f * sin(twoPi * f2 * u - t + shift * 2f)
                        )
                val th = h * thick * (0.65f + 0.35f * sin(twoPi * u + t + shift))
                topY[i] = y
                botY[i] = y + th
            }

            val path = Path().apply {
                moveTo(0f, topY[0])
                for (i in 1..steps) lineTo(w * i / steps, topY[i])
                for (i in steps downTo 0) lineTo(w * i / steps, botY[i])
                close()
            }

            drawPath(
                path,
                Brush.verticalGradient(
                    colors = listOf(
                        theme.ribbon.copy(alpha = 0f),
                        theme.ribbon.copy(alpha = alphaMid),
                        theme.ribbon.copy(alpha = 0f)
                    ),
                    startY = h * (base - amp * 1.5f),
                    endY = h * (base + amp * 1.5f + thick)
                )
            )
            drawPath(
                path,
                theme.ribbon.copy(alpha = alphaMid * 0.45f),
                style = Stroke(width = 1.dp.toPx())
            )
        }

        ribbon(base = 0.50f, amp = 0.06f, thick = 0.04f, f1 = 1.3f, f2 = 2.5f, shift = 4.2f, direction = 1f, alphaMid = 0.18f)
        ribbon(base = 0.58f, amp = 0.07f, thick = 0.10f, f1 = 1.1f, f2 = 2.3f, shift = 0f, direction = 1f, alphaMid = 0.30f)
        ribbon(base = 0.66f, amp = 0.06f, thick = 0.07f, f1 = 1.4f, f2 = 2.9f, shift = 1.7f, direction = -1f, alphaMid = 0.22f)
        ribbon(base = 0.75f, amp = 0.05f, thick = 0.12f, f1 = 0.9f, f2 = 2.1f, shift = 3.1f, direction = 1f, alphaMid = 0.16f)
    }
}

// ---------------------------------------------------------------------------
// Game details: UMD disc style
// ---------------------------------------------------------------------------

// Iridescent sheen of a real disc: two rainbow flares on opposite sides (fixed, like light)
private val umdRainbow = arrayOf(
    0.00f to Color.Transparent,
    0.30f to Color.Transparent,
    0.335f to Color(0xFF5C6FE0).copy(alpha = 0.60f),
    0.355f to Color(0xFF9A6BD6).copy(alpha = 0.65f),
    0.375f to Color(0xFFFF9A55).copy(alpha = 0.80f),
    0.395f to Color(0xFFF2E27A).copy(alpha = 0.75f),
    0.420f to Color(0xFF7FD08A).copy(alpha = 0.55f),
    0.460f to Color.Transparent,
    0.800f to Color.Transparent,
    0.835f to Color(0xFF5C6FE0).copy(alpha = 0.60f),
    0.855f to Color(0xFF9A6BD6).copy(alpha = 0.65f),
    0.875f to Color(0xFFFF9A55).copy(alpha = 0.80f),
    0.895f to Color(0xFFF2E27A).copy(alpha = 0.75f),
    0.920f to Color(0xFF7FD08A).copy(alpha = 0.55f),
    0.960f to Color.Transparent,
    1.000f to Color.Transparent
)

// The disc surface is a blue-grey metal (lighter than before, like the photo of a real UMD)
private val umdDiscDark = listOf(
    Color(0xFF6A7088), Color(0xFF4B4F62), Color(0xFF7A7F96), Color(0xFF565A6E), Color(0xFF6A7088)
)

/** A small spinning disc, used as an icon on the START GAME button. */
@Composable
private fun DiscIcon(rotation: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier.graphicsLayer { rotationZ = rotation() }) {
        val r = size.minDimension / 2f
        drawCircle(Brush.sweepGradient(umdDiscDark, center = center), radius = r)
        drawCircle(Brush.sweepGradient(*umdRainbow, center = center), radius = r)
        drawCircle(Color.White.copy(alpha = 0.6f), radius = r - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
        drawCircle(Color(0xFFD7DADF), radius = r * 0.30f)
        drawCircle(Color(0xFF14141C), radius = r * 0.10f)
    }
}

/**
 * A UMD (Universal Media Disc): the white plastic cartridge with its rounded top and flat
 * bottom, the dark iridescent disc inside, the clear hub, the shutter window on the left,
 * the triangle mark on top and the two holes at the bottom. The disc spins; the shell and
 * the rainbow reflection stay still.
 */
@Composable
private fun UmdDisc(
    coverUri: String,
    rotation: () -> Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
    ) {
        // 1. The white shell (static)
        Canvas(Modifier.fillMaxSize()) {
            val s = size.minDimension
            val shell = Path().apply {
                addRoundRect(
                    RoundRect(
                        left = 0.03f * s,
                        top = 0.05f * s,
                        right = 0.97f * s,
                        bottom = 0.95f * s,
                        topLeftCornerRadius = CornerRadius(0.47f * s),
                        topRightCornerRadius = CornerRadius(0.47f * s),
                        bottomRightCornerRadius = CornerRadius(0.13f * s),
                        bottomLeftCornerRadius = CornerRadius(0.13f * s)
                    )
                )
            }
            val shadow = Path().apply { addPath(shell, Offset(0f, 0.014f * s)) }
            drawPath(shadow, Color.Black.copy(alpha = 0.30f))
            drawPath(
                shell,
                Brush.linearGradient(
                    listOf(Color(0xFFFFFFFF), Color(0xFFE2E6ED)),
                    start = Offset(0f, 0f),
                    end = Offset(s, s)
                )
            )
            drawPath(shell, Color(0xFFB4BAC6), style = Stroke(1.2.dp.toPx()))

            // Opening around the disc
            val c = Offset(s / 2f, s / 2f)
            drawCircle(Color(0xFFC9CED8), radius = s * 0.418f, center = c)
            drawCircle(Color(0xFF858C9B), radius = s * 0.418f, center = c, style = Stroke(1.dp.toPx()))
        }

        // 2. The disc (spinning) with the game image printed on it
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = rotation() }
        ) {
            // Disc surface, data tracks and a few marks so you can see it turning
            Canvas(Modifier.fillMaxSize()) {
                val s = size.minDimension
                val c = Offset(s / 2f, s / 2f)
                val r = s * 0.40f

                drawCircle(Brush.sweepGradient(umdDiscDark, center = c), radius = r, center = c)
                for (i in 0 until 12) {
                    drawCircle(
                        Color.White.copy(alpha = 0.05f),
                        radius = r * (0.40f + 0.05f * i),
                        center = c,
                        style = Stroke(0.8.dp.toPx())
                    )
                }
                for (i in 0 until 3) {
                    val angle = (i * 120.0 + 20.0) * PI / 180.0
                    val dx = cos(angle).toFloat()
                    val dy = sin(angle).toFloat()
                    drawLine(
                        Color.White.copy(alpha = 0.22f),
                        Offset(c.x + dx * r * 0.80f, c.y + dy * r * 0.80f),
                        Offset(c.x + dx * r * 0.99f, c.y + dy * r * 0.99f),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }

            // The game image, printed on the disc
            Box(
                modifier = Modifier
                    .fillMaxSize(0.74f)
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF14122B))
                    .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                if (coverUri.isNotBlank()) {
                    AsyncImage(
                        model = coverUri,
                        contentDescription = "Game image",
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    VelaGamepadIcon(
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth(0.34f)
                            .aspectRatio(64f / 42f)
                    )
                }
            }

            // Clear plastic hub on top: the printed image shows through it
            Canvas(Modifier.fillMaxSize()) {
                val s = size.minDimension
                val c = Offset(s / 2f, s / 2f)
                val hub = s * 0.12f
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.10f)),
                        center = c,
                        radius = hub
                    ),
                    radius = hub,
                    center = c
                )
                drawCircle(Color(0xFF14151B).copy(alpha = 0.9f), radius = hub, center = c, style = Stroke(s * 0.022f))
                drawCircle(Color.White.copy(alpha = 0.55f), radius = hub + s * 0.0165f, center = c, style = Stroke(1.dp.toPx()))
                drawCircle(Color(0xFF3A3D44), radius = s * 0.012f, center = c)
            }
        }

        // 3. Reflection, shutter window, triangle mark and holes (static)
        Canvas(Modifier.fillMaxSize()) {
            val s = size.minDimension
            val c = Offset(s / 2f, s / 2f)
            val r = s * 0.40f

            // Rainbow sheen and a soft glare on the disc
            drawCircle(Brush.sweepGradient(*umdRainbow, center = c), radius = r, center = c)
            drawCircle(
                Brush.radialGradient(
                    listOf(Color.White.copy(alpha = 0.12f), Color.Transparent),
                    center = Offset(c.x - r * 0.3f, c.y - r * 0.4f),
                    radius = r * 0.8f
                ),
                radius = r,
                center = c
            )

            // Shutter window on the left
            val windowTopLeft = Offset(0.075f * s, 0.385f * s)
            val windowSize = Size(0.30f * s, 0.215f * s)
            drawRect(Color.White.copy(alpha = 0.09f), windowTopLeft, windowSize)
            drawRect(Color.Black.copy(alpha = 0.45f), windowTopLeft, windowSize, style = Stroke(1.5.dp.toPx()))
            drawLine(
                Color.White.copy(alpha = 0.75f),
                Offset(windowTopLeft.x, windowTopLeft.y + windowSize.height),
                Offset(windowTopLeft.x + windowSize.width, windowTopLeft.y + windowSize.height),
                strokeWidth = 1.5.dp.toPx()
            )

            // Triangle mark at the top
            val triangle = Path().apply {
                moveTo(0.5f * s, 0.075f * s)
                lineTo(0.565f * s, 0.148f * s)
                lineTo(0.435f * s, 0.148f * s)
                close()
            }
            drawPath(triangle, Color(0xFFAEB4BF), style = Stroke(1.5.dp.toPx(), join = StrokeJoin.Round))

            // The two holes at the bottom of the shell
            for (x in listOf(0.20f, 0.78f)) {
                val hole = Offset(x * s, 0.865f * s)
                drawCircle(Color(0xFF9EA4B0), radius = s * 0.030f, center = hole)
                drawCircle(Color(0xFFD8DCE3), radius = s * 0.021f, center = hole)
            }
        }
    }
}

/** The UMD with the game image printed on the disc. */
@Composable
private fun UmdStage(
    coverUri: String,
    title: String,
    discSize: Dp,
    rotation: () -> Float,
    onDiscClick: () -> Unit
) {
    UmdDisc(
        coverUri = coverUri,
        rotation = rotation,
        onClick = onDiscClick,
        modifier = Modifier.size(discSize)
    )
}

@Composable
fun GameDetailsScreen(
    game: GameFile,
    onBack: () -> Unit,
    onLaunch: () -> Unit,
    onEdit: () -> Unit = {},
    isFavorite: Boolean = false,
    onToggleFavorite: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val idleTransition = rememberInfiniteTransition(label = "discIdle")
    val idle by idleTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "discAngle"
    )
    val boost = remember { Animatable(0f) }
    var starting by remember { mutableStateOf(false) }

    // The disc rests with the game image upright; a tap spins it, START GAME spins it up and then launches.
    val rotation = { boost.value }

    fun spinOnce() {
        XmbSounds.move()
        scope.launch {
            boost.animateTo(boost.value + 720f, tween(900, easing = FastOutSlowInEasing))
        }
    }

    fun startGame() {
        if (starting) return
        starting = true
        XmbSounds.select()
        scope.launch {
            boost.animateTo(boost.value + 1440f, tween(1100, easing = FastOutSlowInEasing))
            onLaunch()
        }
    }

    val title = cleanGameTitle(game.title)

    // Music that fits the game's genre. "Auto" guesses it; the chip below the title changes it.
    val context = androidx.compose.ui.platform.LocalContext.current
    val autoGenre = remember(game.uri) { detectGenre(game) }
    var musicChoice by remember(game.uri) { mutableStateOf(loadMusicOverride(context, game)) }
    val musicGenre: GameGenre? = when (musicChoice) {
        "off" -> null
        "auto" -> autoGenre
        else -> GameGenre.values().firstOrNull { it.name == musicChoice } ?: autoGenre
    }
    DisposableEffect(musicGenre, GameMusic.enabled) {
        if (musicGenre != null && GameMusic.enabled) GameMusic.play(musicGenre)
        onDispose { GameMusic.stop() }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight * 1.15f
        val discSize = minOf(
            if (wide) maxWidth * 0.40f else minOf(maxWidth - 24.dp, 340.dp),
            maxHeight - 24.dp
        )

        @Composable
        fun Header() {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "‹ BACK",
                    color = Color.White,
                    fontSize = 16.sp,
                    modifier = Modifier
                        .clickable(enabled = !starting) { onBack() }
                        .padding(vertical = 6.dp)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "VELA GAME INFO",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        @Composable
        fun Chip(text: String, color: Color = Color.White) {
            Text(
                text,
                color = color,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }

        @Composable
        fun Info() {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    style = xmbShadow
                )

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (game.gameId.isNotBlank()) Chip(game.gameId)
                    if (game.region.isNotBlank()) Chip(game.region)
                    Chip(game.name.substringAfterLast(".").uppercase())
                    Chip("Imported", Color(0xFF80FFB0))
                    Text(
                        when {
                            !GameMusic.enabled -> "♪ Music off"
                            musicChoice == "off" -> "♪ Music off"
                            musicChoice == "auto" -> "♪ Auto: ${autoGenre.label}"
                            else -> "♪ ${musicGenre?.label ?: autoGenre.label}"
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                            .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable {
                                // auto -> off -> each genre -> auto
                                val options = listOf("auto", "off") + GameGenre.entries.map { it.name }
                                val next = options[(options.indexOf(musicChoice) + 1) % options.size]
                                XmbSounds.move()
                                musicChoice = next
                                saveMusicOverride(context, game, next)
                            }
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }

                val details = listOf(
                    "Developer" to game.developer,
                    "Publisher" to game.publisher,
                    "Genre" to game.genre,
                    "Release date" to game.releaseDate
                ).filter { it.second.isNotBlank() }

                if (details.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        details.forEach { (label, value) ->
                            Row {
                                Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text(
                                    value,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1.6f)
                                )
                            }
                        }
                    }
                }

                if (game.description.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        game.description,
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        @Composable
        fun Actions() {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // START GAME: a glassy pill with a spinning disc
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.12f))
                            ),
                            RoundedCornerShape(50)
                        )
                        .border(1.5.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(50))
                        .clip(RoundedCornerShape(50))
                        .clickable(enabled = !starting) { startGame() }
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    DiscIcon(
                        rotation = { idle * 3f + boost.value },
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Text(
                        if (starting) "LOADING…" else "START GAME",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp,
                        style = xmbShadow
                    )
                }

                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = {
                        XmbSounds.select()
                        onToggleFavorite()
                    },
                    enabled = !starting,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        if (isFavorite) "★ REMOVE FROM FAVORITES"
                        else "☆ ADD TO FAVORITES",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onEdit,
                        enabled = !starting,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) { Text("EDIT INFO", color = Color.White, fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = onBack,
                        enabled = !starting,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) { Text("BACK TO LIBRARY", color = Color.White, fontSize = 12.sp, maxLines = 1) }
                }

                Spacer(Modifier.height(8.dp))

                Text(
                    "VELA PORTABLE",
                    color = Color.White.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    letterSpacing = 3.sp
                )
            }
        }

        if (wide) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                UmdStage(
                    coverUri = game.coverUri,
                    title = title,
                    discSize = discSize,
                    rotation = rotation,
                    onDiscClick = { spinOnce() }
                )
                Spacer(Modifier.width(20.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Header()
                    Info()
                    Actions()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Header()
                Spacer(Modifier.height(22.dp))
                UmdStage(
                    coverUri = game.coverUri,
                    title = title,
                    discSize = discSize,
                    rotation = rotation,
                    onDiscClick = { spinOnce() }
                )
                Spacer(Modifier.height(22.dp))
                Info()
                Spacer(Modifier.height(22.dp))
                Actions()
            }
        }
    }
}

@Composable
fun GameMetadataEditor(
    game: GameFile,
    onSave: (GameFile) -> Unit,
    onCancel: () -> Unit
) {
    var title by remember(game.uri) { mutableStateOf(game.title) }
    var gameId by remember(game.uri) { mutableStateOf(game.gameId) }
    var region by remember(game.uri) { mutableStateOf(game.region) }
    var developer by remember(game.uri) { mutableStateOf(game.developer) }
    var publisher by remember(game.uri) { mutableStateOf(game.publisher) }
    var genre by remember(game.uri) { mutableStateOf(game.genre) }
    var releaseDate by remember(game.uri) { mutableStateOf(game.releaseDate) }
    var description by remember(game.uri) { mutableStateOf(game.description) }
    var coverUri by remember(game.uri) { mutableStateOf(game.coverUri) }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            coverUri = uri.toString()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "EDIT GAME INFO",
            color = Color.White,
            fontSize = 21.sp,
            fontWeight = FontWeight.Bold
        )

        @Composable
        fun EditorField(
            label: String,
            value: String,
            onValueChange: (String) -> Unit,
            singleLine: Boolean = true
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = singleLine
            )
        }

        EditorField("Title", title, { title = it })
        EditorField("Game ID", gameId, { gameId = it })
        EditorField("Region", region, { region = it })
        EditorField("Developer", developer, { developer = it })
        EditorField("Publisher", publisher, { publisher = it })
        EditorField("Genre", genre, { genre = it })
        EditorField("Release date", releaseDate, { releaseDate = it })
        Button(
            onClick = { coverPicker.launch("image/*") },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("CHOOSE COVER")
        }

        if (coverUri.isNotBlank()) {
            AsyncImage(
                model = coverUri,
                contentDescription = "Selected game cover",
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
        }

        EditorField("Description", description, { description = it }, false)

        Button(
            onClick = {
                onSave(
                    game.copy(
                        title = title,
                        gameId = gameId,
                        region = region,
                        developer = developer,
                        publisher = publisher,
                        genre = genre,
                        releaseDate = releaseDate,
                        description = description,
                        coverUri = coverUri
                    )
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("SAVE INFO")
        }

        OutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("CANCEL")
        }
    }
}



private const val MUSIC_PREFS_KEY = "vela_music_tracks"

private data class MusicTrack(
    val uri: String,
    val name: String
)

private fun loadMusicTracks(context: Context): List<MusicTrack> {
    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val saved = prefs.getStringSet(MUSIC_PREFS_KEY, emptySet()) ?: emptySet()
    return saved.mapNotNull { raw ->
        try {
            val uri = Uri.parse(raw)
            MusicTrack(raw, getFileName(context, uri))
        } catch (_: Exception) {
            null
        }
    }.sortedBy { it.name.lowercase() }
}

private fun saveMusicTracks(context: Context, tracks: List<MusicTrack>) {
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
        putStringSet(MUSIC_PREFS_KEY, tracks.map { it.uri }.toSet())
    }
}

// ---------------------------------------------------------------------------
// Music player UI (PSP style): spinning disc, spectrum, glass controls
// ---------------------------------------------------------------------------

/** A seek / volume bar: a thin glass track with a round handle. Tap or drag. */
@Composable
private fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {}
) {
    var width by remember { mutableIntStateOf(1) }

    Canvas(
        modifier = modifier
            .height(28.dp)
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
        val trackHeight = 6.dp.toPx()
        val handle = 8.dp.toPx()
        val cy = size.height / 2f
        val x = size.width * value.coerceIn(0f, 1f)

        drawRoundRect(
            Color.White.copy(alpha = 0.22f),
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
        drawCircle(
            Color.White,
            radius = handle,
            center = Offset(x.coerceIn(handle, size.width - handle), cy)
        )
    }
}

/** Decorative spectrum (mirrored bars). It moves while music plays and settles when paused. */
@Composable
private fun MusicVisualizer(playing: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "spectrum")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing)),
        label = "spectrumPhase"
    )
    val level by animateFloatAsState(
        targetValue = if (playing) 1f else 0.06f,
        animationSpec = tween(500),
        label = "spectrumLevel"
    )

    Canvas(modifier) {
        val bars = 44
        val gap = 3.dp.toPx()
        val barWidth = (size.width - gap * (bars - 1)) / bars
        val mid = size.height / 2f

        for (i in 0 until bars) {
            val u = i / (bars - 1f)
            val k1 = 1 + (i * 7) % 5          // whole numbers keep the loop seamless
            val k2 = 2 + (i * 3) % 4
            val amp = 0.55f * (0.5f + 0.5f * sin(phase * k1 + i * 0.9f)) +
                    0.45f * (0.5f + 0.5f * sin(phase * k2 + i * 1.7f))
            val shape = (1f - 0.5f * u) * (0.65f + 0.35f * sin(PI.toFloat() * u))
            val half = (0.06f + 0.94f * amp * shape * level) * mid
            drawRoundRect(
                Color.White.copy(alpha = 0.45f + 0.5f * amp * level),
                topLeft = Offset(i * (barWidth + gap), mid - half),
                size = Size(barWidth, half * 2f),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

/** The disc that spins while music plays. */
@Composable
private fun MusicDisc(angle: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val r = size.minDimension / 2f

        rotate(angle(), pivot = c) {
            drawCircle(Brush.sweepGradient(umdDiscDark, center = c), radius = r, center = c)
            for (i in 0 until 6) {
                drawCircle(
                    Color.Black.copy(alpha = 0.08f),
                    radius = r * (0.45f + 0.09f * i),
                    center = c,
                    style = Stroke(1.dp.toPx())
                )
            }
            // A mark, so the turning can be seen
            drawArc(
                Color.White.copy(alpha = 0.35f),
                startAngle = 200f, sweepAngle = 40f, useCenter = false,
                topLeft = Offset(c.x - r * 0.72f, c.y - r * 0.72f),
                size = Size(r * 1.44f, r * 1.44f),
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        drawCircle(Brush.sweepGradient(*umdRainbow, center = c), radius = r, center = c)
        drawCircle(Color.White.copy(alpha = 0.7f), radius = r - 1.dp.toPx(), center = c, style = Stroke(1.5.dp.toPx()))

        drawCircle(Color(0xFF14151B), radius = r * 0.27f, center = c)
        drawCircle(
            Brush.radialGradient(listOf(Color(0xFFF1F3F8), Color(0xFF959CAE)), center = c, radius = r * 0.2f),
            radius = r * 0.2f,
            center = c
        )
        drawCircle(Color(0xFF3A3A44), radius = r * 0.05f, center = c)
    }
}

/** Player icons, drawn so they look the same on every phone. */
@Composable
private fun MusicIcon(kind: String, tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val sw = s * 0.09f
        fun p(x: Float, y: Float) = Offset(x * s, y * s)
        val line = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)

        fun triangle(a: Offset, b: Offset, c: Offset) =
            Path().apply {
                moveTo(a.x, a.y)
                lineTo(b.x, b.y)
                lineTo(c.x, c.y)
                close()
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
            "shuffle" -> {
                val up = Path().apply {
                    moveTo(0.10f * s, 0.70f * s); lineTo(0.34f * s, 0.70f * s)
                    lineTo(0.62f * s, 0.30f * s); lineTo(0.76f * s, 0.30f * s)
                }
                val down = Path().apply {
                    moveTo(0.10f * s, 0.30f * s); lineTo(0.34f * s, 0.30f * s)
                    lineTo(0.62f * s, 0.70f * s); lineTo(0.76f * s, 0.70f * s)
                }
                drawPath(up, tint, style = line)
                drawPath(down, tint, style = line)
                drawPath(triangle(p(0.74f, 0.16f), p(0.92f, 0.30f), p(0.74f, 0.44f)), tint)
                drawPath(triangle(p(0.74f, 0.56f), p(0.92f, 0.70f), p(0.74f, 0.84f)), tint)
            }
            "repeat" -> {
                // A loop with an arrow head
                drawRoundRect(
                    tint,
                    topLeft = p(0.12f, 0.26f),
                    size = Size(0.76f * s, 0.48f * s),
                    cornerRadius = CornerRadius(0.18f * s),
                    style = line
                )
                drawPath(triangle(p(0.52f, 0.12f), p(0.70f, 0.26f), p(0.52f, 0.40f)), tint)
            }
            "speaker" -> {
                drawPath(
                    Path().apply {
                        moveTo(0.14f * s, 0.38f * s); lineTo(0.32f * s, 0.38f * s)
                        lineTo(0.52f * s, 0.20f * s); lineTo(0.52f * s, 0.80f * s)
                        lineTo(0.32f * s, 0.62f * s); lineTo(0.14f * s, 0.62f * s)
                        close()
                    },
                    tint
                )
                drawArc(
                    tint, startAngle = -40f, sweepAngle = 80f, useCenter = false,
                    topLeft = p(0.40f, 0.30f), size = Size(0.40f * s, 0.40f * s), style = line
                )
                drawArc(
                    tint, startAngle = -50f, sweepAngle = 100f, useCenter = false,
                    topLeft = p(0.30f, 0.14f), size = Size(0.60f * s, 0.72f * s), style = line
                )
            }
            "close" -> {
                drawLine(tint, p(0.26f, 0.26f), p(0.74f, 0.74f), strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(tint, p(0.74f, 0.26f), p(0.26f, 0.74f), strokeWidth = sw, cap = StrokeCap.Round)
            }
        }
    }
}

/** Three small bars that bounce for the track that is playing. */
@Composable
private fun EqBars(active: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "eq")
    val levels = listOf(520, 760, 640).mapIndexed { index, duration ->
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                tween(duration, easing = FastOutSlowInEasing),
                RepeatMode.Reverse
            ),
            label = "eq$index"
        )
    }
    Canvas(modifier) {
        val gap = size.width * 0.12f
        val barWidth = (size.width - gap * 2f) / 3f
        levels.forEachIndexed { i, level ->
            val h = size.height * (if (active) level.value else 0.3f)
            drawRoundRect(
                Color.White,
                topLeft = Offset(i * (barWidth + gap), size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(barWidth / 2f)
            )
        }
    }
}

@Composable
fun VelaMusicScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tracks = remember {
        mutableStateListOf<MusicTrack>().apply { addAll(loadMusicTracks(context)) }
    }
    var currentIndex by remember { mutableIntStateOf(0) }
    var isPlaying by remember { mutableStateOf(false) }
    var duration by remember { mutableLongStateOf(0L) }
    var position by remember { mutableLongStateOf(0L) }
    var seeking by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var volume by remember { mutableFloatStateOf(0.8f) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
            volume = 0.8f
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
                duration = player.duration.coerceAtLeast(0L)
                position = player.currentPosition.coerceAtLeast(0L)
            }
            override fun onPlaybackStateChanged(state: Int) {
                duration = player.duration.coerceAtLeast(0L)
                isPlaying = player.isPlaying
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(player, isPlaying) {
        while (true) {
            if (player.isPlaying && !seeking) {
                position = player.currentPosition.coerceAtLeast(0L)
                duration = player.duration.coerceAtLeast(0L)
            }
            kotlinx.coroutines.delay(500L)
        }
    }

    // The disc turns while music plays and stays where it is when paused.
    var discAngle by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying) {
        if (isPlaying) {
            var last = withFrameNanos { it }
            while (true) {
                val now = withFrameNanos { it }
                discAngle = (discAngle + (now - last) / 1_000_000_000f * 60f) % 360f
                last = now
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { selected ->
        selected.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                if (tracks.none { it.uri == uri.toString() }) {
                    tracks.add(MusicTrack(uri.toString(), getFileName(context, uri)))
                }
            } catch (_: Exception) {
                Toast.makeText(context, "Could not add ${getFileName(context, uri)}", Toast.LENGTH_SHORT).show()
            }
        }
        saveMusicTracks(context, tracks)
    }

    fun playTrack(index: Int) {
        if (tracks.isEmpty()) return
        val safeIndex = index.coerceIn(0, tracks.lastIndex)
        currentIndex = safeIndex
        player.setMediaItems(tracks.map { MusicTrackItem ->
            MediaItem.fromUri(Uri.parse(MusicTrackItem.uri))
        }, safeIndex, 0L)
        player.shuffleModeEnabled = shuffle
        player.prepare()
        player.play()
    }

    fun formatTime(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(total / 60L, total % 60L)
    }

    val activeTrack = tracks.getOrNull(currentIndex)
    val trackTitle = activeTrack?.let { it.name.substringBeforeLast('.', it.name) }

    @Composable
    fun HeaderRow() {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "VELA MUSIC",
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    style = xmbShadow
                )
                Text("${tracks.size} track(s) in your library", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
            }
            Text(
                "+ ADD MUSIC",
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier
                    .background(Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                    .border(1.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(50))
                    .clickable {
                        XmbSounds.select()
                        picker.launch(arrayOf("audio/mpeg", "audio/*"))
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }

    @Composable
    fun PlayerCard() {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f))
                    ),
                    RoundedCornerShape(20.dp)
                )
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(20.dp))
                .padding(16.dp)
        ) {
            // Disc and track name
            Row(verticalAlignment = Alignment.CenterVertically) {
                MusicDisc(angle = { discAngle }, modifier = Modifier.size(92.dp))
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (isPlaying) "NOW PLAYING" else "PAUSED",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp
                    )
                    Text(
                        trackTitle ?: "Nothing playing",
                        color = Color.White,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = xmbShadow
                    )
                    Text(
                        if (activeTrack != null) "Local music  •  MP3" else "Choose a track from your library",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            MusicVisualizer(
                playing = isPlaying,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            )
            Spacer(Modifier.height(6.dp))

            // Seek bar
            GlassSlider(
                value = if (duration > 0L) (position.toFloat() / duration.toFloat()) else 0f,
                onValueChange = {
                    seeking = true
                    position = (it * duration).toLong()
                },
                onFinished = {
                    if (duration > 0L) player.seekTo(position)
                    seeking = false
                },
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(position), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                Text(formatTime(duration), color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
            }

            // Controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MusicIcon(
                    "shuffle",
                    if (shuffle) Color.White else Color.White.copy(alpha = 0.45f),
                    Modifier
                        .size(40.dp)
                        .clickable {
                            XmbSounds.move()
                            shuffle = !shuffle
                            player.shuffleModeEnabled = shuffle
                        }
                        .padding(8.dp)
                )
                MusicIcon(
                    "prev", Color.White,
                    Modifier
                        .size(46.dp)
                        .clickable {
                            if (tracks.isNotEmpty()) {
                                if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
                                else playTrack((currentIndex - 1 + tracks.size) % tracks.size)
                            }
                        }
                        .padding(10.dp)
                )
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.16f))
                            ),
                            RoundedCornerShape(50)
                        )
                        .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(50))
                        .clickable(enabled = tracks.isNotEmpty()) {
                            XmbSounds.select()
                            if (player.mediaItemCount == 0) playTrack(currentIndex)
                            else if (player.isPlaying) player.pause() else player.play()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    MusicIcon(if (isPlaying) "pause" else "play", Color.White, Modifier.size(34.dp))
                }
                MusicIcon(
                    "next", Color.White,
                    Modifier
                        .size(46.dp)
                        .clickable {
                            if (tracks.isNotEmpty()) {
                                if (player.hasNextMediaItem()) player.seekToNextMediaItem()
                                else playTrack((currentIndex + 1) % tracks.size)
                            }
                        }
                        .padding(10.dp)
                )
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clickable {
                            XmbSounds.move()
                            repeatMode = when (repeatMode) {
                                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                else -> Player.REPEAT_MODE_OFF
                            }
                            player.repeatMode = repeatMode
                        },
                    contentAlignment = Alignment.Center
                ) {
                    MusicIcon(
                        "repeat",
                        if (repeatMode != Player.REPEAT_MODE_OFF) Color.White else Color.White.copy(alpha = 0.45f),
                        Modifier.size(24.dp)
                    )
                    if (repeatMode == Player.REPEAT_MODE_ONE) {
                        Text("1", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Volume
            Row(verticalAlignment = Alignment.CenterVertically) {
                MusicIcon("speaker", Color.White.copy(alpha = 0.8f), Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                GlassSlider(
                    value = volume,
                    onValueChange = {
                        volume = it
                        player.volume = it
                    },
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${(volume * 100).toInt()}%",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.width(40.dp)
                )
            }
        }
    }

    // The playlist rows (shared by the portrait and landscape layouts)
    val playlist: LazyListScope.() -> Unit = {
        item(key = "playlist-header") {
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("PLAYLIST", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Spacer(Modifier.weight(1f))
                Text("${tracks.size} TRACKS", color = Color.White.copy(alpha = 0.55f), fontSize = 10.sp)
            }
        }

        if (tracks.isEmpty()) {
            item(key = "playlist-empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    MusicDisc(angle = { 0f }, modifier = Modifier.size(72.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Your music library is empty", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Tap ADD MUSIC to import MP3 files", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                }
            }
        } else {
            items(tracks, key = { it.uri }) { track ->
                val index = tracks.indexOf(track)
                val current = index == currentIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (current) {
                                Brush.horizontalGradient(
                                    listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.05f))
                                )
                            } else {
                                androidx.compose.ui.graphics.SolidColor(Color.White.copy(alpha = 0.07f))
                            },
                            RoundedCornerShape(12.dp)
                        )
                        .clickable {
                            XmbSounds.select()
                            playTrack(index)
                        }
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(modifier = Modifier.width(34.dp), contentAlignment = Alignment.CenterStart) {
                        if (current) {
                            EqBars(active = isPlaying, modifier = Modifier.size(16.dp))
                        } else {
                            Text("%02d".format(index + 1), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            track.name.substringBeforeLast('.', track.name),
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Text("MP3  •  Local file", color = Color.White.copy(alpha = 0.5f), fontSize = 10.sp)
                    }
                    MusicIcon(
                        "close", Color.White.copy(alpha = 0.6f),
                        Modifier
                            .size(34.dp)
                            .clickable {
                                XmbSounds.back()
                                if (index == currentIndex) player.stop()
                                tracks.removeAt(index)
                                if (currentIndex >= tracks.size) currentIndex = (tracks.size - 1).coerceAtLeast(0)
                                saveMusicTracks(context, tracks)
                            }
                            .padding(8.dp)
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth > maxHeight * 1.2f) {
            // Landscape: the player on the left, the playlist on the right
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    HeaderRow()
                    PlayerCard()
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) { playlist() }
            }
        } else {
            // Portrait: everything scrolls together
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "header") { HeaderRow() }
                item(key = "player") { PlayerCard() }
                playlist()
            }
        }
    }
}


fun submenuItemsFor(category: String): List<String> =
    when (category) {
        "HOME" -> listOf("Welcome", "Recently Played", "Users", "Account")
        "GAMES" -> listOf("Game Library", "Favorites")
        "MEDIA" -> listOf("Music", "Video", "Camera")
        "BROWSER" -> listOf("Web Browser")
        "RECENT" -> listOf("Recently Played")
        "FAVORITES" -> listOf("Favorite Games")
        "SETTINGS" -> listOf("System Information", "Preferences", "Users", "Account", "Wi-Fi", "Bluetooth", "Controllers", "Theme", "Wallpapers", "Sounds", "Gameplay", "About")
        else -> listOf("Welcome")
    }

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VelaBrowserScreen(modifier: Modifier = Modifier) {
    val accent = Color(0xFFB7A5FF)
    val homeUrl = "https://www.google.com"
    var address by remember { mutableStateOf(homeUrl) }
    var pageTitle by remember { mutableStateOf("VELA Browser") }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true

            webViewClient = object : WebViewClient() {
                override fun onPageStarted(
                    view: WebView,
                    url: String?,
                    favicon: android.graphics.Bitmap?
                ) {
                    url?.let {
                        address = it
                        pageTitle = it
                    }
                    loading = true
                    canGoBack = view.canGoBack()
                    canGoForward = view.canGoForward()
                }

                override fun onPageFinished(view: WebView, url: String?) {
                    url?.let {
                        address = it
                        pageTitle = view.title ?: it
                    }
                    loading = false
                    canGoBack = view.canGoBack()
                    canGoForward = view.canGoForward()
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loading = newProgress < 100
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    pageTitle = title ?: "VELA Browser"
                }
            }

            loadUrl(homeUrl)
        }
    }

    fun navigateTo(input: String) {
        val value = input.trim()
        if (value.isEmpty()) return

        val url = when {
            value.startsWith("https://", true) ||
                    value.startsWith("http://", true) -> value
            value.contains(" ") -> "https://www.google.com/search?q=" +
                    android.net.Uri.encode(value)
            else -> "https://$value"
        }

        address = url
        webView.loadUrl(url)
    }

    fun goHome() {
        address = homeUrl
        webView.loadUrl(homeUrl)
    }

    BackHandler(enabled = canGoBack) {
        webView.goBack()
    }

    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0B1026), Color(0xFF101020))
                )
            )
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF8B5CF6), Color(0xFF3B82F6))
                        ),
                        RoundedCornerShape(14.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "V",
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "VELA WEB BROWSER",
                    color = accent,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    pageTitle,
                    color = Color.White.copy(alpha = 0.58f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
            }
            Text(
                if (loading) "LOADING" else "READY",
                color = if (loading) accent else Color.White.copy(alpha = 0.45f),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
        }

        OutlinedTextField(
            value = address,
            onValueChange = { address = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            label = { Text("Website or search") },
            trailingIcon = {
                Text(
                    "GO",
                    color = accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clickable { navigateTo(address) }
                        .padding(12.dp)
                )
            },
            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
                focusedLabelColor = accent,
                unfocusedLabelColor = Color.White.copy(alpha = 0.55f),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = accent
            )
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VelaBrowserNavButton(
                label = "←",
                enabled = canGoBack,
                onClick = { webView.goBack() }
            )
            VelaBrowserNavButton(
                label = "→",
                enabled = canGoForward,
                onClick = { webView.goForward() }
            )
            VelaBrowserNavButton(
                label = "↻",
                enabled = true,
                onClick = { webView.reload() }
            )
            Spacer(Modifier.weight(1f))
            OutlinedButton(
                onClick = { goHome() },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
            ) {
                Text(
                    "HOME",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (loading) {
            androidx.compose.material3.LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = accent
            )
        } else {
            Spacer(Modifier.height(3.dp))
        }

        androidx.compose.material3.Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(20.dp),
            color = Color.White,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                Color.White.copy(alpha = 0.12f)
            )
        ) {
            AndroidView(
                factory = { webView },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp))
            )
        }
    }
}

@Composable
private fun VelaBrowserNavButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
    ) {
        Text(label, fontSize = 18.sp)
    }
}
