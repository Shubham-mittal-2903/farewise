package com.drivertruth.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** FareWise look: near-black space, neon lime for money, cyan and violet for light, glass cards with depth. */
object Fw {
    val Bg = Color(0xFF050814)
    val Surface = Color(0xFF0E1530)
    val SurfaceHi = Color(0xFF18224A)
    val Outline = Color(0xFF2C3A78)
    val Lime = Color(0xFF3DF08A)
    val Cyan = Color(0xFF38D5FF)
    val Violet = Color(0xFF9B6BFF)
    val Pink = Color(0xFFFF4FD8)
    val Amber = Color(0xFFFFB84D)
    val Red = Color(0xFFFF5C6C)
    val Text = Color(0xFFF2F5FF)
    val Muted = Color(0xFF9AA6CF)
}

val FwColors = darkColorScheme(
    primary = Fw.Lime,
    onPrimary = Color(0xFF04210F),
    secondary = Fw.Cyan,
    onSecondary = Color(0xFF00232B),
    tertiary = Fw.Violet,
    background = Fw.Bg,
    onBackground = Fw.Text,
    surface = Fw.Surface,
    onSurface = Fw.Text,
    surfaceVariant = Fw.Surface,
    onSurfaceVariant = Fw.Muted,
    outline = Fw.Outline,
    error = Fw.Red,
)

val FwShapes = Shapes(
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
)

fun glow(color: Color, radius: Float = 18f) = TextStyle(shadow = Shadow(color.copy(alpha = 0.85f), Offset.Zero, radius))

// ------------------------------------------------------------------ background

/** Space backdrop: drifting neon light blobs and a perspective grid floor that scrolls towards the viewer. */
@Composable
fun FuturisticBackground(content: @Composable () -> Unit) {
    val t = rememberInfiniteTransition(label = "bg")
    val phase by t.animateFloat(0f, 1f, infiniteRepeatable(tween(14000, easing = LinearEasing), RepeatMode.Restart), label = "p")
    val grid by t.animateFloat(0f, 1f, infiniteRepeatable(tween(3500, easing = LinearEasing), RepeatMode.Restart), label = "g")
    Box(Modifier.fillMaxSize().background(Fw.Bg)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val a = phase * 2 * PI.toFloat()
            fun blob(cx: Float, cy: Float, r: Float, c: Color) =
                drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.34f), Color.Transparent), Offset(cx, cy), r), r, Offset(cx, cy))
            blob(w * (0.2f + 0.12f * sin(a)), h * (0.12f + 0.05f * cos(a)), w * 0.8f, Fw.Violet)
            blob(w * (0.85f + 0.1f * cos(a)), h * (0.4f + 0.08f * sin(a)), w * 0.7f, Fw.Cyan)
            blob(w * (0.3f + 0.1f * cos(a + 2f)), h * (0.85f + 0.04f * sin(a)), w * 0.8f, Fw.Pink)
            // perspective floor
            val horizon = h * 0.72f
            val vx = w / 2
            for (i in 0..14) {
                val u = (i + grid) / 15f
                val y = horizon + (h - horizon) * u * u
                drawLine(Fw.Cyan.copy(alpha = 0.10f * u + 0.02f), Offset(0f, y), Offset(w, y), 1.5f)
            }
            for (i in -10..10) {
                drawLine(Fw.Cyan.copy(alpha = 0.10f), Offset(vx, horizon), Offset(vx + i * w * 0.18f, h), 1.2f)
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Fw.Text) { content() }
    }
}

// ------------------------------------------------------------------ 3D helpers

/** Cards lean towards the finger while pressed, with perspective. Watches touches without consuming them, so scrolling still works. */
fun Modifier.tilt(max: Float = 8f): Modifier = composed {
    var rx by remember { mutableFloatStateOf(0f) }
    var ry by remember { mutableFloatStateOf(0f) }
    val arx by animateFloatAsState(rx, spring(0.55f, 220f), label = "rx")
    val ary by animateFloatAsState(ry, spring(0.55f, 220f), label = "ry")
    val density = LocalDensity.current.density
    this
        .graphicsLayer { rotationX = arx; rotationY = ary; cameraDistance = 16f * density }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val p = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()
                    if (p != null && p.pressed && size.width > 0) {
                        ry = ((p.position.x / size.width) - 0.5f) * 2 * max
                        rx = -((p.position.y / size.height) - 0.5f) * 2 * max
                    } else { rx = 0f; ry = 0f }
                }
            }
        }
}

/** Phone lean as x/y in about -1..1, smoothed. Used to turn the header orb like a hologram. */
@Composable
fun rememberDeviceTilt(): State<Offset> {
    val ctx = LocalContext.current
    val state = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var sx = 0f; var sy = 0f
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                sx += (-e.values[0] / 9.8f - sx) * 0.12f
                sy += ((e.values[1] / 9.8f - 0.6f) - sy) * 0.12f
                state.value = Offset(sx.coerceIn(-1f, 1f), sy.coerceIn(-1f, 1f))
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) {}
        }
        if (sensor != null) sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm?.unregisterListener(l) }
    }
    return state
}

/** Spinning 3D rings around a glowing core. Colour and speed show whether the reader is live. */
@Composable
fun Orb(live: Boolean, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "orb")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(if (live) 6000 else 14000, easing = LinearEasing)), label = "s")
    val pulse by t.animateFloat(0.85f, 1.15f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "u")
    val main = if (live) Fw.Lime else Fw.Amber
    Canvas(modifier) {
        val c = center
        val r = size.minDimension / 2
        drawCircle(Brush.radialGradient(listOf(main.copy(alpha = 0.55f), Color.Transparent), c, r), r, c)
        drawCircle(Brush.radialGradient(listOf(Color.White, main, main.copy(alpha = 0.2f)), c, r * 0.32f * pulse), r * 0.32f * pulse, c)
        val cols = listOf(Fw.Cyan, Fw.Violet, Fw.Pink)
        for (i in 0..2) {
            rotate(spin * (if (i == 1) -1 else 1) + i * 60f, c) {
                scale(1f, 0.32f + 0.1f * i, c) {
                    drawCircle(cols[i], r * (0.95f - 0.12f * i), c, style = Stroke(width = 4f))
                }
            }
        }
    }
}

// ------------------------------------------------------------------ components

/** Glass card: translucent gradient, neon edge, soft coloured shadow for depth, leans to the touch. */
fun Modifier.fwCard(accent: Color = Fw.Cyan): Modifier = this
    .fillMaxWidth()
    .tilt(5f)
    .shadow(18.dp, RoundedCornerShape(24.dp), ambientColor = accent, spotColor = accent)
    .clip(RoundedCornerShape(24.dp))
    .background(Brush.linearGradient(listOf(Fw.SurfaceHi, Fw.Surface)))
    .border(1.2.dp, Brush.linearGradient(listOf(accent.copy(alpha = 0.9f), Fw.Violet.copy(alpha = 0.25f), accent.copy(alpha = 0.6f))), RoundedCornerShape(24.dp))
    .padding(16.dp)

/** Top banner with the holographic orb. Turns with the phone's lean. */
@Composable
fun HeroHeader(title: String, subtitle: String, live: Boolean) {
    val tilt by rememberDeviceTilt()
    val ty by animateFloatAsState(tilt.x * 14f, spring(), label = "ty")
    val tx by animateFloatAsState(tilt.y * 14f, spring(), label = "tx")
    val density = LocalDensity.current.density
    val accent = if (live) Fw.Lime else Fw.Amber
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer { rotationY = ty; rotationX = -tx; cameraDistance = 14f * density }
            .shadow(26.dp, RoundedCornerShape(28.dp), ambientColor = accent, spotColor = accent)
            .clip(RoundedCornerShape(28.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF1A1F6B), Color(0xFF0B3C5C), Color(0xFF0F5D45))))
            .border(1.5.dp, Brush.linearGradient(listOf(Fw.Cyan, Fw.Violet, accent)), RoundedCornerShape(28.dp))
            .padding(start = 20.dp, top = 16.dp, bottom = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("FAREWISE", fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp, color = Color.White, style = glow(Fw.Cyan, 24f))
            Pill(if (live) "LIVE" else "STANDBY", accent)
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            Text(subtitle, fontSize = 12.sp, color = Color(0xFFBFD6F0))
        }
        Orb(live, Modifier.size(118.dp).graphicsLayer { rotationY = -ty * 1.5f; rotationX = tx * 1.5f; cameraDistance = 10f * density })
    }
}

@Composable
fun Pill(text: String, color: Color) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.16f)).border(1.dp, color, RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).shadow(8.dp, RoundedCornerShape(50), ambientColor = color, spotColor = color).background(color, RoundedCornerShape(50)))
        Spacer(Modifier.width(7.dp))
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    }
}

/** Section title with a glowing neon bar. */
@Composable
fun SectionTitle(text: String, accent: Color = Fw.Lime) {
    Row(Modifier.padding(top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(5.dp).height(26.dp).shadow(10.dp, RoundedCornerShape(3.dp), ambientColor = accent, spotColor = accent).background(accent, RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 24.sp, fontWeight = FontWeight.Black, color = Fw.Text, style = glow(accent, 16f))
    }
}

/** Floating glass navigation pill. */
@Composable
fun FwNavBar(icons: List<String>, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
            .shadow(20.dp, RoundedCornerShape(32.dp), ambientColor = Fw.Cyan, spotColor = Fw.Violet)
            .clip(RoundedCornerShape(32.dp))
            .background(Brush.horizontalGradient(listOf(Fw.SurfaceHi.copy(alpha = 0.95f), Fw.Surface.copy(alpha = 0.95f))))
            .border(1.dp, Brush.horizontalGradient(listOf(Fw.Cyan.copy(alpha = 0.7f), Fw.Violet.copy(alpha = 0.7f))), RoundedCornerShape(32.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            val lift by animateFloatAsState(if (on) -6f else 0f, spring(0.5f, 300f), label = "lift")
            Column(
                Modifier.weight(1f).graphicsLayer { translationY = lift }
                    .clip(RoundedCornerShape(24.dp))
                    .then(if (on) Modifier.background(Brush.verticalGradient(listOf(Fw.Lime.copy(alpha = 0.28f), Fw.Lime.copy(alpha = 0.06f)))) else Modifier)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                NavIcon(i, if (on) Fw.Lime else Fw.Muted, Modifier.size(if (on) 30.dp else 26.dp))
                Text(label, fontSize = 12.sp, fontWeight = if (on) FontWeight.Black else FontWeight.Medium, color = if (on) Fw.Lime else Fw.Muted, maxLines = 1)
            }
        }
    }
}

@Composable
fun fwFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Fw.Cyan,
    unfocusedBorderColor = Fw.Outline,
    focusedLabelColor = Fw.Cyan,
    unfocusedLabelColor = Fw.Muted,
    cursorColor = Fw.Lime,
    focusedContainerColor = Fw.Surface.copy(alpha = 0.7f),
    unfocusedContainerColor = Fw.Surface.copy(alpha = 0.5f),
)


/** Cockpit gauge: 270-degree glowing arc that fills with progress, tick marks, and a bright tip. */
@Composable
fun TargetDial(progress: Float, big: String, small: String, modifier: Modifier = Modifier) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(1400), label = "dial")
    val t = rememberInfiniteTransition(label = "dial-t")
    val pulse by t.animateFloat(0.4f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "gp")
    Box(modifier.size(270.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = size.minDimension / 2 - 34f
            val tl = Offset(c.x - r, c.y - r)
            val sz = Size(2 * r, 2 * r)
            for (i in 0..59) {
                val a = (135.0 + i * 270.0 / 59.0) * PI / 180.0
                val major = i % 5 == 0
                val r1 = r + 20f; val r2 = r + if (major) 36f else 28f
                val lit = i / 59f <= p
                drawLine(
                    if (lit) Fw.Lime else Fw.Muted.copy(alpha = 0.35f),
                    Offset(c.x + (r1 * cos(a)).toFloat(), c.y + (r1 * sin(a)).toFloat()),
                    Offset(c.x + (r2 * cos(a)).toFloat(), c.y + (r2 * sin(a)).toFloat()),
                    if (major) 4f else 2f, StrokeCap.Round,
                )
            }
            drawArc(Fw.Outline.copy(alpha = 0.55f), 135f, 270f, false, tl, sz, style = Stroke(24f, cap = StrokeCap.Round))
            if (p > 0.01f) rotate(135f, c) {
                drawArc(
                    Brush.sweepGradient(0f to Fw.Cyan.copy(alpha = 0.35f * pulse), 0.75f to Fw.Lime.copy(alpha = 0.35f * pulse), 1f to Fw.Lime.copy(alpha = 0.35f * pulse), center = c),
                    0f, 270f * p, false, tl, sz, style = Stroke(46f, cap = StrokeCap.Round),
                )
                drawArc(
                    Brush.sweepGradient(0f to Fw.Cyan, 0.75f to Fw.Lime, 1f to Fw.Lime, center = c),
                    0f, 270f * p, false, tl, sz, style = Stroke(24f, cap = StrokeCap.Round),
                )
            }
            val ta = (135.0 + 270.0 * p) * PI / 180.0
            val tip = Offset(c.x + (r * cos(ta)).toFloat(), c.y + (r * sin(ta)).toFloat())
            drawCircle(Brush.radialGradient(listOf(Fw.Lime.copy(alpha = 0.8f), Color.Transparent), tip, 40f * (0.8f + pulse * 0.4f)), 40f * (0.8f + pulse * 0.4f), tip)
            drawCircle(Color.White, 9f, tip)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(big, fontSize = 38.sp, fontWeight = FontWeight.Black, color = Color.White, style = glow(Fw.Lime, 26f))
            Text(small, fontSize = 16.sp, color = Fw.Muted, fontWeight = FontWeight.Medium)
        }
    }
}

/** Big round radar button: sweeps and pulses when live, slow cyan scan when idle. */
@Composable
fun EngageButton(on: Boolean, label: String, sub: String, onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "eng")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(if (on) 2600 else 8000, easing = LinearEasing)), label = "sp")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "pl")
    val main = if (on) Fw.Lime else Fw.Cyan
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(220.dp).tilt(10f)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val c = center
                val r = size.minDimension / 2
                drawCircle(Brush.radialGradient(listOf(main.copy(alpha = 0.35f), Color.Transparent), c, r), r, c)
                if (on) for (k in 0..1) {
                    val u = (pulse + k * 0.5f) % 1f
                    drawCircle(main.copy(alpha = (1f - u) * 0.55f), r * (0.62f + 0.38f * u), c, style = Stroke(3f))
                }
                rotate(spin, c) {
                    drawCircle(Brush.sweepGradient(listOf(Color.Transparent, Color.Transparent, main.copy(alpha = 0.55f)), c), r * 0.93f, c)
                }
                drawCircle(main.copy(alpha = 0.7f), r * 0.93f, c, style = Stroke(2f))
                drawCircle(main.copy(alpha = 0.3f), r * 0.78f, c, style = Stroke(1.5f))
                drawCircle(Brush.radialGradient(listOf(Fw.SurfaceHi, Fw.Bg), c, r * 0.64f), r * 0.64f, c)
                drawCircle(main, r * 0.64f, c, style = Stroke(5f))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 40.dp)) {
                Text(label, fontSize = 22.sp, fontWeight = FontWeight.Black, color = main, style = glow(main, 22f), letterSpacing = 2.sp, maxLines = 2)
                Text(sub, fontSize = 12.sp, color = Fw.Muted, maxLines = 2)
            }
        }
    }
}


/** Line icons drawn in code, so they match the neon look: bolt, chart, gauge, bike, gear. */
@Composable
fun NavIcon(index: Int, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width; val h = size.height
        val st = Stroke(width = w * 0.09f, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        fun pt(x: Float, y: Float) = Offset(w * x, h * y)
        when (index) {
            0 -> { // bolt
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.58f, h * 0.06f); lineTo(w * 0.22f, h * 0.56f); lineTo(w * 0.48f, h * 0.56f)
                    lineTo(w * 0.40f, h * 0.94f); lineTo(w * 0.78f, h * 0.40f); lineTo(w * 0.52f, h * 0.40f); close()
                }
                drawPath(path, color.copy(alpha = 0.25f)); drawPath(path, color, style = st)
            }
            1 -> { // rising chart
                drawLine(color, pt(0.1f, 0.9f), pt(0.9f, 0.9f), st.width, StrokeCap.Round)
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.12f, h * 0.7f); lineTo(w * 0.38f, h * 0.45f); lineTo(w * 0.58f, h * 0.6f); lineTo(w * 0.88f, h * 0.18f)
                }
                drawPath(path, color, style = st)
                drawCircle(color, w * 0.07f, pt(0.88f, 0.18f))
            }
            2 -> { // gauge
                drawArc(color, 150f, 240f, false, Offset(w * 0.08f, h * 0.1f), Size(w * 0.84f, h * 0.84f), style = st)
                drawLine(color, pt(0.5f, 0.52f), pt(0.72f, 0.3f), st.width, StrokeCap.Round)
                drawCircle(color, w * 0.07f, pt(0.5f, 0.52f))
            }
            3 -> { // bike
                drawCircle(color, w * 0.17f, pt(0.2f, 0.7f), style = st)
                drawCircle(color, w * 0.17f, pt(0.8f, 0.7f), style = st)
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.2f, h * 0.7f); lineTo(w * 0.42f, h * 0.38f); lineTo(w * 0.66f, h * 0.38f); lineTo(w * 0.8f, h * 0.7f)
                    moveTo(w * 0.42f, h * 0.38f); lineTo(w * 0.5f, h * 0.7f); lineTo(w * 0.8f, h * 0.7f)
                    moveTo(w * 0.66f, h * 0.38f); lineTo(w * 0.78f, h * 0.22f); lineTo(w * 0.9f, h * 0.22f)
                }
                drawPath(path, color, style = st)
            }
            else -> { // gear
                val c = center
                drawCircle(color, w * 0.18f, c, style = st)
                for (i in 0 until 8) {
                    val a = i * PI / 4
                    drawLine(
                        color,
                        Offset(c.x + (w * 0.30f * cos(a)).toFloat(), c.y + (w * 0.30f * sin(a)).toFloat()),
                        Offset(c.x + (w * 0.44f * cos(a)).toFloat(), c.y + (w * 0.44f * sin(a)).toFloat()),
                        st.width * 1.3f, StrokeCap.Round,
                    )
                }
                drawCircle(color, w * 0.32f, c, style = Stroke(st.width * 0.7f))
            }
        }
    }
}
