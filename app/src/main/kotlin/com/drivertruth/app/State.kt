package com.drivertruth.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Whether screen reading is armed. Shared so the voice trigger, the UI and the reader service all see the same value. */
object ReadingFlag {
    var on by mutableStateOf(false)
}

/** Voice trigger status for the UI. In memory only. */
object VoiceState {
    var loading by mutableStateOf(false)
    var listening by mutableStateOf(false)
    var error by mutableStateOf("")
}
