package tv.streamhub.core.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Shapes

/** Ein Ort für alle Radien statt 25 verstreuter RoundedCornerShape-Literale. */
object StreamHubShapes {
    /** Inhaltskacheln (Poster, Backdrops). */
    val tile = RoundedCornerShape(12.dp)

    /** Bedienelemente (Sidebar-Zeilen, EPG-Blöcke, Panels). */
    val chrome = RoundedCornerShape(10.dp)

    /** Textfelder. */
    val field = RoundedCornerShape(8.dp)

    /** Tabs, Chips, Badges, Buttons. */
    val pill = RoundedCornerShape(50)

    /** Fortschrittsbalken. */
    val bar = RoundedCornerShape(2.dp)

    val material = Shapes(
        extraSmall = bar,
        small = field,
        medium = chrome,
        large = tile,
        extraLarge = RoundedCornerShape(20.dp),
    )
}
