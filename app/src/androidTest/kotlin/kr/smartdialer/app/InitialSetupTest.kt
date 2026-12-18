package kr.smartdialer.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InitialSetupTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)

    @Test fun requiredPermissionsIncludeContactsAndRespectNotificationApiLevel() {
        assertTrue(AppSetup.permissions(31).any { it.first == Manifest.permission.READ_CONTACTS })
        assertFalse(AppSetup.permissions(31).any { it.first == Manifest.permission.POST_NOTIFICATIONS })
        assertTrue(AppSetup.permissions(33).any { it.first == Manifest.permission.POST_NOTIFICATIONS })
        assertEquals(7, AppSetup.permissions(33).map { it.first }.distinct().size)
    }
    @Test fun defaultPhoneEntryInSettingsOpensSystemSelection() {
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use {
            device.wait(Until.hasObject(By.text("IMS 등록 상태")), 5000)
            UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text("기본 전화 앱으로 설정"))
            val entry = device.wait(Until.findObject(By.text("기본 전화 앱으로 설정")), 5000)
            assertNotNull(entry)
            val alreadyDefault = AppSetup.isDefault(context)
            entry.click()
            if(!alreadyDefault) {
                assertTrue(device.wait(Until.hasObject(By.pkg(java.util.regex.Pattern.compile(".*permissioncontroller"))), 5000))
                device.pressBack()
            }
            assertTrue(device.wait(Until.hasObject(By.pkg(context.packageName)), 5000))
            assertEquals("Cancelling the role request must preserve the actual default app", alreadyDefault, AppSetup.isDefault(context))
        }
    }
    @Test fun setupRunsOnceForLauncherButDoesNotInterruptDialIntents() {
        val prefs = context.getSharedPreferences(AppSetup.PREFS, 0)
        val old = prefs.getBoolean("seen", false)
        try {
            prefs.edit().putBoolean("seen", false).commit()
            assertTrue(AppSetup.shouldStart(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)))
            assertFalse(AppSetup.shouldStart(context, Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:123"))))
            assertFalse(AppSetup.shouldStart(context, Intent(context, MainActivity::class.java)))
            prefs.edit().putBoolean("seen", true).commit()
            assertFalse(AppSetup.shouldStart(context, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)))
        } finally { prefs.edit().putBoolean("seen", old).commit() }
    }
    @Test fun firstLaunchRequestsSetupAndRespectsDenialWithoutPromptLoop() {
        val prefs = context.getSharedPreferences(AppSetup.PREFS, 0)
        val old = prefs.getBoolean("seen", false)
        val before = AppSetup.permissions().associate { it.first to context.checkSelfPermission(it.first) }
        val launcher = Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        try {
            prefs.edit().putBoolean("seen", false).commit()
            ActivityScenario.launch<MainActivity>(launcher).use {
                val finished = By.text("기본 앱 지정 및 필요한 권한 요청").enabled(true)
                var completed = false
                repeat(25) {
                    if(completed) return@repeat
                    val pkg = device.currentPackageName.orEmpty()
                    when {
                        pkg.endsWith("permissioncontroller") -> {
                            val deny = device.findObject(By.res(pkg, "permission_deny_button")) ?: device.findObject(By.res(pkg, "permission_deny_and_dont_ask_again_button"))
                            if(deny != null) deny.click() else device.pressBack()
                        }
                        pkg == "com.android.settings" -> device.pressBack()
                        else -> completed = device.wait(Until.hasObject(finished), 1000)
                    }
                }
                assertTrue("Setup must return without repeatedly reopening denied prompts", completed)
                assertTrue(prefs.getBoolean("seen", false))
                before.filterValues { value -> value != PackageManager.PERMISSION_GRANTED }.forEach { (permission, _) -> assertNotEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(permission)) }
                val back = device.wait(Until.findObject(By.desc("이전 화면")), 3000)
                assertNotNull(back); back.click()
                assertNotNull(device.wait(Until.findObject(By.desc("음성 발신")), 5000))
            }
            ActivityScenario.launch<MainActivity>(launcher).use {
                assertNotNull(device.wait(Until.findObject(By.desc("음성 발신")), 5000))
                assertFalse(device.hasObject(By.text("Smart Dialer 시작하기")))
            }
        } finally { prefs.edit().putBoolean("seen", old).commit() }
    }
}
