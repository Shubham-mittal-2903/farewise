package com.drivertruth.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.drivertruth.engine.DemandAdvice
import com.drivertruth.engine.DemandMap
import com.drivertruth.engine.Sector
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

private fun hourLabel(h: Int): String = when {
    h == 0 -> "12 AM"
    h < 12 -> "$h AM"
    h == 12 -> "12 PM"
    else -> "${h - 12} PM"
}

private fun shortHour(h: Int): String = if (h < 12) "${h}a" else if (h == 12) "12p" else "${h - 12}p"

/** Hours in a row become one range: [9,10,11,12,18,19] -> "9 AM to 1 PM, 6 PM to 8 PM". */
internal fun hourRanges(hours: List<Int>): String {
    val out = mutableListOf<String>()
    var i = 0
    while (i < hours.size) {
        var j = i
        while (j + 1 < hours.size && hours[j + 1] == hours[j] + 1) j++
        out += if (i == j) hourLabel(hours[i]) else hourLabel(hours[i]) + " to " + hourLabel(hours[j] + 1)
        i = j + 1
    }
    return out.joinToString(", ")
}

/**
 * When and where demand was high, from the ride app's Demand Planner (typed in by hand, see [DemandMap]).
 * Shows the hours of the chosen weekday as bars and, for today, what to do from where the driver is standing.
 */
@Composable
fun DemandCard() {
    val ctx = LocalContext.current
    val map = DemandMap.BUNDLED
    val now = LocalDateTime.now()
    val today = now.dayOfWeek
    var day by remember { mutableStateOf(today) }
    var here by remember { mutableStateOf<Sector?>(null) }
    var located by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            val granted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                val fix = runCatching { Loc.current(ctx) }.getOrNull()
                located = fix != null
                here = fix?.let { map.sectorOf(it.latitude, it.longitude) }
            }
            delay(30_000)
        }
    }

    Column(Modifier.fwCard(Fw.Cyan), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Where to be, and when", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("From the Demand Planner in the Rapido app. Tall bar = more of the nearby areas were busy at that hour.", fontSize = 12.sp, color = Fw.Muted)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (d in DayOfWeek.entries) {
                val has = map.hasDay(d)
                val sel = d == day
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (sel) Fw.Cyan.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.06f))
                        .clickable { day = d }.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        d.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).take(3), fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                        color = if (has) Color.Unspecified else Fw.Muted,
                    )
                }
            }
        }

        if (!map.hasDay(day)) {
            Text(
                "No reading for ${day.getDisplayName(TextStyle.FULL, Locale.ENGLISH)} yet. Rapido's planner only shows today's weekday, so open it on that day and the numbers can be added.",
                fontSize = 14.sp, color = Fw.Amber,
            )
        } else {
            val hours = (6..22).toList()
            Row(Modifier.fillMaxWidth().height(86.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                for (h in hours) {
                    val lv = map.level(day, h) ?: 0
                    val current = day == today && h == now.hour
                    Box(
                        Modifier.weight(1f).height((8 + lv * 9).dp).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(
                                when {
                                    current -> Fw.Lime
                                    lv >= 6 -> Fw.Amber
                                    lv >= 3 -> Fw.Cyan.copy(alpha = 0.7f)
                                    else -> Fw.Muted.copy(alpha = 0.45f)
                                },
                            ),
                    )
                }
            }
            Row(Modifier.fillMaxWidth()) {
                for (h in hours) {
                    Text(if (h % 4 == 2) shortHour(h) else "", fontSize = 9.sp, color = Fw.Muted, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1, softWrap = false)
                }
            }
            val peak = hours.maxOf { map.level(day, it) ?: 0 }
            val busy = hours.filter { (map.level(day, it) ?: 0) == peak }
            Text("Busiest: " + hourRanges(busy), fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Fw.Amber)

            if (day == today) {
                val hour = now.hour
                val tip = when {
                    map.hot(day, hour) == null -> "No reading for ${hourLabel(hour)}. The planner covers 6 AM to 10 PM."
                    !located -> "Turn location on to get a where-to-go tip."
                    else -> when (val a = map.advice(day, hour, here)) {
                        DemandAdvice.NoData -> "No reading for this hour."
                        DemandAdvice.OutOfArea -> "You are outside the area these readings cover (Uttam Nagar and the neighbourhood around it)."
                        is DemandAdvice.Stay -> "Right now (${hourLabel(hour)}): you are in a busy area (${a.sector.label}). Stay around here."
                        is DemandAdvice.Move -> "Right now (${hourLabel(hour)}): your area is quiet. Busy nearby: " +
                            a.to.take(3).joinToString(", ") { it.label } + "."
                        DemandAdvice.Quiet -> "Right now (${hourLabel(hour)}): no busy area around you."
                    }
                }
                Text(tip, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
        }
        Text(
            "Rapido's last 4 Wednesdays, read on 9 Dec 2026 for the Uttam Nagar area. The map is hexagons about 2 km wide, split here into 8 compass directions by eye. Treat it as a hint, not a promise.",
            fontSize = 11.sp, color = Fw.Muted,
        )
    }
}

/**
 * Lets the driver type in what the app cannot see: money and rides done outside the logged ones.
 * Feeds the same target as logged rides.
 */
@Composable
fun ManualEntryCard(vm: AppViewModel) {
    var amount by remember { mutableStateOf("") }
    val st = vm.targetState()
    val typed = vm.typedEarned()
    val start = vm.shiftStart ?: 0L
    val auto = vm.rides.count { it.ts >= start }
    val total = auto + vm.manualRides

    Column(Modifier.fwCard(Fw.Lime), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Add what you did yourself", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text("Rides done: $total   (app logged $auto + you added ${vm.manualRides})", fontSize = 15.sp)
        if (st != null) {
            val perHour = if (st.hoursWorked > 0.05) (total / st.hoursWorked) else 0.0
            Text(
                "Earned ₹${st.earned.roundToInt()} so far, of which ₹${typed.roundToInt()} typed by you" +
                    (if (total > 0 && st.earned > 0) ". About ₹${(st.earned / total).roundToInt()} per ride" else "") +
                    (if (perHour > 0) ", ${"%.1f".format(perHour)} rides per hour" else "") + ".",
                fontSize = 13.sp, color = Fw.Muted,
            )
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Rides", fontSize = 15.sp, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { vm.addManualRides(-1) }, enabled = vm.manualRides > 0) { Text("−1") }
            Button(onClick = { vm.addManualRides(1) }) { Text("+1 ride") }
        }

        OutlinedTextField(
            value = amount, onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' }.take(7) },
            label = { Text("Money earned (₹)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), colors = fwFieldColors(),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val v = amount.toDoubleOrNull() ?: 0.0
            Button(onClick = { vm.addEarned(v); amount = "" }, enabled = v > 0, modifier = Modifier.weight(1f)) { Text("Add ₹") }
            OutlinedButton(onClick = { vm.addEarned(-v); amount = "" }, enabled = v > 0 && typed > 0, modifier = Modifier.weight(1f)) { Text("Take off ₹") }
        }
        Text("Quick add: one ride with its money", fontSize = 13.sp, color = Fw.Muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (q in listOf(50, 100, 200)) {
                OutlinedButton(onClick = { vm.addEarned(q.toDouble()); vm.addManualRides(1) }, modifier = Modifier.weight(1f)) { Text("₹$q", fontSize = 14.sp, maxLines = 1) }
            }
        }
        Text("Money you type is counted as it is: fuel is not taken off.", fontSize = 11.sp, color = Fw.Muted)
    }
}
