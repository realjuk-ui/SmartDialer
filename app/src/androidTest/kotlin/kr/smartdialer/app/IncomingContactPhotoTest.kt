package kr.smartdialer.app

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.ContactsContract as Contacts
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kr.smartdialer.app.calling.*
import kr.smartdialer.platform.contacts.ContactPhotoReader
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Local emulator fixture only; no real incoming call or user contact changes. */
class IncomingContactPhotoTest {
    @Test fun contactProviderPhotoAppearsOnIncomingAndCheckboxDisablesIt() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        val graph = (context.applicationContext as DialerApplication).graph
        val prefs = context.getSharedPreferences("features", 0)
        val hadKey = prefs.contains(INCOMING_CONTACT_PHOTO)
        val before = prefs.getBoolean(INCOMING_CONTACT_PHOTO, true)
        var rawId: Long? = null
        graph.diagnosticsOnly = true
        try {
            val bitmap = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                drawColor(Color.rgb(45, 105, 175))
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                drawCircle(320f, 240f, 100f, paint)
                drawOval(130f, 370f, 510f, 690f, paint)
            }
            val bytes = java.io.ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            inst.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_CONTACTS)
            val ops = arrayListOf(
                ContentProviderOperation.newInsert(Contacts.RawContacts.CONTENT_URI).withValue(Contacts.RawContacts.ACCOUNT_TYPE, null).withValue(Contacts.RawContacts.ACCOUNT_NAME, null).build(),
                ContentProviderOperation.newInsert(Contacts.Data.CONTENT_URI).withValueBackReference(Contacts.Data.RAW_CONTACT_ID, 0).withValue(Contacts.Data.MIMETYPE, Contacts.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE).withValue(Contacts.CommonDataKinds.StructuredName.DISPLAY_NAME, "사진 테스트 연락처").build(),
                ContentProviderOperation.newInsert(Contacts.Data.CONTENT_URI).withValueBackReference(Contacts.Data.RAW_CONTACT_ID, 0).withValue(Contacts.Data.MIMETYPE, Contacts.CommonDataKinds.Phone.CONTENT_ITEM_TYPE).withValue(Contacts.CommonDataKinds.Phone.NUMBER, "+12025550193").build(),
                ContentProviderOperation.newInsert(Contacts.Data.CONTENT_URI).withValueBackReference(Contacts.Data.RAW_CONTACT_ID, 0).withValue(Contacts.Data.MIMETYPE, Contacts.CommonDataKinds.Photo.CONTENT_ITEM_TYPE).withValue(Contacts.CommonDataKinds.Photo.PHOTO, bytes).build(),
            )
            rawId = ContentUris.parseId(context.contentResolver.applyBatch(Contacts.AUTHORITY, ops)[0].uri!!)
            inst.uiAutomation.dropShellPermissionIdentity()
            val photo = ContactPhotoReader(context).read("+12025550193")
            assertNotNull(photo)
            assertTrue(photo!!.width <= 1600 && photo.height <= 1600)
            assertNull(ContactPhotoReader(context).read("+12025550194"))
            prefs.edit().remove(INCOMING_CONTACT_PHOTO).commit()
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 4)).use { screen ->
                screen.onActivity { activity -> activity.setContent { SmartDialerTheme(darkBackground = true) {
                    CallScreen(CallScreenState("사진 테스트 연락처", "+12025550193", "수신 중", incoming = true,
                        contactPhoto = incomingContactPhoto("photo-test", "+12025550193", true),
                        recentCall = "어제 오후 6:00 · 수신", recentMessage = "오늘 오후 2:00 · 도착하면 연락 주세요."), {}, {})
                } } }
                val photoView = device.wait(Until.findObject(By.desc("연락처 사진")), 8000)
                assertNotNull(photoView)
                val diameter = (176 * context.resources.displayMetrics.density).toInt()
                assertTrue(kotlin.math.abs(photoView!!.visibleBounds.width() - diameter) <= 2)
                assertTrue(kotlin.math.abs(photoView.visibleBounds.height() - diameter) <= 2)
                assertTrue(device.hasObject(By.desc("응답")))
                assertTrue(device.hasObject(By.desc("거절")))
                val folder = java.io.File(context.getExternalFilesDir(null), "verification").apply { mkdirs() }
                device.takeScreenshot(java.io.File(folder, "incoming-photo-0.11.36.png"))
                inst.runOnMainSync { prefs.edit().putBoolean(INCOMING_CONTACT_PHOTO, false).commit() }
                assertTrue(device.wait(Until.gone(By.desc("연락처 사진")), 5000))
                inst.runOnMainSync { prefs.edit().putBoolean(INCOMING_CONTACT_PHOTO, true).commit() }
                assertNotNull(device.wait(Until.findObject(By.desc("연락처 사진")), 5000))
            }
            ActivityScenario.launch<FeaturesActivity>(Intent(context, FeaturesActivity::class.java).putExtra("section", "call_alerts")).use {
                val label = device.wait(Until.findObject(By.text("수신 화면에 연락처 사진 표시")), 8000)
                assertNotNull(label)
                label!!.click()
                inst.waitForIdleSync()
                assertFalse(prefs.getBoolean(INCOMING_CONTACT_PHOTO, true))
            }
        } finally {
            graph.diagnosticsOnly = false
            if (hadKey) prefs.edit().putBoolean(INCOMING_CONTACT_PHOTO, before).commit() else prefs.edit().remove(INCOMING_CONTACT_PHOTO).commit()
            inst.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.WRITE_CONTACTS)
            rawId?.let { context.contentResolver.delete(ContentUris.withAppendedId(Contacts.RawContacts.CONTENT_URI, it), null, null) }
            inst.uiAutomation.dropShellPermissionIdentity()
        }
    }
}
