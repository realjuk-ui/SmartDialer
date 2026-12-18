package kr.smartdialer.app

import android.os.Bundle
import android.telephony.SubscriptionManager
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kr.smartdialer.platform.ims.ImsOptionSchema
import org.junit.Assert.*
import org.junit.Test

class ImsSystemToggleTest {
    @Test fun toggleExpansionAndRestoreRoundTrip() {
        val original = Bundle().apply { putBoolean(ImsOptionSchema.VOLTE, true) }
        val expanded = ImsOptionSchema.withSystemVolteToggle(original)
        assertFalse(original.containsKey(ImsOptionSchema.HIDE_VOLTE))
        assertFalse(expanded.getBoolean(ImsOptionSchema.HIDE_VOLTE))
        assertTrue(expanded.getBoolean(ImsOptionSchema.EDITABLE_VOLTE))
        assertTrue(ImsOptionSchema.matches(ImsOptionSchema.read(ImsOptionSchema.patch(expanded)), expanded))
        val off = Bundle().apply { putBoolean(ImsOptionSchema.VOLTE, false) }
        assertFalse(ImsOptionSchema.withSystemVolteToggle(off, true).containsKey(ImsOptionSchema.HIDE_VOLTE))
        val baseline = Bundle().apply { putBoolean(ImsOptionSchema.HIDE_VOLTE, true); putBoolean(ImsOptionSchema.EDITABLE_VOLTE, false) }
        assertTrue(ImsOptionSchema.matches(ImsOptionSchema.read(ImsOptionSchema.patch(baseline)), baseline))
    }

    /** User-requested native-toggle exposure, only when one active SIM already has VoLTE enabled. */
    @Test fun exposeToggleOnAlreadyEnabledSingleSim() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val graph = (context.applicationContext as DialerApplication).graph
        check(graph.runtimeState.snapshot().idle) { "Call active or unknown; settings unchanged" }
        val subscriptions = context.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty()
        check(subscriptions.size == 1) { "Expected one active SIM; settings unchanged" }
        val sub = subscriptions.single().subscriptionId
        val service = graph.debug.service() ?: error("Shizuku authorization required; settings unchanged")
        val before = withContext(Dispatchers.IO) { service.imsOptions(sub, Bundle(), false) }
        check(!before.containsKey("error")) { before.getString("error").orEmpty() }
        check(before.getBoolean(ImsOptionSchema.VOLTE)) { "VoLTE is not currently enabled; settings unchanged" }
        check(ImsOptionSchema.toggleKeys.all(before::containsKey)) { "Native toggle keys unavailable; settings unchanged" }
        withContext(Dispatchers.IO) { ImsProfiles.capture(context, sub, before) }
        val requested = ImsOptionSchema.withSystemVolteToggle(before)
        val actual = withContext(Dispatchers.IO) { service.imsOptions(sub, requested, true) }
        check(!actual.containsKey("error")) { actual.getString("error").orEmpty() }
        assertTrue(ImsOptionSchema.matches(actual, requested))
        withContext(Dispatchers.IO) { ImsProfiles.remember(context, sub, before, actual) }
        instrumentation.sendStatus(0, Bundle().apply { putString("stream",
            "Native VoLTE toggle requested: hide=${actual.getBoolean(ImsOptionSchema.HIDE_VOLTE)}, editable=${actual.getBoolean(ImsOptionSchema.EDITABLE_VOLTE)}; availability unchanged; baseline captured\n") })
    }
}
