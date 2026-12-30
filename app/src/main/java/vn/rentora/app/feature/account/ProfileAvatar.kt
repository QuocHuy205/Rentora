package vn.rentora.app.feature.account

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.rentora.app.R
import vn.rentora.app.feature.auth.AccountIdentity
import vn.rentora.app.feature.auth.ProfileSaveResult
import vn.rentora.core.designsystem.RentoraButton
import vn.rentora.core.designsystem.RentoraButtonKind
import vn.rentora.core.network.AvatarStage
import vn.rentora.core.network.AvatarUpload
import vn.rentora.core.network.MaxAvatarBytes

internal fun validDimensions(width: Int, height: Int) =
    width > 0 && height > 0 && width.toLong() * height <= 12_000_000L

private fun imageOptions(bytes: ByteArray): BitmapFactory.Options? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    if (!validDimensions(options.outWidth, options.outHeight)) return null
    options.inJustDecodeBounds = false
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 640) options.inSampleSize *= 2
    return options
}

internal suspend fun avatarInput(resolver: ContentResolver, uri: Uri): AvatarUpload? = withContext(Dispatchers.IO) {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return@withContext null
    try {
        val mime = resolver.getType(uri) ?: return@withContext null
        if (mime !in setOf("image/png", "image/jpeg")) return@withContext null
        val bytes = resolver.openInputStream(uri)?.use { source ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = source.read(buffer)
                if (n < 0) break
                if (output.size() + n > MaxAvatarBytes) return@withContext null
                output.write(buffer, 0, n)
            }
            output.toByteArray()
        } ?: return@withContext null
        if (imageOptions(bytes)?.outMimeType == mime) AvatarUpload(bytes, mime) else null
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

@Composable
internal fun verifiedAvatar(model: AccountViewModel, identity: AccountIdentity, retry: Int = 0): ImageBitmap? {
    val image by produceState<ImageBitmap?>(null, identity.accountId, identity.avatarId, retry) {
        value = null
        val bytes = model.readAvatar(identity) ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val options = imageOptions(bytes) ?: return@withContext null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }
    }
    return image
}

@Composable
internal fun AvatarEditor(model: AccountViewModel, identity: AccountIdentity, enabled: Boolean) {
    val state by model.avatarState.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val image = verifiedAvatar(model, identity, retry)
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            checking = true
            invalid = false
            val photo = avatarInput(resolver, uri)
            checking = false
            if (photo == null) invalid = true else model.uploadPhoto(identity, photo)
        }
    }
    AccountAvatar(image, initials = null)
    val progress = when (state.stage) {
        AvatarStage.Preparing -> R.string.account_avatar_preparing
        AvatarStage.Uploading -> R.string.account_avatar_uploading
        AvatarStage.Finalizing -> R.string.account_avatar_finalizing
        AvatarStage.Attaching -> R.string.account_avatar_attaching
        null -> null
    }
    if (progress != null) {
        Text(stringResource(progress))
        if (state.stage != AvatarStage.Attaching) RentoraButton(
            text = stringResource(R.string.account_cancel),
            onClick = model::cancelUpload,
            kind = RentoraButtonKind.Text,
        )
        return
    }
    RentoraButton(
        text = stringResource(R.string.account_profile_change_photo),
        onClick = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
        enabled = !checking && enabled,
        kind = RentoraButtonKind.Text,
    )
    if (invalid || state.error != null) {
        val message = when (state.error) {
            ProfileSaveResult.Conflict -> R.string.auth_profile_conflict
            ProfileSaveResult.Unavailable -> R.string.auth_try_again
            else -> R.string.account_avatar_invalid
        }
        Text(stringResource(message), color = MaterialTheme.colorScheme.error)
    }
    if (state.error == ProfileSaveResult.Unavailable || (identity.avatarId != null && image == null)) {
        RentoraButton(
            text = stringResource(R.string.market_retry),
            onClick = { if (state.error == ProfileSaveResult.Unavailable) model.uploadPhoto(identity) else retry++ },
            kind = RentoraButtonKind.Text,
        )
    }
}
