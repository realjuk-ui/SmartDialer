package kr.smartdialer.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import kr.smartdialer.core.model.Direction
import kr.smartdialer.core.library.CallHistoryRules
import kr.smartdialer.platform.history.RecentCallerReader
import kr.smartdialer.platform.history.RecentCallerOptions
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Provider fixtures are permitted only on an emulator; delete only the rows created here. */
class RecentCallerReaderTest {
    @Test fun readsLatestSmsAndMmsWithoutMarkingReadOrMatchingAnotherCountry() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        assumeTrue(device.executeShellCommand("getprop ro.kernel.qemu").trim() == "1")
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.READ_SMS))
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.READ_CALL_LOG))
        assertTrue("Run with Smart Dialer selected as the default phone app", AppSetup.isDefault(context))
        val created = mutableListOf<String>()
        fun insert(uri: String, values: String): String {
            val output = device.executeShellCommand("content insert --uri $uri $values")
            assertFalse(output, output.contains("Error") || output.contains("Exception"))
            // New platform versions do not print the inserted URI. These dedicated-emulator
            // fixtures are inserted sequentially, so retrieve the newest row in that table.
            val query = device.executeShellCommand("content query --uri $uri --projection _id")
            val id = Regex("_id=(\\d+)").findAll(query).map { it.groupValues[1].toLong() }.maxOrNull()
            assertNotNull("uri=$uri insert=$output query=$query", id)
            val base = if (uri in listOf("content://sms/inbox", "content://sms/draft")) "content://sms"
                else if (uri == "content://mms/inbox") "content://mms" else uri
            if (!uri.endsWith("/addr") && !uri.endsWith("/part")) created += "$base --where _id=$id"
            return "$base/$id"
        }
        val now = System.currentTimeMillis()
        // Allow the emulator shell to create provider fixtures; the tested app stays read-only.
        device.executeShellCommand("appops set com.android.shell WRITE_SMS allow")
        try {
            insert("content://call_log/calls", "--bind number:s:+821000007926 --bind date:l:${now - 300000} --bind duration:l:21 --bind type:i:2")
            val sms = insert("content://sms/inbox", "--bind address:s:+821000007926 --bind date:l:${now - 60000} --bind body:s:Latest_sms --bind read:i:0 --bind seen:i:0")
            insert("content://sms/inbox", "--bind address:s:+101000007926 --bind date:l:${now - 30000} --bind body:s:Other_country")
            insert("content://sms", "--bind address:s:01000007926 --bind date:l:${now - 20000} --bind body:s:Draft --bind type:i:3")
            val reader = RecentCallerReader(context)
            val first = reader.read("010-0000-7926", now)
            if (first.callAtMs == null) {
                fun dump(uri: Uri, selection: String? = null, args: Array<String>? = null): String =
                    context.contentResolver.query(uri, arrayOf("number", "date"), selection, args, null)?.use { rows ->
                        buildList { while (rows.moveToNext()) add("${rows.getString(0)}:${rows.getLong(1)}:${CallHistoryRules.sameNumber("01000007926", rows.getString(0))}") }.toString()
                    } ?: "null cursor"
                fail("$first root=${dump(CallLog.Calls.CONTENT_URI)} filtered=${dump(Uri.withAppendedPath(CallLog.Calls.CONTENT_FILTER_URI, Uri.encode("+821000007926")), "date < ?", arrayOf(now.toString()))} package=${context.applicationContext.packageName}")
            }
            assertEquals(first.toString(), now - 300000, first.callAtMs)
            assertEquals(Direction.OUTGOING, first.callDirection)
            assertEquals(first.toString(), "Latest_sms", first.messageBody)
            assertEquals(now - 60000, first.messageAtMs)
            val metadata = reader.read("01000007926", now, RecentCallerOptions(showCall = false, showMessageBody = false))
            assertNull(metadata.callAtMs); assertNull(metadata.callNotice)
            assertEquals(now - 60000, metadata.messageAtMs); assertNull(metadata.messageBody)
            val callOnly = reader.read("01000007926", now, RecentCallerOptions(showMessage = false))
            assertEquals(first.callAtMs, callOnly.callAtMs)
            assertNull(callOnly.messageAtMs); assertNull(callOnly.messageNotice); assertNull(callOnly.messageBody)
            context.contentResolver.query(Uri.parse(sms), arrayOf("read", "seen"), null, null, null)!!.use { rows ->
                assertTrue(rows.moveToFirst()); assertEquals(0, rows.getInt(0)); assertEquals(0, rows.getInt(1))
            }
            val mms = insert("content://mms/inbox", "--bind date:l:${(now - 10000) / 1000} --bind msg_box:i:1 --bind m_type:i:132 --bind read:i:0")
            insert("$mms/addr", "--bind address:s:+821000007926 --bind type:i:137 --bind charset:i:106")
            insert("$mms/part", "--bind ct:s:text/plain --bind text:s:Latest_mms --bind seq:i:0 --bind chset:i:106")
            val second = reader.read("01000007926", now)
            assertEquals(second.toString(), "Latest_mms", second.messageBody)
            assertEquals((now - 10000) / 1000 * 1000, second.messageAtMs)
            val mmsMetadata = reader.read("01000007926", now, RecentCallerOptions(showMessageBody = false))
            assertEquals(second.messageAtMs, mmsMetadata.messageAtMs); assertNull(mmsMetadata.messageBody)
            context.contentResolver.query(Uri.parse(mms), arrayOf("read"), null, null, null)!!.use { rows ->
                assertTrue(rows.moveToFirst()); assertEquals(0, rows.getInt(0))
            }
        } finally {
            created.asReversed().forEach { device.executeShellCommand("content delete --uri $it") }
            device.executeShellCommand("appops set com.android.shell WRITE_SMS default")
        }
    }
}
