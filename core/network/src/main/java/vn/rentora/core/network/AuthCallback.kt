package vn.rentora.core.network

import java.net.URI

internal sealed interface AuthCallback {
    class Code(val value: String) : AuthCallback
    data object Rejected : AuthCallback
    data object Cancelled : AuthCallback
    data object Invalid : AuthCallback
}

const val authRedirect = "vn.rentora.app.debug://auth/callback"

internal fun parseAuthCallback(url: String): AuthCallback {
    if (url.length > 4096) return AuthCallback.Invalid
    val uri = runCatching { URI(url) }.getOrNull() ?: return AuthCallback.Invalid
    if (uri.isOpaque || uri.scheme != "vn.rentora.app.debug" || uri.rawAuthority != "auth" ||
        uri.rawPath != "/callback"
    ) return AuthCallback.Invalid

    val parts = uri.rawQuery?.split('&').orEmpty()
    val fragment = uri.rawFragment
    if (parts.size == 1 && fragment == null) {
        val code = parts.single()
        if (code.startsWith("code=") && code.substring(5).matches(Regex("[A-Za-z0-9_-]{1,512}"))) {
            return AuthCallback.Code(code.substring(5))
        }
    }
    // Provider errors may be in the query and/or fragment. Neither may supply a session.
    if (parts.any { it.startsWith("code=") }) return AuthCallback.Invalid
    val errorFields = setOf("error", "error_code", "error_description", "sb")
    val errorParts = parts + fragment?.split('&').orEmpty()
    if (errorParts.all { it.substringBefore('=') in errorFields } &&
        errorParts.any { it.startsWith("error=") || it.startsWith("error_code=") }
    ) return if ("error=access_denied" in errorParts && "error_code=otp_expired" !in errorParts)
        AuthCallback.Cancelled else AuthCallback.Rejected
    return AuthCallback.Invalid
}

internal enum class RedirectPurpose { Verification, Recovery, Google, DebugGoogle, GoogleStepUp }

internal class PendingRedirect(
    val purpose: RedirectPurpose,
    val email: String?,
    val verifierDigest: String,
    val sent: Long,
    val expires: Long,
    val returnTo: String? = null,
    private val attemptId: String? = null,
) {
    val google get() = purpose in setOf(RedirectPurpose.Google, RedirectPurpose.DebugGoogle, RedirectPurpose.GoogleStepUp)

    fun matchesAttempt(id: String?) = purpose == RedirectPurpose.GoogleStepUp &&
        !id.isNullOrBlank() && attemptId == id && returnTo == null

    fun validAt(now: Long) = sent > 0 && now in sent until expires &&
        expires - sent <= (if (google) GoogleWindowMs else EmailWindowMs) &&
        verifierDigest.isNotBlank() &&
        if (google) email == null else !email.isNullOrBlank() && returnTo == null

    fun acceptsIdentity(actualEmail: String?, providers: List<String>, confirmed: Boolean): Boolean =
        if (google) confirmed && "google" in providers
        else !email.isNullOrBlank() && email.equals(actualEmail, ignoreCase = true)

    companion object {
        const val GoogleWindowMs = 10 * 60_000L
        const val EmailWindowMs = 60 * 60_000L
    }
}
