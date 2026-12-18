package kr.smartdialer.core.recording

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*

data class FinalizationReport(val recording: Outcome<Recording>, val debugging: Outcome<DebugState>?)
/** Flush before OFF; fresh call-state checks between operations. Platform adapters must also enforce this guard. */
class SessionFinalizer(private val recorder: RecordingPort, private val debug: DebugPort,
    private val runtime: () -> RuntimeState) {
    private val mutex = Mutex()
    suspend fun finish(disableDebugging: Boolean, debugImpactConsent: Boolean): Outcome<FinalizationReport> = mutex.withLock {
        if (!runtime().idle) return@withLock failure(ErrorCode.BUSY, "Call session is active or unknown", true)
        val saved = recorder.stopAndVerify()
        // A partial or failed flush must not trigger debugging OFF.
        if (saved is Outcome.Err) return@withLock Outcome.Ok(FinalizationReport(saved, null))
        if (!disableDebugging) return@withLock Outcome.Ok(FinalizationReport(saved, null))
        if (!debugImpactConsent) return@withLock Outcome.Ok(FinalizationReport(saved,
            failure(ErrorCode.PERMISSION_REQUIRED, "Debug session impact consent required")))
        for (switch in listOf(DebugSwitch.USB, DebugSwitch.WIRELESS)) {
            if (!runtime().idle) return@withLock Outcome.Ok(FinalizationReport(saved,
                failure(ErrorCode.BUSY, "New call detected; remaining OFF cancelled", true)))
            val changed = debug.set(switch, false)
            if (changed is Outcome.Err) return@withLock Outcome.Ok(FinalizationReport(saved, changed))
        }
        val actual = debug.read()
        val verified = when {
            actual is Outcome.Err -> actual
            actual is Outcome.Ok && (actual.value.usb != false || actual.value.wireless != false) ->
                failure(ErrorCode.NOT_READY, "Both debug switches OFF could not be verified")
            else -> actual
        }
        Outcome.Ok(FinalizationReport(saved, verified))
    }
}
