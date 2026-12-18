package kr.smartdialer.platform.state

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.telecom.TelecomManager
import kr.smartdialer.core.model.RuntimeState
import kr.smartdialer.platform.calling.TelecomCallRegistry

class AndroidRuntimeState(context: Context) {
    private val app = context.applicationContext
    @Volatile var foreground = false
    fun snapshot(): RuntimeState {
        val power = app.getSystemService(PowerManager::class.java)
        val battery = app.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        var known = false
        var count = TelecomCallRegistry.calls.value.size
        if (app.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED) {
            try { val telecom = app.getSystemService(TelecomManager::class.java); if (telecom != null) { count = maxOf(count, if (telecom.isInCall) 1 else 0); known = true } } catch (_: Exception) { }
        }
        val unlocked = app.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked == false
        return RuntimeState(known, count, foreground, power?.isInteractive == true && unlocked, charging,
            !charging && (level < 0 || scale <= 0 || level * 100 / scale < 15), (power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_SEVERE) >= PowerManager.THERMAL_STATUS_SEVERE)
    }
}
