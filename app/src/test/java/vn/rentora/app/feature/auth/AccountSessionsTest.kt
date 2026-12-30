package vn.rentora.app.feature.auth

import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.async
import vn.rentora.core.network.AvatarStage
import vn.rentora.core.network.AvatarUpload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.rentora.app.feature.account.validDimensions
import vn.rentora.app.navigation.ProtectedAction
import vn.rentora.app.navigation.canResumeAfterSignIn
import vn.rentora.core.network.AuthObservation
import vn.rentora.core.network.IdentityFailure
import vn.rentora.core.network.IdentityGateway
import vn.rentora.core.network.IdentityResult
import vn.rentora.core.network.SessionReference
import vn.rentora.core.network.VerifiedIdentity

class AccountSessionsTest {
    @Test fun avatarPixelLimitRejectsInvalidDimensionsAndOverflow() {
        assertTrue(validDimensions(4000, 3000))
        assertFalse(validDimensions(4000, 3001))
        assertFalse(validDimensions(Int.MAX_VALUE, Int.MAX_VALUE))
        assertFalse(validDimensions(-1, -1))
        assertFalse(validDimensions(1, 0))
    }

    @Test fun coldStartDoesNotOpenProtectedAccess() = exercise {
        assertEquals(AccountSession.Initializing, sessions.state.value.session)
        gateway.observations.value = AuthObservation.Guest
        await<AccountSession.Guest>()
    }

    @Test fun recreatedProcessRequiresLiveIdentityAfterSessionRestore() = exercise {
        val readStarted = CompletableDeferred<Unit>()
        val identity = CompletableDeferred<VerifiedIdentity>()
        gateway.read = { readStarted.complete(Unit); IdentityResult.Success(identity.await()) }
        gateway.present("auth-a")
        readStarted.await()
        assertEquals(AccountSession.Initializing, sessions.state.value.session)
        identity.complete(profile("account-a", complete = false))
        val active = await<AccountSession.Active>()
        assertEquals("auth-a", active.authUserId)
        assertEquals("account-a", active.identity.accountId)
        assertFalse(active.identity.profileComplete)
    }

    @Test fun offlineRetryValidatesSamePersistedSession() = exercise {
        gateway.read = { IdentityResult.Failure(IdentityFailure.Unavailable) }
        gateway.present("auth-a")
        await<AccountSession.Unavailable>()
        gateway.read = { IdentityResult.Success(profile("account-a")) }
        sessions.retry()
        assertEquals("account-a", await<AccountSession.Active>().identity.accountId)
    }

    @Test fun refreshRevalidatesAndKeepsTheSameAccountBoundary() = exercise {
        gateway.present("auth-a")
        await<AccountSession.Active>()
        val epoch = sessions.state.value.boundary
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        gateway.read = {
            started.complete(Unit)
            finish.await()
            IdentityResult.Success(profile("account-auth-a", version = 2))
        }
        gateway.present("auth-a", continuation = true)
        started.await()
        assertEquals(AccountSession.Initializing, sessions.state.value.session)
        finish.complete(Unit)
        assertEquals(2L, await<AccountSession.Active>().identity.profileVersion)
        assertEquals(epoch, sessions.state.value.boundary)
    }

    @Test fun revokedTokenAndSdkExpiryCloseProtectedState() = exercise {
        gateway.present("auth-a")
        await<AccountSession.Active>()
        gateway.read = { IdentityResult.Failure(IdentityFailure.SessionRejected) }
        sessions.retry()
        await<AccountSession.Ended>()
        assertEquals(1, sessions.state.value.boundary)
        assertEquals("auth-a", gateway.forgotten)
        gateway.read = { IdentityResult.Success(profile("account-auth-a")) }
        gateway.present("auth-a")
        await<AccountSession.Active>()
        gateway.observations.value = AuthObservation.Cleared
        await<AccountSession.Ended>()
        assertEquals(2, sessions.state.value.boundary)
    }

    @Test fun missingProfileAndForbiddenHaveDistinctStates() = exercise {
        gateway.read = { IdentityResult.Success(null) }
        gateway.present("auth-a")
        await<AccountSession.MissingProfile>()
        gateway.read = { IdentityResult.Failure(IdentityFailure.Forbidden) }
        sessions.retry()
        await<AccountSession.AccessDenied>()
        assertEquals(ProfileSaveResult.Denied, sessions.saveProfile("Test", null))
        assertNull(gateway.savedRequest)
    }

    @Test fun restrictedAndPendingDeletionNeverOpenProtectedState() = exercise {
        gateway.read = { IdentityResult.Success(profile("account-a", status = "restricted")) }
        gateway.present("auth-a")
        assertFalse(await<AccountSession.Restricted>().pendingDeletion)
        gateway.read = { IdentityResult.Success(profile("account-a", status = "pending_deletion")) }
        sessions.retry()
        val pending = sessions.state.first { (it.session as? AccountSession.Restricted)?.pendingDeletion == true }
        assertTrue((pending.session as AccountSession.Restricted).pendingDeletion)
    }

    @Test fun delayedIdentityFromOldSessionCannotPopulateNewAccount() = exercise {
        val oldStarted = CompletableDeferred<Unit>()
        val oldResult = CompletableDeferred<Unit>()
        gateway.present("auth-a")
        await<AccountSession.Active>()
        gateway.read = { ref ->
            if (ref.authUserId == "auth-a") withContext(NonCancellable) {
                oldStarted.complete(Unit)
                oldResult.await()
                IdentityResult.Success(profile("old-account"))
            } else IdentityResult.Success(profile("account-b"))
        }
        sessions.retry()
        oldStarted.await()
        gateway.present("auth-b")
        oldResult.complete(Unit)
        val switched = sessions.state.first { (it.session as? AccountSession.Active)?.authUserId == "auth-b" }
        assertEquals("account-b", (switched.session as AccountSession.Active).identity.accountId)
        assertEquals(1, switched.boundary)
    }

    @Test fun oldTokenRejectionDoesNotCancelANewerRefresh() = exercise {
        gateway.present("auth-a")
        await<AccountSession.Active>()
        val old = (gateway.observations.value as AuthObservation.Present).reference
        val oldStarted = CompletableDeferred<Unit>()
        val releaseOld = CompletableDeferred<Unit>()
        gateway.read = { reference ->
            if (reference === old) withContext(NonCancellable) {
                oldStarted.complete(Unit)
                releaseOld.await()
                IdentityResult.Failure(IdentityFailure.SessionRejected)
            } else IdentityResult.Success(profile("account-auth-a", version = 2))
        }
        sessions.retry()
        oldStarted.await()
        gateway.present("auth-a", continuation = true)
        releaseOld.complete(Unit)
        val refreshed = sessions.state.first { (it.session as? AccountSession.Active)?.identity?.profileVersion == 2L }
        assertEquals(0, refreshed.boundary)
    }

    @Test fun logoutClosesAccessImmediatelyAndReopensGuestAfterLocalClear() = exercise {
        gateway.present("auth-a")
        await<AccountSession.Active>()
        val finishLogout = CompletableDeferred<Unit>()
        gateway.logout = { finishLogout.await(); gateway.cleared() }
        sessions.signOut()
        await<AccountSession.SigningOut>()
        assertEquals(1, sessions.state.value.boundary)
        assertEquals(ProfileSaveResult.Denied, sessions.saveProfile("Test", null))
        finishLogout.complete(Unit)
        await<AccountSession.Guest>()
    }

    @Test fun localLogoutFailureCannotReopenTheOldSession() = exercise {
        gateway.present("auth-a")
        await<AccountSession.Active>()
        gateway.logout = { IdentityResult.Failure(IdentityFailure.Unavailable) }
        sessions.signOut()
        await<AccountSession.SignOutFailed>()
        sessions.retry()
        assertEquals(ProfileSaveResult.Denied, sessions.saveProfile("Test", null))
        gateway.logout = { gateway.cleared() }
        sessions.signOut()
        await<AccountSession.Guest>()
    }

    @Test fun profileWriteBindsVersionAndDoesNotReplayOnFailure() = exercise {
        gateway.read = { IdentityResult.Success(profile("account-a", version = 12)) }
        gateway.present("auth-a")
        await<AccountSession.Active>()
        gateway.writeResult = IdentityResult.Failure(IdentityFailure.Conflict)
        assertEquals(ProfileSaveResult.Conflict, sessions.saveProfile("Fixture", "+84912345678"))
        val request = requireNotNull(gateway.savedRequest)
        assertEquals(12, request.version)
        assertEquals("auth-a", request.auth)
        UUID.fromString(request.id)
        assertEquals(1, gateway.writes)
    }

    @Test fun protectedActionResumesNavigationWithoutReplayingFavoriteMutation() {
        assertTrue(ProtectedAction.Favorites.canResumeAfterSignIn(mock = false))
        assertFalse(ProtectedAction.Favorite.canResumeAfterSignIn(mock = false))
        assertTrue(ProtectedAction.Favorite.canResumeAfterSignIn(mock = true))
    }

    @Test fun editedProfileNeverBorrowsNewerVersion() = exercise {
        gateway.present("a")
        val original = await<AccountSession.Active>().identity
        gateway.read = { IdentityResult.Success(profile(original.accountId, version = 3)) }
        sessions.retry()
        sessions.state.first { (it.session as? AccountSession.Active)?.identity?.profileVersion == 3L }
        assertEquals(ProfileSaveResult.Conflict, sessions.saveProfile("A", null, original))
        assertEquals(0, gateway.writes)
    }

    @Test fun validateProfileBeforeRequest() = exercise {
        gateway.present("a")
        await<AccountSession.Active>()
        for (name in listOf(" ", "a".repeat(101))) {
            assertEquals(ProfileSaveResult.InvalidInput, sessions.saveProfile(name, null))
        }
        for (phone in listOf("123", "+0000123456789", "0123456789", "+1234567890123456")) {
            assertEquals(ProfileSaveResult.InvalidInput, sessions.saveProfile("A", phone))
        }
        assertEquals(0, gateway.writes)
        assertEquals(ProfileSaveResult.Saved, sessions.saveProfile("A".repeat(100), "+12345678"))
    }

    @Test fun oldEditorAndAvatarDoNotCrossAccounts() = exercise {
        gateway.present("a")
        val original = await<AccountSession.Active>().identity
        gateway.present("b")
        sessions.state.first { (it.session as? AccountSession.Active)?.authUserId == "b" }
        assertEquals(ProfileSaveResult.Denied, sessions.saveProfile("stale", null, original))
        assertEquals(ProfileSaveResult.Denied, sessions.requestDeletion(original, true, "key"))
        assertEquals(ProfileSaveResult.Denied, sessions.uploadAvatar(original, AvatarUpload(byteArrayOf(1), "image/jpeg")) {})
        assertEquals(0, gateway.writes)
    }

    @Test fun stepUpDoesNotReplayDeletionAndRequiresConfirmation() = exercise {
        gateway.present("a")
        val original = await<AccountSession.Active>().identity
        assertEquals(ProfileSaveResult.InvalidInput, sessions.requestDeletion(original, false, "key"))
        assertEquals(0, gateway.writes)
        gateway.writeResult = IdentityResult.Failure(IdentityFailure.StepUp)
        assertEquals(ProfileSaveResult.StepUp, sessions.requestDeletion(original, true, "key"))
        sessions.retry()
        assertEquals(1, gateway.writes)
        assertEquals("key", gateway.savedRequest?.id)
        assertTrue(sessions.state.value.session is AccountSession.Active)
    }

    @Test fun deletionUsesAccountVersionAndImmediatelyDropsAccess() = exercise {
        gateway.read = { IdentityResult.Success(profile("a", version = 8)) }
        gateway.present("a")
        val original = await<AccountSession.Active>().identity
        gateway.read = { IdentityResult.Success(profile("a", status = "pending_deletion")) }
        assertEquals(ProfileSaveResult.Saved, sessions.requestDeletion(original, true, "key"))
        assertEquals(1L, gateway.savedRequest?.version)
        assertTrue(await<AccountSession.Restricted>().pendingDeletion)
        assertEquals(ProfileSaveResult.Denied, sessions.requestDeletion(original, true, "key"))
        assertEquals(1, gateway.writes)
    }

    @Test fun doubleSubmitAndDelayedWriteAfterSwitchAreDenied() = exercise {
        gateway.present("a")
        val original = await<AccountSession.Active>().identity
        val held = CompletableDeferred<Unit>()
        gateway.block = held
        kotlinx.coroutines.coroutineScope {
            val first = async { sessions.saveProfile("A", null, original) }
            gateway.writing.await()
            assertEquals(ProfileSaveResult.Busy, sessions.saveProfile("A", null, original))
            gateway.present("b")
            sessions.state.first { (it.session as? AccountSession.Active)?.authUserId == "b" }
            held.complete(Unit)
            assertEquals(ProfileSaveResult.Denied, first.await())
        }
        assertEquals(1, gateway.writes)
    }

    @Test fun leavingTheScreenAfterConfirmationStillClosesAccessOnCommit() = exercise {
        gateway.present("a")
        val original = await<AccountSession.Active>().identity
        val held = CompletableDeferred<Unit>()
        gateway.block = held
        kotlinx.coroutines.coroutineScope {
            val screen = async { sessions.requestDeletion(original, true, "key") }
            gateway.writing.await()
            screen.cancel()
            assertEquals(ProfileSaveResult.Busy, sessions.requestDeletion(original, true, "key"))
            gateway.read = { IdentityResult.Success(profile(original.accountId, status = "pending_deletion")) }
            held.complete(Unit)
            assertTrue(await<AccountSession.Restricted>().pendingDeletion)
        }
        assertEquals(1, gateway.writes)
    }

    @Test fun passwordPolicyAndStepUpAreIndependent() = exercise {
        gateway.present("a")
        val original = await<AccountSession.Active>().identity
        assertEquals(ProfileSaveResult.InvalidInput, sessions.changePassword(original, "short"))
        assertEquals(ProfileSaveResult.StepUp, sessions.changePassword(original, UUID.randomUUID().toString() + "a1"))
        assertTrue(sessions.state.value.session is AccountSession.Active)
    }

    private fun exercise(test: suspend Harness.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        try {
            withTimeout(5_000) {
                val gateway = FakeIdentityGateway()
                Harness(gateway, AccountSessions(gateway, scope)).test()
            }
        } finally {
            scope.cancel()
        }
    }

    private class Harness(val gateway: FakeIdentityGateway, val sessions: AccountSessions) {
        suspend inline fun <reified T : AccountSession> await() =
            sessions.state.first { it.session is T }.session as T
    }

    private class FakeIdentityGateway : IdentityGateway {
        override val observations = MutableStateFlow<AuthObservation>(AuthObservation.Starting)
        var read: suspend (SessionReference) -> IdentityResult<VerifiedIdentity?> =
            { IdentityResult.Success(profile("account-${it.authUserId}")) }
        var logout: suspend () -> IdentityResult<Unit> = { cleared() }
        var writeResult: IdentityResult<Unit> = IdentityResult.Success(Unit)
        var savedRequest: Write? = null
        var writes = 0
        val writing = CompletableDeferred<Unit>()
        var block: CompletableDeferred<Unit>? = null

        override suspend fun readAvatar(reference: SessionReference, asset: String) = IdentityResult.Success(byteArrayOf())
        override suspend fun uploadAvatar(reference: SessionReference, photo: AvatarUpload, version: Long, progress: (AvatarStage) -> Unit) = writeResult
        override suspend fun requestDeletion(reference: SessionReference, version: Long, requestId: String) =
            saveProfile(reference, "", null, version, requestId)
        override suspend fun changePassword(reference: SessionReference, password: String) = IdentityResult.Failure(IdentityFailure.StepUp)
        override fun discardStepUp() = Unit
        override suspend fun recoverRefresh() = Unit

        fun present(id: String, continuation: Boolean = false) {
            observations.value = AuthObservation.Present(object : SessionReference { override val authUserId = id }, continuation)
        }

        override fun isCurrent(reference: SessionReference) =
            (observations.value as? AuthObservation.Present)?.reference === reference

        override suspend fun readIdentity(reference: SessionReference) = read(reference)

        override suspend fun saveProfile(reference: SessionReference, name: String, phone: String?, version: Long, requestId: String): IdentityResult<Unit> {
            writes++
            writing.complete(Unit)
            block?.await()
            savedRequest = Write(reference.authUserId, version, requestId)
            return writeResult
        }

        var forgotten: String? = null
        override suspend fun signOut(rejectedSession: SessionReference?): IdentityResult<Unit> {
            if (rejectedSession == null) return logout()
            check(isCurrent(rejectedSession))
            forgotten = rejectedSession.authUserId
            return cleared()
        }

        fun cleared(): IdentityResult<Unit> {
            observations.value = AuthObservation.Cleared
            return IdentityResult.Success(Unit)
        }
    }

    private data class Write(val auth: String, val version: Long, val id: String)

    private companion object {
        fun profile(id: String, status: String = "active", complete: Boolean = true, version: Long = 1) =
            VerifiedIdentity(id, status, "Fixture", null, null, complete, version)
    }
}
