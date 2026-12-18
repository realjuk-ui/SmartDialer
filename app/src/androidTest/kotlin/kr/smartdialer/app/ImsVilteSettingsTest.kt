package kr.smartdialer.app

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.telephony.SubscriptionManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import kr.smartdialer.platform.ims.ImsOptionSchema
import org.junit.Assert.*
import org.junit.Test

class ImsVilteSettingsTest {
    private fun reveal(device: UiDevice, text: String) {
        repeat(3) { device.findObject(By.scrollable(true))?.fling(Direction.UP) }
        repeat(24) {
            if (device.hasObject(By.text(text))) return
            device.findObject(By.scrollable(true)).scroll(Direction.DOWN, 0.35f)
            device.waitForIdle()
        }
        fail("Text not visible after scrolling: $text")
    }
    private fun openExpert(device: UiDevice) {
        reveal(device, "Expert Mode · ViLTE")
        assertFalse(device.hasObject(By.text("기본값으로 초기화")))
        val header = device.findObject(By.text("Expert Mode · ViLTE"))
        val agentLabels = device.findObjects(By.text("IMS USER AGENT"))
        assertTrue("Expert Mode must be below User Agent", agentLabels.any { it.visibleBounds.bottom <= header.visibleBounds.top })
        header.click()
    }
    private val expected = linkedMapOf(
        "carrier_volte_available_bool" to true,
        "carrier_vt_available_bool" to true,
        "ignore_data_enabled_changed_for_video_calls" to true,
        "support_video_conference_call_bool" to false,
        "ims.support_video_pause_bool" to false,
        "video_call_data_usage_enable_bool" to true
    )

    @Test fun booleanPresetRoundTripAndStrictTypes() {
        val preset = ImsOptionSchema.viltePreset()
        assertEquals(expected.keys, preset.keySet())
        val actual = ImsOptionSchema.read(ImsOptionSchema.patch(preset))
        expected.forEach { (key, value) ->
            assertTrue(actual.get(key) is Boolean)
            assertEquals(value, actual.getBoolean(key))
            val invalid = Bundle(preset).apply { putString(key, value.toString()) }
            assertThrows(IllegalArgumentException::class.java) { ImsOptionSchema.patch(invalid) }
        }
        assertTrue(ImsOptionSchema.matches(actual, preset))
        actual.remove("support_video_conference_call_bool")
        assertFalse("Missing false must not pass verification", ImsOptionSchema.matches(actual, preset))
    }

    @Test fun defaultsRespectPreviouslySavedChoices() {
        assertTrue(ImsOptionSchema.matches(ImsOptionSchema.vilteDefaults(Bundle()), ImsOptionSchema.viltePreset()))
        val saved = Bundle().apply { putBoolean(ImsOptionSchema.VT, false); putString(ImsOptionSchema.AGENT, "Keep UA") }
        val initial = ImsOptionSchema.vilteDefaults(saved)
        assertFalse(initial.containsKey(ImsOptionSchema.VT))
        assertFalse(initial.containsKey(ImsOptionSchema.AGENT))
        assertEquals(5, initial.size())
        assertTrue(ImsOptionSchema.viltePreset().getBoolean(ImsOptionSchema.VT))
        assertEquals("Keep UA", saved.getString(ImsOptionSchema.AGENT))
    }

    private fun isolatedProfileTest(block: (Context) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "vilte_test_${System.nanoTime()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(file, mode)
        }
        try { block(context) } finally { base.deleteSharedPreferences(file) }
    }

    @Test fun savesOnlyVerifiedRequestsAndRetainsPreviousOverrides() = isolatedProfileTest { context ->
        val preset = ImsOptionSchema.viltePreset()
        val actual = Bundle(preset).apply { putBoolean("vonr_enabled_bool", false) }
        ImsProfiles.remember(context, 1, actual, actual, preset)
        val saved = ImsProfiles.overrides(context, 1)
        assertEquals(expected.keys, saved.keySet())
        assertTrue(ImsOptionSchema.matches(saved, preset))
        val later = Bundle().apply { putBoolean("vonr_enabled_bool", true) }
        ImsProfiles.remember(context, 1, actual, Bundle(actual).apply { putAll(later) }, later)
        assertTrue(ImsOptionSchema.matches(ImsProfiles.overrides(context, 1), preset))
        assertTrue(ImsProfiles.overrides(context, 1).getBoolean("vonr_enabled_bool"))
        assertTrue(ImsProfiles.overrides(context, 2).isEmpty)
        val missingFalse = Bundle(actual).apply { remove("support_video_conference_call_bool") }
        assertThrows(IllegalArgumentException::class.java) { ImsProfiles.remember(context, 2, actual, missingFalse, preset) }
        val error = Bundle(actual).apply { putString("error", "permission denied") }
        assertThrows(IllegalArgumentException::class.java) { ImsProfiles.remember(context, 2, actual, error, preset) }
        assertTrue(ImsProfiles.overrides(context, 2).isEmpty)
    }

    @Test fun extendsLegacyBaselineWithoutOverwritingOriginals() = isolatedProfileTest { context ->
        val old = Bundle().apply { putBoolean(ImsOptionSchema.VOLTE, false) }
        ImsProfiles.capture(context, 1, old)
        val current = Bundle().apply {
            putBoolean(ImsOptionSchema.VOLTE, true)
            putBoolean(ImsOptionSchema.IGNORE_VIDEO_DATA_CHANGE, false)
            putBoolean(ImsOptionSchema.VIDEO_CONFERENCE, true)
        }
        ImsProfiles.capture(context, 1, current)
        val store = context.getSharedPreferences("ims_profiles", 0)
        val baseline = org.json.JSONObject(store.getString("baseline_1", "{}")!!)
        assertFalse(baseline.getBoolean(ImsOptionSchema.VOLTE))
        assertFalse(baseline.getBoolean(ImsOptionSchema.IGNORE_VIDEO_DATA_CHANGE))
        assertTrue(baseline.getBoolean(ImsOptionSchema.VIDEO_CONFERENCE))
        ImsProfiles.capture(context, 1, Bundle(current).apply {
            putBoolean(ImsOptionSchema.IGNORE_VIDEO_DATA_CHANGE, true)
            putBoolean(ImsOptionSchema.VIDEO_CONFERENCE, false)
        })
        assertEquals(baseline.toString(), org.json.JSONObject(store.getString("baseline_1", "{}")!!).toString())
    }

    @Test fun addingExtrasPreservesFreshExistingValuesAndUserAgent() {
        val before = Bundle().apply {
            putBoolean(ImsOptionSchema.VOLTE, true)
            putBoolean(ImsOptionSchema.VT, false)
            putBoolean(ImsOptionSchema.IGNORE_VIDEO_DATA_CHANGE, false)
            putBoolean(ImsOptionSchema.VIDEO_CONFERENCE, true)
            putString(ImsOptionSchema.AGENT, "Existing IMS User Agent")
        }
        val extras = ImsOptionSchema.videoExtrasPreset()
        val request = ImsOptionSchema.withPreservedVilteSettings(extras, before)
        assertTrue(ImsOptionSchema.matches(request, before))
        assertTrue(ImsOptionSchema.matches(request, extras))
        assertEquals(7, request.size())
        assertEquals(2, extras.size())
        assertFalse(before.containsKey(ImsOptionSchema.VIDEO_PAUSE))
        val explicit = Bundle(extras).apply { putBoolean(ImsOptionSchema.VT, true); putString(ImsOptionSchema.AGENT, "Edited UA") }
        val changed = ImsOptionSchema.withPreservedVilteSettings(explicit, before)
        assertTrue(changed.getBoolean(ImsOptionSchema.VT))
        assertEquals("Edited UA", changed.getString(ImsOptionSchema.AGENT))
        assertTrue(ImsOptionSchema.matches(ImsOptionSchema.read(ImsOptionSchema.patch(request)), request))
    }

    @Test fun emulatorCarrierOverrideRoundTrip() = isolatedProfileTest { isolated ->
        org.junit.Assume.assumeTrue(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity("android.permission.MODIFY_PHONE_STATE", "android.permission.READ_PRIVILEGED_PHONE_STATE", "android.permission.READ_PHONE_STATE")
        try {
            val sub = context.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty().first().subscriptionId
            val manager = context.getSystemService(android.telephony.CarrierConfigManager::class.java)
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("Landroid/telephony/CarrierConfigManager;")
            val method = android.telephony.CarrierConfigManager::class.java.getDeclaredMethod("overrideConfig", Int::class.javaPrimitiveType,
                android.os.PersistableBundle::class.java, Boolean::class.javaPrimitiveType).apply { isAccessible = true }
            val before = ImsOptionSchema.read(manager.getConfigForSubId(sub)!!)
            val requested = ImsOptionSchema.withPreservedVilteSettings(ImsOptionSchema.viltePreset(), before)
            try {
                method.invoke(manager, sub, ImsOptionSchema.patch(requested), false)
                var actual = Bundle()
                for (attempt in 0 until 50) {
                    actual = ImsOptionSchema.read(manager.getConfigForSubId(sub)!!)
                    if (ImsOptionSchema.matches(actual, requested)) break
                    Thread.sleep(100)
                }
                assertTrue("Emulator CarrierConfig did not return the requested values", ImsOptionSchema.matches(actual, requested))
                ImsProfiles.remember(isolated, sub, before, actual, requested)
                assertTrue(ImsOptionSchema.matches(ImsProfiles.overrides(isolated, sub), requested))
            } finally {
                // This test runs only in a disposable emulator, with no pre-existing user overrides.
                method.invoke(manager, sub, null, false)
            }
        } finally { automation.dropShellPermissionIdentity() }
    }

    @Test fun expertSearchAndUnsavedOverrideListAreVisible() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val activity = instrumentation.startActivitySync(Intent(context, ImsSettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        try {
            val device = UiDevice.getInstance(instrumentation)
            assertTrue(device.wait(Until.hasObject(By.text("IMS 설정")), 10000))
            openExpert(device)
            val editor = By.clazz("android.widget.EditText").enabled(true)
            for (attempt in 0 until 20) {
                if (device.hasObject(editor)) break
                device.findObject(By.scrollable(true)).scroll(Direction.DOWN, 0.35f)
            }
            assertTrue(device.hasObject(editor))
            reveal(device, "기본값으로 초기화")
            device.findObject(editor).text = "support_video_conference_call_bool"
            device.waitForIdle()
            device.findObject(By.scrollable(true)).fling(Direction.UP)
            device.waitForIdle()
            reveal(device, "다자간 영상통화 지원")
            assertTrue(device.hasObject(By.text("다자간 영상통화 지원")))
            assertFalse(device.hasObject(By.text("ignore_data_enabled_changed_for_video_calls")))
            reveal(device, "사용자 오버라이드 (Override)")
            reveal(device, "이 앱에서 저장한 오버라이드가 없습니다")
            assertTrue(device.hasObject(By.text("이 앱에서 저장한 오버라이드가 없습니다")))
            reveal(device, "Expert Mode · ViLTE")
            device.findObject(By.text("Expert Mode · ViLTE")).click()
            assertFalse(device.hasObject(By.text("기본값으로 초기화")))
        } catch (failure: Throwable) {
            val device = UiDevice.getInstance(instrumentation)
            device.takeScreenshot(java.io.File(context.getExternalFilesDir(null), "vilte-search-failure.png"))
            device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "vilte-search-failure.xml"))
            throw failure
        } finally { instrumentation.runOnMainSync { activity.finish() } }
    }

    @Test fun savedSevenKeysAreShownAfterOpeningSettings() {
        org.junit.Assume.assumeTrue(android.os.Build.HARDWARE in setOf("ranchu", "goldfish"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val sub = context.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty().first().subscriptionId
        val store = context.getSharedPreferences("ims_profiles", 0)
        val previous = store.all.toMap()
        var activity: android.app.Activity? = null
        try {
            val requested = ImsOptionSchema.viltePreset().apply { putString(ImsOptionSchema.AGENT, "Existing IMS User Agent") }
            ImsProfiles.remember(context, sub, requested, requested, requested)
            activity = instrumentation.startActivitySync(Intent(context, ImsSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val device = UiDevice.getInstance(instrumentation)
            assertTrue(device.wait(Until.hasObject(By.text("IMS 설정")), 10000))
            device.findObject(By.clazz("android.widget.RadioButton")).click()
            openExpert(device)
            reveal(device, "사용자 오버라이드 (Override)")
            reveal(device, "Existing IMS User Agent · 현재값 미조회")
            reveal(device, "video_call_data_usage_enable_bool")
            assertFalse(device.hasObject(By.text("이 앱에서 저장한 오버라이드가 없습니다")))
            assertEquals(7, ImsProfiles.overrides(context, sub).size())
            assertTrue(device.takeScreenshot(java.io.File(context.getExternalFilesDir(null), "vilte-overrides.png")))
        } catch (failure: Throwable) {
            val device = UiDevice.getInstance(instrumentation)
            device.takeScreenshot(java.io.File(context.getExternalFilesDir(null), "vilte-overrides-failure.png"))
            device.dumpWindowHierarchy(java.io.File(context.getExternalFilesDir(null), "vilte-overrides-failure.xml"))
            throw failure
        } finally {
            activity?.let { screen -> instrumentation.runOnMainSync { screen.finish() } }
            val edit = store.edit().clear()
            previous.forEach { (key, value) -> when (value) { is String -> edit.putString(key, value); is Int -> edit.putInt(key, value); is Boolean -> edit.putBoolean(key, value) } }
            check(edit.commit())
        }
    }
}
