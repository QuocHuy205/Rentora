package vn.rentora.app.feature.management

import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.rentora.app.R
import vn.rentora.core.designsystem.RentoraButtonKind

@Composable
internal fun ManagementReports(state: ManagementUiState, onNavigate: (ManagementDestination) -> Unit, onBack: () -> Unit) {
    ManagementHeader(stringResource(R.string.management_reports), onBack)
    if (state.reports.isEmpty()) {
        ManagementEmpty(R.string.management_report_no_history, R.string.management_report_no_history_description)
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 24.dp),
    ) {
        items(state.reports, key = ManagementReport::id) { report ->
            ReportCard(report) { onNavigate(ManagementDestination.ReportDetail(report.id)) }
        }
    }
}

@Composable
private fun ReportCard(report: ManagementReport, onClick: (() -> Unit)? = null) {
    ManagementCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    ManagementMuted(stringResource(R.string.management_two_labels, "#${report.id}", report.createdOnLabel))
                    Text(report.listingTitle, style = MaterialTheme.typography.titleMedium)
                }
                ManagementBadge(report.status.label, report.status.tone)
            }
            val summary = report.resolution?.let { stringResource(R.string.management_report_resolution, it) }
                ?: stringResource(R.string.management_report_reason, report.description.ifBlank { stringResource(report.reason.label) })
            Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ReportEditor(
    destination: ManagementDestination.ReportEditor,
    state: ManagementUiState,
    onBack: () -> Unit,
    onAction: (ManagementUiAction) -> Unit,
) {
    if (destination.listingId.isBlank()) return ManagementUnavailable(onBack)
    var reason by rememberSaveable(destination.listingId) { mutableStateOf<ManagementReportReason?>(null) }
    var details by rememberSaveable(destination.listingId) { mutableStateOf("") }
    val title = destination.listingTitle.ifBlank { stringResource(R.string.management_report_target) }
    ManagementForm(
        stringResource(R.string.management_report_editor),
        onBack,
        footer = {
            ManagementAction(
                R.string.management_report_submit,
                { reason?.let { onAction(ManagementUiAction.SubmitReport(destination.listingId, title, it, details.trim())) } },
                Modifier.fillMaxWidth(),
                enabled = reason != null && !state.offline,
                loading = state.busy,
            )
        },
    ) {
        ManagementCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(start = 24.dp, top = 20.dp, end = 16.dp, bottom = 20.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                if (destination.priceAndArea.isNotBlank()) ManagementMuted(destination.priceAndArea)
            }
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            ManagementSection(stringResource(R.string.management_report_prompt))
            ManagementDivider()
            ManagementReportReason.entries.forEach { candidate ->
                ReportChoice(candidate, reason == candidate) { reason = candidate }
                ManagementDivider()
            }
        }
        ManagementField(details, { details = it.take(1000) }, R.string.management_report_description, multiline = true, placeholder = R.string.management_report_placeholder)
    }
}

@Composable
private fun ReportChoice(reason: ManagementReportReason, selected: Boolean, onSelect: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(reason.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (selected) {
            Box(Modifier.size(22.dp).background(scheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                ManagementIcon(R.drawable.management_report_selected, tint = scheme.onPrimary)
            }
        } else {
            Box(Modifier.size(20.dp).border(1.dp, scheme.outlineVariant, CircleShape))
        }
    }
}

@Composable
internal fun ReportDetail(reportId: String, state: ManagementUiState, onBack: () -> Unit) {
    val report = state.reports.find { it.id == reportId } ?: return ManagementUnavailable(onBack)
    ManagementHeader(stringResource(R.string.management_report_detail), onBack)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) { ReportCard(report) }
}

@Composable
internal fun ManagementVerificationEditor(state: ManagementUiState, onBack: () -> Unit, onAction: (ManagementUiAction) -> Unit) {
    val houses = state.verificationHouses()
    var houseId by rememberSaveable { mutableStateOf<String?>(null) }
    val house = houses.find { it.id == houseId } ?: houses.firstOrNull()
    if (house == null) {
        ManagementHeader(stringResource(R.string.management_verification), onBack)
        ManagementEmpty(R.string.management_verification_no_house, R.string.management_verification_no_house_description)
        return
    }
    val history = state.verificationHistory[house.id].orEmpty()
    var listingId by rememberSaveable(house.id) { mutableStateOf<String?>(null) }
    val options = state.listings.filter { listing -> state.rooms.any { it.houseId == house.id && it.id == listing.roomId } }
    val target = listingId?.takeIf { id -> options.any { it.id == id } }
    val verification = if (state.catalog == null) state.verificationByHouse[house.id] ?: ManagementVerification()
        else history.filter { it.listingId == target }.currentVerification()
    key(house.id, target, verification.status) {
        VerificationForm(
            house, houses, verification, state.busy, state.offline, onBack,
            history, options, target, { listingId = it },
            onHouseSelected = {
                houseId = it
                onAction(ManagementUiAction.DismissMessage)
            },
            onSubmit = { note, uri -> onAction(ManagementUiAction.SubmitVerification(house.id, note, uri.toString(), target)) },
        )
    }
}

@Composable
private fun VerificationForm(
    house: ManagementHouse,
    houses: List<ManagementHouse>,
    verification: ManagementVerification,
    busy: Boolean,
    offline: Boolean,
    onBack: () -> Unit,
    history: List<ManagementVerification>,
    options: List<ManagementListing>,
    listingId: String?,
    selectScope: (String?) -> Unit,
    onHouseSelected: (String) -> Unit,
    onSubmit: (String, Uri) -> Unit,
) {
    var note by rememberSaveable { mutableStateOf("") }
    var attachment by remember { mutableStateOf<Uri?>(null) }
    var documentCheck by remember { mutableStateOf<VerificationDocumentCheck?>(null) }
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            attachment = null
            documentCheck = VerificationDocumentCheck.Checking
            scope.launch {
                val readable = withContext(Dispatchers.IO) { resolver.canReadVerificationDocument(uri) }
                if (readable) attachment = uri
                documentCheck = if (readable) null else VerificationDocumentCheck.Failed
            }
        }
    }
    val status = verification.status
    val canSubmit = status.acceptsSubmission()
    val checking = documentCheck == VerificationDocumentCheck.Checking
    ManagementForm(
        stringResource(R.string.management_verification),
        onBack,
        footer = {
            if (canSubmit) {
                ManagementAction(
                    R.string.management_verification_submit,
                    { attachment?.let { onSubmit(note.trim(), it) } },
                    Modifier.fillMaxWidth(),
                    enabled = !offline && attachment != null && !checking,
                    loading = busy,
                )
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ManagementSection(stringResource(R.string.management_verification_house))
            val choices = if (!busy && houses.size > 1) houses.map { it.id to it.name } else emptyList()
            ManagementPicker(house.name, choices, onHouseSelected)
        }
        if (house.areaCode != null && options.isNotEmpty()) {
            ManagementPicker(options.find { it.id == listingId }?.title ?: house.name,
                listOf("" to house.name) + options.map { it.id to it.title }) { selectScope(it.ifBlank { null }) }
        }
        if (status != ManagementVerificationStatus.New || history.none { it.listingId == listingId }) {
            ManagementBadge(status.label, status.tone)
        }
        if (history.isNotEmpty()) {
            ManagementSection(stringResource(R.string.management_verification_history))
            history.forEach { item ->
                val label = options.find { it.id == item.listingId }?.title ?: item.listingId?.take(8) ?: house.name
                ManagementMuted(stringResource(R.string.management_two_labels, label, stringResource(item.status.label)))
            }
        }
        Text(stringResource(R.string.management_verification_explanation), style = MaterialTheme.typography.bodyMedium)
        verification.decisionReason?.let { reason ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ManagementSection(stringResource(R.string.management_verification_decision_reason))
                Text(reason, style = MaterialTheme.typography.bodyMedium)
            }
        }
        verification.submittedNote?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (canSubmit) {
            ManagementField(note, { note = it.take(1000) }, R.string.management_verification_note, multiline = true)
            ManagementAction(
                if (attachment == null) R.string.management_verification_choose else R.string.management_verification_selected,
                {
                    try {
                        picker.launch(VerificationDocumentMimeTypes.toTypedArray())
                    } catch (_: ActivityNotFoundException) {
                        attachment = null
                        documentCheck = VerificationDocumentCheck.Failed
                    }
                },
                kind = RentoraButtonKind.Outlined,
                enabled = !offline && !busy && !checking,
            )
            documentCheck?.let { check ->
                Text(
                    stringResource(check.label),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (checking) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

private val VerificationDocumentMimeTypes = setOf("image/jpeg", "image/png", "application/pdf")

private enum class VerificationDocumentCheck(val label: Int) {
    Checking(R.string.management_verification_document_checking),
    Failed(R.string.management_verification_document_error),
}

private fun ContentResolver.canReadVerificationDocument(uri: Uri): Boolean {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
    return try {
        val mediaType = getType(uri) ?: return false
        mediaType in VerificationDocumentMimeTypes && openInputStream(uri)?.use { it.read() != -1 } == true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}

private val ManagementReportReason.label get() = when (this) {
    ManagementReportReason.Price -> R.string.management_report_price
    ManagementReportReason.Content -> R.string.management_report_content
    ManagementReportReason.Availability -> R.string.management_report_availability
    ManagementReportReason.Fraud -> R.string.management_report_fraud
    ManagementReportReason.Other -> R.string.management_report_other
}

private val ManagementReportStatus.label get() = when (this) {
    ManagementReportStatus.Received -> R.string.management_report_received
    ManagementReportStatus.InReview -> R.string.management_report_review
    ManagementReportStatus.Dismissed -> R.string.management_dismissed
    ManagementReportStatus.Resolved -> R.string.management_report_resolved
}

private val ManagementReportStatus.tone get() = when (this) {
    ManagementReportStatus.Received -> ManagementTone.Blue
    ManagementReportStatus.InReview -> ManagementTone.Warning
    ManagementReportStatus.Dismissed -> ManagementTone.Warning
    ManagementReportStatus.Resolved -> ManagementTone.Success
}

private val ManagementVerificationStatus.label get() = when (this) {
    ManagementVerificationStatus.New -> R.string.management_verification_new
    ManagementVerificationStatus.Pending -> R.string.management_verification_pending
    ManagementVerificationStatus.Verified -> R.string.management_verification_verified
    ManagementVerificationStatus.Rejected -> R.string.management_verification_rejected
    ManagementVerificationStatus.Expired -> R.string.management_verification_expired
    ManagementVerificationStatus.Revoked -> R.string.management_verification_revoked
}

private val ManagementVerificationStatus.tone get() = when (this) {
    ManagementVerificationStatus.New, ManagementVerificationStatus.Expired -> ManagementTone.Neutral
    ManagementVerificationStatus.Pending -> ManagementTone.Blue
    ManagementVerificationStatus.Verified -> ManagementTone.Success
    ManagementVerificationStatus.Rejected, ManagementVerificationStatus.Revoked -> ManagementTone.Warning
}
