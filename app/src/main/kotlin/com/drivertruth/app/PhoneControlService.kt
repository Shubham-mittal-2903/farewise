package com.drivertruth.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.drivertruth.engine.AppMatch
import com.drivertruth.engine.Command
import com.drivertruth.engine.Gate
import com.drivertruth.engine.Guard
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** A command that has been checked and is ready to run. [ask] is spoken first when [gate] is CONFIRM. */
class Prepared(val gate: Gate, val ask: String, val run: () -> String)

/**
 * Lets the driver run the phone by voice: open apps, go home or back, scroll, tap a button by its label, type into a text
 * box, read the screen aloud. It acts ONLY on commands that FareWise's voice recogniser heard from the microphone. Text
 * on the screen is never treated as an instruction, so a web page or message cannot give it orders. Risky actions
 * (pay, send, delete, anything inside a banking or settings app) wait for a spoken "yes", and password, PIN, OTP and
 * card fields are never typed into. It ignores accessibility events completely and reads the screen only when a command needs it.
 */
class PhoneControlService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {} // deliberately empty
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    private fun currentPackage(): String? = rootInActiveWindow?.packageName?.toString()

    private fun launchables(): List<Pair<String, String>> {
        val pm = packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }.distinctBy { it.second }
    }

    private fun allNodes(root: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo> = ArrayList(), depth: Int = 0): List<AccessibilityNodeInfo> {
        if (root == null || depth > 40 || out.size > 800) return out
        out += root
        for (i in 0 until root.childCount) allNodes(root.getChild(i), out, depth + 1)
        return out
    }

    private fun label(n: AccessibilityNodeInfo) = (n.text ?: n.contentDescription)?.toString().orEmpty()

    private fun clickableAncestor(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var x: AccessibilityNodeInfo? = n
        var up = 0
        while (x != null && up++ < 6) { if (x.isClickable) return x; x = x.parent }
        return null
    }

    private fun tapAt(r: Rect): Boolean {
        val p = Path().apply { moveTo(r.exactCenterX(), r.exactCenterY()) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null)
    }

    private fun swipe(down: Boolean): Boolean {
        val m = resources.displayMetrics
        val x = m.widthPixels / 2f
        val a = m.heightPixels * 0.7f; val b = m.heightPixels * 0.3f
        val p = Path().apply { if (down) { moveTo(x, a); lineTo(x, b) } else { moveTo(x, b); lineTo(x, a) } }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 300)).build(), null, null)
    }

    /** Works out what a command would do and whether it needs a yes. Runs on the main thread. */
    private fun prepareNow(cmd: Command): Prepared {
        val pkg = currentPackage()
        return when (cmd) {
            Command.Home -> simple(cmd, pkg, "Home") { performGlobalAction(GLOBAL_ACTION_HOME) }
            Command.Back -> simple(cmd, pkg, "Back") { performGlobalAction(GLOBAL_ACTION_BACK) }
            Command.Recents -> simple(cmd, pkg, "Recent apps") { performGlobalAction(GLOBAL_ACTION_RECENTS) }
            Command.Notifications -> simple(cmd, pkg, "Notifications") { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) }
            Command.QuickSettings -> simple(cmd, pkg, "Quick settings") { performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS) }
            Command.Screenshot -> simple(cmd, pkg, "Screenshot") { performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }
            Command.LockScreen -> Prepared(Gate.CONFIRM, "Lock the screen? Say yes or no.") {
                if (performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)) "Locked" else "I could not lock it"
            }
            Command.VolumeUp -> simple(cmd, pkg, "Louder") { adjust(AudioManager.ADJUST_RAISE); true }
            Command.VolumeDown -> simple(cmd, pkg, "Quieter") { adjust(AudioManager.ADJUST_LOWER); true }
            Command.ScrollDown -> simple(cmd, pkg, "Scrolling down") { scroll(true) }
            Command.ScrollUp -> simple(cmd, pkg, "Scrolling up") { scroll(false) }
            Command.ReadScreen -> Prepared(Gate.RUN, "") { readScreen() }
            is Command.OpenApp -> {
                val apps = launchables()
                val name = AppMatch.best(cmd.name, apps.map { it.first })
                val entry = apps.firstOrNull { it.first == name }
                if (entry == null) Prepared(Gate.RUN, "") { "I could not find ${cmd.name}" }
                else Prepared(Guard.gate(cmd, pkg), "Open ${entry.first}? Say yes or no.") {
                    val i = packageManager.getLaunchIntentForPackage(entry.second)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (i != null && runCatching { startActivity(i) }.isSuccess) "Opening ${entry.first}" else "I could not open ${entry.first}"
                }
            }
            is Command.Tap -> {
                val root = rootInActiveWindow
                val hits = if (root == null) emptyList() else allNodes(root).filter { it.isVisibleToUser && label(it).contains(cmd.target, true) }
                val node = hits.firstOrNull { clickableAncestor(it) != null } ?: hits.firstOrNull()
                if (node == null) Prepared(Gate.RUN, "") { "I do not see ${cmd.target} on the screen" }
                else {
                    val shown = label(node).take(40)
                    Prepared(Guard.gate(cmd, pkg, shown), "Tap $shown? Say yes or no.") {
                        val target = clickableAncestor(node)
                        val ok = target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true || run { val r = Rect(); node.getBoundsInScreen(r); tapAt(r) }
                        if (ok) "Tapped $shown" else "I could not tap $shown"
                    }
                }
            }
            is Command.Type -> {
                val root = rootInActiveWindow
                val field = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: allNodes(root).firstOrNull { it.isEditable && it.isVisibleToUser }
                when {
                    field == null -> Prepared(Gate.RUN, "") { "No text box is open. Say tap search first." }
                    Guard.secretField(field.hintText?.toString(), field.viewIdResourceName, field.isPassword) ->
                        Prepared(Gate.BLOCK, "") { "I do not type into password, PIN or OTP fields. Please type it yourself." }
                    else -> Prepared(Guard.gate(cmd, pkg), "Type ${cmd.text}? Say yes or no.") {
                        val now = field.text?.toString().orEmpty()
                        val args = android.os.Bundle().apply {
                            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, now + (if (now.isEmpty()) "" else " ") + cmd.text)
                        }
                        if (field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) "Typed" else "I could not type there"
                    }
                }
            }
        }
    }

    private fun simple(cmd: Command, pkg: String?, say: String, act: () -> Boolean) =
        Prepared(Guard.gate(cmd, pkg), "$say? Say yes or no.") { if (act()) say else "That did not work" }

    private fun adjust(dir: Int) {
        (getSystemService(Context.AUDIO_SERVICE) as AudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    private fun scroll(forward: Boolean): Boolean {
        val scrollable = allNodes(rootInActiveWindow).firstOrNull { it.isScrollable && it.isVisibleToUser }
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return scrollable?.performAction(action) ?: swipe(forward)
    }

    private fun readScreen(): String {
        val texts = allNodes(rootInActiveWindow).filter { !it.isPassword && it.isVisibleToUser }.map { label(it) }.filter { it.isNotBlank() }.distinct()
        return if (texts.isEmpty()) "The screen has no text" else texts.joinToString(". ").take(500)
    }

    companion object {
        @Volatile private var instance: PhoneControlService? = null

        fun connected() = instance != null

        /** Called from the voice thread: runs the check on the main thread and waits for it. */
        fun prepare(cmd: Command): Prepared? {
            val svc = instance ?: return null
            val task = FutureTask { svc.prepareNow(cmd) }
            svc.main.post(task)
            return runCatching { task.get(3, TimeUnit.SECONDS) }.getOrNull()
        }

        /** Runs a prepared action on the main thread and returns what to say. */
        fun execute(p: Prepared): String {
            val svc = instance ?: return "Phone control is off"
            val task = FutureTask { runCatching { p.run() }.getOrDefault("That did not work") }
            svc.main.post(task)
            return runCatching { task.get(4, TimeUnit.SECONDS) }.getOrDefault("That took too long")
        }
    }
}
