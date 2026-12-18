package kr.smartdialer.platform.shizuku

import java.util.concurrent.TimeUnit

/** Runs under the explicitly authorized Shizuku shell identity; commands are allowlisted. */
class DebugUserService : IDebugService.Stub() {
    private val imsLock = Any()
    private val permissionLock = Any()
    private var delegatedUid = -1
    private var recorder: android.media.MediaRecorder? = null
    private var descriptor: android.os.ParcelFileDescriptor? = null
    private fun shellContext(): android.content.Context {
        val type = Class.forName("android.app.ActivityThread")
        val thread = type.getMethod("currentActivityThread").invoke(null) ?: type.getMethod("systemMain").invoke(null)
        val context = type.getMethod("getSystemContext").invoke(thread) as android.content.Context
        return context.createPackageContext("com.android.shell", 0)
    }
    @Synchronized override fun startRecording(output: android.os.ParcelFileDescriptor): String =
        startRecordingWithQuality(output, kr.smartdialer.core.recording.RecordingEncoding.STANDARD.id)
    @Synchronized override fun startRecordingWithQuality(output: android.os.ParcelFileDescriptor, quality: String): String {
        if (recorder != null) { output.close(); return "BUSY" }
        val encoding = kr.smartdialer.core.recording.RecordingEncoding.entries.firstOrNull { it.id == quality }
            ?: run { output.close(); return "INVALID_AUDIO_PROFILE" }
        var candidate: android.media.MediaRecorder? = null
        return try {
            candidate = android.media.MediaRecorder(shellContext())
            candidate.setAudioSource(android.media.MediaRecorder.AudioSource.VOICE_CALL)
            candidate.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4)
            candidate.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC)
            candidate.setAudioChannels(1)
            candidate.setAudioSamplingRate(encoding.sampleRate); candidate.setAudioEncodingBitRate(encoding.bitRate)
            candidate.setOutputFile(output.fileDescriptor); candidate.prepare(); candidate.start()
            recorder = candidate; descriptor = output; "STARTED"
        } catch (_: Exception) { candidate?.release(); output.close(); "VOICE_CALL_UNSUPPORTED_OR_DENIED" }
    }
    @Synchronized override fun stopRecording(): String {
        val active = recorder ?: return "NOT_RECORDING"
        return try { active.stop(); "STOPPED" } catch (_: Exception) { "PARTIAL_RECORDING" }
        finally { active.release(); recorder = null; descriptor?.close(); descriptor = null }
    }
    override fun imsConfig(subId: Int, apply: Boolean): String {
        require(subId >= 0)
        return try {
            val manager = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "carrier_config") as android.os.IBinder
            val loader = Class.forName("com.android.internal.telephony.ICarrierConfigLoader\$Stub").getMethod("asInterface", android.os.IBinder::class.java).invoke(null, manager)
            val keys = arrayOf("carrier_volte_available_bool", "carrier_vt_available_bool", "carrier_wfc_ims_available_bool", "enhanced_4g_lte_on_by_default_bool")
            if (apply) {
                val config = android.os.PersistableBundle().apply { keys.forEach { putBoolean(it, true) } }
                val method = loader.javaClass.methods.firstOrNull { it.name == "overrideConfig" && it.parameterTypes.size == 3 }
                    ?: error("API unavailable")
                method.isAccessible = true; method.invoke(loader, subId, config, false)
            }
            val read = loader.javaClass.methods.first { it.name == "getConfigForSubId" && it.parameterTypes.size in 2..3 }
            read.isAccessible = true
            val args = if (read.parameterTypes.size == 2) arrayOf<Any?>(subId, "com.android.shell") else arrayOf<Any?>(subId, "com.android.shell", null)
            val config = read.invoke(loader, *args) as? android.os.PersistableBundle ?: error("No config")
            keys.joinToString("\n") { "$it=${if (config.containsKey(it)) config.getBoolean(it).toString() else "UNKNOWN"}" }
        } catch (_: Exception) { "IMS_CONFIG_PERMISSION_OR_API_UNAVAILABLE" }
    }
    override fun imsOptions(subId: Int, changes: android.os.Bundle, apply: Boolean): android.os.Bundle {
        return try {
            require(subId >= 0)
            val patch = kr.smartdialer.platform.ims.ImsOptionSchema.patch(changes)
            val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "carrier_config") as android.os.IBinder
            val loader = Class.forName("com.android.internal.telephony.ICarrierConfigLoader\$Stub").getMethod("asInterface", android.os.IBinder::class.java).invoke(null, binder)
            val read = loader.javaClass.methods.first { it.name == "getConfigForSubId" && it.parameterTypes.size in 2..3 }.apply { isAccessible = true }
            val args = if (read.parameterTypes.size == 2) arrayOf<Any?>(subId, "com.android.shell") else arrayOf<Any?>(subId, "com.android.shell", null)
            fun current() = kr.smartdialer.platform.ims.ImsOptionSchema.read(read.invoke(loader, *args) as android.os.PersistableBundle)
            if (!apply) return current()
            require(!changes.isEmpty) { "변경 항목 없음" }
            synchronized(imsLock) {
                try {
                    try {
                        val method = loader.javaClass.methods.first { it.name == "overrideConfig" && it.parameterTypes.size == 3 }.apply { isAccessible = true }
                        method.invoke(loader, subId, patch, false)
                    } catch (error: Exception) {
                        val cause = kr.smartdialer.platform.ims.ImsOptionSchema.cause(error)
                        if (cause is SecurityException && cause.message.orEmpty().contains("cannot be invoked by shell"))
                            ImsConfigBroker.apply(this, subId, changes)
                        else throw error
                    }
                    repeat(50) {
                        val actual = current()
                        if (kr.smartdialer.platform.ims.ImsOptionSchema.matches(actual, changes)) return actual
                        Thread.sleep(100)
                    }
                    error("IMS 설정 적용 후 재조회가 일치하지 않습니다")
                } finally { clearImsDelegate() }
            }
        } catch (error: Exception) { android.os.Bundle().apply { putString("error", kr.smartdialer.platform.ims.ImsOptionSchema.error(error)) } }
    }
    override fun adoptImsPermissions() = synchronized(permissionLock) {
        val caller = android.os.Binder.getCallingUid()
        check(caller == shellContext().packageManager.getApplicationInfo(ImsConfigBroker.PACKAGE, 0).uid) { "IMS app identity required" }
        check(delegatedUid == -1) { "IMS permission delegation busy" }
        val manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
        val start = manager.javaClass.methods.first { it.name == "startDelegateShellPermissionIdentity" && it.parameterTypes.size == 2 }.apply { isAccessible = true }
        start.invoke(manager, caller, arrayOf("android.permission.MODIFY_PHONE_STATE", "android.permission.READ_PRIVILEGED_PHONE_STATE"))
        delegatedUid = caller
    }
    override fun dropImsPermissions() {
        check(android.os.Binder.getCallingUid() == shellContext().packageManager.getApplicationInfo(ImsConfigBroker.PACKAGE, 0).uid) { "IMS app identity required" }
        clearImsDelegate()
    }
    private fun clearImsDelegate() = synchronized(permissionLock) {
        if (delegatedUid != -1) {
            val manager = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
            ImsPermissionDelegate.revoke(manager, delegatedUid)
            delegatedUid = -1
        }
    }
    private fun initializeTelephony() {
        // app_process does not run the normal app bind path that initializes this framework manager.
        val initializer = Class.forName("android.telephony.TelephonyFrameworkInitializer")
        synchronized(initializer) {
            if (initializer.getMethod("getTelephonyServiceManager").invoke(null) == null) {
                val type = Class.forName("android.os.TelephonyServiceManager")
                initializer.getMethod("setTelephonyServiceManager", type).invoke(null, type.getDeclaredConstructor().newInstance())
            }
        }
    }
    override fun imsRegistration(subId: Int): String {
        require(subId >= 0)
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val latch = java.util.concurrent.CountDownLatch(1)
        val result = java.util.concurrent.atomic.AtomicReference("IMS_REGISTRATION_UNKNOWN")
        val callback = object : android.telephony.ims.RegistrationManager.RegistrationCallback() {
            override fun onRegistered(imsTransportType: Int) { result.set("IMS_REGISTERED transport=$imsTransportType"); latch.countDown() }
            override fun onRegistering(imsTransportType: Int) { result.set("IMS_REGISTERING transport=$imsTransportType"); latch.countDown() }
            override fun onUnregistered(info: android.telephony.ims.ImsReasonInfo) { result.set("IMS_NOT_REGISTERED reason=${info.code}"); latch.countDown() }
        }
        var manager: android.telephony.ims.ImsMmTelManager? = null
        return try {
            initializeTelephony()
            manager = shellContext().getSystemService(android.telephony.ims.ImsManager::class.java).getImsMmTelManager(subId)
            manager.registerImsRegistrationCallback(executor, callback)
            latch.await(3, TimeUnit.SECONDS)
            result.get()
        } catch (_: Exception) { "IMS_REGISTRATION_PERMISSION_OR_API_UNAVAILABLE" }
        finally { try { manager?.unregisterImsRegistrationCallback(callback) } catch (_: Exception) { }; executor.shutdownNow() }
    }
    // isAvailable checks current registration and service availability, not the carrier setting.
    override fun volteStatus(subId: Int): String {
        require(subId >= 0)
        return try {
            initializeTelephony()
            val manager = shellContext().getSystemService(android.telephony.ims.ImsManager::class.java).getImsMmTelManager(subId)
            // AOSP: CAPABILITY_TYPE_VOICE = 1, REGISTRATION_TECH_LTE = 0.
            val available = manager.javaClass.getMethod("isAvailable", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                .invoke(manager, 1, 0) as Boolean
            if(available) "AVAILABLE" else "UNAVAILABLE"
        } catch (_: Exception) { "UNKNOWN" }
    }
    private val keys = setOf("adb_enabled", "adb_wifi_enabled", "development_settings_enabled")
    private fun command(vararg args: String): String {
        val process = ProcessBuilder(*args).redirectErrorStream(true).start()
        if (!process.waitFor(3, TimeUnit.SECONDS)) { process.destroyForcibly(); error("Settings command timed out") }
        val text = process.inputStream.bufferedReader().use { it.readText().take(2048).trim() }
        check(process.exitValue() == 0) { "Settings command denied" }
        return text
    }
    override fun readState(): String = listOf("adb_enabled", "adb_wifi_enabled", "development_settings_enabled")
        .joinToString(",") { command("/system/bin/settings", "get", "global", it) }
    override fun writeSetting(key: String, enabled: Boolean): String {
        require(key in keys)
        command("/system/bin/settings", "put", "global", key, if (enabled) "1" else "0")
        return command("/system/bin/settings", "get", "global", key)
    }
    override fun destroy() { try { stopRecording() } finally { kotlin.system.exitProcess(0) } }
    override fun grantAutomationPermission(): Boolean = try {
        command("/system/bin/pm", "grant", "kr.smartdialer.app", "android.permission.WRITE_SECURE_SETTINGS")
        true
    } catch (_: Exception) { false }
    @Synchronized override fun recordingActive(): Boolean = recorder != null
}

