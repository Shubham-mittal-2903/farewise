package com.drivertruth.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import java.util.Locale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import android.os.Build
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivertruth.engine.Fatigue
import com.drivertruth.engine.RideClass
import com.drivertruth.engine.TargetLights
import androidx.compose.material3.AlertDialog
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val Green = Color(0xFF14B85A)
private val Amber = Color(0xFFFFB84D)
private val Red = Color(0xFFFF5C6C)
private val Grey = Color(0xFF6B7490)

private fun classColor(c: RideClass) = when (c) {
    RideClass.EXCELLENT, RideClass.GOOD -> Green
    RideClass.ACCEPTABLE, RideClass.LOW -> Amber
    RideClass.POOR, RideClass.LOSS -> Red
    RideClass.CHECK_VALUES -> Grey
}

private fun String.num(): Double? = trim().replace(',', '.').toDoubleOrNull()
private fun inr(x: Double) = (if (x < 0) "-" else "") + "₹" + kotlin.math.abs(x).roundToInt()
private fun Double.finiteRound(): String = if (isFinite()) roundToInt().toString() else "∞"
private fun Double.fmt(): String = if (this == this.toLong().toDouble()) this.toLong().toString() else String.format(Locale.US, "%.2f", this).trimEnd('0').trimEnd('.')

@Composable
fun DriverTruthApp(vm: AppViewModel) {
    val dark = isSystemInDarkTheme()
    val dir = if (vm.language?.rtl == true) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides dir) {
    MaterialTheme(colorScheme = FwColors, shapes = FwShapes) {
        // First launch: nothing else is shown until a language is chosen.
        if (vm.language == null) {
            // Surface paints the theme background; without it the light window shows through behind dark-theme text.
            FuturisticBackground {
                Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
                    Spacer(Modifier.height(24.dp))
                    LanguagePicker(vm, showTitle = true)
                    Credit()
                }
            }
            return@MaterialTheme
        }
        val t = vm.strings
        var tab by rememberSaveable { mutableIntStateOf(0) }
        // FareWise asks for today's target and hours first thing, whenever no shift is running. The driver must answer or skip.
        var askAtLaunch by rememberSaveable { mutableStateOf(vm.needsShiftSetup()) }
        if (askAtLaunch) ShiftAskDialog(vm, t, onDone = { askAtLaunch = false }, onDismiss = {})
        LaunchedEffect(Unit) { while (true) { delay(30_000); vm.tick() } }
        LaunchedEffect(Unit) { while (true) { vm.refreshRides(); delay(2_000) } }
        FuturisticBackground {
        Scaffold(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            containerColor = Color.Transparent,
            bottomBar = {
                FwNavBar(listOf("⚡", "📈", "🧭", "🏍", "⚙"), listOf(t.tabCheck, t.tabToday, "Ride", t.tabVehicle, t.tabSettings), tab) { tab = it }
            },
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
                when (tab) {
                    0 -> CheckScreen(vm, t)
                    1 -> TodayScreen(vm, t)
                    2 -> RideScreen(vm)
                    3 -> VehicleScreen(vm, t)
                    else -> SettingsScreen(vm, t)
                }
            }
        }
        }
    }
    }
}

/** Credit line shown on the language screen and at the bottom of Settings. */
@Composable
private fun Credit() {
    Spacer(Modifier.height(24.dp))
    Text("by Mittal.website", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun LanguagePicker(vm: AppViewModel, showTitle: Boolean) {
    // Shown in every language at once, because a new driver cannot read the title of a language they have not picked.
    if (showTitle) {
        Text("Language / भाषा", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Choose your language · अपनी भाषा चुनें", fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
    }
    // Dropdown: one button showing the current language (or a prompt on first launch), menu lists all of them.
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Text((vm.language?.label ?: "Language / भाषा") + "  ▾", fontSize = 20.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.fillMaxWidth(0.85f)) {
            Lang.entries.forEach { l ->
                DropdownMenuItem(
                    text = { Text((if (vm.language == l) "✓  " else "") + l.label, fontSize = 20.sp) },
                    onClick = { vm.chooseLanguage(l); open = false },
                )
            }
        }
    }
}

@Composable
private fun CheckScreen(vm: AppViewModel, t: Strings) {
    var fare by rememberSaveable { mutableStateOf("") }
    var pickup by rememberSaveable { mutableStateOf("") }
    var trip by rememberSaveable { mutableStateOf("") }
    var pickupAddr by rememberSaveable { mutableStateOf("") }
    var dropAddr by rememberSaveable { mutableStateOf("") }
    var pMin by remember { mutableStateOf<Double?>(null) }   // minutes measured by Google Maps, null when typed by hand
    var tMin by remember { mutableStateOf<Double?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var routeSource by remember { mutableStateOf("") }
    var logged by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    fun runRoute() {
        busy = true
        status = t.routingMsg
        scope.launch {
            status = try {
                val r = vm.routeLegs(pickupAddr.trim(), dropAddr.trim())
                pickup = String.format(Locale.US, "%.1f", r.toPickup.km)
                trip = String.format(Locale.US, "%.1f", r.trip.km)
                pMin = r.toPickup.min
                tMin = r.trip.min
                routeSource = r.source
                logged = false
                ""
            } catch (e: NoLocationException) {
                t.noLocation
            } catch (e: PlaceNotFoundException) {
                t.placeNotFound.format(e.text)
            } catch (e: HttpError) {
                t.routeFailed.format(e.reason())
            } catch (e: Exception) {
                t.routeFailed.format(e.message ?: "error")
            }
            busy = false
        }
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) runRoute() else status = t.locNeeded
    }

    var live by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { live = vm.reading && OfferReaderService.connected(); delay(1000) } }
    HeroHeader(t.checkTitle, t.checkSubtitle, live = live)
    Spacer(Modifier.height(14.dp))
    ReadingCard(vm, t)
    Spacer(Modifier.height(12.dp))
    VoiceCard(vm, t)
    Spacer(Modifier.height(12.dp))
    ControlCard(vm)
    Spacer(Modifier.height(12.dp))
    ActivationCard(vm, t)
    Spacer(Modifier.height(12.dp))
    HealthCard(vm)
    Spacer(Modifier.height(12.dp))
    if (vm.active) {
        Text(t.mapsTitle, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        TextInput(t.pickupAddrLabel, pickupAddr) { pickupAddr = it }
        TextInput(t.dropAddrLabel, dropAddr) { dropAddr = it }
        OutlinedButton(
            onClick = {
                if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) runRoute()
                else permLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            },
            enabled = !busy && pickupAddr.isNotBlank() && dropAddr.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text(t.routeBtn, fontSize = 16.sp) }
        if (status.isNotEmpty()) Text(status, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Text(t.activeOffNote, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(12.dp))
    NumField(t.fareLabel, fare) { fare = it; logged = false }
    NumField(t.pickupLabel, pickup) { pickup = it; pMin = null; tMin = null; logged = false }
    NumField(t.tripLabel, trip) { trip = it; pMin = null; tMin = null; logged = false }
    Spacer(Modifier.height(16.dp))

    val f = fare.num(); val p = pickup.num(); val tr = trip.num()
    val a = if (f != null && p != null && tr != null) vm.analyse(f, p, tr, pMin, tMin) else null
    if (a == null) {
        Text(t.enterAll, fontSize = 16.sp)
        return
    }
    val cls = a.verdict.rideClass
    Column(
        Modifier.fillMaxWidth().tilt(7f)
            .shadow(30.dp, RoundedCornerShape(28.dp), ambientColor = classColor(cls), spotColor = classColor(cls))
            .clip(RoundedCornerShape(28.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(classColor(cls), classColor(cls).copy(alpha = 0.45f), Fw.Bg.copy(alpha = 0.9f))))
            .border(1.5.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(t.classes.getValue(cls), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Text("${t.netWord} ${inr(a.econ.net)}", color = Color.White, fontSize = 46.sp, fontWeight = FontWeight.Black, style = glow(classColor(cls), 30f))
        Text("${inr(a.econ.netPerKm)}${t.perKmUnit}   ${inr(a.econ.netPerHour)}${t.perHourUnit}", color = Color.White, fontSize = 22.sp)
        Text(t.scoreLine.format(a.verdict.score), color = Color.White, fontSize = 18.sp)
    }
    Spacer(Modifier.height(8.dp))
    if (a.timeEstimated) {
        Text(t.estimateLine.format("%.1f".format(a.econ.totalKm), (a.econ.totalHours * 60).roundToInt()), fontSize = 14.sp)
    } else {
        val o = a.offer
        Text(
            (if (routeSource.isNotBlank()) "$routeSource · " else "") +
                t.routeSummary.format("%.1f".format(o.pickupKm), o.pickupMin.roundToInt().toString(), "%.1f".format(o.tripKm), o.tripMin.roundToInt().toString()),
            fontSize = 14.sp,
        )
    }
    a.verdict.flags.forEach { Text("• " + t.flags.getValue(it), fontSize = 16.sp, fontWeight = FontWeight.Medium) }
    a.impact?.let {
        Spacer(Modifier.height(8.dp))
        val s = a.state!!
        val template = if (it.improvesTrajectory) t.targetGood else t.targetHeavy
        Text(template.format(s.requiredRate.finiteRound(), it.newRequiredRate.finiteRound()), fontSize = 16.sp)
    }
    Spacer(Modifier.height(8.dp))
    Text(
        if (a.ownMedians) t.ownNote else t.defaultNote.format(vm.rides.size, AppViewModel.MIN_HISTORY),
        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(12.dp))
    Button(
        onClick = { vm.logRide(a.offer); logged = true },
        enabled = !logged,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        colors = ButtonDefaults.buttonColors(),
    ) { Text(if (logged) t.loggedBtn else t.logBtn, fontSize = 18.sp) }
}

/**
 * Asked when FareWise starts and no shift is running: how many hours, and how much is already earned.
 * Shows what the target needs per hour next to what the driver usually makes, so an unrealistic plan is visible before it starts.
 * Hours are capped at 16 as a safety limit.
 */
@Composable
private fun ShiftAskDialog(vm: AppViewModel, t: Strings, onDone: () -> Unit, onDismiss: () -> Unit) {
    var hours by remember { mutableStateOf(vm.settings.plannedHours.fmt()) }
    var earned by remember { mutableStateOf("0") }
    val h = hours.num()
    val e = earned.num() ?: 0.0
    var targetText by remember { mutableStateOf(vm.settings.targetNet.fmt()) }
    val target = targetText.num() ?: 0.0
    val usual = remember { vm.usualPerRideHour() * (1 - TargetLights.IDLE_SHARE) } // per shift hour
    val need = if (h != null && h > 0) (target - e).coerceAtLeast(0.0) / h else null

    AlertDialog(
        containerColor = Fw.SurfaceHi,
        titleContentColor = Fw.Lime,
        textContentColor = Fw.Text,
        shape = RoundedCornerShape(28.dp),
        onDismissRequest = onDismiss,
        title = { Text(t.shiftAskTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NumField(t.shiftTargetLabel, targetText) { targetText = it }
                NumField(t.shiftHoursLabel, hours) { hours = it }
                NumField(t.earnedSoFarLabel, earned) { earned = it }
                if (need != null) {
                    Text(t.shiftNeedLine.format(need.roundToInt().toString()), fontWeight = FontWeight.Bold)
                    Text(t.shiftUsualLine.format(usual.roundToInt().toString()), fontSize = 14.sp)
                    if (need > usual * 1.5) Text(t.shiftHardWarn, fontSize = 14.sp, color = Amber)
                    else Text(t.shiftOkNote, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = h != null && h > 0 && h <= 16 && target > 0,
                onClick = { vm.beginShift(target, h!!, e); onDone() },
            ) { Text(t.shiftStartBtn) }
        },
        dismissButton = { OutlinedButton(onClick = { vm.skipTarget(); onDone() }) { Text(t.shiftSkipBtn) } },
    )
}

private fun accessibilityOn(ctx: Context): Boolean {
    val s = android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        ?: return false
    return s.split(':').any { it.contains(ctx.packageName) && it.contains("OfferReaderService") }
}

/**
 * Start/stop for reading Rapido orders. "Start" arms the read-only service and opens Rapido Captain, which sends this app
 * to the background. The service itself only acts while armed and only inside Rapido Captain.
 */
@Composable
private fun ReadingCard(vm: AppViewModel, t: Strings) {
    val ctx = LocalContext.current
    var enabled by remember { mutableStateOf(accessibilityOn(ctx)) }
    var msg by remember { mutableStateOf("") }
    var askStart by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { enabled = accessibilityOn(ctx); delay(1000) } }

    fun doStart() {
        val launch = ctx.packageManager.getLaunchIntentForPackage(RAPIDO_CAPTAIN)
        if (launch == null) {
            msg = t.rapidoMissing
        } else {
            msg = ""
            vm.switchReading(true)
            // Keeps the app process alive with a visible notification, when location permission is already given.
            if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED && !LiveLocation.running) {
                vm.switchActive(true)
                LocationService.start(ctx)
            }
            ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
    if (askStart) ShiftAskDialog(vm, t, onDone = { askStart = false; doStart() }, onDismiss = { askStart = false })

    Column(
        Modifier.fwCard(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(t.readTitle, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        when {
            !enabled -> {
                Text(t.needAccessTitle, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(t.needAccessSteps, fontSize = 14.sp)
                OutlinedButton(
                    onClick = {
                        ctx.startActivity(
                            Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text(t.appInfoBtn, fontSize = 15.sp) }
                Button(
                    onClick = {
                        ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text(t.openAccessBtn, fontSize = 15.sp) }
            }
            !vm.reading -> {
                // With no shift running, ask for hours first, so the target is set before Rapido opens.
                EngageButton(false, t.readStartBtn, "FareWise", onClick = { if (vm.needsShiftSetup()) askStart = true else doStart() })
            }
            else -> {
                Text(t.readOnNote, fontSize = 14.sp)
                EngageButton(true, "LIVE", t.readStopBtn, onClick = { vm.switchReading(false) })
            }
        }
        if (msg.isNotEmpty()) Text(msg, fontSize = 14.sp, color = Amber)
    }
}

/** Switch for the "FareWise" voice trigger. Needs the microphone permission; shows a notification while listening. */
@Composable
private fun VoiceCard(vm: AppViewModel, t: Strings) {
    val ctx = LocalContext.current
    val mic = Manifest.permission.RECORD_AUDIO
    fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    var msg by remember { mutableStateOf("") }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (granted(mic)) { vm.switchVoice(true); VoiceService.start(ctx); msg = "" } else { vm.switchVoice(false); msg = t.micNeeded }
    }
    fun turnOn() {
        val need = buildList {
            if (!granted(mic)) add(mic)
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isEmpty()) { vm.switchVoice(true); VoiceService.start(ctx) } else launcher.launch(need.toTypedArray())
    }

    Column(
        Modifier.fwCard(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(t.voiceLabel, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Switch(
                checked = vm.voice,
                onCheckedChange = { on -> if (on) turnOn() else { vm.switchVoice(false); VoiceService.stop(ctx) } },
            )
        }
        when {
            !vm.voice -> Text(t.voiceHint, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            VoiceState.error.isNotBlank() -> Text(VoiceState.error, fontSize = 14.sp, color = Red)
            VoiceState.loading -> Text(t.voiceLoading, fontSize = 14.sp)
            VoiceState.listening -> Text(t.voiceListening, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
        if (msg.isNotEmpty()) Text(msg, fontSize = 14.sp, color = Amber)
    }
}

/** The master switch. On: location stays live (foreground service) and the route tools are shown. */
@Composable
private fun ActivationCard(vm: AppViewModel, t: Strings) {
    val ctx = LocalContext.current
    val fine = Manifest.permission.ACCESS_FINE_LOCATION
    fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (granted(fine)) { vm.switchActive(true); LocationService.start(ctx) } else vm.switchActive(false)
    }
    fun turnOn() {
        val need = buildList {
            if (!granted(fine)) add(fine)
            if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isEmpty()) { vm.switchActive(true); LocationService.start(ctx) } else launcher.launch(need.toTypedArray())
    }
    var askOn by remember { mutableStateOf(false) }
    if (askOn) ShiftAskDialog(vm, t, onDone = { askOn = false; turnOn() }, onDismiss = { askOn = false })
    // After an app restart, resume live location if it was on.
    LaunchedEffect(Unit) { if (vm.active && granted(fine) && !LiveLocation.running) LocationService.start(ctx) }

    // Street address for the live fix, refreshed about every 100 m so the geocoder is not hit every few seconds.
    val fix = LiveLocation.fix
    val cellLat = fix?.let { (it.latitude * 1000).toInt() }
    val cellLng = fix?.let { (it.longitude * 1000).toInt() }
    LaunchedEffect(cellLat, cellLng, vm.active) {
        val f = LiveLocation.fix
        if (f != null && vm.active) LiveLocation.address = vm.reverseAddress(f.latitude, f.longitude)
    }

    Column(
        Modifier.fwCard(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(t.activeLabel, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Switch(
                checked = vm.active,
                onCheckedChange = { on ->
                    if (on) { if (vm.needsShiftSetup()) askOn = true else turnOn() }
                    else { vm.switchActive(false); LocationService.stop(ctx); LiveLocation.address = "" }
                },
            )
        }
        if (vm.active) {
            if (fix == null) {
                Text(t.waitingFix, fontSize = 14.sp)
            } else {
                val ageS = ((now - fix.time) / 1000).coerceAtLeast(0)
                Text(
                    t.liveLocLine.format(
                        String.format(Locale.US, "%.5f", fix.latitude), String.format(Locale.US, "%.5f", fix.longitude),
                        fix.accuracy.roundToInt().toString(), ageS.toString(),
                    ),
                    fontSize = 14.sp,
                )
                if (LiveLocation.address.isNotBlank()) Text(LiveLocation.address, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}


/** Switch for voice phone control. Off by default. Says plainly what it can do and what it will never do. */
@Composable
private fun ControlCard(vm: AppViewModel) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    var on by remember { mutableStateOf(store.control()) }
    var linked by remember { mutableStateOf(PhoneControlService.connected()) }
    LaunchedEffect(Unit) { while (true) { linked = PhoneControlService.connected(); delay(1000) } }

    Column(Modifier.fwCard(Fw.Pink), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Voice phone control", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { v ->
                on = v; store.setControl(v)
                if (v && !PhoneControlService.connected()) {
                    if (canHeal(ctx)) runCatching { enableControl(ctx, true) }
                    else ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                if (!v && canHeal(ctx)) runCatching { enableControl(ctx, false) }
            })
        }
        if (!on) {
            Text("Say \"FareWise\" then a command: open maps, go home, back, scroll down, tap search, type hello, read screen. Off now.", fontSize = 13.sp, color = Fw.Muted)
        } else {
            Text(
                if (linked) "Ready. Say \"FareWise\", wait for the beep, then your command." else "Switch on \"FareWise phone control\" in Accessibility settings, then come back.",
                fontSize = 14.sp, color = if (linked) Fw.Lime else Fw.Amber, fontWeight = FontWeight.Medium,
            )
            Text("It obeys only your voice, never text on the screen. Paying, sending, deleting and anything in banking or Settings apps ask you to say yes first. It never types into password, PIN or OTP fields.", fontSize = 12.sp, color = Fw.Muted)
            if (!linked) OutlinedButton(
                onClick = { ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Open Accessibility settings") }
        }
    }
}

/** Self-learning switch and what has been learned so far. */
@Composable
private fun LearningCard() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    var on by remember { mutableStateOf(store.learnOn()) }
    var tick by remember { mutableStateOf(0) }
    val samples = remember(tick) { store.samples() }
    val traffic = remember(tick) { store.traffic() }
    val bands = com.drivertruth.engine.Learner.bands(samples)
    Column(Modifier.fwCard(Fw.Violet), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Self-learning", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Switch(checked = on, onCheckedChange = { on = it; store.setLearnOn(it) })
        }
        val yes = samples.count { it.accepted }; val no = samples.size - yes
        if (bands != null) {
            Text("Learned from $yes taken and $no passed orders: Worthy from ₹${bands.netGood.roundToInt()}, Not worthy under ₹${bands.netBad.roundToInt()}, good time up to ${bands.timeGood.roundToInt()} min.", fontSize = 14.sp)
        } else {
            Text("Learning your choices: $yes taken, $no passed. It needs ${com.drivertruth.engine.Learner.MIN_EACH} of each before it changes the colours.", fontSize = 14.sp)
        }
        Text("Traffic: ${traffic.readings()} real pickup-time readings. They fix the trip time Rapido does not print.", fontSize = 13.sp, color = Fw.Muted)
        Text("Everything stays on this phone. Orders you skip while busy can pull the bands up, so check them now and then.", fontSize = 12.sp, color = Fw.Muted)
        OutlinedButton(onClick = { store.resetLearning(); tick++ }, modifier = Modifier.fillMaxWidth()) { Text("Forget what it learned") }
    }
}

@Composable
private fun TodayScreen(vm: AppViewModel, t: Strings) {
    SectionTitle(t.todayTitle, Fw.Cyan)
    Spacer(Modifier.height(12.dp))
    TargetPart(vm, t)
    if (vm.targetState() != null) {
        Spacer(Modifier.height(16.dp))
        ManualEntryCard(vm)
    }
    Spacer(Modifier.height(16.dp))
    DemandCard()
}

@Composable
private fun TargetPart(vm: AppViewModel, t: Strings) {
    val s = vm.settings
    val st = vm.targetState()
    if (st == null) {
        Text(t.shiftIdle.format(inr(s.targetNet), s.plannedHours.roundToInt()), fontSize = 16.sp)
        Spacer(Modifier.height(12.dp))
        Button(onClick = { vm.startShift() }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(t.startShift, fontSize = 18.sp) }
        return
    }
    val pct = if (st.target > 0) (st.earned / st.target * 100).coerceIn(0.0, 999.0).roundToInt() else 0
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TargetDial(pct / 100f, inr(st.earned), "/ " + inr(st.target))
    }
    Text(t.pctLine.format(pct, inr(st.remaining)), fontSize = 18.sp, fontWeight = FontWeight.Medium, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Spacer(Modifier.height(8.dp))
    Text(t.rateLine.format(st.requiredRate.finiteRound(), st.currentRate.roundToInt().toString()), fontSize = 18.sp)
    st.pace?.let { Text(if (it >= 1.0) t.paceAhead else t.paceBehind, fontSize = 18.sp, fontWeight = FontWeight.Medium) }
    Text(t.hoursLine.format("%.1f".format(st.hoursWorked), "%.1f".format(st.hoursRemaining)), fontSize = 16.sp)
    Spacer(Modifier.height(8.dp))
    if (Fatigue.breakDue(st.hoursWorked)) {
        Text(t.breakDue.format(Fatigue.MAX_CONTINUOUS_HOURS.roundToInt()), fontSize = 18.sp, color = Amber, fontWeight = FontWeight.Bold)
    }
    if (Fatigue.overCap(s.plannedHours)) {
        Text(t.overCap.format(s.plannedHours.roundToInt()), fontSize = 16.sp, color = Amber)
    }
    val pace = st.pace
    if (st.earned < st.target && pace != null && pace < 1.0) {
        Text(t.behindHint, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(16.dp))
    val last = vm.rides.lastOrNull()
    if (last != null) {
        OutlinedButton(onClick = { vm.removeLastRide() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text("Undo last ride (₹${last.offer.fare.roundToInt()})", fontSize = 16.sp)
        }
        Spacer(Modifier.height(8.dp))
    }
    OutlinedButton(onClick = { vm.endShift() },modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(t.endShift, fontSize = 16.sp) }
}

private data class Preset(val name: String, val mileage: Double, val wear: Double)

// Defaults from data/vehicles.json (conservative picks between reported real-world figures). The driver must confirm.
private val presets = listOf(
    Preset("Splendor+", 60.0, 0.8),
    Preset("Activa", 45.0, 0.8),
    Preset("Jupiter", 48.0, 0.8),
    Preset("Shine", 55.0, 0.8),
    Preset("CNG auto", 25.0, 1.2),
)

@Composable
private fun SettingsScreen(vm: AppViewModel, t: Strings) {
    val s = vm.settings
    var mileage by remember(s) { mutableStateOf(s.mileage.fmt()) }
    var price by remember(s) { mutableStateOf(s.unitPrice.fmt()) }
    var wear by remember(s) { mutableStateOf(s.wearPerKm.fmt()) }
    var pct by remember(s) { mutableStateOf(s.feePercent.fmt()) }
    var perRide by remember(s) { mutableStateOf(s.feePerRide.fmt()) }
    var daily by remember(s) { mutableStateOf(s.dailyFee.fmt()) }
    var target by remember(s) { mutableStateOf(s.targetNet.fmt()) }
    var hours by remember(s) { mutableStateOf(s.plannedHours.fmt()) }
    var maxPickup by remember(s) { mutableStateOf(s.maxPickupKm.fmt()) }
    var mapsKey by remember(s) { mutableStateOf(s.mapsKey) }
    var netGood by remember(s) { mutableStateOf(s.netGood.fmt()) }
    var netBad by remember(s) { mutableStateOf(s.netBad.fmt()) }
    var timeGood by remember(s) { mutableStateOf(s.timeGood.fmt()) }
    var timeBad by remember(s) { mutableStateOf(s.timeBad.fmt()) }
    var saved by remember { mutableStateOf(false) }

    SectionTitle(t.settingsTitle, Fw.Violet)
    Spacer(Modifier.height(8.dp))
    Text(t.languageTitle, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    LanguagePicker(vm, showTitle = false)
    Spacer(Modifier.height(16.dp))
    LearningCard()
    Spacer(Modifier.height(16.dp))
    Text(t.settingsHint, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { pr ->
            OutlinedButton(onClick = { mileage = pr.mileage.fmt(); wear = pr.wear.fmt(); saved = false }) { Text(pr.name) }
        }
    }
    NumField(t.mileageLabel, mileage) { mileage = it; saved = false }
    NumField(t.priceLabel, price) { price = it; saved = false }
    NumField(t.wearLabel, wear) { wear = it; saved = false }
    NumField(t.pctFeeLabel, pct) { pct = it; saved = false }
    NumField(t.rideFeeLabel, perRide) { perRide = it; saved = false }
    NumField(t.dailyFeeLabel, daily) { daily = it; saved = false }
    NumField(t.targetLabel, target) { target = it; saved = false }
    NumField(t.hoursLabel, hours) { hours = it; saved = false }
    NumField(t.maxPickupLabel, maxPickup) { maxPickup = it; saved = false }
    TextInput(t.mapsKeyLabel, mapsKey) { mapsKey = it; saved = false }
    Spacer(Modifier.height(12.dp))
    Text(t.rulesTitle, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    NumField(t.netGoodLabel, netGood) { netGood = it; saved = false }
    NumField(t.netBadLabel, netBad) { netBad = it; saved = false }
    NumField(t.timeGoodLabel, timeGood) { timeGood = it; saved = false }
    NumField(t.timeBadLabel, timeBad) { timeBad = it; saved = false }
    Spacer(Modifier.height(12.dp))

    val parsed = listOf(mileage, price, wear, pct, perRide, daily, target, hours, maxPickup, netGood, netBad, timeGood, timeBad).map { it.num() }
    val numbersOk = parsed.all { it != null && it >= 0 } && parsed[0]!! > 0 && parsed[3]!! <= 100
    val bandsOk = numbersOk && parsed[9]!! >= parsed[10]!! && parsed[11]!! <= parsed[12]!!
    val valid = numbersOk && bandsOk
    if (!numbersOk) Text(t.invalidMsg, color = Red, fontSize = 14.sp)
    else if (!bandsOk) Text(t.rulesInvalid, color = Red, fontSize = 14.sp)
    Button(
        enabled = valid,
        onClick = {
            val v = parsed.map { it!! }
            vm.updateSettings(Settings(v[0], v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], mapsKey.trim(), v[9], v[10], v[11], v[12]))
            saved = true
        },
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text(if (saved) t.savedBtn else t.saveBtn, fontSize = 18.sp) }
    Spacer(Modifier.height(16.dp))
    Text(t.ridesLine.format(vm.rides.size), fontSize = 14.sp)
    OutlinedButton(onClick = { vm.clearRides() }) { Text(t.clearBtn) }
    Credit()
}

@Composable
private fun VehicleScreen(vm: AppViewModel, t: Strings) {
    val v = vm.vehicle
    var name by rememberSaveable { mutableStateOf(v.name) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    SectionTitle(t.vehicleTitle, Fw.Amber)
    Spacer(Modifier.height(12.dp))
    VehicleCard(vm.vehicleImage, v.name, v.plate)
    if (v.imageCredit.isNotBlank()) {
        Text("Photo: ${v.imageCredit}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
    Spacer(Modifier.height(12.dp))
    TextInput(t.vehicleNameLabel, name) { name = it }
    TextInput(t.plateLabel, v.plate) { vm.updatePlate(it) }
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = {
            busy = true
            msg = t.searchingMsg
            scope.launch {
                val r = vm.findVehicle(name)
                msg = if (r.found) "" else t.notFoundMsg
                busy = false
            }
        },
        enabled = !busy && name.isNotBlank(),
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) { Text(t.findBtn, fontSize = 18.sp) }
    if (msg.isNotEmpty()) Text(msg, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))

    if (v.name.isNotBlank()) {
        Spacer(Modifier.height(12.dp))
        val hint = v.mileageHint
        if (hint != null) {
            OutlinedButton(
                onClick = { vm.applyVehicleMileage(); msg = t.mileageUsedMsg },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(t.useMileageBtn.format(hint.fmt1()), fontSize = 16.sp) }
        } else {
            Text(t.noMileageMsg, fontSize = 14.sp)
            Text(t.genericHint, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Rough category defaults (ASSUMPTIONS, not measured). The driver should replace them with a tank-to-tank figure.
                listOf(
                    Triple("Bike", 50.0, true), Triple("Scooter", 45.0, true), Triple("CNG auto", 25.0, false),
                    Triple("Car (petrol)", 15.0, false), Triple("Car (CNG)", 22.0, false),
                ).forEach { (label, mileage, two) ->
                    OutlinedButton(onClick = {
                        vm.applyGeneric(v.name, mileage, if (two) 0.8 else 1.3, two)
                        msg = t.mileageUsedMsg
                    }) { Text("$label ${mileage.fmt1()}") }
                }
            }
        }
        if (v.ev) Text(t.evHint, fontSize = 14.sp, color = Amber, modifier = Modifier.padding(top = 6.dp))
    }
    if (v.summary.isNotBlank()) {
        Spacer(Modifier.height(12.dp))
        Text(v.summary, fontSize = 14.sp)
        Text(t.sourceNote, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
    }
}

private fun Double.fmt1(): String = String.format(Locale.US, "%.1f", this)

/** Photo with the number plate drawn over it. Looks only: the plate is never used in any calculation. */
@Composable
private fun VehicleCard(image: ImageBitmap?, name: String, plate: String) {
    Box(
        Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        if (image != null) {
            Image(bitmap = image, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(name.ifBlank { "—" }, fontSize = 20.sp, modifier = Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (plate.isNotBlank()) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color.White).border(2.dp, Color.Black, RoundedCornerShape(6.dp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("IND", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(Color(0xFF003399)).padding(horizontal = 6.dp, vertical = 12.dp))
                Text(plate, color = Color.Black, fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun TextInput(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        textStyle = TextStyle(fontSize = 20.sp, color = Fw.Text),
        colors = fwFieldColors(),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        textStyle = TextStyle(fontSize = 22.sp, color = Fw.Text),
        colors = fwFieldColors(),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}
