package kr.smartdialer.app

import android.Manifest
import android.content.*
import android.provider.ContactsContract
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import kotlinx.coroutines.runBlocking
import kr.smartdialer.data.db.SummaryEntity
import org.junit.*
import org.junit.Assert.*

/** Fixture contacts and clipboard assertions run only on the disposable emulator. */
class SummaryAndFavoritesTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val device get() = UiDevice.getInstance(instrumentation)
    @Before fun prepare() {
        Assume.assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        context.getSharedPreferences(AppSetup.PREFS, 0).edit().putBoolean("seen", true).commit()
    }
    private fun text(value: String) = device.wait(Until.findObject(By.text(value)), 8000) ?: run {
        val root = context.getExternalFilesDir(null)!!
        device.takeScreenshot(java.io.File(root, "qa-failure.png"))
        device.dumpWindowHierarchy(java.io.File(root, "qa-failure.xml"))
        error("Missing UI text: $value; visible=" + device.findObjects(By.clazz("android.widget.TextView")).map { it.text }.take(12))
    }
    private fun scrollTo(value: String) {
        if (!device.hasObject(By.text(value))) UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text(value))
    }
    @Test fun storedSummaryIsReadableAndCopiesPlainTextWithCollapsedEvidence() {
        val payload = """{"highlights":[{"text":"검토 일정 합의","evidence":[{"segmentIndex":0,"quote":"다음 주에 검토합시다"}]}],"details":[{"text":"자료 범위 확인","evidence":[]}]}"""
        val summary = SummaryEntity("qa", "qa-source", 1, "Gemini Nano", "qa", "GENERAL", payload, null, "COMPLETED", 1)
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use { scenario ->
            scenario.onActivity { activity -> activity.setContent { SmartDialerTheme { Surface {
                Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState())) {
                    SummaryCard(summary, listOf(SummaryPresentation.action("자료 보내기", null, null, "[]")))
                }
            } } } }
            text("핵심 요약"); text("상세 내용"); text("후속 조치")
            assertFalse(device.hasObject(By.textContains("\"highlights\"")))
            assertFalse(device.hasObject(By.textContains("\"segmentIndex\"")))
            assertFalse(device.hasObject(By.textContains("다음 주에 검토합시다")))
            text("원문 근거 보기").click()
            assertNotNull(device.wait(Until.findObject(By.textContains("다음 주에 검토합시다")), 5000))
            scrollTo("요약 복사"); text("요약 복사").click(); instrumentation.waitForIdleSync()
            val clip = context.getSystemService(android.content.ClipboardManager::class.java).primaryClip!!.getItemAt(0).text.toString()
            assertTrue(clip.contains("검토 일정 합의")); assertTrue(clip.contains("자료 보내기"))
            assertFalse(clip.contains("segmentIndex")); assertFalse(clip.contains("highlights"))
        }
    }
    @Test fun recordingModelManagementOpensAiSettingsAndReturnsToRecording() {
        ActivityScenario.launch<RecordingDetailActivity>(Intent(context, RecordingDetailActivity::class.java).putExtra("recording", "qa-navigation")).use {
            scrollTo("AI 지원 / 모델 관리"); text("AI 지원 / 모델 관리").click()
            text("AI 전사 및 요약")
            assertFalse(device.hasObject(By.text("SHIZUKU 설정")))
            text("음성 전사 설정").click(); text("Whisper small 다운로드")
            device.pressBack(); text("AI 전사 및 요약")
            text("AI 요약 설정").click(); text("요약 지원 상태")
            device.pressBack(); text("AI 전사 및 요약")
            device.pressBack(); text("AI 지원 / 모델 관리")
        }
    }
    @Test fun nativePickerSelectsExactNumberForIndependentFavoriteAndSpeedDial() = runBlocking<Unit> {
        val graph = (context.applicationContext as DialerApplication).graph
        var rawId: Long? = null
        try {
            instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.WRITE_CONTACTS, Manifest.permission.READ_CONTACTS)
            val ops = arrayListOf(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI).withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE).withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, "QA 연락처").build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE).withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, "+12025550101").withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE).build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE).withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, "+12025550102").withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_WORK).build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0).withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE).withValue(ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS, "서울특별시 QA 주소 123").build()
            )
            rawId = ContentUris.parseId(context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)[0].uri!!)
            instrumentation.uiAutomation.dropShellPermissionIdentity()
            val directory = graph.contacts.directory("", null)
            check(directory is kr.smartdialer.core.model.Outcome.Ok)
            val localAccount = directory.value.accounts.first { it.name == null && it.type == null && it.dataSet == null }
            val localDirectory = graph.contacts.directory("QA 연락처", setOf(localAccount.key))
            check(localDirectory is kr.smartdialer.core.model.Outcome.Ok)
            assertTrue(localDirectory.value.contacts.any { "+12025550102" in it.numbers })
            val hiddenDirectory = graph.contacts.directory("", emptySet())
            check(hiddenDirectory is kr.smartdialer.core.model.Outcome.Ok)
            assertTrue(hiddenDirectory.value.contacts.isEmpty())
            fun pickNumber(ending: String) {
                var row = device.wait(Until.findObject(By.textContains(ending)), 8000)
                if (row == null) {
                    checkNotNull(device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("QA\\s*연락처"))), 5000)).click()
                    row = device.wait(Until.findObject(By.textContains(ending)), 5000)
                }
                checkNotNull(row) { "Number choice missing" }.click()
            }
            ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java).putExtra("tab", 0)).use {
                text("편집").click(); text("즐겨찾기 추가").click(); pickNumber("0102")
                text("영상통화 바로 연결").click(); text("저장").click()
                text("해제")
                assertEquals("+12025550102", graph.favorites.list().single().normalizedNumber)
                assertEquals(kr.smartdialer.core.ports.FavoriteCallAction.VIDEO, graph.favorites.list().single().callAction)
                assertTrue(graph.speedDials.list().isEmpty())
                scrollTo("단축번호 관리"); text("단축번호 관리").click()
                val slot = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!
                slot.text = "8"
                scrollTo("연락처에서 번호 선택"); text("연락처에서 번호 선택").click(); pickNumber("0101")
                scrollTo("단축번호 저장"); text("단축번호 저장").click()
                val deadline = android.os.SystemClock.uptimeMillis() + 6000
                while (graph.speedDials.list().isEmpty() && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(50)
                assertEquals("+12025550101", graph.speedDials.list().single().normalizedNumber)
                assertNotNull(graph.speedDials.list().single().contactLookupKey)
                assertEquals("+12025550102", graph.favorites.list().single().normalizedNumber)
                val details = kr.smartdialer.platform.contacts.ContactCardReader(context).read(graph.favorites.list().single().contactLookupKey!!)
                assertTrue(details is kr.smartdialer.core.model.Outcome.Ok)
                val card = when (details) {
                    is kr.smartdialer.core.model.Outcome.Ok -> details.value
                    is kr.smartdialer.core.model.Outcome.Err -> error(details.problem.reason)
                }
                assertEquals(2, card.numbers.size)
                assertEquals(listOf("서울특별시 QA 주소 123"), card.addresses)
                text("연락처").click()
                device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)!!.text = "QA 연락처"
                text("QA 연락처").click()
                text("편집 · 사진/주소 추가")
                assertEquals(1, device.findObjects(By.text("전화")).size)
                assertEquals(1, device.findObjects(By.text("문자")).size)
                assertEquals(1, device.findObjects(By.text("영상통화")).size)
                text("+12025550102").click()
                text("선택한 번호: +12025550102")
                text("주 번호로 저장").click()
                text("닫기").click()
                text("QA 연락처").click()
                text("선택한 번호: +12025550102")
                text("+12025550101").click()
                text("선택한 번호: +12025550101")
                assertEquals("+12025550102", ContactPrimaryNumbers(context).saved(graph.favorites.list().single().contactLookupKey!!))
                scrollTo("서울특별시 QA 주소 123")
                text("닫기").click()
            }
        } finally {
            graph.favorites.list().firstOrNull { it.normalizedNumber == "+12025550102" }?.contactLookupKey?.let {
                context.getSharedPreferences("contact_primary_numbers", 0).edit().remove(it).commit()
            }
            graph.favorites.remove("+12025550102"); graph.speedDials.remove(8)
            instrumentation.uiAutomation.adoptShellPermissionIdentity(Manifest.permission.WRITE_CONTACTS)
            rawId?.let { context.contentResolver.delete(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, it), null, null) }
            instrumentation.uiAutomation.dropShellPermissionIdentity()
        }
    }
}
