package vn.rentora.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataApiTest {
    @Test fun matchesStatusAndKnownServerCodesWithoutEchoingDetails() {
        assertEquals(DataIssue.Cursor, dataIssue(422, "INVALID_CURSOR"))
        assertEquals(DataIssue.StepUp, dataIssue(403, "STEP_UP_REQUIRED"))
        assertEquals(DataIssue.Invalid, dataIssue(422, "INVALID_ATTACHMENT"))
        assertEquals(DataIssue.Denied, dataIssue(401, null))
        assertEquals(DataIssue.Missing, dataIssue(404, null))
        assertEquals(DataIssue.RateLimit, dataIssue(429, "UPLOAD_QUOTA"))
        assertEquals(DataIssue.Conflict, dataIssue(409, "VERSION_CONFLICT"))
        assertEquals(DataIssue.Unavailable, dataIssue(503, null))
    }

    @Test fun signedPathMustMatchBucketAssetAndRoute() {
        val asset = "00000000-0000-0000-0000-000000000123"
        val path = "/storage/v1/object/sign/listing-media/ready/$asset?token=synthetic"
        assertTrue(readyImagePath("listing-media", asset, path))
        assertFalse(readyImagePath("profile-media", asset, path))
        assertFalse(readyImagePath("listing-media", asset, path.replace("ready", "staged")))
        assertFalse(readyImagePath("listing-media", asset, path.replace("123", "456")))
        assertFalse(readyImagePath("listing-media", asset, "$path&redirect=elsewhere"))
        assertFalse(readyImagePath("listing-media", asset, "https://example.test$path"))
    }
}
