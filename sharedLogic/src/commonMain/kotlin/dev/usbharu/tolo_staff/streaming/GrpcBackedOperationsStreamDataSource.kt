package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

data class OperationsPageConfig(
    val threadPageSize: Int = 20,
    val threadMessagePageSize: Int = 20,
    val assignmentPageSize: Int = 50,
    val instructionPageSize: Int = 50,
)

open class GrpcBackedOperationsStreamDataSource(
    private val remoteDataSource: GrpcOperationsPollingRemoteDataSource,
    private val changeNotifier: OperationsChangeNotifier = NoOpOperationsChangeNotifier(),
    private val pageConfig: OperationsPageConfig = OperationsPageConfig(),
    coroutineContext: CoroutineContext = Dispatchers.Default,
) : OperationsStreamDataSource {
    private val logger = AppLogger.withTag("GrpcBackedOperationsStreamDataSource")
    private val workerContext: CoroutineContext = coroutineContext
    private var scope = CoroutineScope(SupervisorJob() + coroutineContext)
    private val refreshStateMutex = Mutex()
    private var refreshStates = mutableMapOf<String, RefreshState>()

    private class RefreshState {
        var running: Boolean = false
        var rerun: Boolean = false
    }

    private val pointsFlow = MutableStateFlow<List<OperationPoint>>(emptyList())
    private val staffFlow = MutableStateFlow<List<OperationStaff>>(emptyList())
    private val assignmentsFlow = MutableStateFlow<List<OperationAssignment>>(emptyList())
    private val threadsFlow = MutableStateFlow<List<OperationThread>>(emptyList())
    private val messageCacheFlow = MutableStateFlow<Map<String, List<OperationMessage>>>(emptyMap())
    private val relevantInstructionsFlows = mutableMapOf<String, MutableStateFlow<List<OperationInstruction>>>()
    private val staffObserverJobs = mutableMapOf<String, Job>()
    private var globalObserverJob: Job? = null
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
        return relevantInstructionsFlows.values.firstOrNull()?.asStateFlow()
            ?: MutableStateFlow<List<OperationInstruction>>(emptyList())
    }

    override fun observeRelevantInstructions(currentStaffId: String): Flow<List<OperationInstruction>> {
        start()
        ensureStaffSubscription(currentStaffId)
        return relevantInstructionsFlow(currentStaffId).asStateFlow()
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
        return messageCacheFlow.asStateFlow()
            .map { cache ->
                val visibleThreadIds = threadsFlow.value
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
        if (started) {
            return
        }
        started = true
        scope = CoroutineScope(SupervisorJob() + workerContext)
        logger.info { "Starting Connect-backed operations stream" }
        refreshGlobalData()
        globalObserverJob = scope.launch {
            changeNotifier.observeGlobal().collect { change ->
                logger.debug { "Received global change head: $change" }
                handleGlobalChange(change)
            }
        }
    }

    override fun stop() {
        logger.info { "Stopping Connect-backed operations stream" }
        globalObserverJob?.cancel()
        globalObserverJob = null
        staffObserverJobs.values.forEach(Job::cancel)
        staffObserverJobs.clear()
        refreshStates = mutableMapOf()
        scope.cancel()
        started = false
    }

    override suspend fun refreshNow(currentStaffId: String) {
        if (!started) {
            start()
        }
        safeRefresh("refreshNow.staff") { refreshStaff() }
        if (currentStaffId.isNotBlank() && currentStaffId != UNKNOWN_STAFF_ID) {
            startStaffObserver(currentStaffId)
            safeRefresh("refreshNow.assignments") { refreshAssignments() }
            safeRefresh("refreshNow.instructions") { refreshRelevantInstructions(currentStaffId) }
            safeRefresh("refreshNow.threads") { refreshThreadsForStaff(currentStaffId) }
        }
    }

    private fun handleGlobalChange(change: OperationsChangeHead) {
        when (change.entityType) {
            OperationEntityType.POINT -> launchRefresh("global.points", "points") { refreshPoints() }
            OperationEntityType.STAFF -> launchRefresh("global.staff", "staff") { refreshStaff() }
            OperationEntityType.ASSIGNMENT -> launchRefresh("global.assignments", "assignments") { refreshAssignments() }
            OperationEntityType.UNKNOWN -> {
                launchRefresh("global.unknown.points", "points") { refreshPoints() }
                launchRefresh("global.unknown.staff", "staff") { refreshStaff() }
                launchRefresh("global.unknown.assignments", "assignments") { refreshAssignments() }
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
            -> launchRefresh("staff.scoped:$staffId", "staffScoped:$staffId") {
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
        if (staffObserverJobs.containsKey(currentStaffId)) {
            return
        }

        refreshStaffScopedData(currentStaffId)
        startStaffObserver(currentStaffId)
    }

    private fun startStaffObserver(currentStaffId: String) {
        if (currentStaffId.isBlank() || currentStaffId == UNKNOWN_STAFF_ID) {
            return
        }
        if (staffObserverJobs.containsKey(currentStaffId)) {
            return
        }
        staffObserverJobs[currentStaffId] = scope.launch {
            changeNotifier.observeStaff(currentStaffId).collect { change ->
                logger.debug { "Received staff change head: staffId=$currentStaffId, change=$change" }
                handleStaffChange(currentStaffId, change)
            }
        }
    }

    private fun refreshGlobalData() {
        launchRefresh("initial.points", "points") { refreshPoints() }
        launchRefresh("initial.staff", "staff") { refreshStaff() }
    }

    private fun refreshStaffScopedData(currentStaffId: String) {
        launchRefresh("initial.assignments", "assignments") { refreshAssignments() }
        launchRefresh("initial.instructions:$currentStaffId", "instructions:$currentStaffId") {
            refreshRelevantInstructions(currentStaffId)
        }
        launchRefresh("initial.threads:$currentStaffId", "threads:$currentStaffId") {
            refreshThreadsForStaff(currentStaffId)
        }
    }

    private suspend fun refreshStaffScopedNow(currentStaffId: String) {
        refreshRelevantInstructions(currentStaffId)
        refreshThreadsForStaff(currentStaffId)
    }

    private fun launchRefresh(
        name: String,
        key: String = name,
        block: suspend () -> Unit,
    ) {
        scope.launch {
            val state = refreshStateMutex.withLock {
                refreshStates.getOrPut(key) { RefreshState() }
            }
            val shouldStart = refreshStateMutex.withLock {
                if (state.running) {
                    state.rerun = true
                    false
                } else {
                    state.running = true
                    true
                }
            }
            if (!shouldStart) {
                return@launch
            }
            try {
                do {
                    refreshStateMutex.withLock { state.rerun = false }
                    safeRefresh(name, block)
                } while (refreshStateMutex.withLock {
                    if (state.rerun) {
                        true
                    } else {
                        state.running = false
                        false
                    }
                })
            } finally {
                withContext(NonCancellable) {
                    refreshStateMutex.withLock {
                        state.running = false
                        state.rerun = false
                    }
                }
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

    private suspend fun refreshPoints() {
        pointsFlow.value = remoteDataSource.listPoints()
    }

    private suspend fun refreshStaff() {
        staffFlow.value = remoteDataSource.listStaff()
    }

    private suspend fun refreshAssignments() {
        assignmentsFlow.value = remoteDataSource
            .listAssignmentsPage(pageSize = pageConfig.assignmentPageSize)
            .items
    }

    private suspend fun refreshRelevantInstructions(currentStaffId: String) {
        relevantInstructionsFlow(currentStaffId).value = remoteDataSource
            .listRelevantInstructionsPage(
                staffId = currentStaffId,
                pageSize = pageConfig.instructionPageSize,
            )
            .items
    }

    private suspend fun refreshThreadsForStaff(
        currentStaffId: String,
        refreshMessages: Boolean = true,
    ) {
        val page = remoteDataSource.listThreadsPage(pageSize = pageConfig.threadPageSize)
        val threads = page.items.map { thread ->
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
        threadsFlow.value = threads
        if (refreshMessages) {
            threads
                .filter { it.isVisibleTo(currentStaffId) }
                .forEach { thread -> refreshThreadMessagesSuspended(thread.threadId) }
        }
    }

    private fun refreshThreadMessages(threadId: String) {
        launchRefresh("threadMessages:$threadId", "threadMessages:$threadId") {
            refreshThreadMessagesSuspended(threadId)
        }
    }

    private suspend fun refreshThreadMessagesSuspended(threadId: String) {
        val page = remoteDataSource.listThreadMessagesPage(
            threadId = threadId,
            pageSize = pageConfig.threadMessagePageSize,
        )
        messageCacheFlow.update { cache -> cache + (threadId to page.items) }
    }

    private fun relevantInstructionsFlow(currentStaffId: String): MutableStateFlow<List<OperationInstruction>> =
        relevantInstructionsFlows.getOrPut(currentStaffId) { MutableStateFlow(emptyList()) }

    private fun subscribedStaffIds(): List<String> =
        (relevantInstructionsFlows.keys + staffObserverJobs.keys).distinct()

    private fun OperationThread.isVisibleTo(currentStaffId: String): Boolean =
        threadId == STAFF_CONVERSATION_THREAD_ID || currentStaffId in members

    private companion object {
        const val UNKNOWN_STAFF_ID = "unknown"
    }
}
