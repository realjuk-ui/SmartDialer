package kr.smartdialer.core.recording

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/** The minimum end-screen time never replaces the actual recording flush barrier. */
suspend fun awaitCallEndRecording(finalizing: StateFlow<Boolean>) {
    delay(1000)
    finalizing.first { !it }
}
