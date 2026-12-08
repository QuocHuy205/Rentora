package vn.rentora.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

enum class RentoraTone { Neutral, Information, Success, Warning, Error }

@Composable
fun RentoraStatusLabel(
    text: String,
    tone: RentoraTone,
    modifier: Modifier = Modifier,
) {
    val colors = tone.colors()
    Surface(
        modifier = modifier,
        shape = RentoraShapes.control,
        color = colors.container,
        contentColor = colors.content,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = RentoraSpacing.small, vertical = RentoraSpacing.tiny),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
fun RentoraFeedback(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    tone: RentoraTone = RentoraTone.Neutral,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    icon: RentoraSymbol? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val colors = tone.colors()
    Surface(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        shape = RentoraShapes.card,
        color = colors.container,
        contentColor = colors.content,
        border = if (tone == RentoraTone.Neutral) BorderStroke(1.dp, scheme.outline) else null,
    ) {
        Row(
            modifier = Modifier.padding(RentoraSpacing.content),
            horizontalArrangement = Arrangement.spacedBy(RentoraSpacing.medium),
        ) {
            RentoraIcon(icon ?: tone.icon(), contentDescription = null)
            Column(verticalArrangement = Arrangement.spacedBy(RentoraSpacing.tiny)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(message, style = MaterialTheme.typography.bodyMedium)
                if (actionLabel != null && onAction != null) {
                    RentoraButton(
                        text = actionLabel,
                        onClick = onAction,
                        kind = RentoraButtonKind.Outlined,
                    )
                }
            }
        }
    }
}

@Composable
fun RentoraLoading(
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.rentora_design_loading),
) {
    Column(
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(RentoraSpacing.medium, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator()
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class ToneColors(val container: Color, val content: Color)

@Composable
private fun RentoraTone.colors(): ToneColors {
    val scheme = MaterialTheme.colorScheme
    val extras = RentoraTheme.colors
    return when (this) {
        RentoraTone.Neutral -> ToneColors(scheme.surfaceVariant, scheme.onSurface)
        RentoraTone.Information -> ToneColors(scheme.primaryContainer, scheme.onPrimaryContainer)
        RentoraTone.Success -> ToneColors(extras.successContainer, extras.success)
        RentoraTone.Warning -> ToneColors(extras.warningContainer, extras.warning)
        RentoraTone.Error -> ToneColors(scheme.errorContainer, scheme.onErrorContainer)
    }
}

private fun RentoraTone.icon() = when (this) {
    RentoraTone.Neutral, RentoraTone.Information -> RentoraSymbol.Info
    RentoraTone.Success -> RentoraSymbol.Success
    RentoraTone.Warning -> RentoraSymbol.Warning
    RentoraTone.Error -> RentoraSymbol.Error
}
