package dev.usbharu.tolo_staff

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.usbharu.tolo_staff.di.KoinHelper
import dev.usbharu.tolo_staff.feature.session.SessionEventOption
import dev.usbharu.tolo_staff.feature.session.SessionPhase
import dev.usbharu.tolo_staff.feature.session.SessionUiState
import dev.usbharu.tolo_staff.feature.session.SessionViewModel
import dev.usbharu.tolo_staff.feature.tenant.TenantEventStatus
import dev.usbharu.tolo_staff.streaming.EventAccessTokenRefresher
import dev.usbharu.tolo_staff.streaming.OperationsSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal class SessionAndroidViewModel(
    val sessionViewModel: SessionViewModel,
    val oidcCoordinator: AndroidOidcCoordinator,
    operationsSession: OperationsSession,
) : ViewModel() {
    private var restoredTenantId: String? = null

    private val refresherJob = viewModelScope.launch(Dispatchers.IO) {
        EventAccessTokenRefresher(
            session = operationsSession,
            refreshAccessToken = { tenantId, eventId ->
                oidcCoordinator.exchangeEventAccess(tenantId, eventId)
            },
        ).run()
    }

    fun onTenantStateChanged(tenantId: String) {
        if (tenantId.isBlank()) {
            restoredTenantId = null
            return
        }
        if (restoredTenantId == tenantId) {
            return
        }
        restoredTenantId = tenantId
        oidcCoordinator.restore(tenantId)
    }

    override fun onCleared() {
        refresherJob.cancel()
        sessionViewModel.clear()
        oidcCoordinator.close()
    }
}

internal fun sessionAndroidViewModelFactory(context: Context): ViewModelProvider.Factory {
    val appContext = context.applicationContext
    return viewModelFactory {
        initializer {
            val koin = KoinHelper()
            SessionAndroidViewModel(
                sessionViewModel = koin.getSessionViewModel(),
                oidcCoordinator = AndroidOidcCoordinator(
                    context = appContext,
                    endpointProvider = koin.getStackEndpointProvider(),
                    repository = koin.getAuthRepository(),
                    dpopKeyStore = koin.getDpopKeyStore(),
                    deviceTokenRegistrar = koin.getDeviceTokenRegistrar(),
                ),
                operationsSession = koin.getOperationsSession(),
            )
        }
    }
}

@Composable
internal fun ToloStaffAndroidRoot() {
    val context = LocalContext.current.applicationContext
    val factory = remember(context) { sessionAndroidViewModelFactory(context) }
    val holder: SessionAndroidViewModel = viewModel(factory = factory)
    val sessionViewModel = holder.sessionViewModel
    val oidcCoordinator = holder.oidcCoordinator
    val state by sessionViewModel.uiState.collectAsStateWithLifecycle()
    val authLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        oidcCoordinator.handleAuthorizationResult(result.data)
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    LaunchedEffect(state.phase) {
        if (state.phase == SessionPhase.READY && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val tenantResolved = state.tenantId.isNotBlank()
    LaunchedEffect(tenantResolved, state.tenantId) {
        holder.onTenantStateChanged(if (tenantResolved) state.tenantId else "")
    }

    LaunchedEffect(state.pendingEventId, state.tenantId) {
        val eventId = state.pendingEventId ?: return@LaunchedEffect
        try {
            val accessToken = oidcCoordinator.exchangeEventAccess(state.tenantId, eventId)
            sessionViewModel.completeEventExchange(eventId, accessToken)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            sessionViewModel.failEventExchange(
                throwable.message ?: "イベントの認可に失敗しました"
            )
        }
    }

    when (state.phase) {
        SessionPhase.RESTORING,
        SessionPhase.AUTHORIZING,
        SessionPhase.LOADING,
        SessionPhase.EXCHANGING_EVENT,
        -> SessionLoadingScreen(state)

        SessionPhase.TENANT_INPUT -> TenantInputScreen(
            state = state,
            onSubmit = sessionViewModel::submitTenantUrl,
        )

        SessionPhase.AUTH_REQUIRED -> AuthRequiredScreen(
            state = state,
            onLogin = {
                oidcCoordinator.beginAuthorization(
                    tenantId = sessionViewModel.tenantIdForLogin,
                    launch = authLauncher::launch,
                )
            },
            onChangeTenant = sessionViewModel::showTenantInput,
        )

        SessionPhase.EVENT_SELECTION -> EventSelectionScreen(
            state = state,
            onEventSelected = sessionViewModel::beginEventExchange,
            onRetry = sessionViewModel::retry,
            onLogout = oidcCoordinator::logout,
            onChangeTenant = sessionViewModel::showTenantInput,
        )

        SessionPhase.READY -> ToloStaffAndroidApp(
            onLogout = oidcCoordinator::logout,
            onChangeTenant = sessionViewModel::showTenantInput,
        )
        SessionPhase.ERROR -> SessionErrorScreen(
            state = state,
            onRetry = sessionViewModel::retry,
            onLogout = oidcCoordinator::logout,
            onChangeTenant = sessionViewModel::showTenantInput,
        )
    }
}

@Composable
private fun AuthRequiredScreen(
    state: SessionUiState,
    onLogin: () -> Unit,
    onChangeTenant: () -> Unit,
) {
    MaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    "Tolo Staff",
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "イベントの情報を見るにはログインしてください。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.errorMessage?.takeIf(String::isNotBlank)?.let { message ->
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = onLogin,
                    enabled = sessionTenantReady(state),
                ) {
                    Text("ログイン")
                }
                Button(onClick = onChangeTenant) {
                    Text("接続先を変更")
                }
            }
        }
    }
}

@Composable
private fun TenantInputScreen(
    state: SessionUiState,
    onSubmit: (String) -> Unit,
) {
    var tenantUrl by rememberSaveable(state.tenantUrlInput) { mutableStateOf(state.tenantUrlInput) }
    MaterialTheme {
        Scaffold { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .imePadding()
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ScreenHeader(
                    title = "接続先を選択",
                    description = "接続するスタックのURLを入力してください。local は単一オリジンのURL、staging はテナントのサブドメインを含むURLです。",
                )
                OutlinedTextField(
                    value = tenantUrl,
                    onValueChange = { tenantUrl = it },
                    label = { Text("接続先URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.errorMessage?.takeIf(String::isNotBlank)?.let { message ->
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Button(
                    onClick = { onSubmit(tenantUrl) },
                    enabled = tenantUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("接続する")
                }
            }
        }
    }
}

private fun sessionTenantReady(state: SessionUiState): Boolean =
    state.tenantId.isNotBlank()

internal fun loadingMessage(phase: SessionPhase): String = when (phase) {
    SessionPhase.RESTORING -> "セッションを復元しています"
    SessionPhase.AUTHORIZING -> "ログインを確認しています"
    SessionPhase.LOADING -> "接続先とイベント情報を読み込んでいます"
    SessionPhase.EXCHANGING_EVENT -> "イベントへのアクセスを準備しています"
    else -> "読み込んでいます"
}

@Composable
private fun SessionLoadingScreen(state: SessionUiState) {
    MaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text(
                    loadingMessage(state.phase),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (state.environmentName.isNotBlank()) {
                    Text(
                        state.environmentName,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EventSelectionScreen(
    state: SessionUiState,
    onEventSelected: (String) -> Unit,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    onChangeTenant: () -> Unit,
) {
    MaterialTheme {
        Scaffold { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ScreenHeader(
                    title = "イベントを選択",
                    description = "担当するイベントを選ぶと、現場の情報を読み込みます。",
                )

                state.errorMessage?.takeIf(String::isNotBlank)?.let { message ->
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics {
                            contentDescription = "session_event_selection_error"
                        },
                    )
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(
                        items = state.events,
                        key = SessionEventOption::eventId,
                    ) { event ->
                        EventSelectionCard(
                            event = event,
                            onClick = { onEventSelected(event.eventId) },
                        )
                    }
                }

                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("再読み込み")
                }
                Button(
                    onClick = onChangeTenant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("接続先を変更")
                }
                Button(
                    onClick = onLogout,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("ログアウト")
                }
            }
        }
    }
}

@Composable
private fun EventSelectionCard(
    event: SessionEventOption,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                event.name.ifBlank { event.eventId },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = event.status.label(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SessionErrorScreen(
    state: SessionUiState,
    onRetry: () -> Unit,
    onLogout: () -> Unit,
    onChangeTenant: () -> Unit,
) {
    MaterialTheme {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    state.errorMessage ?: "接続できませんでした",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    state.environmentName,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(onClick = onRetry) {
                    Text("再試行")
                }
                Button(onClick = onChangeTenant) {
                    Text("接続先を変更")
                }
                Button(onClick = onLogout) {
                    Text("ログアウト")
                }
            }
        }
    }
}

internal fun TenantEventStatus.label(): String = when (this) {
    TenantEventStatus.DRAFT -> "下書き"
    TenantEventStatus.OPEN -> "公開中"
    TenantEventStatus.LOCKED -> "ロック中"
    TenantEventStatus.CLOSED -> "終了"
    TenantEventStatus.ARCHIVED -> "アーカイブ"
    TenantEventStatus.UNKNOWN -> "不明"
}
