package kr.smartdialer.platform.ims

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import android.telephony.ims.*
import kotlinx.coroutines.*

class ImsDiagnostics(context: Context) {
    private val app = context.applicationContext
    suspend fun inspect(): String {
        if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
            return "SIM 확인에 전화 상태 권한이 필요합니다"
        val subscriptions = try { app.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty() }
        catch (_: Exception) { return "SIM 목록을 확인할 수 없습니다" }
        if (subscriptions.isEmpty()) return "활성 SIM 없음 · IMS 등록 미확인"
        return subscriptions.joinToStringDeferred { sub ->
            val state = CompletableDeferred<String>()
            val callback = object : RegistrationManager.RegistrationCallback() {
                override fun onRegistered(imsTransportType: Int) { state.complete("등록됨 · 전송 유형 $imsTransportType") }
                override fun onRegistering(imsTransportType: Int) { state.complete("등록 중 · 전송 유형 $imsTransportType") }
                override fun onUnregistered(info: ImsReasonInfo) { state.complete("미등록 · 사유 코드 ${info.code}") }
            }
            var manager: ImsMmTelManager? = null
            var registered = false
            val result = try {
                val service = app.getSystemService(ImsManager::class.java) ?: error("IMS unavailable")
                val active = service.getImsMmTelManager(sub.subscriptionId)
                manager = active
                active.registerImsRegistrationCallback(app.mainExecutor, callback)
                registered = true
                withTimeoutOrNull(2500) { state.await() } ?: "등록 상태 응답 없음"
            } catch (e: CancellationException) { throw e }
            catch (_: SecurityException) { "등록 상태 조회 권한 없음 (통신사 권한 또는 READ_PRECISE_PHONE_STATE 필요)" }
            catch (_: Exception) { "이 기기에서 IMS 상태 조회 불가" }
            finally { if (registered) try { manager?.unregisterImsRegistrationCallback(callback) } catch (_: Exception) { } }
            "SIM ${sub.simSlotIndex + 1}: $result"
        }
    }
    private suspend fun <T> List<T>.joinToStringDeferred(block: suspend (T) -> String): String {
        val lines = mutableListOf<String>(); for (entry in this) lines += block(entry); return lines.joinToString("\n")
    }
}
