package vn.rentora.core.network

import java.net.URI

internal sealed interface EmailAuthCallback {
    class Code(val value: String) : EmailAuthCallback
    data object Rejected : EmailAuthCallback
    data object Invalid : EmailAuthCallback
}

internal val emailAuthRedirect = "vn.rentora.app.debug://auth/callback"

internal fun parseEmailAuthCallback(url: String): EmailAuthCallback {
    if (url.length > 4096) return EmailAuthCallback.Invalid
    val uri = runCatching { URI(url) }.getOrNull() ?: return EmailAuthCallback.Invalid
    if (uri.isOpaque || uri.scheme != "vn.rentora.app.debug" || uri.rawAuthority != "auth" ||
        uri.rawPath != "/callback"
    ) return EmailAuthCallback.Invalid

    val parts = uri.rawQuery?.split('&').orEmpty()
    val fragment = uri.rawFragment
    if (parts.size == 1 && fragment == null) {
        val code = parts.single()
        if (code.startsWith("code=") && code.substring(5).matches(Regex("[A-Za-z0-9_-]{1,512}"))) {
            return EmailAuthCallback.Code(code.substring(5))
        }
    }
    // Provider errors may be in the query and/or fragment. Neither may supply a session.
    if (parts.any { it.startsWith("code=") }) return EmailAuthCallback.Invalid
    val errorFields = setOf("error", "error_code", "error_description", "sb")
    val errorParts = parts + fragment?.split('&').orEmpty()
    if (errorParts.all { it.substringBefore('=') in errorFields } &&
        errorParts.any { it.startsWith("error=") || it.startsWith("error_code=") }
    ) return EmailAuthCallback.Rejected
    return EmailAuthCallback.Invalid
}
