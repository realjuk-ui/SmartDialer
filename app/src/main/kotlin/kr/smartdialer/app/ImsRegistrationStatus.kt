package kr.smartdialer.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import kotlinx.coroutines.*
import kr.smartdialer.platform.ims.ImsDiagnostics

suspend fun readImsRegistrationStatus(context: Context, graph: AppGraph): String = withContext(Dispatchers.IO) {
    if(context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
        return@withContext "IMS 등록 미확인 · 전화 상태 권한이 필요합니다"
    try {
        val subscriptions = context.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty()
        if(subscriptions.isEmpty()) return@withContext "활성 SIM 없음 · IMS 등록 미확인"
        val service = graph.debug.service() ?: return@withContext ImsDiagnostics(context).inspect()
        subscriptions.joinToString("\n") { sub ->
            val observed = service.imsRegistration(sub.subscriptionId)
            val text = when {
                observed.startsWith("IMS_REGISTERED ") -> "등록됨"
                observed.startsWith("IMS_REGISTERING ") -> "등록 중"
                observed.startsWith("IMS_NOT_REGISTERED ") -> "미등록"
                else -> "미확인 · 조회 권한 또는 OS API 확인 필요"
            }
            "SIM ${sub.simSlotIndex + 1} · ${sub.carrierName}: $text"
        }
    } catch(e: CancellationException) { throw e }
    catch (_: Exception) { "IMS 등록 미확인 · 권한 또는 연결을 확인하세요" }
}
