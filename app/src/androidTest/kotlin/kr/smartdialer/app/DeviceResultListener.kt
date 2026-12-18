package kr.smartdialer.app

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.runner.*
import org.junit.runner.notification.*
import java.io.File

/** Device-side JUnit evidence survives intentional ADB shutdown. Contains no user credentials. */
class DeviceResultListener : RunListener() {
    private val output get() = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "qa-lifecycle-result.txt")
    override fun testRunStarted(description: Description) { output.writeText("RUNNING\n") }
    override fun testFailure(failure: Failure) { output.appendText("FAIL ${failure.description.methodName}\n${failure.trace}\n") }
    override fun testRunFinished(result: Result) { output.appendText("RESULT ${if (result.wasSuccessful()) "PASS" else "FAIL"} tests=${result.runCount} failures=${result.failureCount}\n") }
}
