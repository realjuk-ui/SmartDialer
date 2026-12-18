/*
 * Adapted from Pixel IMS 1.3.2 Moder.kt / BrokerInstrumentation.kt (GPL-3.0).
 * Commit 0b4b5fef31e4e4904eece60bdb360ea3111ac3aa.
 * See licenses/PixelIMS-GPL-3.0.txt and licenses/PixelIMS-NOTICE.md.
 * Changes: app-owned Binder bridge, limited permissions, callback and timeout.
 */
package kr.smartdialer.platform.shizuku

import android.content.ComponentName
import android.os.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal object ImsConfigBroker {
    const val PACKAGE = "kr.smartdialer.app"
    const val CLASS = "kr.smartdialer.app.ims.PixelImsBrokerInstrumentation"
    fun apply(service: IDebugService, subId: Int, changes: Bundle) {
        val latch = CountDownLatch(1)
        var result: Bundle? = null
        val receiver = object : ResultReceiver(null) {
            override fun onReceiveResult(code: Int, data: Bundle?) { result = data; latch.countDown() }
        }
        // Send a framework ResultReceiver, not the app subclass (framework Bundle loader cannot load it).
        val parcel = Parcel.obtain()
        val transport = try {
            receiver.writeToParcel(parcel, 0); parcel.setDataPosition(0)
            ResultReceiver.CREATOR.createFromParcel(parcel)
        } finally { parcel.recycle() }
        val arguments = Bundle().apply {
            putInt("subId", subId); putBundle("changes", Bundle(changes))
            putBinder("permissionService", service.asBinder()); putParcelable("result", transport)
        }
        val manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
        val automation = Class.forName("android.app.UiAutomationConnection").getDeclaredConstructor().newInstance()
        val method = manager.javaClass.methods.first { it.name == "startInstrumentation" && it.parameterTypes.size == 8 }.apply { isAccessible = true }
        // Upstream INSTR_FLAG_NO_RESTART (8): do not restart the dialer for an IMS edit.
        val started = method.invoke(manager, ComponentName(PACKAGE, CLASS), null, 8, arguments, null, automation, Process.myUid() / 100000, null) as Boolean
        check(started) { "IMS broker를 시작하지 못했습니다" }
        check(latch.await(15, TimeUnit.SECONDS)) { "IMS broker 응답 시간 초과" }
        val response = result ?: error("IMS broker 결과 없음")
        if (response.containsKey("error")) error(response.getString("error").orEmpty())
        check(response.getBoolean("applied")) { "IMS broker 적용 결과 미확인" }
    }
}
