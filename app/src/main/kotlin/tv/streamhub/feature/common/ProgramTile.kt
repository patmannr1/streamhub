package tv.streamhub.feature.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R
import tv.streamhub.core.designsystem.ChannelLogo
import tv.streamhub.core.designsystem.MenuAction
import tv.streamhub.core.designsystem.ProgressBar
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.repository.NowPlayingInfo
import tv.streamhub.core.repository.ProgramOnChannel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun ProgramOnChannel.isRunning(now: Long = System.currentTimeMillis()): Boolean =
    program.startMillis <= now && now < program.endMillis

/** "Läuft · noch 23 Min", "Heute 20:15", "Morgen 20:15", "Fr. 03.10. 20:15". */
fun programTimeLabel(program: NowPlayingInfo, now: Long = System.currentTimeMillis()): String {
    if (program.startMillis <= now && now < program.endMillis) {
        val left = ((program.endMillis - now) / 60_000L).coerceAtLeast(1)
        return "Läuft · noch $left Min"
    }
    val time = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(program.startMillis))
    return when (dayIndex(program.startMillis) - dayIndex(now)) {
        0L -> "Heute $time"
        1L -> "Morgen $time"
        else -> SimpleDateFormat("EE dd.MM.", Locale.GERMANY).format(Date(program.startMillis)) + " $time"
    }
}

/** "20:15 – 21:45" - wo der Tag schon feststeht (Zeile "Heute 20:15"). */
fun programTimeRange(program: NowPlayingInfo): String {
    val format = SimpleDateFormat("HH:mm", Locale.GERMANY)
    return "${format.format(Date(program.startMillis))} – ${format.format(Date(program.endMillis))}"
}

private fun dayIndex(millis: Long): Long {
    val calendar = Calendar.getInstance().apply { timeInMillis = millis }
    return calendar.get(Calendar.YEAR) * 400L + calendar.get(Calendar.DAY_OF_YEAR)
}

/**
 * Was man mit einer Sendung aus Programmsuche und "Heute 20:15" tun kann: eine laufende ansehen,
 * eine kommende vormerken - oder den Sender trotzdem gleich einschalten.
 */
fun programActions(
    entry: ProgramOnChannel,
    hasReminder: Boolean,
    onPlay: () -> Unit,
    onToggleReminder: () -> Unit,
): List<MenuAction> = buildList {
    if (entry.isRunning()) {
        add(MenuAction("Ansehen", R.drawable.ic_play, onPlay))
    } else {
        add(MenuAction(if (hasReminder) "Erinnerung entfernen" else "Erinnern", R.drawable.ic_notifications, onToggleReminder))
        add(MenuAction("Sender einschalten", R.drawable.ic_live_tv, onPlay))
    }
}

/** Sendung mit Senderlogo, Zeit und - wenn sie läuft - Fortschritt. */
@Composable
fun ProgramTile(
    entry: ProgramOnChannel,
    hasReminder: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** Statt der Tagesangabe, z. B. die Uhrzeitspanne, wenn die Zeile den Tag schon nennt. */
    timeLabel: String? = null,
) {
    val now = System.currentTimeMillis()
    val running = entry.isRunning(now)
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.width(230.dp).height(112.dp),
        shape = CardDefaults.shape(shape = StreamHubShapes.chrome),
        colors = CardDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        scale = StreamHubFocus.cardScale(),
        border = StreamHubFocus.cardBorder(StreamHubShapes.chrome),
    ) {
        Row(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                ChannelLogo(url = entry.channel.streamIcon, name = entry.channel.name, modifier = Modifier.fillMaxSize())
            }
            Column(modifier = Modifier.padding(start = 10.dp).fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = timeLabel ?: programTimeLabel(entry.program, now),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (running) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (hasReminder) {
                        Icon(
                            painter = painterResource(R.drawable.ic_notifications),
                            contentDescription = "Erinnerung gesetzt",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp).size(12.dp),
                        )
                    }
                }
                Text(
                    text = entry.program.title,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = entry.channel.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (running) {
                    val total = (entry.program.endMillis - entry.program.startMillis).coerceAtLeast(1)
                    ProgressBar(
                        fraction = ((now - entry.program.startMillis).toFloat() / total).coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                }
            }
        }
    }
}
