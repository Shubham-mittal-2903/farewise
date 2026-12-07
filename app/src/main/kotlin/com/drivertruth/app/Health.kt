package com.drivertruth.app

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val WRITE_SECURE = "android.permission.WRITE_SECURE_SETTINGS"

fun canHeal(ctx: Context) = ctx.checkSelfPermission(WRITE_SECURE) == PackageManager.PERMISSION_GRANTED

/**
 * Switches FareWise's own accessibility entry off and on again so Android binds the service afresh.
 * Only possible after WRITE_SECURE_SETTINGS was granted once over adb. It touches nothing but FareWise's own entry.
 */
fun heal(ctx: Context) {
    val cr = ctx.contentResolver
    val me = ComponentName(ctx, OfferReaderService::class.java).flattenToString()
    val others = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
        .split(':').filter { it.isNotBlank() && it != me }
    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
    Thread.sleep(500)
    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (others + me).joinToString(":"))
    Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
}

/** Adds FareWise's phone-control service to the enabled accessibility list. Needs the one-time adb grant; otherwise the driver does it in Settings. */
fun enableControl(ctx: Context, on: Boolean) {
    val cr = ctx.contentResolver
    val me = ComponentName(ctx, PhoneControlService::class.java).flattenToString()
    val others = (Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
        .split(':').filter { it.isNotBlank() && it != me }
    Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, (if (on) others + me else others).joinToString(":"))
    if (on) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
}

/**
 * Says out loud whether the reader and the voice trigger are really running. HyperOS/MIUI kills apps swiped away from
 * recents or under low memory, and the accessibility switch still LOOKS on afterwards while nothing is listening.
 */
@Composable
fun HealthCard(vm: AppViewModel) {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val hi = vm.language != Lang.ENGLISH
    var enabled by remember { mutableStateOf(false) }
    var connected by remember { mutableStateOf(false) }
    var unrestricted by remember { mutableStateOf(false) }
    var diag by remember { mutableStateOf(store.diagnostics()) }
    var more by remember { mutableStateOf(false) }

    // The voice switch is remembered, but a killed service does not come back by itself: restart it when the app opens.
    LaunchedEffect(Unit) {
        if (vm.voice && !VoiceState.listening && !VoiceState.loading &&
            ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) VoiceService.start(ctx)
    }
    var lastHeal = 0L
    LaunchedEffect(Unit) {
        while (true) {
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            enabled = "OfferReaderService" in list
            connected = OfferReaderService.connected()
            // Switched on in Settings but not bound = the phone killed it. With the one-time adb grant the app rebinds it itself.
            if (enabled && !connected && canHeal(ctx) && System.currentTimeMillis() - lastHeal > 15_000) {
                lastHeal = System.currentTimeMillis()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { heal(ctx) } }
            }
            unrestricted = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
            delay(1000)
        }
    }

    val bad = Color(0xFFFF5C6C)
    val good = Color(0xFF3DF08A)
    fun open(i: Intent) = runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    val appInfo = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))

    Column(
        Modifier.fwCard(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth().clickable { more = !more }, verticalAlignment = Alignment.CenterVertically) {
            Text("Status", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(if (more) "Hide ▴" else "Fix & details ▾", fontSize = 13.sp, color = Fw.Cyan, fontWeight = FontWeight.Bold)
        }
        val reader = when {
            connected && vm.reading -> (if (hi) "Reader chal raha hai" else "Reader is running") to good
            connected -> (if (hi) "Reader tayyar hai, 'Start reading' dabao" else "Reader ready, press Start reading") to bad
            enabled && canHeal(ctx) -> (if (hi) "Reader band tha, khud dobara chala raha hu…" else "Reader was killed, restarting it…") to bad
            enabled -> (if (hi) "Reader BAND hai (phone ne maar diya). Accessibility me FareWise OFF karke dobara ON karo."
            else "Reader is DEAD (phone killed it). Switch FareWise OFF then ON in Accessibility.") to bad
            else -> (if (hi) "Reader off hai. Accessibility me FareWise on karo." else "Reader is off. Enable it in Accessibility.") to bad
        }
        Text(reader.first, color = reader.second, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        val voice = when {
            VoiceState.listening -> (if (hi) "Voice sun raha hai" else "Voice is listening") to good
            VoiceState.loading -> (if (hi) "Voice load ho raha hai" else "Voice is loading") to bad
            else -> (if (hi) "Voice nahi sun raha (neeche switch on karo)" else "Voice is not listening (switch it on below)") to bad
        }
        Text(voice.first, color = voice.second, fontSize = 15.sp)
        if (more) Text(
            if (hi) "Band hone se rokne ke liye: Autostart ON, Battery 'No restrictions', aur Recents me FareWise ko lock karo."
            else "To stop it dying: Autostart ON, Battery 'No restrictions', and lock FareWise in Recents.",
            fontSize = 13.sp,
        )
        OutlinedButton(onClick = { OfferReaderService.preview() }, modifier = Modifier.fillMaxWidth()) { Text("Preview overlay (sample orders)") }
        if (more) {
        OutlinedButton(
            onClick = {
                val miui = Intent().setComponent(
                    ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                )
                if (!open(miui)) open(appInfo)
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Autostart") }
        OutlinedButton(onClick = { open(appInfo) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (unrestricted) "Battery: OK" else "Battery: No restrictions")
        }
        OutlinedButton(onClick = { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.fillMaxWidth()) {
            Text("Accessibility")
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (hi) "Fix ke liye order screen ka text save karo (sirf is phone me; rider ka naam/pata bhi aa sakta hai)"
                else "Save order screen text for fixing (this phone only; may include rider name/address)",
                fontSize = 13.sp, modifier = Modifier.weight(1f),
            )
            Switch(checked = diag, onCheckedChange = { diag = it; store.setDiagnostics(it) })
        }
        }
    }
}
