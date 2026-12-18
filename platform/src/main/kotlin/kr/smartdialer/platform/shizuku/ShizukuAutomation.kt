package kr.smartdialer.platform.shizuku

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import java.security.MessageDigest
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.recording.*
import rikka.shizuku.Shizuku

data class AutomationStatus(val configured: Boolean, val enabled: Boolean, val settingsPermission: Boolean,
    val serverRunning: Boolean, val usb: Boolean?, val wireless: Boolean?, val pendingRecording: Boolean,
    val lastAction: String)

class ShizukuAutomation(context: Context, private val debug: ShizukuDebugPort, private val idle: () -> Boolean,
    private val recordingActive: () -> Boolean, private val keepAlive: () -> Boolean = { false },
    private val debuggingApplied: (Boolean) -> Unit = {}) : AutomationBackend {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("shizuku_automation", Context.MODE_PRIVATE)
    private val secret = AutomationSecretStore(app)
    private val store = object : AutomationSessionStore {
        override var state: AutomationSessionState
            get() = AutomationSessionState(prefs.getBoolean("managed", false), prefs.getBoolean("recording_unverified", false))
            set(value) { check(prefs.edit().putBoolean("managed", value.managed).putBoolean("recording_unverified", value.unverifiedRecording).commit()) }
    }
    private val session = AutomationSession(this, store) { idle() && !recordingActive() }
    val enabled get() = prefs.getBoolean("enabled", false)
    val packageName get() = prefs.getString("package", "moe.shizuku.privileged.api")!!
    val hasKey get() = secret.read() != null
    val settingsPermission get() = app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    val managed get() = session.state.managed
    val pendingRecording get() = session.state.unverifiedRecording
    private fun guard(): Outcome.Err? = when {
        debug.module != "external" -> failure(ErrorCode.UNSUPPORTED, "인증키 자동화는 외장 Shizuku 모듈에서 사용합니다")
        !hasKey -> failure(ErrorCode.PERMISSION_REQUIRED, "Shizuku 자동화 인증키를 먼저 저장하세요")
        !settingsPermission -> failure(ErrorCode.PERMISSION_REQUIRED, "설정 제어 권한을 먼저 준비하세요")
        else -> null
    }
    fun detectedPackageName(): String? = try {
        app.packageManager.getPermissionInfo("moe.shizuku.manager.permission.API_V23", 0).packageName.also { receiver(it, true); receiver(it, false) }
    } catch (_: Exception) { null }
    private fun signerDigests(pkg: String, history: Boolean): Set<String> {
        val info = requireNotNull(app.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo)
        val certificates = if (history && !info.hasMultipleSigners()) info.signingCertificateHistory else info.apkContentsSigners
        return certificates.map { certificate -> MessageDigest.getInstance("SHA-256").digest(certificate.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }
    fun save(packageName: String, token: String) {
        check(idle() && !recordingActive() && !pendingRecording && !session.busy) { "통화·녹음 또는 자동화 처리 중에는 인증키를 변경할 수 없습니다" }
        require(packageName.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) { "관리자 패키지 형식을 확인하세요" }
        receiver(packageName, true); receiver(packageName, false)
        val pinned = prefs.getString("signers", "")!!.split(',').filter(String::isNotBlank)
        val changedIdentity = this.packageName != packageName || pinned.isEmpty() || !signerDigests(packageName, true).containsAll(pinned)
        if (token.isNotBlank()) secret.save(token.trim()) else require(!changedIdentity && hasKey) { "관리자가 바뀌었습니다. 새 인증키를 입력하세요" }
        check(prefs.edit().putString("package", packageName).putString("signers", signerDigests(packageName, false).sorted().joinToString(",")).commit())
    }
    fun setEnabled(value: Boolean) {
        check(idle() && !recordingActive() && !pendingRecording && !session.busy) { "통화·녹음 또는 자동화 처리 중입니다" }
        if (value) guard()?.let { error(it.problem.reason) }
        check(prefs.edit().putBoolean("enabled", value).commit())
    }
    fun clearKey() {
        check(idle() && !recordingActive() && !pendingRecording && !session.busy) { "통화·녹음 또는 자동화 처리 중입니다" }
        check(!managed) { "자동화로 관리 중인 서버를 먼저 종료하세요" }
        check(prefs.edit().putBoolean("enabled", false).commit()); secret.clear()
    }
    private fun receiver(pkg: String, start: Boolean): ComponentName {
        val component = ComponentName(pkg, "moe.shizuku.manager.receiver.Manual${if (start) "Start" else "Stop"}Receiver")
        val info = app.packageManager.getReceiverInfo(component, 0)
        check(info.exported && info.enabled && info.applicationInfo.enabled) { "이 Shizuku 버전은 자동화 인텐트를 지원하지 않습니다" }
        return component
    }
    private fun send(start: Boolean) {
        val pinned = prefs.getString("signers", "")!!.split(',').filter(String::isNotBlank)
        check(pinned.isNotEmpty() && signerDigests(packageName, true).containsAll(pinned)) { "관리자 서명이 달라졌습니다. 인증키를 다시 설정하세요" }
        val key = secret.read() ?: error("자동화 인증키가 필요합니다")
        app.sendBroadcast(Intent("$packageName.${if (start) "START" else "STOP"}")
            .setComponent(receiver(packageName, start)).putExtra("auth", key))
    }
    override suspend fun ready(): Boolean = debug.service() != null
    private fun running() = try { Shizuku.pingBinder() } catch (_: Exception) { false }
    override suspend fun startServer(): Outcome<Unit> {
        send(true)
        val result = withTimeoutOrNull(35000) {
            while (true) {
                if (running() && Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED)
                    return@withTimeoutOrNull failure(ErrorCode.PERMISSION_REQUIRED, "Shizuku에서 Smart Dialer 권한을 먼저 승인하세요")
                if (ready()) return@withTimeoutOrNull Outcome.Ok(Unit)
                delay(250)
            }
            @Suppress("UNREACHABLE_CODE") Outcome.Ok(Unit)
        }
        return result ?: failure(ErrorCode.NOT_READY, "35초 안에 연결되지 않았습니다. 인증키·최초 페어링·Shizuku 시작 방식과 네트워크를 확인하세요", true)
    }
    override suspend fun stopServer(allowed: () -> Boolean): Outcome<Unit> {
        if (!allowed()) return failure(ErrorCode.BUSY, "통화 또는 녹음 처리 중입니다", true)
        send(false)
        repeat(40) {
            if (!allowed()) return failure(ErrorCode.BUSY, "새 통화를 감지해 종료를 중단합니다", true)
            if (!running()) return Outcome.Ok(Unit)
            delay(200)
        }
        return failure(ErrorCode.NOT_READY, "Shizuku가 종료되지 않았습니다. 인증키와 관리자 자동화 설정을 확인하세요")
    }
    override suspend fun debugging(enabled: Boolean, allowed: () -> Boolean): Outcome<Unit> = withContext(Dispatchers.IO) {
        if (!settingsPermission) return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "설정 제어 권한이 없습니다")
        // The manager raises wireless debugging if its selected start method needs it.
        for (name in if (enabled) listOf("adb_enabled") else listOf("adb_wifi_enabled", "adb_enabled")) {
            if (!allowed()) return@withContext failure(ErrorCode.BUSY, "새 통화를 감지해 디버깅 변경을 중단합니다", true)
            if (!Settings.Global.putInt(app.contentResolver, name, if (enabled) 1 else 0)) return@withContext failure(ErrorCode.NOT_READY, "디버깅 설정 적용 실패")
            // New Android releases redact 0. Do not use a redacted read as OFF evidence.
            val value = localSetting(name)
            if (value != null && value != enabled) return@withContext failure(ErrorCode.NOT_READY, "디버깅 변경 후 값이 일치하지 않습니다")
        }
        if (!enabled) {
            repeat(5) { delay(200); if (!allowed()) return@withContext failure(ErrorCode.BUSY, "새 통화를 감지했습니다", true) }
            if (running()) return@withContext failure(ErrorCode.NOT_READY, "다른 자동화가 Shizuku를 재시작했습니다. 관리자 감시 설정을 확인하세요")
        }
        debuggingApplied(enabled)
        Outcome.Ok(Unit)
    }
    private fun localSetting(name: String): Boolean? = try {
        when (Settings.Global.getString(app.contentResolver, name)) {
            "1" -> true
            "0" -> if (Build.VERSION.SDK_INT >= 37) null else false
            else -> null
        }
    } catch (_: Exception) { null }
    suspend fun status(): AutomationStatus {
        val remote = try { debug.read() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        val actual = (remote as? Outcome.Ok)?.value
        return AutomationStatus(hasKey, enabled, settingsPermission, running(), actual?.usb ?: localSetting("adb_enabled"),
            actual?.wireless ?: localSetting("adb_wifi_enabled"), pendingRecording, prefs.getString("last", "자동화 동작 기록 없음")!!)
    }
    /** Widget reads local settings only; it must not bind/start a Shizuku user service. */
    fun debuggingSettingsStatus() = AutomationStatus(false, false, settingsPermission, false,
        localSetting("adb_enabled"), localSetting("adb_wifi_enabled"), pendingRecording, "")

    /** Manual widget toggle is separate from the enabled automatic recording lifecycle. */
    suspend fun setDebuggingOnly(enabled: Boolean): Outcome<Unit> = withContext(Dispatchers.IO) {
        if (!settingsPermission) return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "설정 제어 권한을 먼저 준비하세요")
        try {
            val result = DebuggingToggle(allowed = { idle() && !recordingActive() && !pendingRecording && !session.busy }) { key, value ->
                if (!Settings.Global.putInt(app.contentResolver, key, if (value) 1 else 0))
                    failure(ErrorCode.NOT_READY, "디버깅 설정 적용 실패")
                else if (localSetting(key)?.let { it != value } == true)
                    failure(ErrorCode.NOT_READY, "디버깅 변경 후 값이 일치하지 않습니다")
                else Outcome.Ok(Unit)
            }.set(enabled)
            if (result is Outcome.Ok) debuggingApplied(enabled)
            result
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure(ErrorCode.NOT_READY, "디버깅 설정을 변경하지 못했습니다") }
    }
    private suspend fun action(block: suspend () -> Outcome<Unit>): Outcome<Unit> = try {
        val result = block()
        prefs.edit().putString("last", if (result is Outcome.Err) result.problem.reason else "요청 적용 · ${java.text.DateFormat.getTimeInstance().format(java.util.Date())}").apply()
        result
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { failure(ErrorCode.NOT_READY, "자동화 실패 · 권한·설치된 관리자·인증키를 확인하세요") }
    suspend fun start(forRecording: Boolean = false): Outcome<Unit> = action {
        guard()?.let { return@action it }
        if (!forRecording && !idle()) return@action failure(ErrorCode.BUSY, "통화 중이거나 통화 상태를 확인할 수 없습니다")
        if (pendingRecording) return@action failure(ErrorCode.BUSY, "이전 녹음의 저장 확인이 필요합니다")
        if (recordingActive()) return@action failure(ErrorCode.BUSY, "녹음 처리 중에는 수동 시작할 수 없습니다")
        debug.enableConnection()
        if (!forRecording) { val settings = debugging(true) { idle() && !recordingActive() }; if (settings is Outcome.Err) return@action settings }
        session.start(ownSession = forRecording)
    }
    suspend fun stop(manual: Boolean = false, includeUnmanaged: Boolean = false): Outcome<Unit> = action {
        if (!manual && !includeUnmanaged && !managed) return@action Outcome.Ok(Unit)
        guard()?.let { return@action it }
        session.stop(manual || includeUnmanaged) { manual || !keepAlive() }
    }
    fun recordingOpening() { if (managed) session.recordingOpening() }
    fun recordingSaved() { session.recordingSaved() }
    suspend fun acknowledgePreservedFile(): Outcome<Unit> = action {
        if (!idle() || recordingActive()) return@action failure(ErrorCode.BUSY, "통화 또는 녹음 처리 중입니다")
        val svc = debug.service()
        if (svc != null && svc.recordingActive()) return@action failure(ErrorCode.BUSY, "권한 서버에서 녹음이 진행 중입니다")
        if (svc == null && running()) return@action failure(ErrorCode.NOT_READY, "실행 중인 서버의 녹음 상태를 확인할 수 없습니다")
        session.recordingSaved(); Outcome.Ok(Unit)
    }
}
