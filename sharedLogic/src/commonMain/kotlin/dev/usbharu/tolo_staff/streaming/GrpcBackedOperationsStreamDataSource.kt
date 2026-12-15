package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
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
    private val scope = CoroutineScope(SupervisorJob() + coroutineContext)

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
            OperationEntityType.POINT -> launchRefresh("global.points") { refreshPoints() }
            OperationEntityType.STAFF -> launchRefresh("global.staff") { refreshStaff() }
            OperationEntityType.ASSIGNMENT -> launchRefresh("global.assignments") { refreshAssignments() }
            OperationEntityType.INSTRUCTION,
            OperationEntityType.MESSAGE,
            OperationEntityType.THREAD,
            OperationEntityType.REPORT,
            -> subscribedStaffIds().forEach { staffId ->
                launchRefresh("global.staffScoped:$staffId") { refreshStaffScopedNow(staffId) }
            }

            OperationEntityType.UNKNOWN -> {
                launchRefresh("global.unknown.points") { refreshPoints() }
                launchRefresh("global.unknown.staff") { refreshStaff() }
                launchRefresh("global.unknown.assignments") { refreshAssignments() }
                subscribedStaffIds().forEach { staffId ->
                    launchRefresh("global.unknown.staffScoped:$staffId") { refreshStaffScopedNow(staffId) }
                }
            }
        }
    }

    private fun handleStaffChange(staffId: String, change: OperationsChangeHead) {
        when (change.entityType) {
            OperationEntityType.POINT -> launchRefresh("staff.points") { refreshPoints() }
            OperationEntityType.STAFF -> launchRefresh("staff.staff") { refreshStaff() }
            OperationEntityType.ASSIGNMENT -> launchRefresh("staff.assignments") { refreshAssignments() }
            OperationEntityType.INSTRUCTION,
            OperationEntityType.MESSAGE,
            OperationEntityType.THREAD,
            OperationEntityType.REPORT,
            -> launchRefresh("staff.scoped:$staffId") { refreshStaffScopedNow(staffId) }

            OperationEntityType.UNKNOWN -> {
                launchRefresh("staff.unknown.points") { refreshPoints() }
                launchRefresh("staff.unknown.staff") { refreshStaff() }
                launchRefresh("staff.unknown.assignments") { refreshAssignments() }
                launchRefresh("staff.unknown.scoped:$staffId") { refreshStaffScopedNow(staffId) }
            }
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
        launchRefresh("initial.points") { refreshPoints() }
        launchRefresh("initial.staff") { refreshStaff() }
    }

    private fun refreshStaffScopedData(currentStaffId: String) {
        launchRefresh("initial.assignments") { refreshAssignments() }
        launchRefresh("initial.instructions:$currentStaffId") { refreshRelevantInstructions(currentStaffId) }
        launchRefresh("initial.threads:$currentStaffId") { refreshThreadsForStaff(currentStaffId) }
    }

    private suspend fun refreshStaffScopedNow(currentStaffId: String) {
        refreshRelevantInstructions(currentStaffId)
        refreshThreadsForStaff(currentStaffId)
    }

    private fun launchRefresh(name: String, block: suspend () -> Unit) {
        scope.launch { safeRefresh(name, block) }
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
        launchRefresh("threadMessages:$threadId") { refreshThreadMessagesSuspended(threadId) }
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
