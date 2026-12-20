package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.internal.SynchronizedObject
import kotlinx.coroutines.internal.synchronized
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

data class OperationsPageConfig(
    val threadPageSize: Int = 20,
    val threadMessagePageSize: Int = 20,
    val assignmentPageSize: Int = 50,
    val instructionPageSize: Int = 50,
)

@OptIn(InternalCoroutinesApi::class)
open class GrpcBackedOperationsStreamDataSource(
    private val remoteDataSource: GrpcOperationsPollingRemoteDataSource,
    private val changeNotifier: OperationsChangeNotifier = NoOpOperationsChangeNotifier(),
    private val pageConfig: OperationsPageConfig = OperationsPageConfig(),
    coroutineContext: CoroutineContext = Dispatchers.Default,
    private val session: OperationsSession? = null,
) : OperationsStreamDataSource {
    private val logger = AppLogger.withTag("GrpcBackedOperationsStreamDataSource")
    private val workerContext: CoroutineContext = coroutineContext
    private val stateLock = SynchronizedObject()
    private var scope = CoroutineScope(SupervisorJob() + workerContext)
    private var refreshStates = mutableMapOf<String, RefreshState>()
    private var dataGeneration = 0L
    private var lastSessionKey: Pair<String, String>? = null

    private class RefreshState {
        var running: Boolean = false
        var rerun: Boolean = false
        var completion: CompletableDeferred<Unit>? = null
    }

    private val pointsFlow = MutableStateFlow<List<OperationPoint>>(emptyList())
    private val staffFlow = MutableStateFlow<List<OperationStaff>>(emptyList())
    private val assignmentsFlow = MutableStateFlow<List<OperationAssignment>>(emptyList())
    private val threadsFlow = MutableStateFlow<List<OperationThread>>(emptyList())
    private val messageCacheFlow = MutableStateFlow<Map<String, List<OperationMessage>>>(emptyMap())
    private val instructionsFlow = MutableStateFlow<List<OperationInstruction>>(emptyList())
    private val relevantInstructionsFlows = mutableMapOf<String, MutableStateFlow<List<OperationInstruction>>>()
    private val staffObserverJobs = mutableMapOf<String, Job>()
    private var globalObserverJob: Job? = null
    private var sessionObserverJob: Job? = null
    private var started = false

    override fun observePoints(): Flow<List<OperationPoint>> {
        start()
        return pointsFlow.asStateFlow()
    }

    override fun observeStaff(): Flow<List<OperationStaff>> {
        start()
        return staffFlow.asStateFlow()
    }

    override fun observeAssignments(): Flow<List<OperationAssignment>> {
        start()
        return assignmentsFlow.asStateFlow()
    }

    override fun observeInstructions(): Flow<List<OperationInstruction>> {
        start()
        return instructionsFlow.asStateFlow()
    }

    override fun observeRelevantInstructions(currentStaffId: String): Flow<List<OperationInstruction>> {
        start()
        ensureStaffSubscription(currentStaffId)
        return synchronized(stateLock) {
            relevantInstructionsFlowLocked(currentStaffId).asStateFlow()
        }
    }

    override fun observeThreads(): Flow<List<OperationThread>> {
        start()
        return threadsFlow.asStateFlow()
    }

    override fun observeMessages(): Flow<List<OperationMessage>> {
        start()
        return messageCacheFlow.asStateFlow()
            .map { cache -> cache.values.flatten().sortedOperationMessages() }
    }

    override fun observeMessages(currentStaffId: String): Flow<List<OperationMessage>> {
        start()
        ensureStaffSubscription(currentStaffId)
        return combine(messageCacheFlow, threadsFlow) { cache, threads ->
            val visibleThreadIds = threads
                .asSequence()
                .filter { it.isVisibleTo(currentStaffId) }
                .map { it.threadId }
                .toSet() + STAFF_CONVERSATION_THREAD_ID
            cache
                .filterKeys(visibleThreadIds::contains)
                .values
                .flatten()
                .sortedOperationMessages()
        }
    }

    override fun observeThreadMessages(threadId: String, currentStaffId: String): Flow<List<OperationMessage>> {
        start()
        ensureStaffSubscription(currentStaffId)
        refreshThreadMessages(threadId)
        return messageCacheFlow.asStateFlow()
            .map { cache -> cache[threadId].orEmpty().sortedOperationMessages() }
    }

    override fun start() {
        val startedScope: CoroutineScope
        val sessionToObserve: OperationsSession?
        synchronized(stateLock) {
            if (started) {
                return
            }
            started = true
            scope = CoroutineScope(SupervisorJob() + workerContext)
            startedScope = scope
            refreshStates = mutableMapOf()
            lastSessionKey = session?.current?.let { it.tenantId to it.eventId }
            sessionToObserve = session
        }
        logger.info { "Starting Connect-backed operations stream" }
        refreshGlobalData()
        val globalJob = startedScope.launch {
            changeNotifier.observeGlobal().collect { change ->
                logger.debug { "Received global change head: $change" }
                handleGlobalChange(change)
            }
        }
        synchronized(stateLock) {
            if (started && scope === startedScope) {
                globalObserverJob = globalJob
            } else {
                globalJob.cancel()
            }
        }
        if (sessionToObserve != null) {
            val observerJob = startedScope.launch {
                sessionToObserve.scope
                    .map { it.tenantId to it.eventId }
                    .distinctUntilChanged()
                    .collect { key ->
                        val cleared = synchronized(stateLock) {
                            if (!started || scope !== startedScope) {
                                return@synchronized false
                            }
                            val previous = lastSessionKey
                            if (previous == null) {
                                lastSessionKey = key
                                false
                            } else if (previous != key) {
                                lastSessionKey = key
                                clearCachedDataLocked()
                                true
                            } else {
                                false
                            }
                        }
                        if (cleared) {
                            logger.info {
                                "Cleared cached operations data after scope change: tenantId=${key.first}, eventId=${key.second}"
                            }
                        }
                    }
            }
            synchronized(stateLock) {
                if (started && scope === startedScope) {
                    sessionObserverJob = observerJob
                } else {
                    observerJob.cancel()
                }
            }
        }
    }

    override fun stop() {
        synchronized(stateLock) {
            logger.info { "Stopping Connect-backed operations stream" }
            globalObserverJob?.cancel()
            globalObserverJob = null
            sessionObserverJob?.cancel()
            sessionObserverJob = null
            staffObserverJobs.values.forEach(Job::cancel)
            staffObserverJobs.clear()
            refreshStates = mutableMapOf()
            lastSessionKey = null
            started = false
            clearCachedDataLocked()
            scope.cancel()
        }
    }

    override suspend fun refreshNow(currentStaffId: String) {
        if (!started) {
            start()
        }
        if (currentStaffId.isNotBlank() && currentStaffId != UNKNOWN_STAFF_ID) {
            startStaffObserver(currentStaffId)
            val assignments = requestRefresh(
                name = "refreshNow.assignments",
                key = "assignments",
            ) { refreshAssignments() }
            val snapshot = requestRefresh(
                name = "refreshNow.staff:$currentStaffId",
                key = staffScopedRefreshKey(currentStaffId),
            ) { refreshStaffScopedNow(currentStaffId) }
            assignments.await()
            snapshot.await()
        } else {
            requestRefresh(
                name = "refreshNow.staff",
                key = "staff",
            ) { refreshStaff() }.await()
        }
    }

    private fun handleGlobalChange(change: OperationsChangeHead) {
        when (change.entityType) {
            OperationEntityType.POINT -> requestRefresh("global.points", "points") { refreshPoints() }
            OperationEntityType.STAFF -> requestRefresh("global.staff", "staff") { refreshStaff() }
            OperationEntityType.ASSIGNMENT -> requestRefresh("global.assignments", "assignments") { refreshAssignments() }
            OperationEntityType.UNKNOWN -> {
                requestRefresh("global.unknown.points", "points") { refreshPoints() }
                requestRefresh("global.unknown.staff", "staff") { refreshStaff() }
                requestRefresh("global.unknown.assignments", "assignments") { refreshAssignments() }
            }

            OperationEntityType.INSTRUCTION,
            OperationEntityType.MESSAGE,
            OperationEntityType.THREAD,
            OperationEntityType.REPORT,
            -> Unit
        }
    }

    private fun handleStaffChange(staffId: String, change: OperationsChangeHead) {
        when (change.entityType) {
            OperationEntityType.INSTRUCTION,
            OperationEntityType.MESSAGE,
            OperationEntityType.THREAD,
            OperationEntityType.REPORT,
            OperationEntityType.UNKNOWN,
            -> requestRefresh(
                name = "staff.scoped:$staffId",
                key = staffScopedRefreshKey(staffId),
            ) {
                refreshStaffScopedNow(staffId)
            }

            OperationEntityType.POINT,
            OperationEntityType.STAFF,
            OperationEntityType.ASSIGNMENT,
            -> Unit
        }
    }

    private fun ensureStaffSubscription(currentStaffId: String) {
        if (currentStaffId.isBlank() || currentStaffId == UNKNOWN_STAFF_ID) {
            return
        }
        val alreadySubscribed = synchronized(stateLock) {
            staffObserverJobs.containsKey(currentStaffId)
        }
        if (alreadySubscribed) {
            return
        }

        refreshStaffScopedData(currentStaffId)
        startStaffObserver(currentStaffId)
    }

    private fun startStaffObserver(currentStaffId: String) {
        if (currentStaffId.isBlank() || currentStaffId == UNKNOWN_STAFF_ID) {
            return
        }
        val startedScope = synchronized(stateLock) {
            if (staffObserverJobs.containsKey(currentStaffId)) {
                return
            }
            scope
        }
        val job = startedScope.launch {
            changeNotifier.observeStaff(currentStaffId).collect { change ->
                logger.debug { "Received staff change head: staffId=$currentStaffId, change=$change" }
                handleStaffChange(currentStaffId, change)
            }
        }
        synchronized(stateLock) {
            if (started && scope === startedScope && !staffObserverJobs.containsKey(currentStaffId)) {
                staffObserverJobs[currentStaffId] = job
            } else {
                job.cancel()
            }
        }
    }

    private fun refreshGlobalData() {
        requestRefresh("initial.points", "points") { refreshPoints() }
        requestRefresh("initial.staff", "staff") { refreshStaff() }
    }

    private fun refreshStaffScopedData(currentStaffId: String) {
        requestRefresh("initial.assignments", "assignments") { refreshAssignments() }
        requestRefresh(
            name = "initial.staff:$currentStaffId",
            key = staffScopedRefreshKey(currentStaffId),
        ) {
            refreshStaffScopedNow(currentStaffId)
        }
    }

    private suspend fun refreshStaffScopedNow(currentStaffId: String) {
        refreshStaffScopedSnapshot(currentStaffId)
    }

    private fun staffScopedRefreshKey(staffId: String): String = "staffScoped:$staffId"

    private fun requestRefresh(
        name: String,
        key: String = name,
        block: suspend () -> Unit,
    ): CompletableDeferred<Unit> {
        val startedScope: CoroutineScope
        val state: RefreshState
        val shouldStart: Boolean
        val completion: CompletableDeferred<Unit>
        synchronized(stateLock) {
            startedScope = scope
            state = refreshStates.getOrPut(key) { RefreshState() }
            if (state.running) {
                state.rerun = true
                shouldStart = false
                completion = state.completion ?: CompletableDeferred<Unit>().also { state.completion = it }
            } else {
                state.running = true
                state.rerun = false
                shouldStart = true
                completion = CompletableDeferred<Unit>()
                state.completion = completion
            }
        }
        if (shouldStart) {
            startedScope.launch {
                runRefreshLoop(name, state, block, completion)
            }
        }
        return completion
    }

    private suspend fun runRefreshLoop(
        name: String,
        state: RefreshState,
        block: suspend () -> Unit,
        completion: CompletableDeferred<Unit>,
    ) {
        try {
            do {
                safeRefresh(name, block)
            } while (synchronized(stateLock) {
                if (state.rerun) {
                    state.rerun = false
                    true
                } else {
                    state.running = false
                    false
                }
            })
        } finally {
            withContext(NonCancellable) {
                synchronized(stateLock) {
                    state.running = false
                    state.rerun = false
                    if (state.completion === completion) {
                        state.completion = null
                    }
                }
                completion.complete(Unit)
            }
        }
    }

    private suspend fun safeRefresh(name: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            logger.warn(throwable) { "Failed to refresh operations data: refresh=$name" }
        }
    }

    private fun currentGeneration(): Long = synchronized(stateLock) { dataGeneration }

    private suspend fun refreshPoints() {
        val generation = currentGeneration()
        val points = remoteDataSource.listPoints()
        synchronized(stateLock) {
            if (generation == dataGeneration) {
                pointsFlow.value = points
            }
        }
    }

    private suspend fun refreshStaff() {
        val generation = currentGeneration()
        val staff = remoteDataSource.listStaff()
        synchronized(stateLock) {
            if (generation == dataGeneration) {
                staffFlow.value = staff
            }
        }
    }

    private suspend fun refreshAssignments() {
        val generation = currentGeneration()
        val assignments = remoteDataSource
            .listAssignmentsPage(pageSize = pageConfig.assignmentPageSize)
            .items
        synchronized(stateLock) {
            if (generation == dataGeneration) {
                assignmentsFlow.value = assignments
            }
        }
    }

    private suspend fun refreshStaffScopedSnapshot(currentStaffId: String) {
        val generation = currentGeneration()
        val snapshot = remoteDataSource.fetchStaffSnapshot()
        val staffNames = snapshot.staff.associate { it.staffId to it.name }
        val instructions = snapshot.messages.mapNotNull { message ->
            message.toOperationInstructionOrNull(staffIds = listOf(currentStaffId), staffNames = staffNames)
        }
        val threads = listOf(buildStaffThread(snapshot.messages)).map { thread ->
            if (
                thread.threadId == STAFF_CONVERSATION_THREAD_ID &&
                currentStaffId.isNotBlank() &&
                currentStaffId != UNKNOWN_STAFF_ID &&
                currentStaffId !in thread.members
            ) {
                thread.copy(members = thread.members + currentStaffId)
            } else {
                thread
            }
        }
        val messages = snapshot.messages.map { message -> message.toOperationMessage(staffNames) }
        val messagesByThread = messages.groupBy { it.threadId }
        synchronized(stateLock) {
            if (generation != dataGeneration) {
                return
            }
            staffFlow.value = snapshot.staff
            relevantInstructionsFlowLocked(currentStaffId).value = instructions
            instructionsFlow.value = instructions
            threadsFlow.value = threads
            val visibleThreadIds = threads
                .asSequence()
                .filter { it.isVisibleTo(currentStaffId) }
                .map { it.threadId }
                .toSet() + STAFF_CONVERSATION_THREAD_ID
            messageCacheFlow.update { cache ->
                val updated = cache.toMutableMap()
                visibleThreadIds.forEach { threadId ->
                    updated[threadId] = messagesByThread[threadId].orEmpty()
                }
                updated
            }
        }
    }

    private fun refreshThreadMessages(threadId: String) {
        requestRefresh(
            name = "threadMessages:$threadId",
            key = "threadMessages:$threadId",
        ) {
            refreshThreadMessagesSuspended(threadId)
        }
    }

    private suspend fun refreshThreadMessagesSuspended(threadId: String) {
        val generation = currentGeneration()
        val page = remoteDataSource.listThreadMessagesPage(
            threadId = threadId,
            pageSize = pageConfig.threadMessagePageSize,
        )
        synchronized(stateLock) {
            if (generation == dataGeneration) {
                messageCacheFlow.update { cache -> cache + (threadId to page.items) }
            }
        }
    }

    private fun relevantInstructionsFlowLocked(
        currentStaffId: String,
    ): MutableStateFlow<List<OperationInstruction>> =
        relevantInstructionsFlows.getOrPut(currentStaffId) { MutableStateFlow(emptyList()) }

    private fun clearCachedDataLocked() {
        dataGeneration += 1
        pointsFlow.value = emptyList()
        staffFlow.value = emptyList()
        assignmentsFlow.value = emptyList()
        threadsFlow.value = emptyList()
        messageCacheFlow.value = emptyMap()
        instructionsFlow.value = emptyList()
        relevantInstructionsFlows.values.forEach { it.value = emptyList() }
        relevantInstructionsFlows.clear()
        staffObserverJobs.values.forEach(Job::cancel)
        staffObserverJobs.clear()
        refreshStates = mutableMapOf()
    }

    private fun OperationThread.isVisibleTo(currentStaffId: String): Boolean =
        threadId == STAFF_CONVERSATION_THREAD_ID || currentStaffId in members

    private companion object {
        const val UNKNOWN_STAFF_ID = "unknown"
    }
}
