package com.drivertruth.engine

/** What the driver asked the phone to do, after the wake word. */
sealed class Command {
    object Home : Command()
    object Back : Command()
    object Recents : Command()
    object Notifications : Command()
    object QuickSettings : Command()
    object ScrollDown : Command()
    object ScrollUp : Command()
    object ReadScreen : Command()
    object VolumeUp : Command()
    object VolumeDown : Command()
    object Screenshot : Command()
    object LockScreen : Command()
    data class OpenApp(val name: String) : Command()
    data class Tap(val target: String) : Command()
    data class Type(val text: String) : Command()
}

/**
 * Turns recognised speech into a [Command]. English plus common Hinglish words. Returns null when nothing matches, so
 * background chatter does nothing. Phrases are matched on whole words, longest meaning first.
 */
object CommandParser {
    private fun clean(s: String) = s.lowercase().replace(Regex("""[^\p{L}\p{N}\s]"""), " ").replace(Regex("""\s+"""), " ").trim()

    private val fillers = setOf("please", "karo", "kar", "do", "de", "dena", "the", "a", "my", "mera", "meri", "to", "ko", "app", "application", "farewise", "fare", "wise")

    fun parse(raw: String): Command? {
        val t = clean(raw).replace(Regex("^((please|can you|could you|farewise|fare wise|hey) )+"), "")
        if (t.isEmpty()) return null
        val words = t.split(' ')
        fun has(vararg w: String) = w.any { t == it || t.contains(" $it ") || t.startsWith("$it ") || t.endsWith(" $it") }

        // Typing and tapping carry free text, so they are read first.
        Regex("""^(?:type|write|likho|likh)\s+(.+)$""").find(t)?.let { return Command.Type(it.groupValues[1].trim()) }
        Regex("""^(?:tap|click|press|touch|dabao|daba)\s+(?:on\s+)?(.+)$""").find(t)?.let {
            val target = stripFillers(it.groupValues[1])
            if (target.isNotEmpty()) return Command.Tap(target)
        }
        Regex("""^(.+?)\s+(?:dabao|daba do|tap karo|click karo)$""").find(t)?.let {
            val target = stripFillers(it.groupValues[1])
            if (target.isNotEmpty()) return Command.Tap(target)
        }
        // "open maps", "launch whatsapp", "maps kholo", "maps open karo"
        Regex("""^(?:open|launch|start|run|kholo|khol)\s+(.+)$""").find(t)?.let {
            val name = stripFillers(it.groupValues[1]); if (name.isNotEmpty()) return Command.OpenApp(name)
        }
        Regex("""^(.+?)\s+(?:kholo|khol do|khol|open karo|open)$""").find(t)?.let {
            val name = stripFillers(it.groupValues[1]); if (name.isNotEmpty()) return Command.OpenApp(name)
        }

        return when {
            has("home", "ghar") || t == "go home" -> Command.Home
            has("back", "peeche", "wapas") -> Command.Back
            has("recents", "recent", "overview") || t.contains("recent apps") -> Command.Recents
            has("notifications", "notification") -> Command.Notifications
            t.contains("quick settings") || has("settings panel") -> Command.QuickSettings
            (has("scroll", "swipe") && has("down", "neeche")) || t == "neeche" || t == "scroll down" -> Command.ScrollDown
            (has("scroll", "swipe") && has("up", "upar")) || t == "upar" || t == "scroll up" -> Command.ScrollUp
            t.contains("read screen") || t.contains("read this") || t.contains("screen padho") || t.contains("padho") -> Command.ReadScreen
            t.contains("volume up") || t.contains("louder") || t.contains("awaaz badhao") -> Command.VolumeUp
            t.contains("volume down") || t.contains("quieter") || t.contains("awaaz kam") -> Command.VolumeDown
            t.contains("screenshot") -> Command.Screenshot
            t.contains("lock screen") || t.contains("lock phone") || t.contains("screen lock") -> Command.LockScreen
            else -> null
        }
    }

    private fun stripFillers(s: String): String =
        s.split(' ').filter { it.isNotBlank() && it !in fillers }.joinToString(" ").trim()
}

/** What a phone-control action needs before it runs. */
enum class Gate { RUN, CONFIRM, BLOCK }

/**
 * Safety rules for phone control. Words on the screen and apps with money in them never run on their own:
 * the driver must say yes first. Secret fields (password, PIN, OTP, card number) are never typed into at all.
 * This is a heuristic list and will miss things, which is why the confirm step exists and why control only
 * answers to the driver's own voice, never to text it reads on screen.
 */
object Guard {
    private val risky = Regex(
        """\b(pay|payment|send|transfer|confirm|delete|remove|uninstall|buy|purchase|order|place order|sign ?out|log ?out|reset|erase|format|submit|approve|allow|grant|install|call|dial|clear data|factory|withdraw|donate|subscribe|proceed|continue to pay)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val money = Regex("""paisa|phonepe|paytm|upi|bank|wallet|bhim|gpay|payments|pay\.|sbi|hdfc|icici|axis|kotak|pnb|cred|groww|zerodha|upstox|razorpay|mobikwik|freecharge|amazonpay""", RegexOption.IGNORE_CASE)
    private val system = Regex("""^com\.android\.(settings|packageinstaller|permissioncontroller)|^com\.miui\.(securitycenter|packageinstaller)|\.packageinstaller""", RegexOption.IGNORE_CASE)
    private val secret = Regex("""pass(word)?|pin\b|otp|cvv|cvc|card number|security code|mpin|passcode|secret""", RegexOption.IGNORE_CASE)

    fun sensitivePackage(pkg: String?): Boolean = pkg != null && (money.containsMatchIn(pkg) || system.containsMatchIn(pkg))

    fun secretField(hint: String?, id: String?, isPassword: Boolean): Boolean =
        isPassword || (hint != null && secret.containsMatchIn(hint)) || (id != null && secret.containsMatchIn(id))

    /** [targetText] is what a tap would hit (button label), if known. */
    fun gate(cmd: Command, pkg: String?, targetText: String? = null): Gate = when (cmd) {
        is Command.Tap -> if (risky.containsMatchIn(cmd.target) || (targetText != null && risky.containsMatchIn(targetText)) || sensitivePackage(pkg)) Gate.CONFIRM else Gate.RUN
        is Command.Type -> if (sensitivePackage(pkg)) Gate.CONFIRM else Gate.RUN
        is Command.OpenApp -> if (risky.containsMatchIn(cmd.name)) Gate.CONFIRM else Gate.RUN
        Command.LockScreen -> Gate.CONFIRM
        else -> if (sensitivePackage(pkg) && (cmd == Command.Back || cmd == Command.Home)) Gate.RUN else Gate.RUN
    }

    fun yes(text: String): Boolean = Regex("""\b(yes|yeah|yep|haan|han|ha|ok|okay|sure|kar do|karo|confirm)\b""").containsMatchIn(text.lowercase())
    fun no(text: String): Boolean = Regex("""\b(no|nope|nahi|na|cancel|stop|mat|ruko)\b""").containsMatchIn(text.lowercase())
}

/** Picks the installed app whose name best matches what the driver said. */
object AppMatch {
    private val aliases = mapOf(
        "maps" to "google maps", "map" to "google maps", "gmaps" to "google maps",
        "rapido" to "rapido captain", "captain" to "rapido captain", "chrome" to "chrome", "youtube" to "youtube",
        "whatsapp" to "whatsapp", "insta" to "instagram", "camera" to "camera", "gallery" to "gallery", "photos" to "photos",
        "phone" to "phone", "dialer" to "phone", "messages" to "messages", "sms" to "messages", "settings" to "settings",
        "gpay" to "google pay", "calculator" to "calculator", "clock" to "clock", "contacts" to "contacts",
    )

    /** [labels] are the launcher names of installed apps. Returns the best label, or null when nothing is close. */
    fun best(query: String, labels: List<String>): String? {
        val q0 = query.lowercase().trim()
        val q = aliases[q0] ?: q0
        if (q.isEmpty()) return null
        labels.firstOrNull { it.equals(q, true) }?.let { return it }
        labels.filter { it.lowercase().startsWith(q) }.minByOrNull { it.length }?.let { return it }
        labels.filter { it.lowercase().contains(q) }.minByOrNull { it.length }?.let { return it }
        // Every spoken word appears in the label ("google maps" vs "maps")
        val ws = q.split(' ').filter { it.length > 1 }
        if (ws.isNotEmpty()) labels.filter { l -> ws.all { l.lowercase().contains(it) } }.minByOrNull { it.length }?.let { return it }
        // Close spelling (speech recogniser errors)
        if (q.length >= 4) {
            val scored = labels.map { it to distance(q, it.lowercase()) }.filter { it.second <= maxOf(1, q.length / 4) }
            return scored.minByOrNull { it.second }?.first
        }
        return null
    }

    private fun distance(a: String, b: String): Int {
        val m = a.length; val n = b.length
        var prev = IntArray(n + 1) { it }
        for (i in 1..m) {
            val cur = IntArray(n + 1); cur[0] = i
            for (j in 1..n) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[n]
    }
}
