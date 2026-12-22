package tv.streamhub.feature.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import tv.streamhub.R

/**
 * Kacheln mit der Fernbedienung umsortieren - für die Streaming-Leiste und die Lieblingssender.
 * "Verschieben" im Kontextmenü ruft [start]; danach schieben die Pfeiltasten die Kachel, OK oder
 * ZURÜCK legt sie ab.
 *
 * Die neue Reihenfolge ([order]) gilt sofort in der Anzeige und wird erst beim Ablegen gespeichert.
 * Sie bleibt stehen, bis die gespeicherte zurückkommt - sonst spränge die Zeile kurz auf den alten Stand.
 */
@OptIn(ExperimentalFoundationApi::class)
@Stable
class TileMover<K : Any> internal constructor(private val save: (List<K>) -> Unit) {
    /** Schlüssel der Kachel, die gerade verschoben wird; null = es wird nichts verschoben. */
    var moving: K? by mutableStateOf(null)
        private set
    var order: List<K>? by mutableStateOf(null)
        private set
    internal val tile = BringIntoViewRequester()

    fun start(key: K) {
        moving = key
    }

    fun arrange(newOrder: List<K>) {
        if (moving != null) order = newOrder
    }

    fun finish() {
        if (moving == null) return
        moving = null
        order?.let(save)
    }

    /** Die gespeicherte Reihenfolge hat sich geändert - ab jetzt gilt sie. */
    internal fun settle() {
        if (moving == null) order = null
    }
}

@Composable
fun <K : Any> rememberTileMover(onSave: (List<K>) -> Unit): TileMover<K> {
    val currentSave by rememberUpdatedState(onSave)
    return remember { TileMover { currentSave(it) } }
}

/**
 * Gehört einmal zu jedem [TileMover]: [saved] = die Reihenfolge, wie sie gespeichert ist, [shown] =
 * die Kacheln, die es gerade gibt (null = noch nicht geladen).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <K : Any> TileMoverEffects(mover: TileMover<K>, saved: List<K>, shown: List<K>?) {
    LaunchedEffect(saved) { mover.settle() }
    BackHandler(enabled = mover.moving != null) { mover.finish() }
    // Per Sprachbefehl weggeschaltet oder die Kachel verschwunden: nicht im Verschieben hängen bleiben.
    DisposableEffect(mover) { onDispose { mover.finish() } }
    LaunchedEffect(shown) { if (shown?.none { it == mover.moving } == true) mover.finish() }
    LaunchedEffect(mover.order) {
        if (mover.moving == null) return@LaunchedEffect
        // Erst nach der Messung sitzt die Kachel am neuen Platz.
        withFrameNanos { }
        mover.tile.bringIntoView()
    }
}

/**
 * Beim Verschieben bleibt der Fokus auf der Kachel: die Pfeiltasten melden nur die Richtung, statt
 * den Fokus zu bewegen. OK landet bei der Kachel, ZURÜCK beim BackHandler der [TileMoverEffects].
 */
fun Modifier.moveKeys(mover: TileMover<*>, onMove: (MoveDirection) -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (mover.moving == null) return@onPreviewKeyEvent false
    val direction = when (event.key) {
        Key.DirectionLeft -> MoveDirection.LEFT
        Key.DirectionRight -> MoveDirection.RIGHT
        Key.DirectionUp -> MoveDirection.UP
        Key.DirectionDown -> MoveDirection.DOWN
        else -> return@onPreviewKeyEvent false
    }
    if (event.type == KeyEventType.KeyDown) onMove(direction)
    true
}

/** Für jede Kachel der Zeile: die verschobene bleibt im Bild, die anderen rücken sichtbar zur Seite. */
@OptIn(ExperimentalFoundationApi::class)
fun <K : Any> LazyItemScope.movableTile(mover: TileMover<K>, key: K): Modifier = when (mover.moving) {
    null -> Modifier
    key -> Modifier.bringIntoViewRequester(mover.tile)
    else -> Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
}

/** Wie [LazyItemScope.movableTile], nur im Raster. */
@OptIn(ExperimentalFoundationApi::class)
fun <K : Any> LazyGridItemScope.movableTile(mover: TileMover<K>, key: K): Modifier = when (mover.moving) {
    null -> Modifier
    key -> Modifier.bringIntoViewRequester(mover.tile)
    else -> Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
}

/** Vor dem Umsortieren: sonst folgt die Zeile der Kachel, die am Rand stand, statt stehen zu bleiben. */
fun LazyListState.keepPosition() = requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset)

fun LazyGridState.keepPosition() = requestScrollToItem(firstVisibleItemIndex, firstVisibleItemScrollOffset)

enum class MoveDirection { LEFT, RIGHT, UP, DOWN }

/**
 * [key] in [keys] um einen Platz verschoben, die anderen rücken auf. [count] = so viele Kacheln sind
 * zu sehen (weiter geht es nicht), [columns] = Spalten im Raster; eine Zeile hat nur eine Reihe, dort
 * tun hoch und runter nichts. Links und rechts laufen im Raster über den Zeilenrand weiter, runter in
 * eine kürzere letzte Reihe landet ganz hinten.
 */
fun <K> moveTile(keys: List<K>, key: K, direction: MoveDirection, count: Int = keys.size, columns: Int = count): List<K> {
    val from = keys.indexOf(key)
    if (from !in 0 until count) return keys
    val to = when (direction) {
        MoveDirection.LEFT -> from - 1
        MoveDirection.RIGHT -> from + 1
        MoveDirection.UP -> from - columns
        MoveDirection.DOWN -> if (from / columns < (count - 1) / columns) minOf(from + columns, count - 1) else from
    }
    if (to == from || to !in 0 until count) return keys
    return keys.toMutableList().apply { add(to, removeAt(from)) }
}

/** Liegt über der Kachel, die gerade verschoben wird: "◀ OK ▶", im Raster ([grid]) auch hoch und runter. */
@Composable
fun MovingOverlay(grid: Boolean = false) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).padding(6.dp),
    ) {
        MoveArrow(rotation = 180f, modifier = Modifier.align(Alignment.CenterStart))
        Text(text = "OK", style = MaterialTheme.typography.labelLarge, color = Color.White)
        MoveArrow(rotation = 0f, modifier = Modifier.align(Alignment.CenterEnd))
        if (grid) {
            MoveArrow(rotation = 270f, modifier = Modifier.align(Alignment.TopCenter))
            MoveArrow(rotation = 90f, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun MoveArrow(rotation: Float, modifier: Modifier) {
    Icon(
        painter = painterResource(R.drawable.ic_play),
        contentDescription = null,
        tint = Color.White,
        modifier = modifier.size(22.dp).rotate(rotation),
    )
}
