package com.example.velaportable

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val welcomeShadow = TextStyle(
    shadow = Shadow(
        color = Color.Black.copy(alpha = 0.40f),
        offset = Offset(1.5f, 2.5f),
        blurRadius = 8f,
    )
)

// ---------------------------------------------------------------------------
// Small readers for the bottom bar (battery %, Wi-Fi signal)
// ---------------------------------------------------------------------------

private fun welcomeBatteryPercent(context: Context): Int = try {
    val battery = context.applicationContext
        .registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = battery?.getIntExtra("level", -1) ?: -1
    val scale = battery?.getIntExtra("scale", -1) ?: -1
    if ((level >= 0) && (scale > 0)) level * 100 / scale else -1
} catch (_: Exception) {
    -1
}

/** 0..4 when connected to Wi-Fi, -1 otherwise. */
@Suppress("DEPRECATION")
private fun welcomeWifiLevel(context: Context): Int = try {
    val app = context.applicationContext
    val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        WifiManager.calculateSignalLevel(wm.connectionInfo.rssi, 5).coerceIn(0, 4)
    } else {
        -1
    }
} catch (_: Exception) {
    -1
}

// ---------------------------------------------------------------------------
// The lock-and-key emblem
// ---------------------------------------------------------------------------

/**
 * A ring with a padlock and a key, like the Vita lock screen.
 * [unlock] goes 0 -> 1: the key slides into the lock, the shackle lifts and the ring opens up.
 */
@Composable
private fun WelcomeEmblem(unlock: () -> Float, pulse: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val s = size.minDimension
        val u = unlock()
        val p = pulse()
        val white = Color.White

        fun x(v: Float) = v * s
        fun y(v: Float) = v * s

        // Soft glow behind the ring
        drawCircle(
            white.copy(alpha = (0.07f + (0.08f * p)) * (1f - u)),
            radius = s * 0.58f * (1f + 0.3f * u),
            center = center
        )

        // The ring
        drawCircle(
            white.copy(alpha = 1f - 0.85f * u),
            radius = s * 0.46f * (1f + 0.3f * u),
            center = center,
            style = Stroke(width = s * 0.034f)
        )

        val line = Stroke(width = s * 0.05f, cap = StrokeCap.Round, join = StrokeJoin.Round)

        // Shackle (lifts when unlocking)
        val lift = s * 0.07f * u
        val shackle = Path().apply {
            moveTo(x(0.30f), y(0.46f) - lift)
            lineTo(x(0.30f), y(0.38f) - lift)
            cubicTo(
                x(0.30f), y(0.26f) - lift,
                x(0.48f), y(0.26f) - lift,
                x(0.48f), y(0.38f) - lift
            )
            lineTo(x(0.48f), y(0.46f) - lift)
        }
        drawPath(shackle, white, style = line)

        // Lock body
        drawRoundRect(
            white,
            topLeft = Offset(x(0.23f), y(0.46f)),
            size = Size(x(0.32f), y(0.28f)),
            cornerRadius = CornerRadius(s * 0.04f)
        )
        // Keyhole
        val keyhole = Color(0xFF1A1A2E).copy(alpha = 0.85f)
        drawCircle(keyhole, radius = s * 0.036f, center = Offset(x(0.39f), y(0.58f)))
        drawRoundRect(
            keyhole,
            topLeft = Offset(x(0.372f), y(0.58f)),
            size = Size(x(0.036f), y(0.09f)),
            cornerRadius = CornerRadius(s * 0.01f)
        )

        // Key (slides left into the lock)
        val slide = -s * 0.11f * u
        val keyY = y(0.575f)
        drawLine(
            white,
            Offset(x(0.56f) + slide, keyY),
            Offset(x(0.78f) + slide, keyY),
            strokeWidth = s * 0.05f,
            cap = StrokeCap.Round
        )
        // Teeth
        drawLine(white, Offset(x(0.62f) + slide, keyY), Offset(x(0.62f) + slide, keyY + s * 0.075f), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
        drawLine(white, Offset(x(0.69f) + slide, keyY), Offset(x(0.69f) + slide, keyY + s * 0.055f), strokeWidth = s * 0.045f, cap = StrokeCap.Round)
        // Bow of the key
        drawCircle(
            white,
            radius = s * 0.068f,
            center = Offset(x(0.80f) + slide, keyY),
            style = Stroke(width = s * 0.04f)
        )
    }
}

/** The round "A" (or Cross) button symbol with a white ring. */
@Composable
private fun WelcomeButtonBadge(playstation: Boolean) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .border(2.dp, Color.White, RoundedCornerShape(50)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (playstation) "✕" else "A",
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

// ---------------------------------------------------------------------------
// The screen
// ---------------------------------------------------------------------------

@Composable
fun VelaWelcomeScreen(
    onStart: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenCategory: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val unlock = remember { Animatable(0f) }
    var unlocking by remember { mutableStateOf(value = false) }

    val pulseTransition = rememberInfiniteTransition(label = "welcomePulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Reverse),
        label = "welcomePulseValue"
    )

    fun start() {
        if (unlocking) return
        unlocking = true
        XmbSounds.select()
        scope.launch {
            unlock.animateTo(1f, tween(650, easing = FastOutSlowInEasing))
            delay(120)
            onStart()
        }
    }

    // A / Cross on a controller starts it too
    LaunchedEffect(Unit) {
        ControllerNav.events.collect { key ->
            if (key == NavKey.SELECT) start()
        }
    }

    // Clock, Wi-Fi and battery
    var now by remember { mutableStateOf(Date()) }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var wifiLevel by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            batteryPercent = welcomeBatteryPercent(context)
            wifiLevel = welcomeWifiLevel(context)
            delay(15_000)
        }
    }
    val is24h = DateFormat.is24HourFormat(context)
    val timeText = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", Locale.getDefault()).format(now)
    val ampmText = if (is24h) "" else SimpleDateFormat("a", Locale.getDefault()).format(now)
    val dateText = SimpleDateFormat("dd/MM", Locale.getDefault()).format(now)

    val playstation = ControllerNav.family() == "PlayStation"
    val fade = 1f - unlock.value

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { start() }
    ) {
        val isPortrait = maxWidth < maxHeight
        val maxHeight = maxHeight

        if (isPortrait) {
            // -----------------------------------------------------------------------
            // PORTRAIT MODE: Sleek vertical card with status bar top-right
            // -----------------------------------------------------------------------
            Box(Modifier.fillMaxSize()) {
                // Top status bar in portrait mode (e.g. 25/12 1:36 AM 54%)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "$dateText  $timeText",
                        color = Color.White.copy(alpha = 0.9f * fade),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        style = welcomeShadow
                    )
                    if (ampmText.isNotEmpty()) {
                        Text(
                            " " + ampmText.uppercase(),
                            color = Color.White.copy(alpha = 0.85f * fade),
                            fontSize = 10.sp,
                            modifier = Modifier.padding(bottom = 1.dp)
                        )
                    }
                    if (wifiLevel >= 0) {
                        Spacer(Modifier.width(10.dp))
                        WifiSignalIcon(
                            level = wifiLevel,
                            tint = Color.White.copy(alpha = 0.9f * fade),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    if (batteryPercent >= 0) {
                        Spacer(Modifier.width(10.dp))
                        VelaBatteryIcon(
                            percent = batteryPercent,
                            tint = Color.White.copy(alpha = fade),
                            modifier = Modifier.size(width = 22.dp, height = 12.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "$batteryPercent%",
                            color = Color.White.copy(alpha = 0.9f * fade),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Centered translucent card
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Spacer(Modifier.height(16.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(28.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(28.dp))
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "VELA",
                                color = Color.White.copy(alpha = fade),
                                fontSize = 44.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 12.sp,
                                style = welcomeShadow
                            )
                            Text(
                                "PORTABLE",
                                color = Color.White.copy(alpha = 0.75f * fade),
                                fontSize = 13.sp,
                                letterSpacing = 8.sp,
                                style = welcomeShadow
                            )

                            Spacer(Modifier.height(24.dp))

                            WelcomeEmblem(
                                unlock = { unlock.value },
                                pulse = { pulse },
                                modifier = Modifier.size(130.dp)
                            )

                            Spacer(Modifier.height(24.dp))

                            Text(
                                "WELCOME TO VELA",
                                color = Color.White.copy(alpha = fade),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
                                textAlign = TextAlign.Center,
                                style = welcomeShadow
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Your portable gaming and entertainment library.",
                                color = Color.White.copy(alpha = 0.8f * fade),
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center,
                                style = welcomeShadow
                            )

                            Spacer(Modifier.height(28.dp))

                            Button(
                                onClick = { start() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF7650E8)
                                ),
                                shape = RoundedCornerShape(50.dp),
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        "OPEN GAMES",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 1.sp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("›", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Spacer(Modifier.height(24.dp))

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val links = listOf("GAMES", "MEDIA", "BROWSER")
                                links.forEachIndexed { index, category ->
                                    Text(
                                        category,
                                        color = Color.White.copy(alpha = 0.7f * fade),
                                        fontSize = 12.sp,
                                        letterSpacing = 2.sp,
                                        modifier = Modifier
                                            .clickable {
                                                XmbSounds.select()
                                                onOpenCategory(category)
                                            }
                                            .padding(horizontal = 4.dp, vertical = 6.dp)
                                    )
                                    if (index < links.lastIndex) {
                                        Text("•", color = Color.White.copy(alpha = 0.4f * fade), fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WelcomeButtonBadge(playstation)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Tap or Press Start",
                            color = Color.White.copy(alpha = (0.7f + 0.3f * pulse) * fade),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Light,
                            style = welcomeShadow
                        )
                    }
                }
            }
        } else {
            // -----------------------------------------------------------------------
            // LANDSCAPE MODE: Fullscreen PSP / PS Vita lock screen
            // -----------------------------------------------------------------------
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Logo
                Spacer(Modifier.height(if (maxHeight < 400.dp) 16.dp else 40.dp))
                Text(
                    "VELA",
                    color = Color.White.copy(alpha = fade),
                    fontSize = if (maxHeight < 400.dp) 42.sp else 54.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 16.sp,
                    style = welcomeShadow
                )
                Text(
                    "PORTABLE",
                    color = Color.White.copy(alpha = 0.75f * fade),
                    fontSize = 14.sp,
                    letterSpacing = 11.sp,
                    style = welcomeShadow
                )

                Spacer(Modifier.weight(1f, fill = false))
                Spacer(Modifier.height(16.dp))

                // Lock and key emblem
                WelcomeEmblem(
                    unlock = { unlock.value },
                    pulse = { pulse },
                    modifier = Modifier.size(if (maxHeight < 400.dp) 110.dp else 140.dp)
                )

                Spacer(Modifier.height(18.dp))

                Text(
                    "WELCOME TO VELA",
                    color = Color.White.copy(alpha = fade),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    textAlign = TextAlign.Center,
                    style = welcomeShadow
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Your portable gaming and entertainment library.",
                    color = Color.White.copy(alpha = 0.8f * fade),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 28.dp),
                    style = welcomeShadow
                )

                Spacer(Modifier.weight(1.2f, fill = false))
                Spacer(Modifier.height(16.dp))

                // Quick links: GAMES . MEDIA . BROWSER
                Row(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val links = listOf("GAMES", "MEDIA", "BROWSER")
                    links.forEachIndexed { index, category ->
                        Text(
                            category,
                            color = Color.White.copy(alpha = 0.65f * fade),
                            fontSize = 12.sp,
                            letterSpacing = 2.sp,
                            modifier = Modifier
                                .clickable {
                                    XmbSounds.select()
                                    onOpenCategory(category)
                                }
                                .padding(horizontal = 4.dp, vertical = 6.dp)
                        )
                        if (index < links.lastIndex) {
                            Text("•", color = Color.White.copy(alpha = 0.4f * fade), fontSize = 12.sp)
                        }
                    }
                }

                // Bottom bar: clock, Wi-Fi, battery on the left, Start on the right
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 22.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            timeText,
                            color = Color.White.copy(alpha = fade),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Light,
                            letterSpacing = 1.sp,
                            style = welcomeShadow
                        )
                        if (ampmText.isNotEmpty()) {
                            Text(
                                " " + ampmText.uppercase(),
                                color = Color.White.copy(alpha = 0.85f * fade),
                                fontSize = 10.sp,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    if (wifiLevel >= 0) {
                        WifiSignalIcon(
                            level = wifiLevel,
                            tint = Color.White.copy(alpha = 0.9f * fade),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    if (batteryPercent >= 0) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                batteryPercent.toString(),
                                color = Color.White.copy(alpha = fade),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "%",
                                color = Color.White.copy(alpha = 0.85f * fade),
                                fontSize = 9.sp,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        VelaBatteryIcon(
                            percent = batteryPercent,
                            tint = Color.White.copy(alpha = fade),
                            modifier = Modifier.size(width = 24.dp, height = 13.dp)
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    Row(
                        modifier = Modifier.padding(start = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WelcomeButtonBadge(playstation)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Start",
                            color = Color.White.copy(alpha = (0.65f + 0.35f * pulse) * fade),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Light,
                            style = welcomeShadow
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "Landscape", showBackground = true, backgroundColor = 0xFF003366, widthDp = 800, heightDp = 450)
@Composable
fun VelaWelcomeScreenLandscapePreview() {
    VelaWelcomeScreen(onStart = {})
}

@Preview(name = "Portrait", showBackground = true, backgroundColor = 0xFF003366, widthDp = 380, heightDp = 740)
@Composable
fun VelaWelcomeScreenPortraitPreview() {
    VelaWelcomeScreen(onStart = {})
}
