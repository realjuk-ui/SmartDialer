package kr.smartdialer.platform.calling

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.telephony.TelephonyManager
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.core.search.KoreanSearch

/** This adapter stays gated until Stage 2 has a real incoming/ongoing call UI. */
class AndroidTelecomPort(context: Context, private val inCallUiReady: () -> Boolean) : TelecomPort {
    private val app = context.applicationContext
    private val telecom get() = app.getSystemService(TelecomManager::class.java)
    private fun key(handle: PhoneAccountHandle) = "${handle.componentName.flattenToString()}:${handle.id}"
    private fun baseCapability(): Capability {
        if (!inCallUiReady()) return Capability(Availability.UNSUPPORTED, "STAGE2_INCALL_UI_REQUIRED")
        if (app.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) != true)
            return Capability(Availability.NEEDS_APPROVAL, "DEFAULT_DIALER_ROLE_REQUIRED")
        if (app.checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
            return Capability(Availability.NEEDS_APPROVAL, "CALL_PHONE_PERMISSION_REQUIRED")
        return Capability(Availability.READY, "DIALER_READY")
    }
    override suspend fun capability(video: Boolean, accountId: String?): Capability {
        val base = baseCapability()
        if (!base.ready) return base
        return try {
            val manager = telecom ?: return Capability(Availability.UNSUPPORTED, "TELECOM_UNAVAILABLE")
            val accounts = manager.callCapablePhoneAccounts
            if (accounts.isEmpty()) return Capability(Availability.UNKNOWN, "NO_CALL_ACCOUNT")
            if (accountId == null && accounts.size > 1) return Capability(Availability.NEEDS_APPROVAL, "SIM_SELECTION_REQUIRED")
            val selected = if (accountId == null) accounts.single() else accounts.find { key(it) == accountId }
                ?: return Capability(Availability.UNKNOWN, "CALL_ACCOUNT_CHANGED")
            if (video && manager.getPhoneAccount(selected)?.hasCapabilities(PhoneAccount.CAPABILITY_VIDEO_CALLING) != true)
                Capability(Availability.UNSUPPORTED, "ACCOUNT_VIDEO_UNSUPPORTED")
            else Capability(Availability.READY, "TELECOM_SUBMISSION_AVAILABLE")
        } catch (_: SecurityException) { Capability(Availability.NEEDS_APPROVAL, "PHONE_ACCOUNT_PERMISSION_REQUIRED") }
    }
    override suspend fun isEmergency(number: String): Outcome<Boolean> {
        return try {
        val telephony = app.getSystemService(TelephonyManager::class.java)
            ?: return failure(ErrorCode.UNSUPPORTED, "Telephony unavailable")
        Outcome.Ok(telephony.isEmergencyNumber(number))
    } catch (_: SecurityException) { failure(ErrorCode.PERMISSION_REQUIRED, "Emergency classification unavailable") }
        catch (_: RuntimeException) { failure(ErrorCode.NOT_READY, "Emergency classification unavailable", true) }
    }

    override suspend fun place(request: PlaceCallRequest): Outcome<Unit> {
        // Recheck even if a caller bypasses the use case; no fabricated call connection state.
        if (!KoreanSearch.validDialString(request.number)) return failure(ErrorCode.INVALID_INPUT, "Invalid dial string")
        val base = baseCapability()
        if (!base.ready) return failure(ErrorCode.NOT_READY, base.reason)
        val emergencyResult = isEmergency(request.number)
        if (emergencyResult is Outcome.Err) return emergencyResult
        val emergency = (emergencyResult as Outcome.Ok).value
        val support = if (emergency) base else capability(request.video, request.accountId)
        if (!support.ready) return failure(ErrorCode.NOT_READY, support.reason)
        return try {
            val manager = telecom ?: return failure(ErrorCode.UNSUPPORTED, "Telecom unavailable")
            val extras = Bundle().apply {
                putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE,
                    if (request.video && !emergency) VideoProfile.STATE_BIDIRECTIONAL else VideoProfile.STATE_AUDIO_ONLY)
                request.accountId?.takeUnless { emergency }?.let { id ->
                    val handle = manager.callCapablePhoneAccounts.find { key(it) == id }
                        ?: return failure(ErrorCode.CONFLICT, "Call account changed")
                    putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
                }
            }
            manager.placeCall(Uri.fromParts("tel", request.number, null), extras)
            Outcome.Ok(Unit)
        } catch (_: SecurityException) { failure(ErrorCode.PERMISSION_REQUIRED, "Call submission permission denied") }
        catch (_: RuntimeException) { failure(ErrorCode.NOT_READY, "Telecom rejected call submission", true) }
    }
}
