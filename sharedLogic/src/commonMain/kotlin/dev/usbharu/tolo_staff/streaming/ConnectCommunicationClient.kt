@file:OptIn(ExperimentalRpcApi::class, InternalRpcApi::class)

package dev.usbharu.tolo_staff.streaming

import io.ktor.client.HttpClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import tolo.graph.v1.*
import tolo.notification.v1.*
import tolo.operation.v1.*
import tolo.realtime.v1.*
import tolo.relation.v1.*
import tolo.tenant.v1.*

/**
 * Connect-backed facade for the service interfaces generated from the proto
 * definitions.
 *
 * The generated interfaces are kept so existing call sites can keep using the
 * typed methods, while the transport underneath is [ConnectRpcClient] instead
 * of a gRPC client.
 */
open class ConnectCommunicationClient private constructor(
    private val rpc: ConnectRpcClient,
) {
    constructor(
        gatewayUrlProvider: () -> String,
        metadataProvider: GrpcMetadataProvider = NoOpGrpcMetadataProvider,
        timeout: Duration = DEFAULT_TIMEOUT,
        dpopProofProvider: GrpcDpopProofProvider? = null,
        httpClient: HttpClient? = null,
    ) : this(
        ConnectRpcClient(
            gatewayUrlProvider = gatewayUrlProvider,
            metadataProvider = metadataProvider,
            timeout = timeout,
            httpClient = httpClient ?: createConnectHttpClient(timeout.inWholeMilliseconds),
            dpopProofProvider = dpopProofProvider,
        )
    )

    constructor(
        gatewayUrl: String,
        metadataProvider: GrpcMetadataProvider = NoOpGrpcMetadataProvider,
        timeout: Duration = DEFAULT_TIMEOUT,
        dpopProofProvider: GrpcDpopProofProvider? = null,
        httpClient: HttpClient? = null,
    ) : this({ gatewayUrl }, metadataProvider, timeout, dpopProofProvider, httpClient)

    fun withMetadataProvider(metadataProvider: GrpcMetadataProvider): ConnectCommunicationClient =
        ConnectCommunicationClient(rpc.withMetadataProvider(metadataProvider))

    open val staffCommunicationService: StaffCommunicationService by lazy {
        ConnectStaffCommunicationService(rpc)
    }
    open val operationControlService: OperationControlService by lazy {
        ConnectOperationControlService(rpc)
    }
    open val deliveryCoordinationService: DeliveryCoordinationService by lazy {
        ConnectDeliveryCoordinationService(rpc)
    }
    open val digestService: DigestService by lazy {
        ConnectDigestService(rpc)
    }
    open val realtimeFetchService: RealtimeFetchService by lazy {
        ConnectRealtimeFetchService(rpc)
    }
    open val tenantService: TenantService by lazy {
        ConnectTenantService(rpc)
    }
    open val relationAdminService: RelationAdminService by lazy {
        ConnectRelationAdminService(rpc)
    }
    open val graphAuthoringService: GraphAuthoringService by lazy {
        ConnectGraphAuthoringService(rpc)
    }
    open val deviceTokenService: DeviceTokenService by lazy {
        ConnectDeviceTokenService(rpc)
    }

    fun close() {
        rpc.close()
    }

    private companion object {
        val DEFAULT_TIMEOUT = 30.seconds
    }
}

private class ConnectStaffCommunicationService(
    private val rpc: ConnectRpcClient,
) : StaffCommunicationService {
    override suspend fun sendStaffMessage(message: SendStaffMessageRequest): StaffMessage =
        rpc.unary(
            SERVICE,
            "SendStaffMessage",
            message,
            SendStaffMessageRequestInternal.MARSHALLER,
            StaffMessageInternal.MARSHALLER,
        )

    override suspend fun revokeStaffMessage(message: RevokeStaffMessageRequest): RevokeStaffMessageResponse =
        rpc.unary(
            SERVICE,
            "RevokeStaffMessage",
            message,
            RevokeStaffMessageRequestInternal.MARSHALLER,
            RevokeStaffMessageResponseInternal.MARSHALLER,
        )

    override suspend fun shareGuidanceInfo(message: ShareGuidanceInfoRequest): StaffMessage =
        rpc.unary(
            SERVICE,
            "ShareGuidanceInfo",
            message,
            ShareGuidanceInfoRequestInternal.MARSHALLER,
            StaffMessageInternal.MARSHALLER,
        )

    override suspend fun sendStaffReport(message: SendStaffReportRequest): StaffMessage =
        rpc.unary(
            SERVICE,
            "SendStaffReport",
            message,
            SendStaffReportRequestInternal.MARSHALLER,
            StaffMessageInternal.MARSHALLER,
        )

    override suspend fun listStaffMessages(message: ListStaffMessagesRequest): ListStaffMessagesResponse =
        rpc.unary(
            SERVICE,
            "ListStaffMessages",
            message,
            ListStaffMessagesRequestInternal.MARSHALLER,
            ListStaffMessagesResponseInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.operation.v1.StaffCommunicationService"
    }
}

private class ConnectOperationControlService(
    private val rpc: ConnectRpcClient,
) : OperationControlService {
    override suspend fun directReassignment(message: DirectReassignmentRequest): Reassignment =
        rpc.unary(
            SERVICE,
            "DirectReassignment",
            message,
            DirectReassignmentRequestInternal.MARSHALLER,
            ReassignmentInternal.MARSHALLER,
        )

    override suspend fun acknowledgeReassignment(message: AcknowledgeReassignmentRequest): Reassignment =
        rpc.unary(
            SERVICE,
            "AcknowledgeReassignment",
            message,
            AcknowledgeReassignmentRequestInternal.MARSHALLER,
            ReassignmentInternal.MARSHALLER,
        )

    override suspend fun arriveReassignment(message: ArriveReassignmentRequest): Reassignment =
        rpc.unary(
            SERVICE,
            "ArriveReassignment",
            message,
            ArriveReassignmentRequestInternal.MARSHALLER,
            ReassignmentInternal.MARSHALLER,
        )

    override suspend fun listReassignments(message: ListReassignmentsRequest): ListReassignmentsResponse =
        rpc.unary(
            SERVICE,
            "ListReassignments",
            message,
            ListReassignmentsRequestInternal.MARSHALLER,
            ListReassignmentsResponseInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.operation.v1.OperationControlService"
    }
}

private class ConnectDeliveryCoordinationService(
    private val rpc: ConnectRpcClient,
) : DeliveryCoordinationService {
    override suspend fun requestProposalDelivery(
        message: RequestProposalDeliveryRequest,
    ): RequestProposalDeliveryResponse = rpc.unary(
        SERVICE,
        "RequestProposalDelivery",
        message,
        RequestProposalDeliveryRequestInternal.MARSHALLER,
        RequestProposalDeliveryResponseInternal.MARSHALLER,
    )

    override suspend fun recordFeedbackValues(
        message: RecordFeedbackValuesRequest,
    ): RecordFeedbackValuesResponse = rpc.unary(
        SERVICE,
        "RecordFeedbackValues",
        message,
        RecordFeedbackValuesRequestInternal.MARSHALLER,
        RecordFeedbackValuesResponseInternal.MARSHALLER,
    )

    override suspend fun updateConnectionState(
        message: UpdateConnectionStateRequest,
    ): UpdateConnectionStateResponse = rpc.unary(
        SERVICE,
        "UpdateConnectionState",
        message,
        UpdateConnectionStateRequestInternal.MARSHALLER,
        UpdateConnectionStateResponseInternal.MARSHALLER,
    )

    private companion object {
        const val SERVICE = "tolo.operation.v1.DeliveryCoordinationService"
    }
}

private class ConnectDigestService(
    private val rpc: ConnectRpcClient,
) : DigestService {
    override suspend fun getHistoryDigest(message: GetHistoryDigestRequest): HistoryDigest =
        rpc.unary(
            SERVICE,
            "GetHistoryDigest",
            message,
            GetHistoryDigestRequestInternal.MARSHALLER,
            HistoryDigestInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.operation.v1.DigestService"
    }
}

private class ConnectRealtimeFetchService(
    private val rpc: ConnectRpcClient,
) : RealtimeFetchService {
    override suspend fun fetchDeliveries(message: FetchDeliveriesRequest): FetchDeliveriesResponse =
        rpc.unary(
            SERVICE,
            "FetchDeliveries",
            message,
            FetchDeliveriesRequestInternal.MARSHALLER,
            FetchDeliveriesResponseInternal.MARSHALLER,
        )

    override suspend fun issueFirestoreToken(message: IssueFirestoreTokenRequest): IssueFirestoreTokenResponse =
        rpc.unary(
            SERVICE,
            "IssueFirestoreToken",
            message,
            IssueFirestoreTokenRequestInternal.MARSHALLER,
            IssueFirestoreTokenResponseInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.realtime.v1.RealtimeFetchService"
    }
}

private class ConnectTenantService(
    private val rpc: ConnectRpcClient,
) : TenantService {
    override suspend fun startTenantRegistration(
        message: StartTenantRegistrationRequest,
    ): StartTenantRegistrationResponse = rpc.unary(
        SERVICE,
        "StartTenantRegistration",
        message,
        StartTenantRegistrationRequestInternal.MARSHALLER,
        StartTenantRegistrationResponseInternal.MARSHALLER,
    )

    override suspend fun claimTenantOwnership(
        message: ClaimTenantOwnershipRequest,
    ): ClaimTenantOwnershipResponse = rpc.unary(
        SERVICE,
        "ClaimTenantOwnership",
        message,
        ClaimTenantOwnershipRequestInternal.MARSHALLER,
        ClaimTenantOwnershipResponseInternal.MARSHALLER,
    )

    override suspend fun resolveTenantSubdomain(
        message: ResolveTenantSubdomainRequest,
    ): ResolveTenantSubdomainResponse = rpc.unary(
        SERVICE,
        "ResolveTenantSubdomain",
        message,
        ResolveTenantSubdomainRequestInternal.MARSHALLER,
        ResolveTenantSubdomainResponseInternal.MARSHALLER,
    )

    override suspend fun changeTenantContract(
        message: ChangeTenantContractRequest,
    ): ChangeTenantContractResponse = rpc.unary(
        SERVICE,
        "ChangeTenantContract",
        message,
        ChangeTenantContractRequestInternal.MARSHALLER,
        ChangeTenantContractResponseInternal.MARSHALLER,
    )

    override suspend fun archiveTenant(message: ArchiveTenantRequest): ArchiveTenantResponse =
        rpc.unary(
            SERVICE,
            "ArchiveTenant",
            message,
            ArchiveTenantRequestInternal.MARSHALLER,
            ArchiveTenantResponseInternal.MARSHALLER,
        )

    override suspend fun createEvent(message: CreateEventRequest): CreateEventResponse =
        rpc.unary(
            SERVICE,
            "CreateEvent",
            message,
            CreateEventRequestInternal.MARSHALLER,
            CreateEventResponseInternal.MARSHALLER,
        )

    override suspend fun transitionEventStatus(
        message: TransitionEventStatusRequest,
    ): TransitionEventStatusResponse = rpc.unary(
        SERVICE,
        "TransitionEventStatus",
        message,
        TransitionEventStatusRequestInternal.MARSHALLER,
        TransitionEventStatusResponseInternal.MARSHALLER,
    )

    override suspend fun updateEvent(message: UpdateEventRequest): UpdateEventResponse =
        rpc.unary(
            SERVICE,
            "UpdateEvent",
            message,
            UpdateEventRequestInternal.MARSHALLER,
            UpdateEventResponseInternal.MARSHALLER,
        )

    override suspend fun getEvent(message: GetEventRequest): GetEventResponse =
        rpc.unary(
            SERVICE,
            "GetEvent",
            message,
            GetEventRequestInternal.MARSHALLER,
            GetEventResponseInternal.MARSHALLER,
        )

    override suspend fun listEvents(message: ListEventsRequest): ListEventsResponse =
        rpc.unary(
            SERVICE,
            "ListEvents",
            message,
            ListEventsRequestInternal.MARSHALLER,
            ListEventsResponseInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.tenant.v1.TenantService"
    }
}

private class ConnectRelationAdminService(
    private val rpc: ConnectRpcClient,
) : RelationAdminService {
    override suspend fun createTenantInvitation(
        message: CreateTenantInvitationRequest,
    ): CreateTenantInvitationResponse = rpc.unary(
        SERVICE,
        "CreateTenantInvitation",
        message,
        CreateTenantInvitationRequestInternal.MARSHALLER,
        CreateTenantInvitationResponseInternal.MARSHALLER,
    )

    override suspend fun listTenantInvitations(
        message: ListTenantInvitationsRequest,
    ): ListTenantInvitationsResponse = rpc.unary(
        SERVICE,
        "ListTenantInvitations",
        message,
        ListTenantInvitationsRequestInternal.MARSHALLER,
        ListTenantInvitationsResponseInternal.MARSHALLER,
    )

    override suspend fun revokeTenantInvitation(
        message: RevokeTenantInvitationRequest,
    ): RevokeTenantInvitationResponse = rpc.unary(
        SERVICE,
        "RevokeTenantInvitation",
        message,
        RevokeTenantInvitationRequestInternal.MARSHALLER,
        RevokeTenantInvitationResponseInternal.MARSHALLER,
    )

    override suspend fun acceptTenantInvitation(
        message: AcceptTenantInvitationRequest,
    ): AcceptTenantInvitationResponse = rpc.unary(
        SERVICE,
        "AcceptTenantInvitation",
        message,
        AcceptTenantInvitationRequestInternal.MARSHALLER,
        AcceptTenantInvitationResponseInternal.MARSHALLER,
    )

    override suspend fun addTenantMember(
        message: AddTenantMemberRequest,
    ): AddTenantMemberResponse = rpc.unary(
        SERVICE,
        "AddTenantMember",
        message,
        AddTenantMemberRequestInternal.MARSHALLER,
        AddTenantMemberResponseInternal.MARSHALLER,
    )

    override suspend fun changeTenantRole(
        message: ChangeTenantRoleRequest,
    ): ChangeTenantRoleResponse = rpc.unary(
        SERVICE,
        "ChangeTenantRole",
        message,
        ChangeTenantRoleRequestInternal.MARSHALLER,
        ChangeTenantRoleResponseInternal.MARSHALLER,
    )

    override suspend fun grantEventRole(
        message: GrantEventRoleRequest,
    ): GrantEventRoleResponse = rpc.unary(
        SERVICE,
        "GrantEventRole",
        message,
        GrantEventRoleRequestInternal.MARSHALLER,
        GrantEventRoleResponseInternal.MARSHALLER,
    )

    override suspend fun revokeRole(message: RevokeRoleRequest): RevokeRoleResponse =
        rpc.unary(
            SERVICE,
            "RevokeRole",
            message,
            RevokeRoleRequestInternal.MARSHALLER,
            RevokeRoleResponseInternal.MARSHALLER,
        )

    override suspend fun listMemberships(message: ListMembershipsRequest): ListMembershipsResponse =
        rpc.unary(
            SERVICE,
            "ListMemberships",
            message,
            ListMembershipsRequestInternal.MARSHALLER,
            ListMembershipsResponseInternal.MARSHALLER,
        )

    override suspend fun getMyMembership(message: GetMyMembershipRequest): GetMyMembershipResponse =
        rpc.unary(
            SERVICE,
            "GetMyMembership",
            message,
            GetMyMembershipRequestInternal.MARSHALLER,
            GetMyMembershipResponseInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.relation.v1.RelationAdminService"
    }
}

private class ConnectGraphAuthoringService(
    private val rpc: ConnectRpcClient,
) : GraphAuthoringService {
    override suspend fun saveGraph(message: SaveGraphRequest): GraphMeta =
        rpc.unary(
            SERVICE,
            "SaveGraph",
            message,
            SaveGraphRequestInternal.MARSHALLER,
            GraphMetaInternal.MARSHALLER,
        )

    override suspend fun mapObservationPoint(message: MapObservationPointRequest): MapObservationPointResponse =
        rpc.unary(
            SERVICE,
            "MapObservationPoint",
            message,
            MapObservationPointRequestInternal.MARSHALLER,
            MapObservationPointResponseInternal.MARSHALLER,
        )

    override suspend fun addQrLocation(message: AddQrLocationRequest): AddQrLocationResponse =
        rpc.unary(
            SERVICE,
            "AddQrLocation",
            message,
            AddQrLocationRequestInternal.MARSHALLER,
            AddQrLocationResponseInternal.MARSHALLER,
        )

    override suspend fun updateQrLocation(message: UpdateQrLocationRequest): UpdateQrLocationResponse =
        rpc.unary(
            SERVICE,
            "UpdateQrLocation",
            message,
            UpdateQrLocationRequestInternal.MARSHALLER,
            UpdateQrLocationResponseInternal.MARSHALLER,
        )

    override suspend fun removeQrLocation(message: RemoveQrLocationRequest): RemoveQrLocationResponse =
        rpc.unary(
            SERVICE,
            "RemoveQrLocation",
            message,
            RemoveQrLocationRequestInternal.MARSHALLER,
            RemoveQrLocationResponseInternal.MARSHALLER,
        )

    override suspend fun saveGuideMapLayout(message: SaveGuideMapLayoutRequest): GraphMeta =
        rpc.unary(
            SERVICE,
            "SaveGuideMapLayout",
            message,
            SaveGuideMapLayoutRequestInternal.MARSHALLER,
            GraphMetaInternal.MARSHALLER,
        )

    override suspend fun getGraph(message: GetGraphRequest): GetGraphResponse =
        rpc.unary(
            SERVICE,
            "GetGraph",
            message,
            GetGraphRequestInternal.MARSHALLER,
            GetGraphResponseInternal.MARSHALLER,
        )

    override suspend fun publishRevision(message: PublishRevisionRequest): GraphMeta =
        rpc.unary(
            SERVICE,
            "PublishRevision",
            message,
            PublishRevisionRequestInternal.MARSHALLER,
            GraphMetaInternal.MARSHALLER,
        )

    override suspend fun getPublishedGraph(message: GetPublishedGraphRequest): GetPublishedGraphResponse =
        rpc.unary(
            SERVICE,
            "GetPublishedGraph",
            message,
            GetPublishedGraphRequestInternal.MARSHALLER,
            GetPublishedGraphResponseInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.graph.v1.GraphAuthoringService"
    }
}

private class ConnectDeviceTokenService(
    private val rpc: ConnectRpcClient,
) : DeviceTokenService {
    override suspend fun registerDeviceToken(message: RegisterDeviceTokenRequest): RegisterDeviceTokenResponse =
        rpc.unary(
            SERVICE,
            "RegisterDeviceToken",
            message,
            RegisterDeviceTokenRequestInternal.MARSHALLER,
            RegisterDeviceTokenResponseInternal.MARSHALLER,
        )

    override suspend fun unregisterDeviceToken(message: UnregisterDeviceTokenRequest): UnregisterDeviceTokenResponse =
        rpc.unary(
            SERVICE,
            "UnregisterDeviceToken",
            message,
            UnregisterDeviceTokenRequestInternal.MARSHALLER,
            UnregisterDeviceTokenResponseInternal.MARSHALLER,
        )

    private companion object {
        const val SERVICE = "tolo.notification.v1.DeviceTokenService"
    }
}
