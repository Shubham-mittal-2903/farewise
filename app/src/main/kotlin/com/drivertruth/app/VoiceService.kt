package com.drivertruth.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.AssetManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import android.speech.tts.TextToSpeech
import com.drivertruth.engine.Command
import com.drivertruth.engine.CommandParser
import com.drivertruth.engine.Gate
import com.drivertruth.engine.Guard
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File

/**
 * Listens on the microphone for the words "fare wise" using Vosk, fully on this phone. Audio is never stored or sent:
 * it is decoded in memory and thrown away. When the phrase is heard it arms screen reading and tries to open Rapido Captain.
 *
 * Android needs a visible notification while the microphone is in use, and the notification has a Stop button.
 * This keeps the CPU busy while on, so it is switched on and off by the driver and is not meant to run all day.
 */
class VoiceService : Service() {
    @Volatile private var running = false
    private var worker: Thread? = null
    private var tts: TextToSpeech? = null
    @Volatile private var ignoreUntil = 0L

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) tts?.language = java.util.Locale("en", "IN")
        }
    }

    /** Speaks to the driver. The microphone is deaf while it talks, so it does not hear itself. */
    private fun say(text: String) {
        if (text.isBlank()) return
        ignoreUntil = System.currentTimeMillis() + 700 + text.length * 70L
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "farewise")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val n = notification()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(NOTIF_ID, n)

        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            VoiceState.error = "Microphone permission missing"
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            worker = Thread({ listen() }, "farewise-voice").also { it.start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        runCatching { tts?.shutdown() }
        VoiceState.listening = false
        VoiceState.loading = false
        super.onDestroy()
    }

    private fun listen() {
        var recorder: AudioRecord? = null
        var rec: Recognizer? = null
        var cmdRec: Recognizer? = null
        var ynRec: Recognizer? = null
        var model: Model? = null
        try {
            VoiceState.error = ""
            VoiceState.loading = true
            val dir = prepareModel()
            model = Model(dir.path)
            // Grammar keeps the recogniser from guessing other words. "farewise" is not a dictionary word, so it is matched as two.
            rec = Recognizer(model, SAMPLE_RATE, """["fare wise", "fair wise", "farewise", "[unk]"]""")
            // Command window: open vocabulary. Yes/no window: tiny grammar, so a confirmation is hard to mishear.
            cmdRec = Recognizer(model, SAMPLE_RATE)
            ynRec = Recognizer(model, SAMPLE_RATE, """["yes", "yeah", "yep", "okay", "haan", "han", "ha", "no", "nope", "nahi", "na", "cancel", "stop", "[unk]"]""")

            val min = AudioRecord.getMinBufferSize(SAMPLE_RATE.toInt(), AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE.toInt(),
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min * 2, 8192),
            )
            recorder.startRecording()
            VoiceState.loading = false
            VoiceState.listening = true

            val buf = ByteArray(4096)
            var quietUntil = 0L
            var mode = 0 // 0 waiting for the wake word, 1 listening for a command, 2 waiting for yes or no
            var deadline = 0L
            var pending: Prepared? = null
            val control = Store(applicationContext)
            val cmdR = cmdRec!!
            val ynR = ynRec!!
            while (running) {
                val n = recorder.read(buf, 0, buf.size)
                if (n <= 0) continue
                val tNow = System.currentTimeMillis()
                if (tNow < ignoreUntil) continue // the phone is speaking

                if (mode == 1) {
                    val fin = cmdR.acceptWaveForm(buf, n)
                    if (!fin && tNow < deadline) continue
                    val said = JSONObject(if (fin) cmdR.result else cmdR.finalResult).optString("text")
                    mode = 0; cmdR.reset(); rec.reset(); quietUntil = tNow + 1500
                    Log.i("FareWiseVoice", "command heard: $said")
                    val cmd = CommandParser.parse(said)
                    when {
                        said.isBlank() || Regex("reading|read orders").containsMatchIn(said) -> VoiceTrigger.fire(applicationContext)
                        cmd == null -> say("Sorry, I did not get that")
                        cmd is Command.OpenApp && cmd.name.contains("rapido") -> VoiceTrigger.fire(applicationContext)
                        else -> {
                            val prep = PhoneControlService.prepare(cmd)
                            when {
                                prep == null -> say("Phone control is not enabled")
                                prep.gate == Gate.BLOCK -> say(PhoneControlService.execute(prep))
                                prep.gate == Gate.CONFIRM -> { say(prep.ask); pending = prep; mode = 2; deadline = tNow + 9000; ynR.reset() }
                                else -> say(PhoneControlService.execute(prep))
                            }
                        }
                    }
                    continue
                }
                if (mode == 2) {
                    val fin = ynR.acceptWaveForm(buf, n)
                    if (!fin && tNow < deadline) continue
                    val said = JSONObject(if (fin) ynR.result else ynR.finalResult).optString("text")
                    val p = pending
                    mode = 0; pending = null; ynR.reset(); rec.reset(); quietUntil = tNow + 1500
                    if (p != null && Guard.yes(said) && !Guard.no(said)) say(PhoneControlService.execute(p)) else say("Cancelled")
                    continue
                }

                val final = rec.acceptWaveForm(buf, n)
                val text = if (final) JSONObject(rec.result).optString("text") else JSONObject(rec.partialResult).optString("partial")
                if (text.isBlank()) continue
                val now = System.currentTimeMillis()
                if (now >= quietUntil && heard(text)) {
                    Log.i("FareWiseVoice", "wake phrase heard")
                    quietUntil = now + COOLDOWN_MS // do not fire twice for one phrase
                    rec.reset()
                    if (control.control() && PhoneControlService.connected()) {
                        // Phone control is on: listen for what the driver wants done. Silence falls back to the old wake action.
                        runCatching { ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 80).startTone(ToneGenerator.TONE_PROP_BEEP, 150) }
                        mode = 1; deadline = now + 7000; cmdR.reset()
                    } else {
                        VoiceTrigger.fire(applicationContext)
                    }
                }
            }
        } catch (e: Throwable) {
            Log.w("FareWiseVoice", "voice stopped", e)
            VoiceState.error = e.message ?: "Voice stopped"
        } finally {
            runCatching { recorder?.stop() }
            runCatching { recorder?.release() }
            runCatching { rec?.close() }
            runCatching { cmdRec?.close() }
            runCatching { ynRec?.close() }
            runCatching { model?.close() }
            VoiceState.listening = false
            VoiceState.loading = false
            if (running) stopSelf()
        }
    }

    /** Copies the bundled model out of the APK once. About 54 MB, so the first start takes a few seconds. */
    private fun prepareModel(): File {
        val dir = File(filesDir, "model-en-in")
        val marker = File(dir, ".ready")
        if (!marker.exists()) {
            dir.deleteRecursively()
            copyAssets(assets, "model-en-in", dir)
            marker.writeText("ok")
        }
        return dir
    }

    private fun copyAssets(am: AssetManager, path: String, dest: File) {
        val names = am.list(path) ?: emptyArray()
        if (names.isEmpty()) {
            dest.parentFile?.mkdirs()
            am.open(path).use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
        } else {
            dest.mkdirs()
            for (n in names) copyAssets(am, "$path/$n", File(dest, n))
        }
    }

    private fun notification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "FareWise voice", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 3, Intent(this, VoiceService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("FareWise is listening")
            .setContentText("Say \"FareWise\". Audio stays on this phone.")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "farewise_voice"
        private const val NOTIF_ID = 18
        private const val ACTION_STOP = "com.drivertruth.app.STOP_VOICE"
        private const val SAMPLE_RATE = 16000f
        private const val COOLDOWN_MS = 6_000L
        private val wake = Regex("""\b(fare|fair|fear)\s*wise\b|\bfarewise\b""")

        /** Pure and testable: does this recognised text contain the wake phrase? */
        fun heard(text: String): Boolean = wake.containsMatchIn(text.lowercase())

        fun start(context: Context) { context.startForegroundService(Intent(context, VoiceService::class.java)) }

        fun stop(context: Context) { context.stopService(Intent(context, VoiceService::class.java)) }
    }
}

/** What happens when the wake phrase is heard. */
object VoiceTrigger {
    fun fire(context: Context) {
        val store = Store(context)
        store.setArmed(true)
        Handler(Looper.getMainLooper()).post { ReadingFlag.on = true }

        // A short beep and buzz so the driver knows it heard them without looking at the screen.
        runCatching { ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 80).startTone(ToneGenerator.TONE_PROP_BEEP2, 250) }
        runCatching {
            val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE))
        }

        // Android blocks apps from opening other apps from the background, so this may do nothing. The notification is the fallback.
        val launch = context.packageManager.getLaunchIntentForPackage(RAPIDO_CAPTAIN)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return
        val started = OfferReaderService.launch(launch)
        if (!started) runCatching { context.startActivity(launch) }

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("farewise_event", "FareWise events", NotificationManager.IMPORTANCE_HIGH))
        val tap = PendingIntent.getActivity(context, 4, launch, PendingIntent.FLAG_IMMUTABLE)
        nm.notify(
            19,
            Notification.Builder(context, "farewise_event")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("FareWise reading is ON")
                .setContentText("Tap to open Rapido Captain")
                .setContentIntent(tap).setAutoCancel(true).build(),
        )
    }
}
