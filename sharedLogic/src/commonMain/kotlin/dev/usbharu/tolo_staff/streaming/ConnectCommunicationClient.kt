@file:OptIn(ExperimentalRpcApi::class, InternalRpcApi::class)

package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import tolo.graph.v1.*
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
    ) : this(
        ConnectRpcClient(
            gatewayUrlProvider = gatewayUrlProvider,
            metadataProvider = metadataProvider,
            timeout = timeout,
        )
    )

    constructor(
        gatewayUrl: String,
        metadataProvider: GrpcMetadataProvider = NoOpGrpcMetadataProvider,
        timeout: Duration = DEFAULT_TIMEOUT,
    ) : this({ gatewayUrl }, metadataProvider, timeout)

    private val logger = AppLogger.withTag("ConnectCommunicationClient")

    fun withMetadataProvider(metadataProvider: GrpcMetadataProvider): ConnectCommunicationClient =
        ConnectCommunicationClient(rpc.withMetadataProvider(metadataProvider))

    open val staffCommunicationService: StaffCommunicationService = ConnectStaffCommunicationService(rpc)
    open val operationControlService: OperationControlService = ConnectOperationControlService(rpc)
    open val deliveryCoordinationService: DeliveryCoordinationService = ConnectDeliveryCoordinationService(rpc)
    open val digestService: DigestService = ConnectDigestService(rpc)
    open val realtimeFetchService: RealtimeFetchService = ConnectRealtimeFetchService(rpc)
    open val tenantService: TenantService = ConnectTenantService(rpc)
    open val relationAdminService: RelationAdminService = ConnectRelationAdminService(rpc)
    open val graphAuthoringService: GraphAuthoringService = ConnectGraphAuthoringService(rpc)

    private companion object {
        val DEFAULT_TIMEOUT = 30.seconds
    }
}

private class ConnectStaffCommunicationService(
    private val rpc: ConnectRpcClient,
) : StaffCommunicationService {
    override suspend fun SendStaffMessage(message: SendStaffMessageRequest): StaffMessage =
        rpc.unary(
            SERVICE,
            "SendStaffMessage",
            message,
            SendStaffMessageRequestInternal.MARSHALLER,
            StaffMessageInternal.MARSHALLER,
        )

    override suspend fun RevokeStaffMessage(message: RevokeStaffMessageRequest): RevokeStaffMessageResponse =
        rpc.unary(
            SERVICE,
            "RevokeStaffMessage",
            message,
            RevokeStaffMessageRequestInternal.MARSHALLER,
            RevokeStaffMessageResponseInternal.MARSHALLER,
        )

    override suspend fun ShareGuidanceInfo(message: ShareGuidanceInfoRequest): StaffMessage =
        rpc.unary(
            SERVICE,
            "ShareGuidanceInfo",
            message,
            ShareGuidanceInfoRequestInternal.MARSHALLER,
            StaffMessageInternal.MARSHALLER,
        )

    override suspend fun SendStaffReport(message: SendStaffReportRequest): StaffMessage =
        rpc.unary(
            SERVICE,
            "SendStaffReport",
            message,
            SendStaffReportRequestInternal.MARSHALLER,
            StaffMessageInternal.MARSHALLER,
        )

    override suspend fun ListStaffMessages(message: ListStaffMessagesRequest): ListStaffMessagesResponse =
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
    override suspend fun DirectReassignment(message: DirectReassignmentRequest): Reassignment =
        rpc.unary(
            SERVICE,
            "DirectReassignment",
            message,
            DirectReassignmentRequestInternal.MARSHALLER,
            ReassignmentInternal.MARSHALLER,
        )

    override suspend fun AcknowledgeReassignment(message: AcknowledgeReassignmentRequest): Reassignment =
        rpc.unary(
            SERVICE,
            "AcknowledgeReassignment",
            message,
            AcknowledgeReassignmentRequestInternal.MARSHALLER,
            ReassignmentInternal.MARSHALLER,
        )

    override suspend fun ArriveReassignment(message: ArriveReassignmentRequest): Reassignment =
        rpc.unary(
            SERVICE,
            "ArriveReassignment",
            message,
            ArriveReassignmentRequestInternal.MARSHALLER,
            ReassignmentInternal.MARSHALLER,
        )

    override suspend fun ListReassignments(message: ListReassignmentsRequest): ListReassignmentsResponse =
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
    override suspend fun RequestProposalDelivery(
        message: RequestProposalDeliveryRequest,
    ): RequestProposalDeliveryResponse = rpc.unary(
        SERVICE,
        "RequestProposalDelivery",
        message,
        RequestProposalDeliveryRequestInternal.MARSHALLER,
        RequestProposalDeliveryResponseInternal.MARSHALLER,
    )

    override suspend fun RecordFeedbackValues(
        message: RecordFeedbackValuesRequest,
    ): RecordFeedbackValuesResponse = rpc.unary(
        SERVICE,
        "RecordFeedbackValues",
        message,
        RecordFeedbackValuesRequestInternal.MARSHALLER,
        RecordFeedbackValuesResponseInternal.MARSHALLER,
    )

    override suspend fun UpdateConnectionState(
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
    override suspend fun GetHistoryDigest(message: GetHistoryDigestRequest): HistoryDigest =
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
    override suspend fun FetchDeliveries(message: FetchDeliveriesRequest): FetchDeliveriesResponse =
        rpc.unary(
            SERVICE,
            "FetchDeliveries",
            message,
            FetchDeliveriesRequestInternal.MARSHALLER,
            FetchDeliveriesResponseInternal.MARSHALLER,
        )

    override suspend fun IssueFirestoreToken(message: IssueFirestoreTokenRequest): IssueFirestoreTokenResponse =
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
    override suspend fun StartTenantRegistration(
        message: StartTenantRegistrationRequest,
    ): StartTenantRegistrationResponse = rpc.unary(
        SERVICE,
        "StartTenantRegistration",
        message,
        StartTenantRegistrationRequestInternal.MARSHALLER,
        StartTenantRegistrationResponseInternal.MARSHALLER,
    )

    override suspend fun ClaimTenantOwnership(
        message: ClaimTenantOwnershipRequest,
    ): ClaimTenantOwnershipResponse = rpc.unary(
        SERVICE,
        "ClaimTenantOwnership",
        message,
        ClaimTenantOwnershipRequestInternal.MARSHALLER,
        ClaimTenantOwnershipResponseInternal.MARSHALLER,
    )

    override suspend fun ResolveTenantSubdomain(
        message: ResolveTenantSubdomainRequest,
    ): ResolveTenantSubdomainResponse = rpc.unary(
        SERVICE,
        "ResolveTenantSubdomain",
        message,
        ResolveTenantSubdomainRequestInternal.MARSHALLER,
        ResolveTenantSubdomainResponseInternal.MARSHALLER,
    )

    override suspend fun ChangeTenantContract(
        message: ChangeTenantContractRequest,
    ): ChangeTenantContractResponse = rpc.unary(
        SERVICE,
        "ChangeTenantContract",
        message,
        ChangeTenantContractRequestInternal.MARSHALLER,
        ChangeTenantContractResponseInternal.MARSHALLER,
    )

    override suspend fun ArchiveTenant(message: ArchiveTenantRequest): ArchiveTenantResponse =
        rpc.unary(
            SERVICE,
            "ArchiveTenant",
            message,
            ArchiveTenantRequestInternal.MARSHALLER,
            ArchiveTenantResponseInternal.MARSHALLER,
        )

    override suspend fun CreateEvent(message: CreateEventRequest): CreateEventResponse =
        rpc.unary(
            SERVICE,
            "CreateEvent",
            message,
            CreateEventRequestInternal.MARSHALLER,
            CreateEventResponseInternal.MARSHALLER,
        )

    override suspend fun TransitionEventStatus(
        message: TransitionEventStatusRequest,
    ): TransitionEventStatusResponse = rpc.unary(
        SERVICE,
        "TransitionEventStatus",
        message,
        TransitionEventStatusRequestInternal.MARSHALLER,
        TransitionEventStatusResponseInternal.MARSHALLER,
    )

    override suspend fun UpdateEvent(message: UpdateEventRequest): UpdateEventResponse =
        rpc.unary(
            SERVICE,
            "UpdateEvent",
            message,
            UpdateEventRequestInternal.MARSHALLER,
            UpdateEventResponseInternal.MARSHALLER,
        )

    override suspend fun GetEvent(message: GetEventRequest): GetEventResponse =
        rpc.unary(
            SERVICE,
            "GetEvent",
            message,
            GetEventRequestInternal.MARSHALLER,
            GetEventResponseInternal.MARSHALLER,
        )

    override suspend fun ListEvents(message: ListEventsRequest): ListEventsResponse =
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
    override suspend fun CreateTenantInvitation(
        message: CreateTenantInvitationRequest,
    ): CreateTenantInvitationResponse = rpc.unary(
        SERVICE,
        "CreateTenantInvitation",
        message,
        CreateTenantInvitationRequestInternal.MARSHALLER,
        CreateTenantInvitationResponseInternal.MARSHALLER,
    )

    override suspend fun ListTenantInvitations(
        message: ListTenantInvitationsRequest,
    ): ListTenantInvitationsResponse = rpc.unary(
        SERVICE,
        "ListTenantInvitations",
        message,
        ListTenantInvitationsRequestInternal.MARSHALLER,
        ListTenantInvitationsResponseInternal.MARSHALLER,
    )

    override suspend fun RevokeTenantInvitation(
        message: RevokeTenantInvitationRequest,
    ): RevokeTenantInvitationResponse = rpc.unary(
        SERVICE,
        "RevokeTenantInvitation",
        message,
        RevokeTenantInvitationRequestInternal.MARSHALLER,
        RevokeTenantInvitationResponseInternal.MARSHALLER,
    )

    override suspend fun AcceptTenantInvitation(
        message: AcceptTenantInvitationRequest,
    ): AcceptTenantInvitationResponse = rpc.unary(
        SERVICE,
        "AcceptTenantInvitation",
        message,
        AcceptTenantInvitationRequestInternal.MARSHALLER,
        AcceptTenantInvitationResponseInternal.MARSHALLER,
    )

    override suspend fun AddTenantMember(
        message: AddTenantMemberRequest,
    ): AddTenantMemberResponse = rpc.unary(
        SERVICE,
        "AddTenantMember",
        message,
        AddTenantMemberRequestInternal.MARSHALLER,
        AddTenantMemberResponseInternal.MARSHALLER,
    )

    override suspend fun ChangeTenantRole(
        message: ChangeTenantRoleRequest,
    ): ChangeTenantRoleResponse = rpc.unary(
        SERVICE,
        "ChangeTenantRole",
        message,
        ChangeTenantRoleRequestInternal.MARSHALLER,
        ChangeTenantRoleResponseInternal.MARSHALLER,
    )

    override suspend fun GrantEventRole(
        message: GrantEventRoleRequest,
    ): GrantEventRoleResponse = rpc.unary(
        SERVICE,
        "GrantEventRole",
        message,
        GrantEventRoleRequestInternal.MARSHALLER,
        GrantEventRoleResponseInternal.MARSHALLER,
    )

    override suspend fun RevokeRole(message: RevokeRoleRequest): RevokeRoleResponse =
        rpc.unary(
            SERVICE,
            "RevokeRole",
            message,
            RevokeRoleRequestInternal.MARSHALLER,
            RevokeRoleResponseInternal.MARSHALLER,
        )

    override suspend fun ListMemberships(message: ListMembershipsRequest): ListMembershipsResponse =
        rpc.unary(
            SERVICE,
            "ListMemberships",
            message,
            ListMembershipsRequestInternal.MARSHALLER,
            ListMembershipsResponseInternal.MARSHALLER,
        )

    override suspend fun GetMyMembership(message: GetMyMembershipRequest): GetMyMembershipResponse =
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
    override suspend fun SaveGraph(message: SaveGraphRequest): GraphMeta =
        rpc.unary(
            SERVICE,
            "SaveGraph",
            message,
            SaveGraphRequestInternal.MARSHALLER,
            GraphMetaInternal.MARSHALLER,
        )

    override suspend fun MapObservationPoint(message: MapObservationPointRequest): MapObservationPointResponse =
        rpc.unary(
            SERVICE,
            "MapObservationPoint",
            message,
            MapObservationPointRequestInternal.MARSHALLER,
            MapObservationPointResponseInternal.MARSHALLER,
        )

    override suspend fun AddQrLocation(message: AddQrLocationRequest): AddQrLocationResponse =
        rpc.unary(
            SERVICE,
            "AddQrLocation",
            message,
            AddQrLocationRequestInternal.MARSHALLER,
            AddQrLocationResponseInternal.MARSHALLER,
        )

    override suspend fun UpdateQrLocation(message: UpdateQrLocationRequest): UpdateQrLocationResponse =
        rpc.unary(
            SERVICE,
            "UpdateQrLocation",
            message,
            UpdateQrLocationRequestInternal.MARSHALLER,
            UpdateQrLocationResponseInternal.MARSHALLER,
        )

    override suspend fun RemoveQrLocation(message: RemoveQrLocationRequest): RemoveQrLocationResponse =
        rpc.unary(
            SERVICE,
            "RemoveQrLocation",
            message,
            RemoveQrLocationRequestInternal.MARSHALLER,
            RemoveQrLocationResponseInternal.MARSHALLER,
        )

    override suspend fun SaveGuideMapLayout(message: SaveGuideMapLayoutRequest): GraphMeta =
        rpc.unary(
            SERVICE,
            "SaveGuideMapLayout",
            message,
            SaveGuideMapLayoutRequestInternal.MARSHALLER,
            GraphMetaInternal.MARSHALLER,
        )

    override suspend fun GetGraph(message: GetGraphRequest): GetGraphResponse =
        rpc.unary(
            SERVICE,
            "GetGraph",
            message,
            GetGraphRequestInternal.MARSHALLER,
            GetGraphResponseInternal.MARSHALLER,
        )

    override suspend fun PublishRevision(message: PublishRevisionRequest): GraphMeta =
        rpc.unary(
            SERVICE,
            "PublishRevision",
            message,
            PublishRevisionRequestInternal.MARSHALLER,
            GraphMetaInternal.MARSHALLER,
        )

    override suspend fun GetPublishedGraph(message: GetPublishedGraphRequest): GetPublishedGraphResponse =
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
