package vn.rentora.app.feature.management.data

import android.content.Context
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import vn.rentora.app.data.*
import vn.rentora.app.feature.account.avatarInput
import vn.rentora.app.feature.management.*
import vn.rentora.core.network.*

internal class SelectedMedia @Inject constructor(@ApplicationContext private val context: Context) : MediaFiles {
    override suspend fun read(uri: String, evidence: Boolean): MediaFile = withContext(Dispatchers.IO) {
        val input = uri.toUri()
        if (input.scheme != "content") throw DataFailure(DataIssue.Invalid)
        val resolver = context.contentResolver
        if (evidence && resolver.getType(input) == "application/pdf") {
            val pdf = resolver.openInputStream(input)?.use { stream ->
                val output = ByteArrayOutputStream()
                val block = ByteArray(8192)
                while (true) {
                    ensureActive()
                    val count = stream.read(block)
                    if (count < 0) break
                    if (output.size() + count > MaxAvatarBytes) throw DataFailure(DataIssue.Invalid)
                    output.write(block, 0, count)
                }
                output.toByteArray()
            } ?: throw DataFailure(DataIssue.Invalid)
            if (!pdf.take(5).toByteArray().contentEquals("%PDF-".encodeToByteArray())) throw DataFailure(DataIssue.Invalid)
            MediaFile(pdf, "application/pdf")
        } else {
            val photo = avatarInput(resolver, input) ?: throw DataFailure(DataIssue.Invalid)
            MediaFile(photo.bytes, photo.mime)
        }
    }
}

internal fun DataIssue.managementMessage() = when (this) {
    DataIssue.Invalid -> ManagementMessage.Invalid
    DataIssue.Cursor, DataIssue.Conflict -> ManagementMessage.Conflict
    DataIssue.RateLimit -> ManagementMessage.Quota
    DataIssue.Missing, DataIssue.StepUp, DataIssue.Denied -> ManagementMessage.AccessRevoked
    DataIssue.Unavailable, DataIssue.Offline -> ManagementMessage.LoadFailed
}

internal class DevManagement(
    private val api: DataApi, private val scope: RequestScope, private val files: MediaFiles,
) : ManagementRepository {
    private val data = MutableStateFlow(ManagementUiState(busy = true))
    override val state = data.asStateFlow()
    override fun snapshot() = data.value
    private val lock = Mutex()
    private val attempts = mutableMapOf<ManagementUiAction, Operation>()
    private var generation = 0

    override suspend fun clearPrivateState() {
        generation++
        attempts.clear()
        data.value = ManagementUiState(busy = true)
    }

    override suspend fun refresh() = lock.withLock { load() }

    private suspend fun load() {
        val current = ++generation
        val ref = scope.reference()
        if (ref == null) return clearPrivateState()
        if (!data.value.accountAccess) data.value = ManagementUiState(busy = true)
        try {
            val result = checkedData { ScopedApi(api, scope, ref).loadManagement() }
            currentCoroutineContext().ensureActive()
            if (current == generation) data.value = result
        } catch (failure: DataFailure) {
            if (current != generation) return
            if (failure.issue in setOf(DataIssue.Denied, DataIssue.Missing, DataIssue.StepUp)) attempts.clear()
            data.value = ManagementUiState(offline = failure.issue == DataIssue.Offline,
                message = if (failure.issue == DataIssue.Denied) ManagementMessage.AccessRevoked else ManagementMessage.LoadFailed)
        }
    }

    suspend fun photo(asset: String) = try {
        val ref = scope.requireUser()
        api.image(asset, ref).also { scope.validate(ref) }
    } catch (_: DataFailure) { null }

    override suspend fun apply(action: ManagementUiAction): ManagementResult {
        if (!lock.tryLock()) return ManagementResult(ManagementMessage.Duplicate)
        val current = generation
        try {
            // An editor can replace a failed photo without creating another server draft.
            val prior = if (action is ManagementUiAction.SaveListing && action.editorId != null && action.listing == null)
                attempts.keys.filterIsInstance<ManagementUiAction.SaveListing>().firstOrNull {
                    it.editorId == action.editorId && it.input.roomId == action.input.roomId
                } else null
            val operation = prior?.let { attempts.remove(it) } ?: attempts[action] ?: Operation()
            attempts[action] = operation
            val result = checkedData {
                ManagementWrites(ScopedApi(api, scope), files, data.value, operation).execute(action)
            }
            currentCoroutineContext().ensureActive()
            if (current != generation) return ManagementResult(ManagementMessage.AccessRevoked)
            attempts.remove(action)
            load()
            val submitted = action is ManagementUiAction.SubmitReport || action is ManagementUiAction.SubmitVerification ||
                result.status == "in_review"
            val close = action is ManagementUiAction.SaveHouse || action is ManagementUiAction.SaveRoom ||
                action is ManagementUiAction.ArchiveHouse || action is ManagementUiAction.ArchiveRoom ||
                action is ManagementUiAction.SaveListing || action is ManagementUiAction.SubmitReport
            return ManagementResult(if (submitted) ManagementMessage.Submitted else ManagementMessage.Saved, close)
        } catch (failure: DataFailure) {
            if (current != generation) return ManagementResult(ManagementMessage.AccessRevoked)
            if (failure.issue in setOf(DataIssue.Missing, DataIssue.Conflict, DataIssue.Denied, DataIssue.StepUp)) {
                attempts.remove(action)
                data.value = ManagementUiState(busy = true)
                load()
            }
            return ManagementResult(failure.issue.managementMessage())
        } finally {
            lock.unlock()
        }
    }
}
