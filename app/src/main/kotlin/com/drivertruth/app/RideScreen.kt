package com.drivertruth.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val MAX_KMH = 120.0
private const val START_DEG = 135f
private const val SWEEP_DEG = 270f

private fun zoneColor(kmh: Double): Color = when {
    kmh < 25 -> Fw.Amber
    kmh < 60 -> Fw.Lime
    kmh < 75 -> Fw.Amber
    else -> Fw.Red
}

private fun zoneName(kmh: Double): String = when {
    kmh < 3 -> "Standing"
    kmh < 25 -> "Slow - uses more petrol"
    kmh < 60 -> "Eco zone"
    kmh < 75 -> "Fast - petrol rising"
    else -> "Too fast - petrol heavy"
}

/** Neon speedometer: green eco band, amber and red zones, glowing needle that swings with a spring. */
@Composable
private fun Speedometer(kmh: Double) {
    val v by animateFloatAsState(kmh.coerceIn(0.0, MAX_KMH).toFloat(), spring(0.7f, 120f), label = "speed")
    val col = zoneColor(kmh)
    Box(Modifier.size(300.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = size.minDimension / 2 - 36f
            val tl = Offset(c.x - r, c.y - r)
            val sz = Size(2 * r, 2 * r)
            fun sweepFor(a: Double, b: Double) = ((b - a) / MAX_KMH * SWEEP_DEG).toFloat()
            fun startFor(a: Double) = START_DEG + (a / MAX_KMH * SWEEP_DEG).toFloat()
            val zones = listOf(0.0 to 25.0, 25.0 to 60.0, 60.0 to 75.0, 75.0 to MAX_KMH)
            zones.forEach { (a, b) ->
                drawArc(zoneColor(a).copy(alpha = 0.22f), startFor(a), sweepFor(a, b), false, tl, sz, style = Stroke(26f, cap = StrokeCap.Butt))
            }
            // lit part up to the current speed
            drawArc(col.copy(alpha = 0.28f), START_DEG, v / MAX_KMH.toFloat() * SWEEP_DEG, false, tl, sz, style = Stroke(46f, cap = StrokeCap.Round))
            drawArc(col, START_DEG, v / MAX_KMH.toFloat() * SWEEP_DEG, false, tl, sz, style = Stroke(22f, cap = StrokeCap.Round))
            for (i in 0..24) {
                val a = (START_DEG + i * SWEEP_DEG / 24f) * PI / 180.0
                val major = i % 4 == 0
                val r1 = r + 22f
                val r2 = r + if (major) 40f else 30f
                drawLine(
                    if (major) Fw.Text.copy(alpha = 0.9f) else Fw.Muted.copy(alpha = 0.5f),
                    Offset(c.x + (r1 * cos(a)).toFloat(), c.y + (r1 * sin(a)).toFloat()),
                    Offset(c.x + (r2 * cos(a)).toFloat(), c.y + (r2 * sin(a)).toFloat()),
                    if (major) 4f else 2f, StrokeCap.Round,
                )
            }
            // numbers 0..120 at the major ticks
            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.rgb(154, 166, 207); textSize = 13.dp.toPx(); isFakeBoldText = true
                textAlign = android.graphics.Paint.Align.CENTER; isAntiAlias = true
            }
            for (i in 0..6) {
                val a = (START_DEG + i * SWEEP_DEG / 6f) * PI / 180.0
                val rr = r - 30f
                drawContext.canvas.nativeCanvas.drawText(
                    "${i * 20}", c.x + (rr * cos(a)).toFloat(), c.y + (rr * sin(a)).toFloat() + paint.textSize / 3, paint,
                )
            }
            // needle
            val na = (START_DEG + v / MAX_KMH.toFloat() * SWEEP_DEG) * PI / 180.0
            val tip = Offset(c.x + ((r - 34f) * cos(na)).toFloat(), c.y + ((r - 34f) * sin(na)).toFloat())
            drawLine(col.copy(alpha = 0.35f), c, tip, 16f, StrokeCap.Round)
            drawLine(Color.White, c, tip, 5f, StrokeCap.Round)
            drawCircle(Brush.radialGradient(listOf(col, Fw.Bg), c, 26f), 26f, c)
            drawCircle(Color.White, 9f, c)
        }
        Column(Modifier.padding(top = 110.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(kmh.roundToInt().toString(), fontSize = 54.sp, fontWeight = FontWeight.Black, color = Color.White, style = glow(col, 28f))
            Text("km/h", fontSize = 14.sp, color = Fw.Muted, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
    }
}

/** Mechanical-style odometer: one lit cell per digit, tenths in amber. */
@Composable
private fun Odometer(km: Double, label: String) {
    val s = (km * 10).toLong().coerceAtLeast(0).toString().padStart(7, '0')
    Column(Modifier.fwCard(Fw.Amber), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 12.sp, color = Fw.Muted, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            s.forEachIndexed { i, ch ->
                if (i == s.length - 1) Text(".", fontSize = 30.sp, color = Fw.Amber, fontWeight = FontWeight.Black)
                val tenth = i == s.length - 1
                Box(
                    Modifier.width(28.dp).height(52.dp).clip(RoundedCornerShape(8.dp))
                        .background(Brush.verticalGradient(listOf(Color(0xFF020512), Color(0xFF14204A), Color(0xFF020512))))
                        .border(1.dp, (if (tenth) Fw.Amber else Fw.Cyan).copy(alpha = 0.6f), RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        ch.toString(), fontSize = 28.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace,
                        color = if (tenth) Fw.Amber else Fw.Lime, style = glow(if (tenth) Fw.Amber else Fw.Lime, 14f),
                    )
                }
            }
            Text(" km", fontSize = 14.sp, color = Fw.Muted, softWrap = false, modifier = Modifier.padding(bottom = 6.dp))
        }
    }
}

@Composable
private fun Stat(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Fw.Bg.copy(alpha = 0.55f))
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(18.dp)).padding(12.dp),
    ) {
        Text(label, fontSize = 11.sp, color = Fw.Muted, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Black, color = accent, style = glow(accent, 10f))
    }
}

@Composable
fun RideScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { TripMeter.load(ctx) }
    val day = TripMeter.today
    val running = LiveLocation.running
    val kmh = if (running) TripMeter.speedKmh else 0.0
    val price = vm.settings.unitPrice
    val cost = day.fuelL * price

    SectionTitle("Ride", Fw.Lime)
    if (!running) {
        Column(Modifier.fwCard(Fw.Amber), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("GPS meter is off", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text("Turn on FareWise (location) to count km and petrol.", fontSize = 14.sp, color = Fw.Muted)
            OutlinedButton(
                onClick = {
                    if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                        vm.switchActive(true); LocationService.start(ctx)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) "Start meter" else "Switch on 'FareWise active' in the Check tab first") }
        }
        Spacer(Modifier.height(12.dp))
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Speedometer(kmh) }
    Text(
        zoneName(kmh), color = zoneColor(kmh), fontWeight = FontWeight.Bold, fontSize = 16.sp,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(14.dp))
    Odometer(day.km, "TODAY'S TRIP")
    Spacer(Modifier.height(12.dp))
    Odometer(TripMeter.odoKm, "ODOMETER (counted by FareWise)")
    Spacer(Modifier.height(14.dp))

    Column(Modifier.fwCard(Fw.Lime), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Today", fontWeight = FontWeight.Black, fontSize = 20.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("DISTANCE", "%.1f km".format(day.km), Fw.Cyan, Modifier.weight(1f))
            Stat("PETROL", "%.2f L".format(day.fuelL), Fw.Amber, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("PETROL COST", "₹" + cost.roundToInt(), Fw.Red, Modifier.weight(1f))
            Stat("REAL MILEAGE", if (day.fuelL > 0) "%.0f km/L".format(day.kmPerL) else "-", Fw.Lime, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat("AVG SPEED", "%.0f km/h".format(day.avgKmh), Fw.Violet, Modifier.weight(1f))
            Stat("TOP SPEED", "%.0f km/h".format(day.maxKmh), Fw.Pink, Modifier.weight(1f))
        }
        val h = (day.moveSec / 3600).toInt(); val m = ((day.moveSec % 3600) / 60).toInt()
        Text("Moving time ${h}h ${m}m", fontSize = 14.sp, color = Fw.Muted)
    }
    Spacer(Modifier.height(14.dp))

    Column(Modifier.fwCard(Fw.Violet), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Petrol by speed", fontWeight = FontWeight.Black, fontSize = 20.sp)
        val names = listOf("Under 20", "20-40", "40-60", "60-80", "80+")
        val cols = listOf(Fw.Amber, Fw.Lime, Fw.Lime, Fw.Amber, Fw.Red)
        val maxL = (day.bandL.maxOrNull() ?: 0.0).coerceAtLeast(0.0001)
        for (i in 0 until TripDay.BANDS) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${names[i]} km/h", fontSize = 13.sp, modifier = Modifier.width(92.dp))
                Box(Modifier.weight(1f).height(14.dp).clip(RoundedCornerShape(7.dp)).background(Fw.Bg.copy(alpha = 0.6f))) {
                    Box(
                        Modifier.fillMaxWidth((day.bandL[i] / maxL).toFloat().coerceIn(0f, 1f)).height(14.dp)
                            .clip(RoundedCornerShape(7.dp)).background(Brush.horizontalGradient(listOf(cols[i].copy(alpha = 0.5f), cols[i]))),
                    )
                }
                Text("  %.0f km · %.2f L".format(day.bandKm[i], day.bandL[i]), fontSize = 12.sp, color = Fw.Muted)
            }
        }
        Text(
            "Estimate: your mileage setting times a speed curve (best near 40-55 km/h, worse in slow traffic and above 60). " +
                "Standing still with the engine on is not counted. Fill the tank and compare to correct it.",
            fontSize = 12.sp, color = Fw.Muted,
        )
    }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(onClick = { TripMeter.resetToday(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Reset today's trip") }
}
