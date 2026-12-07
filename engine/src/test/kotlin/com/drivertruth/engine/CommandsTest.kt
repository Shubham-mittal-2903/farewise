package com.drivertruth.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandsTest {
    @Test fun parsesOpenInEnglishAndHinglish() {
        assertEquals(Command.OpenApp("maps"), CommandParser.parse("open maps"))
        assertEquals(Command.OpenApp("whatsapp"), CommandParser.parse("whatsapp kholo"))
        assertEquals(Command.OpenApp("google maps"), CommandParser.parse("please open google maps"))
    }

    @Test fun parsesGlobalActions() {
        assertEquals(Command.Home, CommandParser.parse("go home"))
        assertEquals(Command.Back, CommandParser.parse("back"))
        assertEquals(Command.ScrollDown, CommandParser.parse("scroll down"))
        assertEquals(Command.ScrollUp, CommandParser.parse("scroll up"))
        assertEquals(Command.Notifications, CommandParser.parse("show notifications"))
        assertEquals(Command.ReadScreen, CommandParser.parse("read screen"))
        assertEquals(Command.VolumeUp, CommandParser.parse("volume up"))
    }

    @Test fun parsesTapAndType() {
        assertEquals(Command.Tap("search"), CommandParser.parse("tap search"))
        assertEquals(Command.Tap("accept"), CommandParser.parse("click on accept"))
        assertEquals(Command.Tap("ok"), CommandParser.parse("ok dabao"))
        assertEquals(Command.Type("hello there"), CommandParser.parse("type hello there"))
    }

    @Test fun chatterDoesNothing() {
        assertNull(CommandParser.parse(""))
        assertNull(CommandParser.parse("the weather is nice today"))
    }

    @Test fun riskyTapsNeedConfirmAndMoneyAppsAlwaysDo() {
        assertEquals(Gate.RUN, Guard.gate(Command.Tap("search"), "com.google.android.apps.maps"))
        assertEquals(Gate.CONFIRM, Guard.gate(Command.Tap("send"), "com.whatsapp"))
        assertEquals(Gate.CONFIRM, Guard.gate(Command.Tap("pay now"), "com.x"))
        assertEquals(Gate.CONFIRM, Guard.gate(Command.Tap("anything"), "com.phonepe.app"))
        assertEquals(Gate.CONFIRM, Guard.gate(Command.Tap("ok"), "com.android.settings"))
        assertEquals(Gate.CONFIRM, Guard.gate(Command.Tap("ok"), "com.x", targetText = "Delete account"))
        assertEquals(Gate.CONFIRM, Guard.gate(Command.LockScreen, null))
    }

    @Test fun secretFieldsAreRecognised() {
        assertTrue(Guard.secretField(null, null, true))
        assertTrue(Guard.secretField("Enter OTP", null, false))
        assertTrue(Guard.secretField(null, "com.bank:id/mpin_input", false))
        assertFalse(Guard.secretField("Search", "com.x:id/search", false))
    }

    @Test fun yesNo() {
        assertTrue(Guard.yes("haan kar do")); assertTrue(Guard.yes("yes"))
        assertTrue(Guard.no("nahi")); assertFalse(Guard.no("yes"))
    }

    @Test fun appMatching() {
        val apps = listOf("Google Maps", "WhatsApp", "Rapido Captain", "Chrome", "Settings", "Phone", "Photos")
        assertEquals("Google Maps", AppMatch.best("maps", apps))
        assertEquals("Rapido Captain", AppMatch.best("rapido", apps))
        assertEquals("WhatsApp", AppMatch.best("whatsap", apps))
        assertEquals("Chrome", AppMatch.best("crome", apps))
        assertNull(AppMatch.best("zzzzqq", apps))
    }
}
