package kr.smartdialer.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.provider.ContactsContract
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kr.smartdialer.core.ai.AiRunner
import kr.smartdialer.core.api.LocalDialerApi
import kr.smartdialer.core.calling.CallService
import kr.smartdialer.core.importing.ImportService
import kr.smartdialer.core.ports.*
import kr.smartdialer.data.db.DialerDatabase
import kr.smartdialer.data.store.*
import kr.smartdialer.platform.calling.AndroidTelecomPort
import kr.smartdialer.platform.contacts.ContactNameResolver
import kr.smartdialer.platform.history.CallLogReader
import kr.smartdialer.platform.security.DatabaseKeyProvider
import kr.smartdialer.platform.storage.SafAudioSource
import kr.smartdialer.core.model.*
import kr.smartdialer.platform.calling.TelecomCallRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AppGraph(context: Context) {
    private val app = context.applicationContext
    private val ids = IdGenerator { UUID.randomUUID().toString() }
    private val clock = Clock { System.currentTimeMillis() }
    val runtimeState = kr.smartdialer.platform.state.AndroidRuntimeState(app)
    private val runtime = { runtimeState.snapshot() }
    private val db by lazy { DialerDatabase.open(context, DatabaseKeyProvider(context).loadOrCreate()) }
    private val source = SafAudioSource(context)
    private val jobs by lazy { RoomAiStore(db, ids) }
    val googleSpeech = kr.smartdialer.platform.ai.GoogleSpeechPort(app)
    val whisperModels = kr.smartdialer.platform.ai.WhisperModelManager(app)
    val whisperSpeech = kr.smartdialer.platform.ai.WhisperSpeechPort(app, whisperModels)
    val rawSpeech = kr.smartdialer.platform.ai.CombinedSpeechPort(googleSpeech, whisperSpeech)
    val checks by lazy { AiEngineChecks(app,this) }
    private val features get() = app.getSharedPreferences("features",0)
    fun autoTranscribe() = features.getBoolean("auto_transcribe",true)
    fun autoSummary() = features.getBoolean("auto_summary",true)
    fun setAutomatic(key:String,value:Boolean) { require(key in setOf("auto_transcribe","auto_summary")); features.edit().putBoolean(key,value).apply(); if(!value)scope.launch(Dispatchers.IO) { jobs.disableAutomatic(if(key=="auto_transcribe")JobKind.TRANSCRIBE else JobKind.SUMMARIZE) } }
    fun processingDescription() = when { autoTranscribe() && autoSummary() -> "음성 등록 · 자동 전사 후 요약"; autoTranscribe() -> "음성 등록 · 자동 전사만"; autoSummary() -> "음성 등록 · 기존 전사가 있을 때만 자동 요약"; else -> "음성 파일 정리·등록만" }
    val speech: SpeechPort = object: SpeechPort {
        override suspend fun capabilities() = rawSpeech.capabilities().map { row ->
            if(row.capability.ready && !checks.passed(row.engine.name)) row.copy(capability=Capability(Availability.UNKNOWN,checks.message(row.engine.name))) else row
        }
        override suspend fun transcribe(asset:AudioAsset,language:String,engine:SpeechEngine):Outcome<TranscriptResult> =
            if(!checks.passed(engine.name)) failure(ErrorCode.NOT_READY,"전사 설정에서 선택 엔진의 실행 테스트를 먼저 통과하세요") else rawSpeech.transcribe(asset,language,engine)
    }
    val nano = kr.smartdialer.platform.ai.GeminiNanoPort()
    fun adapterBullets() = features.getInt("adapter_bullets",3).coerceIn(1,3)
    fun setAdapterBullets(value:Int) { require(value in 1..3); features.edit().putInt("adapter_bullets",value).apply(); checks.invalidate("nano_adapter") }
    val nanoAdapter = kr.smartdialer.platform.ai.NanoConversationPort(app,::adapterBullets)
    val clovaModels = kr.smartdialer.localai.LocalModelManager(app,kr.smartdialer.localai.LocalModelSpec.CLOVA)
    val exaoneModels = kr.smartdialer.localai.LocalModelManager(app,kr.smartdialer.localai.LocalModelSpec.EXAONE)
    val clova = kr.smartdialer.localai.LocalSummaryPort(app,clovaModels)
    val exaone = kr.smartdialer.localai.LocalSummaryPort(app,exaoneModels)
    val chatGpt = kr.smartdialer.app.ai.ChatGptSummaryPort(app)
    fun rawSummary(id:String):NanoPort? = when(id) { "nano" -> nano; "nano_adapter" -> nanoAdapter; "clova" -> clova; "exaone" -> exaone; "chatgpt" -> chatGpt; else -> null }
    fun summaryModel()=features.getString("summary_engine","nano") ?: "nano"
    fun selectSummaryModel(value:String){require(rawSummary(value)!=null && checks.passed(value));features.edit().putString("summary_engine",value).apply()}
    val summaryEngine: SummaryModelPort = object : SummaryModelPort, CorrectionPort {
        override suspend fun capability(language:String)=capabilityFor(language,summaryModel())
        override suspend fun capabilityFor(language:String,model:String):Capability {
            val engine = rawSummary(model) ?: return Capability(Availability.UNSUPPORTED,"이전 Qwen 또는 알 수 없는 엔진입니다. 요약 엔진을 다시 선택하세요")
            val cap = engine.capability(language)
            return if(cap.ready && !checks.passed(model)) Capability(Availability.UNKNOWN,checks.message(model)) else cap
        }
        override suspend fun summarizeWith(transcript:TranscriptResult,model:String):Outcome<SummaryResult> {
            if(!capabilityFor(transcript.language,model).ready) return failure(ErrorCode.NOT_READY,"요약 설정에서 해당 엔진을 준비하고 실행 테스트를 통과하세요")
            return rawSummary(model)!!.summarize(transcript)
        }
        override suspend fun summarize(transcript:TranscriptResult)=summarizeWith(transcript,summaryModel())
        override suspend fun correct(source:TranscriptResult)=nano.correct(source)
    }
    private val telecom = AndroidTelecomPort(context) { true }
    val contacts = kr.smartdialer.platform.contacts.AndroidContactsPort(context)
    val contactNumbers = kr.smartdialer.platform.contacts.ContactNumberReader(context)
    val favorites: FavoriteStore by lazy { RoomFavoriteStore(db) }
    val debug = kr.smartdialer.platform.shizuku.ShizukuDebugPort(context)
    private val recorder by lazy { kr.smartdialer.platform.recording.AndroidRecordingPort(app, debug) }
    val playback by lazy { kr.smartdialer.platform.playback.Media3PlaybackPort(app) { library.recording(it) } }
    val speedDials: SpeedDialStore by lazy { RoomSpeedDialStore(db) }
    private val library by lazy { RoomLibraryStore(db) }
    private val historyMutex = Mutex()
    private val historyContactsChanged = AtomicBoolean(true)
    private var historyNames: ContactNameResolver? = null
    private var watchingHistoryContacts = false
    private val historyContactObserver = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean) { historyContactsChanged.set(true) }
    }
    suspend fun recording(id: String) = library.recording(id)
    suspend fun deleteRecordings(rows: List<Recording>, deleteOriginal: Boolean): kr.smartdialer.core.library.RecordingDeleteReport {
        if(!aiMutex.tryLock()) return kr.smartdialer.core.library.RecordingDeleteReport(emptySet(), rows.associate { it.id to "전사·요약 처리 후 다시 삭제하세요" })
        try {
            playback.forget(rows.map { it.id }.toSet())
            val removed = mutableSetOf<String>()
            val errors = mutableMapOf<String, String>()
            val deletion = kr.smartdialer.core.library.RecordingDeletion(source, library, RecordingFileDeletion(app)::remove)
            for(row in rows.distinctBy { it.id }) {
                currentCoroutineContext().ensureActive()
                if(currentRecording != null && row.callId == currentRecording) { errors[row.id] = "현재 녹음 중인 통화입니다"; continue }
                var originalDeleted = false
                val tracked = if(deleteOriginal) kr.smartdialer.core.library.RecordingDeletion(source, library) { uri ->
                    RecordingFileDeletion(app).remove(uri).also { if(it is Outcome.Ok) originalDeleted = true }
                } else deletion
                val result = withContext(NonCancellable + Dispatchers.IO) { tracked.remove(row, deleteOriginal) }
                when(result) {
                    is Outcome.Ok -> removed += row.id
                    is Outcome.Err -> errors[row.id] = row.originalName + " · " + if(originalDeleted) "파일은 삭제됐지만 목록 정리에 실패했습니다. 목록에서만 제거를 다시 시도하세요" else result.problem.reason
                }
            }
            return kr.smartdialer.core.library.RecordingDeleteReport(removed, errors)
        } finally { aiMutex.unlock() }
    }
    suspend fun recordingCalls() = library.calls()
    suspend fun recordingCall(id: String) = library.call(id)
    suspend fun recordings() = library.migrationRecordings()
    fun observeRecordings() = library.observeRecordings()
    suspend fun migrationRecordings() = library.migrationRecordings()
    suspend fun recordingByHash(hash: String) = library.byHash(hash)
    suspend fun relocateRecording(row: Recording, uri: String, name: String) = library.relocate(row, uri, name)
    suspend fun savedCallHistory(): List<CallEntry> = withContext(Dispatchers.IO) { library.calls() }

    suspend fun refreshCallHistory(): List<CallEntry> = withContext(Dispatchers.IO) {
        historyMutex.withLock {
            library.syncSystemCalls(CallLogReader(app).read())
            val hasContacts = app.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            if (!hasContacts) {
                historyNames = null
            } else {
                if (!watchingHistoryContacts) {
                    watchingHistoryContacts = try {
                        app.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, historyContactObserver)
                        true
                    } catch (_: SecurityException) {
                        false
                    }
                }
                if (historyContactsChanged.getAndSet(false) || historyNames == null || !watchingHistoryContacts) {
                    historyNames = ContactNameResolver(app)
                }
            }
            val resolver = historyNames
            library.calls().map { row ->
                ensureActive()
                if (row.normalizedNumber.isNullOrBlank()) row else row.copy(displayName = resolver?.name(row.normalizedNumber))
            }
        }
    }
    suspend fun transcripts(id: String) = library.transcripts(id)
    suspend fun summaries(id: String) = library.summaries(id)
    suspend fun summaryTasks(id: String) = library.summaryTasks(id)
    suspend fun jobs(id: String) = library.jobs(id)
    suspend fun editTranscript(id: String, text: String) = library.editTranscript(id, text)
    val api by lazy {
        val base = LocalDialerApi(ImportService(source, RoomImportStore(db, ids), ids, clock), jobs, CallService(telecom), clock)
        object: kr.smartdialer.core.api.DialerApi by base {
            override suspend fun commitImport(rows:List<kr.smartdialer.core.importing.ApprovedImport>):Outcome<kr.smartdialer.core.importing.ImportReceipt> {
                val existing = rows.mapNotNull { library.byHash(it.preview.asset.sha256)?.id }.toSet()
                val result = base.commitImport(rows)
                if(result is Outcome.Ok) result.value.recordingIds.filterNot { it in existing }.forEach { recordingId ->
                    try { scheduleAutomatic(recordingId) } catch(e:CancellationException) { throw e } catch(_:Exception) { }
                }
                return result
            }
            override suspend fun enqueueAi(recordingId:String,kind:JobKind,inputVersion:String,bulk:Boolean):Outcome<kr.smartdialer.core.model.Job> {
                val result = base.enqueueAi(recordingId,kind,inputVersion,bulk)
                if(result is Outcome.Ok) jobs.markManual(result.value.id)
                return result
            }
            override suspend fun retryJob(id:String):Outcome<Boolean> {
                jobs.markManual(id)
                return base.retryJob(id)
            }
        }
    }
    val aiRunner by lazy { AiRunner(jobs, source, speech, summaryEngine, runtime, clock, ids, { jobId -> jobs.requestedEngine(jobId) ?: preferredSpeechEngine() }, { jobId -> jobs.requestedSummaryModel(jobId) ?: "nano" }, ::jobBlocked) }
    fun preferredSpeechEngine(): SpeechEngine = runCatching {
        SpeechEngine.valueOf(app.getSharedPreferences("features", 0).getString("speech_engine", SpeechEngine.WHISPER_SMALL.name)!!)
    }.getOrDefault(SpeechEngine.WHISPER_SMALL)
    fun selectSpeechEngine(engine: SpeechEngine) {
        app.getSharedPreferences("features", 0).edit().putString("speech_engine", engine.name).apply()
    }
    suspend fun enqueueSummary(id:String,transcriptId:String,model:String=summaryModel()):Outcome<kr.smartdialer.core.model.Job> {
        if(!summaryEngine.capabilityFor("ko-KR",model).ready) return failure(ErrorCode.NOT_READY,"선택한 요약 엔진의 실행 테스트가 필요합니다")
        return jobs.enqueueSummary(id,transcriptId,model,clock.nowMs(),replaceCompleted=true)
    }
    suspend fun enqueueTranscription(id: String, hash: String, engine: SpeechEngine):Outcome<kr.smartdialer.core.model.Job> {
        if(!speech.capabilities().any { it.engine == engine && it.capability.ready }) return failure(ErrorCode.NOT_READY,"선택한 전사 엔진을 준비하고 테스트하세요")
        return jobs.enqueueTranscription(id, hash, engine, clock.nowMs())
    }
    suspend fun requestedSpeechEngine(jobId: String) = jobs.requestedEngine(jobId)
    suspend fun requestedSummaryModel(jobId: String) = jobs.requestedSummaryModel(jobId)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recordingMutex = Mutex()
    private val aiMutex = Mutex()
    @Volatile var aiBusy = false; private set
    private val aiProcessing = MutableStateFlow(false)
    val aiProcessingState = aiProcessing.asStateFlow()
    @Volatile private var currentRecording: String? = null
    private val finalizingRecording = MutableStateFlow(false)
    val recordingFinalization = finalizingRecording.asStateFlow()
    @Volatile private var mainTab = 1
    @Volatile private var mainVisible = false
    @Volatile private var settingsChildVisible = false
    private val settingsOperations = java.util.concurrent.atomic.AtomicInteger()
    private fun settingsInUse() = settingsOperations.get() > 0 ||
        (runtimeState.foreground && (mainTab == 4 || settingsChildVisible))
    private fun serverNeeded() = settingsInUse() || TelecomCallRegistry.calls.value.isNotEmpty()
    val automation = kr.smartdialer.platform.shizuku.ShizukuAutomation(app, debug,
        { runtime().idle }, { currentRecording != null || finalizingRecording.value }, ::serverNeeded,
        ::debuggingSettingsApplied)
    private val serverPreparation = kr.smartdialer.core.recording.AutomaticServerPreparation(scope,
        { prepareAutomaticServer() }, { scheduleAutomationStop() })
    val automaticPreparation = serverPreparation.state
    private fun debuggingSettingsApplied(on: Boolean) {
        runCatching {
            kr.smartdialer.app.widget.DebugWidgetState(app).applied(on)
            kr.smartdialer.app.widget.DebugToggleWidget.requestRefresh(app)
        }
    }
    private val automationPrefs = app.getSharedPreferences("shizuku_automation", Context.MODE_PRIVATE)
    private val automationPreferenceListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "enabled") scope.launch { reconcileAutomaticServer() }
    }
    init { automationPrefs.registerOnSharedPreferenceChangeListener(automationPreferenceListener) }
    private val recordingCall = MutableStateFlow<String?>(null)
    val activeRecordingCallId = recordingCall.asStateFlow()
    private val suppressed = mutableSetOf<String>()
    private val recordingTargets = RecordingTargets(app)
    private val recordingText = MutableStateFlow("녹음 대기")
    val recordingStatus = recordingText.asStateFlow()
    private var queueLoop: kotlinx.coroutines.Job? = null
    fun isDefaultDialer() = app.getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_DIALER)
    fun callAccounts(): List<Pair<String, String>> = try {
        val manager = app.getSystemService(android.telecom.TelecomManager::class.java)
        manager.callCapablePhoneAccounts.map { "${it.componentName.flattenToString()}:${it.id}" to (manager.getPhoneAccount(it)?.label?.toString() ?: "SIM") }
    } catch (_: Exception) { emptyList() }
    suspend fun videoReady() = try { telecom.capability(true, callAccounts().singleOrNull()?.first).ready } catch (_: Exception) { false }
    fun isEmergency(number: String): Boolean = try { app.getSystemService(android.telephony.TelephonyManager::class.java).isEmergencyNumber(number) } catch (_: Exception) { true }
    fun onMainTabChanged(tab: Int) {
        if (mainTab == tab) return
        mainTab = tab
        reconcileAutomaticServer()
    }
    fun holdSettingsServer(): AutoCloseable {
        settingsOperations.incrementAndGet()
        val closed = AtomicBoolean(false)
        return AutoCloseable {
            if (closed.compareAndSet(false, true)) {
                settingsOperations.decrementAndGet()
                scope.launch { reconcileAutomaticServer() }
            }
        }
    }
    private suspend fun prepareAutomaticServer(): Outcome<Unit> {
        // Settings may read an already-running server during a recording; do not restart that session.
        if ((currentRecording != null || finalizingRecording.value || automation.pendingRecording) && automation.ready())
            return Outcome.Ok(Unit)
        return automation.start(forRecording = true)
    }
    private fun preparationReasons(): Set<String> = buildSet {
        if (settingsInUse()) add("settings")
        TelecomCallRegistry.calls.value.filter { live ->
            live.state in setOf(android.telecom.Call.STATE_NEW, android.telecom.Call.STATE_SELECT_PHONE_ACCOUNT,
                android.telecom.Call.STATE_RINGING, android.telecom.Call.STATE_DIALING,
                android.telecom.Call.STATE_CONNECTING, android.telecom.Call.STATE_ACTIVE) &&
                !live.number.isNullOrBlank() && !isEmergency(live.number!!) &&
                !live.call.details.hasProperty(android.telecom.Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL)
        }.forEach { add("call:${it.id}") }
    }
    private fun reconcileAutomaticServer() {
        if (!automation.enabled) {
            serverPreparation.update(emptySet())
            return
        }
        val reasons = preparationReasons()
        serverPreparation.update(reasons)
        if (reasons.isEmpty()) scheduleAutomationStop()
    }
    suspend fun awaitSettingsPreparation(retry: Boolean = false): Outcome<Unit> {
        if (!automation.enabled) return Outcome.Ok(Unit)
        serverPreparation.update(preparationReasons() + "settings", retry)
        return serverPreparation.awaitCurrent() ?: Outcome.Ok(Unit)
    }
    fun automaticStopAllowed(): Boolean = automation.enabled && !serverNeeded() &&
        runtime().idle && currentRecording == null && !finalizingRecording.value && !automation.pendingRecording
    fun automaticStopRequested(): Boolean = automation.managed || (mainVisible && mainTab != 4)
    suspend fun stopAutomaticServer(): Outcome<Unit> {
        if (!automaticStopAllowed()) return failure(ErrorCode.BUSY, "설정·통화·녹음 처리가 있어 자동 종료를 보류합니다", true)
        return automation.stop(includeUnmanaged = mainVisible && mainTab != 4)
    }
    fun onForeground(foreground: Boolean, mainResumed: Boolean = false, settingsResumed: Boolean = false) {
        runtimeState.foreground = foreground
        mainVisible = mainResumed
        settingsChildVisible = settingsResumed
        if(foreground) kr.smartdialer.app.calling.DialerInCallService.active?.refreshContactNames()
        reconcileAutomaticServer()
        if (!foreground) { queueLoop?.cancel(); queueLoop = null }
        else if (queueLoop == null) queueLoop = scope.launch {
            while (isActive) { try { runAi() } catch (e: CancellationException) { throw e } catch (_: Exception) { }; delay(3000) }
        }
    }
    @Volatile var diagnosticsOnly = false
    suspend fun runAi(): Outcome<Boolean> = aiMutex.withLock {
        if(diagnosticsOnly) return@withLock Outcome.Ok(false)
        aiBusy = true
        aiProcessing.value = true
        try {
            val result = withContext(Dispatchers.IO) { aiRunner.runNext() }
            if(result is Outcome.Ok && result.value) withContext(Dispatchers.IO) {
                aiRunner.lastCompletedJob?.takeIf { it.kind == JobKind.TRANSCRIBE && autoSummary() }?.let { scheduleSummary(it.recordingId) }
            }
            result
        } finally { aiBusy = false; aiProcessing.value = false }
    }

    suspend fun <T> withEngineTest(block:suspend ()->T):T = aiMutex.withLock {
        check(runtime().idle) { "통화 중에는 엔진을 테스트할 수 없습니다" }
        aiBusy=true; aiProcessing.value=true
        try { withContext(Dispatchers.IO) { block() } } finally { aiBusy=false; aiProcessing.value=false }
    }
    private suspend fun jobBlocked(job:kr.smartdialer.core.model.Job):String? {
        if(jobs.isAutomatic(job.id)) {
            if(job.kind==JobKind.TRANSCRIBE && !autoTranscribe()) return "자동 전사 OFF · 수동 전사를 선택하세요"
            if(job.kind==JobKind.SUMMARIZE && !autoSummary()) return "자동 요약 OFF · 수동 요약을 선택하세요"
        }
        if(job.kind==JobKind.SUMMARIZE && rawSummary(jobs.requestedSummaryModel(job.id) ?: "nano")==null) return "Qwen 지원 종료 · 요약 엔진을 다시 선택하세요"
        return null
    }
    private suspend fun scheduleAutomatic(id:String) {
        if(autoTranscribe() && library.transcripts(id).isEmpty()) {
            val row=library.recording(id) ?: return
            val engine=preferredSpeechEngine()
            if(speech.capabilities().any { it.engine==engine && it.capability.ready }) {
                val result=jobs.enqueueTranscription(id,row.sha256,engine,clock.nowMs(),automatic=true)
            }
        } else if(autoSummary()) scheduleSummary(id)
    }
    private suspend fun scheduleSummary(id:String) {
        if(!autoSummary() || !summaryEngine.capabilityFor("ko-KR",summaryModel()).ready) return
        val transcript=library.transcripts(id).firstOrNull { it.kind=="ORIGINAL" } ?: return
        val result=jobs.enqueueSummary(id,transcript.id,summaryModel(),clock.nowMs(),automatic=true)
    }

    fun onCallsChanged() {
        reconcileAutomaticServer()
        scope.launch { recordingMutex.withLock {
        val calls = TelecomCallRegistry.calls.value
        if (calls.isNotEmpty()) playback.pause()
        val unsafe = calls.any { live -> live.call.details.hasProperty(android.telecom.Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL) || live.number.let { it.isNullOrBlank() || isEmergency(it) } }
        if (currentRecording != null && (calls.isEmpty() || unsafe)) finishRecording(calls.isEmpty())
        if (calls.isEmpty()) suppressed.clear()
        val live = calls.firstOrNull { it.state == android.telecom.Call.STATE_ACTIVE }
        if (!unsafe && live != null && currentRecording == null && live.id !in suppressed) {
            if (recordingTargets.allows(live.number)) beginRecording(live)
            else if (features.getBoolean("auto_record", false)) recordingText.value = "자동 녹음 대상이 아닌 번호입니다"
        }
        if (calls.isEmpty()) scheduleAutomationStop()
    } } }
    fun startRecordingManually() { scope.launch { recordingMutex.withLock {
        val calls = TelecomCallRegistry.calls.value
        if (calls.any { live -> live.call.details.hasProperty(android.telecom.Call.Details.PROPERTY_NETWORK_IDENTIFIED_EMERGENCY_CALL) || live.number.let { it.isNullOrBlank() || isEmergency(it) } }) { recordingText.value = "긴급 또는 번호 미확인 통화는 녹음하지 않습니다"; return@withLock }
        val live = calls.firstOrNull { it.state == android.telecom.Call.STATE_ACTIVE }
        if (live == null) recordingText.value = "연결된 통화가 없습니다" else beginRecording(live)
    } } }
    fun stopRecordingManually() { scope.launch { recordingMutex.withLock { currentRecording?.let { suppressed += it }; finishRecording(false) } } }
    private suspend fun beginRecording(live: kr.smartdialer.platform.calling.LiveCall) {
        if (currentRecording != null) return
        var target = live
        try {
            if (automation.pendingRecording) { recordingText.value = "이전 녹음 저장 확인이 필요합니다. SHIZUKU 자동화 설정에서 정리하세요"; suppressed += live.id; return }
            if (automation.enabled && debug.module == "external") {
                recordingText.value = "Shizuku 자동 시작 대기 중"
                val started = serverPreparation.awaitFor("call:${live.id}") ?: automation.start(forRecording = true)
                val active = TelecomCallRegistry.calls.value.firstOrNull { it.id == live.id && it.state == android.telecom.Call.STATE_ACTIVE }
                if (active == null) { recordingText.value = "녹음 대기"; scheduleAutomationStop(); return }
                if (started is Outcome.Err) { suppressed += live.id; recordingText.value = started.problem.reason; return }
                if (active.number.isNullOrBlank() || isEmergency(active.number!!)) { recordingText.value = "긴급 또는 번호 미확인 통화는 녹음하지 않습니다"; return }
                target = active
            }
            val call = CallEntry(target.id, normalizedNumber = target.number, displayName = target.name, startedAtMs = target.call.details.creationTimeMillis,
                direction = if (target.call.details.callDirection == android.telecom.Call.Details.DIRECTION_INCOMING) Direction.INCOMING else Direction.OUTGOING,
                source = CallSource.SYSTEM, confidence = Confidence.CONFIRMED, emergency = false, media = if (target.video) MediaKind.VIDEO else MediaKind.VOICE)
            withContext(Dispatchers.IO) { library.saveCall(call) }
            automation.recordingOpening()
            when (val result = recorder.start(target.id)) {
                is Outcome.Ok -> { currentRecording = target.id; recordingCall.value = target.id; recordingText.value = "녹음 중 · 혼합 채널 (양방향 품질 미확인)" }
                is Outcome.Err -> {
                    if (result.problem.code in setOf(ErrorCode.UNSUPPORTED, ErrorCode.PERMISSION_REQUIRED)) automation.recordingSaved()
                    suppressed += live.id; recordingText.value = result.problem.reason
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { suppressed += live.id; recordingText.value = "녹음 준비 실패 · 자동 종료는 저장 확인까지 보류됩니다" }
    }
    private suspend fun finishRecording(sessionEnded: Boolean) {
        if (currentRecording == null) return
        finalizingRecording.value = true
        try {
            currentRecording = null
            recordingCall.value = null
            val result = recorder.stopAndVerify()
            if (result is Outcome.Err) { recordingText.value = result.problem.reason; return }
            val recording = (result as Outcome.Ok).value
            try {
                var folderNote = ""
                val stored = try { RecordingFiles(app, this).saveNew(recording) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { folderNote = " · 지정 폴더 저장 실패, 앱 내부 원본 보존"; recording }
                withContext(Dispatchers.IO) { library.saveRecording(stored); scheduleAutomatic(stored.id) }
                if (recording.quality != AudioQuality.PARTIAL) automation.recordingSaved()
                if (stored.uri != recording.uri) withContext(Dispatchers.IO) {
                    val stagingRoot = java.io.File(app.filesDir, "recordings").canonicalFile
                    val staging = java.io.File(stagingRoot, recording.originalName).canonicalFile
                    if (staging.parentFile == stagingRoot && staging.name.startsWith("통화_")) staging.delete()
                }
                recordingText.value = "녹음 저장됨 · ${recording.quality}$folderNote"
                val request = androidx.work.OneTimeWorkRequestBuilder<kr.smartdialer.app.work.AiQueueWorker>().build()
                androidx.work.WorkManager.getInstance(app).enqueueUniqueWork("audio-transcription", androidx.work.ExistingWorkPolicy.KEEP, request)
                if (sessionEnded) scheduleAutomationStop()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { recordingText.value = "녹음 파일은 보존됐으나 DB 연결에 실패했습니다. 자동 종료를 보류합니다" }
        } finally { finalizingRecording.value = false; reconcileAutomaticServer() }
    }
    private fun scheduleAutomationStop() {
        if (!automaticStopRequested() || !automaticStopAllowed()) return
        // Never cancel an in-flight STOP: its guard must finish recovery if a new call/settings request arrives.
        androidx.work.WorkManager.getInstance(app).enqueueUniqueWork("shizuku-auto-stop", androidx.work.ExistingWorkPolicy.APPEND_OR_REPLACE,
            androidx.work.OneTimeWorkRequestBuilder<kr.smartdialer.app.work.AutomationStopWorker>()
                .setInitialDelay(1, java.util.concurrent.TimeUnit.SECONDS).build())
    }
}

