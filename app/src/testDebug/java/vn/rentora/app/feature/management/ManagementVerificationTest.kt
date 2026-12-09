package vn.rentora.app.feature.management

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ManagementVerificationTest {
    @Test
    fun submissionsAreScopedToTheSelectedHouseAndKeepOtherCasesIntact() = runBlocking {
        val repository = managementRepository(scenario = "management-verification")
        val before = repository.snapshot().verificationByHouse
        assertEquals(ManagementVerificationStatus.Rejected, before.getValue("kim-hoa").status)
        assertEquals(ManagementVerificationStatus.Expired, before.getValue("cau-giay").status)

        assertEquals(ManagementMessage.AccessRevoked, repository.apply(submission("foreign-house")).message)
        assertEquals(ManagementMessage.Invalid, repository.apply(submission("cau-giay").copy(attachmentUri = "file:///fixture.png")).message)
        assertEquals(before, repository.snapshot().verificationByHouse)

        assertEquals(ManagementMessage.Submitted, repository.apply(submission("cau-giay")).message)
        val pending = repository.snapshot().verificationByHouse
        assertEquals(before.getValue("kim-hoa"), pending.getValue("kim-hoa"))
        assertEquals(ManagementVerification(ManagementVerificationStatus.Pending, "Hồ sơ mẫu"), pending.getValue("cau-giay"))
        assertEquals(ManagementMessage.Conflict, repository.apply(submission("cau-giay")).message)
    }

    @Test
    fun failedSubmitLeavesTheCaseUnchangedAndRetryKeepsTheNote() = runBlocking {
        val repository = managementRepository(scenario = "management-verification-submit-error")
        val action = submission("kim-hoa")

        assertEquals(ManagementMessage.VerificationSubmitFailed, repository.apply(action).message)
        assertTrue(repository.snapshot().verificationByHouse.isEmpty())
        assertEquals(ManagementMessage.Submitted, repository.apply(action).message)
        assertEquals(ManagementVerification(ManagementVerificationStatus.Pending, action.note), repository.snapshot().verificationByHouse.getValue("kim-hoa"))
    }

    @Test
    fun emptyAndRevokedFixturesKeepPublicListingAndEnforceHouseAccess() = runBlocking {
        val empty = managementRepository(scenario = "management-empty")
        assertTrue(empty.snapshot().canCreateHouse)
        assertTrue(empty.snapshot().verificationHouses().isEmpty())
        assertTrue(unpublishedManagedListingIds(empty.snapshot()).isEmpty())
        assertEquals(ManagementMessage.AccessRevoked, empty.apply(submission("kim-hoa")).message)

        val input = ManagementHouseInput("Nhà thử", "Phường Bách Khoa", "Địa chỉ thử")
        assertEquals(ManagementMessage.Saved, empty.apply(ManagementUiAction.SaveHouse(null, input)).message)
        assertEquals("Nhà thử", empty.snapshot().verificationHouses().single().name)

        val revoked = managementRepository(scenario = "management-revoked")
        assertFalse(revoked.snapshot().hostAccess)
        assertTrue(revoked.snapshot().accountAccess)
        assertTrue(revoked.snapshot().houses.isEmpty())
        assertTrue(unpublishedManagedListingIds(revoked.snapshot()).isEmpty())
        assertEquals(ManagementMessage.AccessRevoked, revoked.apply(submission("kim-hoa")).message)
        assertEquals(ManagementMessage.AccessRevoked, revoked.apply(ManagementUiAction.SaveHouse(null, input)).message)
    }

    private fun submission(houseId: String) =
        ManagementUiAction.SubmitVerification(houseId, "Hồ sơ mẫu", "content://fixture/verification.png")
}
