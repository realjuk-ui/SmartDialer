package kr.smartdialer.core.calling

import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.core.search.KoreanSearch

data class CallSubmission(val emergency: Boolean, val submitted: Boolean)
class CallService(private val telecom: TelecomPort) {
    suspend fun place(request: PlaceCallRequest): Outcome<CallSubmission> {
        val number = request.number.filterNot { it == ' ' || it == '-' || it == '(' || it == ')' }
        if (!KoreanSearch.validDialString(number)) return failure(ErrorCode.INVALID_INPUT, "Invalid dial string")
        val emergency = telecom.isEmergency(number)
        if (emergency is Outcome.Err) return emergency
        val isEmergency = (emergency as Outcome.Ok).value
        // Emergency calls go through system Telecom, with no AI/recording preconditions.
        if (!isEmergency) {
            val support = telecom.capability(request.video, request.accountId)
            if (!support.ready) return failure(ErrorCode.NOT_READY, support.reason)
        }
        return when (val placed = telecom.place(request.copy(number = number, video = request.video && !isEmergency))) {
            is Outcome.Err -> placed
            is Outcome.Ok -> Outcome.Ok(CallSubmission(isEmergency, true))
        }
    }
}

sealed interface LongPressAction {
    data object InsertPlus : LongPressAction
    data object Voicemail : LongPressAction
    data class SpeedDial(val slot: Int) : LongPressAction
}
object SpeedDialPolicy {
    fun longPress(prefix: String, digit: Char): Outcome<LongPressAction> {
        if (digit !in '0'..'9' || prefix.length > 1 || prefix.any { it !in '0'..'9' })
            return failure(ErrorCode.INVALID_INPUT, "Expected one or two digit shortcut")
        if (prefix.isEmpty() && digit == '0') return Outcome.Ok(LongPressAction.InsertPlus)
        if (prefix.isEmpty() && digit == '1') return Outcome.Ok(LongPressAction.Voicemail)
        val slot = (prefix + digit).toInt()
        if (slot !in 2..99 || prefix == "0") return failure(ErrorCode.INVALID_INPUT, "Shortcut must be 2..99")
        return Outcome.Ok(LongPressAction.SpeedDial(slot))
    }
}
