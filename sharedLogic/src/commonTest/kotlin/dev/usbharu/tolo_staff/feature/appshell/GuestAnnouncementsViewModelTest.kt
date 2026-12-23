package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.feature.guestannouncement.GuestAnnouncement
import dev.usbharu.tolo_staff.feature.guestannouncement.GuestAnnouncementRepository
import dev.usbharu.tolo_staff.streaming.ConnectRpcException
import dev.usbharu.tolo_staff.streaming.CurrentStaffMember
import dev.usbharu.tolo_staff.streaming.MockCurrentStaffSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class GuestAnnouncementsViewModelTest {
    private val repository = FakeGuestAnnouncementRepository()

    @Test
    fun `opening shows the sent announcements and going back closes the screen`() = runViewModelTest { viewModel ->
        repository.stored += GuestAnnouncement("a", "北口が混雑しています")

        viewModel.onGuestAnnouncementsOpened()

        assertEquals(AppTab.CONTACTS, viewModel.uiState.value.selectedTab)
        assertTrue(viewModel.guest.isOpen)
        assertFalse(viewModel.guest.isLoading)
        assertEquals(listOf("a"), viewModel.guest.announcements.map { it.id })

        viewModel.onContactBackToList()

        assertFalse(viewModel.guest.isOpen)
    }

    @Test
    fun `list failure is reported and reopening recovers`() = runViewModelTest { viewModel ->
        repository.listError = ConnectRpcException("unauthenticated", "expired", 401)
        viewModel.onGuestAnnouncementsOpened()

        assertEquals("認証に失敗しました。再度ログインしてください", viewModel.guest.loadErrorMessage)
        assertFalse(viewModel.guest.isLoading)

        repository.listError = null
        viewModel.onGuestAnnouncementsOpened()

        assertNull(viewModel.guest.loadErrorMessage)
    }

    @Test
    fun `send is enabled by trimmed code point count`() = runViewModelTest { viewModel ->
        viewModel.onGuestAnnouncementDraftChanged(" \n ")
        assertFalse(viewModel.guest.canSend)
        viewModel.onGuestAnnouncementSendClicked()

        viewModel.onGuestAnnouncementDraftChanged(" ${"😀".repeat(2000)} ")
        assertEquals(2000, viewModel.guest.draftLength)
        assertTrue(viewModel.guest.canSend)

        viewModel.onGuestAnnouncementDraftChanged("😀".repeat(2001))
        assertFalse(viewModel.guest.canSend)
        viewModel.onGuestAnnouncementSendClicked()

        assertTrue(repository.sentTexts.isEmpty())
    }

    @Test
    fun `repeated taps send once and success clears the draft`() = runViewModelTest { viewModel ->
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate
        viewModel.onGuestAnnouncementDraftChanged("開場しました")

        viewModel.onGuestAnnouncementSendClicked()
        viewModel.onGuestAnnouncementSendClicked()

        assertTrue(viewModel.guest.isSending)
        assertEquals(listOf("開場しました"), repository.sentTexts)

        gate.complete(Unit)

        assertFalse(viewModel.guest.isSending)
        assertEquals("", viewModel.guest.draft)
        assertEquals(listOf("開場しました"), viewModel.guest.announcements.map { it.body })
    }

    @Test
    fun `send failure keeps the typed text even after leaving the screen`() = runViewModelTest { viewModel ->
        repository.writeError = ConnectRpcException("unavailable", "down", 503)
        viewModel.onGuestAnnouncementsOpened()
        viewModel.onGuestAnnouncementDraftChanged("開場しました")

        viewModel.onGuestAnnouncementSendClicked()

        assertEquals(NETWORK_ERROR_MESSAGE, viewModel.guest.sendErrorMessage)
        assertEquals("開場しました", viewModel.guest.draft)
        assertTrue(viewModel.guest.canSend)

        viewModel.onContactBackToList()

        assertEquals("開場しました", viewModel.guest.draft)
    }

    @Test
    fun `revoke removes the announcement`() = runViewModelTest { viewModel ->
        repository.stored += listOf(GuestAnnouncement("a", "A"), GuestAnnouncement("b", "B"))
        viewModel.onGuestAnnouncementsOpened()

        viewModel.onGuestAnnouncementRevokeConfirmed("a")

        assertEquals(listOf("a"), repository.revokedIds)
        assertEquals(listOf("b"), viewModel.guest.announcements.map { it.id })
        assertNull(viewModel.guest.revokingId)
    }

    @Test
    fun `revoke failure is reported and keeps the announcement`() = runViewModelTest { viewModel ->
        repository.stored += GuestAnnouncement("a", "A")
        viewModel.onGuestAnnouncementsOpened()
        repository.writeError = ConnectRpcException("permission_denied", "denied", 403)

        viewModel.onGuestAnnouncementRevokeConfirmed("a")

        assertEquals("この操作を行う権限がありません", viewModel.guest.revokeErrorMessage)
        assertEquals(listOf("a"), viewModel.guest.announcements.map { it.id })
        assertNull(viewModel.guest.revokingId)
    }

    private val AppShellViewModel.guest: GuestAnnouncementsUiState
        get() = uiState.value.guestAnnouncements

    private fun runViewModelTest(block: suspend TestScope.(AppShellViewModel) -> Unit) = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val viewModel = AppShellViewModel(
            currentStaffSession = MockCurrentStaffSession(
                initialStaff = listOf(CurrentStaffMember("tanaka", "田中", "Aゲート担当")),
                coroutineContext = dispatcher,
            ),
            guestAnnouncementRepository = repository,
            coroutineContext = dispatcher,
        )
        block(viewModel)
        viewModel.clear()
    }
}

private class FakeGuestAnnouncementRepository : GuestAnnouncementRepository {
    val stored = mutableListOf<GuestAnnouncement>()
    val sentTexts = mutableListOf<String>()
    val revokedIds = mutableListOf<String>()
    var listError: Throwable? = null
    var writeError: Throwable? = null
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun list(): List<GuestAnnouncement> {
        listError?.let { throw it }
        return stored.toList()
    }

    override suspend fun send(text: String): GuestAnnouncement {
        sentTexts += text
        gate?.await()
        writeError?.let { throw it }
        return GuestAnnouncement("sent-${sentTexts.size}", text).also { stored.add(0, it) }
    }

    override suspend fun revoke(announcementId: String) {
        writeError?.let { throw it }
        revokedIds += announcementId
        stored.removeAll { it.id == announcementId }
    }
}
