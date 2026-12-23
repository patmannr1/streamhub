package tv.streamhub.feature.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.core.designsystem.StreamHubButtons

/** Überschrift innerhalb eines Bereichs. */
@Composable
internal fun SettingsHeading(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/** Erklärung zu dem, was darüber oder darunter steht; [warning] = es fehlt etwas oder ging schief. */
@Composable
internal fun SettingsHint(text: String, warning: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.widthIn(max = 760.dp),
    )
}

@Composable
internal fun SettingsButton(text: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = if (primary) StreamHubButtons.primary() else StreamHubButtons.secondary(),
        shape = StreamHubButtons.shape(),
        modifier = modifier,
    ) {
        Text(text = text)
    }
}
