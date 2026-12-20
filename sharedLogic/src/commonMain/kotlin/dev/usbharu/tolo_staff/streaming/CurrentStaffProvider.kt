package dev.usbharu.tolo_staff.streaming

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CurrentStaffMember(
    val staffId: String,
    val displayName: String,
    val roleLabel: String? = null,
)

interface CurrentStaffSession {
    val currentStaff: StateFlow<CurrentStaffMember>
    val availableStaff: StateFlow<List<CurrentStaffMember>>
    val isReady: StateFlow<Boolean>

    val currentStaffSnapshot: CurrentStaffMember
        get() = currentStaff.value

    fun selectStaff(staffId: String)

    fun updateAuthenticatedStaff(staffId: String, displayName: String, roleLabel: String?) = Unit

    fun clear() = Unit
}

class AuthenticatedCurrentStaffSession : CurrentStaffSession {
    private val _currentStaff = MutableStateFlow(unknownCurrentStaffMember())
    private val _availableStaff = MutableStateFlow<List<CurrentStaffMember>>(emptyList())
    private val _isReady = MutableStateFlow(false)

    override val currentStaff: StateFlow<CurrentStaffMember> = _currentStaff.asStateFlow()
    override val availableStaff: StateFlow<List<CurrentStaffMember>> = _availableStaff.asStateFlow()
    override val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    override fun updateAuthenticatedStaff(staffId: String, displayName: String, roleLabel: String?) {
        require(staffId.isNotBlank()) { "staffId must not be blank" }
        val member = CurrentStaffMember(
            staffId = staffId,
            displayName = displayName.ifBlank { staffId },
            roleLabel = roleLabel,
        )
        _currentStaff.value = member
        _availableStaff.value = listOf(member)
        _isReady.value = true
    }

    override fun clear() {
        _currentStaff.value = unknownCurrentStaffMember()
        _availableStaff.value = emptyList()
        _isReady.value = false
    }

    override fun selectStaff(staffId: String) = Unit
}

fun unknownCurrentStaffMember(): CurrentStaffMember = CurrentStaffMember(
    staffId = "unknown",
    displayName = "未取得",
    roleLabel = null,
)

fun CurrentStaffMember.isUnknown(): Boolean = staffId == "unknown"
