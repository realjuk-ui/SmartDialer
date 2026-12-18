package kr.smartdialer.platform.shizuku

import android.content.*
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.*
import kr.smartdialer.core.model.*
import kr.smartdialer.core.ports.*
import kr.smartdialer.core.recording.ServiceBindingAttempts
import rikka.shizuku.Shizuku

class ShizukuDebugPort(context: Context) : DebugPort {
    private val app = context.applicationContext
    @Volatile private var remote: IDebugService? = null
    private val connectionLock = Any()
    private val bindingAttempts = ServiceBindingAttempts()
    private var connection: ServiceConnection? = null
    private val preferences = app.getSharedPreferences("permission_service", Context.MODE_PRIVATE)
    @Volatile private var connected = preferences.getBoolean("enabled", true)
    val connectionEnabled: Boolean get() = connected
    val module: String get() = "external"
    fun enableConnection() { connected = true; preferences.edit().putBoolean("enabled", true).apply() }
    suspend fun prepareAutomationPermission(): Outcome<Unit> = withContext(Dispatchers.IO) {
        try {
            if (app.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) return@withContext Outcome.Ok(Unit)
            val svc = service() ?: return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "먼저 Shizuku를 시작하고 이 앱의 권한을 연결하세요")
            svc.grantAutomationPermission()
            if (app.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED) Outcome.Ok(Unit)
            else failure(ErrorCode.PERMISSION_REQUIRED, "권한을 준비하지 못했습니다. PC에서 안내된 ADB 명령을 실행할 수 있습니다")
        } catch (e: CancellationException) { throw e } catch (_: Exception) { failure(ErrorCode.PERMISSION_REQUIRED, "설정 제어 권한 준비 실패") }
    }
    fun selectModule(value: String) {
        require(value == "external")
        resetConnection()
        check(preferences.edit().putString("module", value).commit())
    }
    fun disconnect() {
        connected = false
        preferences.edit().putBoolean("enabled", false).apply()
        resetConnection()
    }
    private val args = Shizuku.UserServiceArgs(ComponentName(app, DebugUserService::class.java))
        .daemon(false).processNameSuffix("debug").version(16)
    init {
        Shizuku.addBinderDeadListener { resetConnection() }
    }
    private fun unbind(connection: ServiceConnection) {
        // Detach the callback only; never stop a server that may be saving a recording.
        try { Shizuku.unbindUserService(args, connection, false) } catch (_: Exception) { }
    }
    private fun resetConnection(ticket: Long? = null) {
        val previous = synchronized(connectionLock) {
            if (!bindingAttempts.invalidate(ticket)) return
            remote = null
            connection.also { connection = null }
        }
        previous?.let(::unbind)
    }
    fun requestAccess(): String = try {
        connected = true
        preferences.edit().putBoolean("enabled", true).apply()
        when {
            !Shizuku.pingBinder() -> "Shizuku Next를 실행하고 페어링/시작하세요"
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> { Shizuku.requestPermission(81); "Shizuku 권한을 승인한 후 다시 연결하세요" }
            else -> { bind(); "연결 요청됨. 상태를 새로고침하세요" }
        }
    } catch (_: Exception) { "Shizuku 연결을 확인하세요" }
    private fun bind() {
        val (previous, next, ticket) = synchronized(connectionLock) {
            if (!connected || remote?.asBinder()?.pingBinder() == true) return
            val ticket = bindingAttempts.begin(SystemClock.elapsedRealtime()) ?: return
            val previous = connection
            remote = null
            val next = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                    synchronized(connectionLock) {
                        if (connected && connection === this && binder.isBinderAlive && bindingAttempts.connected(ticket))
                            remote = IDebugService.Stub.asInterface(binder)
                    }
                }
                override fun onServiceDisconnected(name: ComponentName) { resetConnection(ticket) }
            }
            connection = next
            Triple(previous, next, ticket)
        }
        previous?.let(::unbind)
        try {
            if (synchronized(connectionLock) { connected && connection === next }) {
                Shizuku.bindUserService(args, next)
                if (synchronized(connectionLock) { connection !== next }) unbind(next)
            }
        } catch (e: Exception) { resetConnection(ticket); throw e }
    }
    suspend fun service(): IDebugService? {
        if (!connected) return null
        if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            resetConnection()
            return null
        }
        withContext(Dispatchers.Main) { bind() }
        repeat(20) {
            remote?.let { if (it.asBinder().pingBinder()) return it else resetConnection() }
            delay(100)
        }
        return null
    }
    override suspend fun capability(): Capability = try {
        if (!connected) Capability(Availability.NEEDS_APPROVAL, "권한 서비스 사용이 꺼져 있습니다")
        else if (!Shizuku.pingBinder()) Capability(Availability.NEEDS_APPROVAL, "Shizuku 서비스 시작 필요")
        else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) Capability(Availability.NEEDS_APPROVAL, "Shizuku 권한 승인 필요")
        else Capability(Availability.READY, "Shizuku 권한 연결됨")
    } catch (_: Exception) { Capability(Availability.UNKNOWN, "Shizuku 상태 미확인") }
    override suspend fun read(): Outcome<DebugState> = withContext(Dispatchers.IO) {
        try {
            val svc = service() ?: return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "Shizuku 시작 및 승인 필요")
            val parts = svc.readState().split(',')
            fun state(i: Int) = when (parts.getOrNull(i)) { "0" -> false; "1" -> true; else -> null }
            Outcome.Ok(DebugState(state(0), state(1), svc.asBinder().pingBinder(), System.currentTimeMillis()))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { resetConnection(); failure(ErrorCode.NOT_READY, "디버깅 상태 확인 실패") }
    }
    override suspend fun set(switch: DebugSwitch, enabled: Boolean): Outcome<Unit> = write(if (switch == DebugSwitch.USB) "adb_enabled" else "adb_wifi_enabled", enabled)
    private suspend fun write(key: String, enabled: Boolean): Outcome<Unit> = withContext(Dispatchers.IO) {
        try {
            val svc = service() ?: return@withContext failure(ErrorCode.PERMISSION_REQUIRED, "Shizuku 시작 및 승인 필요")
            if (svc.writeSetting(key, enabled) == if (enabled) "1" else "0") Outcome.Ok(Unit)
            else failure(ErrorCode.NOT_READY, "설정 변경을 확인할 수 없습니다")
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { resetConnection(); failure(ErrorCode.NOT_READY, "설정 변경 중 권한 연결이 끊겼습니다") }
    }
}
