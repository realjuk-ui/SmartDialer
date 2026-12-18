/*
 * Adapted from Pixel IMS 1.3.2 BrokerInstrumentation.kt (GPL-3.0).
 * https://github.com/kyujin-cho/pixel-volte-patch/tree/1.3.2
 * Changes: temporary-only overrides, allowlisted input, both server modes,
 * limited delegation, explicit results and permission cleanup.
 */
package kr.smartdialer.app.ims

import android.app.Instrumentation
import android.os.*
import android.telephony.CarrierConfigManager
import kr.smartdialer.platform.ims.ImsOptionSchema
import kr.smartdialer.platform.shizuku.IDebugService
import org.lsposed.hiddenapibypass.HiddenApiBypass

class PixelImsBrokerInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        arguments?.classLoader = javaClass.classLoader
        val result = Bundle()
        val receiver = arguments?.getParcelable<ResultReceiver>("result")
        var delegated = false
        val service = arguments?.getBinder("permissionService")?.let(IDebugService.Stub::asInterface)
        try {
            require(arguments != null && service != null) { "권한 서버 요청 필요" }
            val subId = arguments.getInt("subId", -1)
            require(subId >= 0)
            val changes = arguments.getBundle("changes") ?: error("변경 항목 없음")
            require(!changes.isEmpty)
            val patch = ImsOptionSchema.patch(changes)
            service.adoptImsPermissions()
            delegated = true
            HiddenApiBypass.addHiddenApiExemptions("Landroid/telephony/CarrierConfigManager;")
            val manager = context.getSystemService(CarrierConfigManager::class.java)
            val method = CarrierConfigManager::class.java.getDeclaredMethod("overrideConfig", Int::class.javaPrimitiveType, PersistableBundle::class.java, Boolean::class.javaPrimitiveType)
            method.isAccessible = true
            // Nonpersistent is intentional; preserve the app's reboot policy on newer Pixel builds.
            method.invoke(manager, subId, patch, false)
            result.putBoolean("applied", true)
        } catch (error: Throwable) {
            result.putString("error", ImsOptionSchema.error(error))
        } finally {
            if (delegated) try { service?.dropImsPermissions() } catch (_: Exception) { result.putString("error", "IMS 임시 권한 회수 확인 실패") }
            receiver?.send(if (result.containsKey("error")) -1 else 0, result)
            finish(if (result.containsKey("error")) -1 else 0, result)
        }
    }
}
