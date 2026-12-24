package tv.streamhub.feature.common

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Button
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import tv.streamhub.core.description.PlotSource
import tv.streamhub.core.designsystem.HeroScrim
import tv.streamhub.core.designsystem.MetaChip
import tv.streamhub.core.designsystem.StreamHubButtons
import tv.streamhub.core.designsystem.StreamHubFocus
import tv.streamhub.core.designsystem.StreamHubShapes
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.designsystem.rememberDetailTint
import kotlinx.coroutines.launch

enum class DetailHeroLayout {
    /** Film-Detail: Bild füllt den Screen, Text sitzt links in der unteren Hälfte - nie am Rand. */
    Fullscreen,

    /** Serien-Detail: Bild als Banner in der oberen Hälfte, darunter Staffeln/Episoden. */
    Banner,
}

/**
 * Der eine Hero für alle vier Detailscreens (Xtream-Film/-Serie, Emby-Film/-Serie). Ersetzt vier
 * kopierte Layouts, deren am Bildrand angeklebter Text auf dem Fernseher (Overscan) abgeschnitten
 * wurde. Text und Buttons bleiben innerhalb von [TvSafeArea], nur das Bild blutet bis zum Rand.
 */
@Composable
fun DetailHero(
    title: String,
    backdropUrl: String?,
    posterUrl: String?,
    metaItems: List<String>,
    rating: String?,
    plot: String?,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    layout: DetailHeroLayout = DetailHeroLayout.Fullscreen,
    plotMaxLines: Int = if (layout == DetailHeroLayout.Fullscreen) 4 else 2,
    requestInitialFocus: Boolean = layout == DetailHeroLayout.Fullscreen,
    /** Farbe des Verlaufs - dunkle Plakatfarbe (siehe rememberDetailTint); Serien geben sie auch der Seite darunter. */
    tint: Color = rememberDetailTint(posterUrl),
    /** Kleine Zeile unter der Beschreibung, etwa "Regie: … · Mit: …". */
    credits: String? = null,
    /** Gesetzt, wenn [plot] nicht vom Anbieter stammt. */
    plotSource: PlotSource? = null,
    /** Zeile unter den Knöpfen, etwa die übrigen Teile einer Filmreihe. */
    footer: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.(primaryFocus: FocusRequester) -> Unit,
) {
    val primaryFocus = remember { FocusRequester() }
    if (requestInitialFocus) {
        val focusManager = LocalFocusManager.current
        LaunchedEffect(Unit) {
            // Beim Seitenwechsel gibt Android dem Knopf den Fokus schon, bevor er ihn anzeigen kann - er
            // leuchtete dann erst nach dem ersten Tastendruck. Deshalb einmal lösen und neu setzen.
            withFrameNanos { }
            focusManager.clearFocus(force = true)
            runCatching { primaryFocus.requestFocus() }
        }
    }

    val heroModifier = when (layout) {
        DetailHeroLayout.Fullscreen -> modifier.fillMaxSize()
        DetailHeroLayout.Banner -> modifier.fillMaxWidth().fillMaxHeight(0.52f)
    }

    Box(modifier = heroModifier) {
        // Poster liegt UNTER dem Backdrop: schlägt der Backdrop-Abruf fehl (Coil zeichnet dann
        // nichts), scheint das Poster durch statt einer leeren Fläche.
        if (!posterUrl.isNullOrBlank()) {
            AsyncImage(
                model = posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (!backdropUrl.isNullOrBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (posterUrl.isNullOrBlank() && backdropUrl.isNullOrBlank()) {
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
        }
        HeroScrim(color = tint)

        // Kein fillMaxSize: das würde die Mindestbreite auf Vollbreite zwingen und widthIn(max)
        // aushebeln - der Textblock soll nur ~65 % einnehmen, damit rechts das Bild wirkt.
        val contentModifier = when (layout) {
            DetailHeroLayout.Fullscreen -> Modifier
                .fillMaxHeight()
                // Oben mehr Rand als unten: der Block rutscht in die untere Hälfte, ohne den Rand
                // zu berühren (Mitte des Restbereichs liegt bei ~55 % der Bildhöhe).
                .padding(
                    start = 64.dp,
                    end = TvSafeArea.horizontal,
                    top = TvSafeArea.vertical + 64.dp,
                    bottom = TvSafeArea.vertical + 24.dp,
                )
            DetailHeroLayout.Banner -> Modifier
                .align(Alignment.BottomStart)
                .padding(start = 64.dp, end = TvSafeArea.horizontal, bottom = 16.dp)
        }

        Column(
            modifier = contentModifier.widthIn(max = 620.dp),
            verticalArrangement = if (layout == DetailHeroLayout.Fullscreen) Arrangement.Center else Arrangement.Bottom,
        ) {
            Text(
                text = title,
                style = if (layout == DetailHeroLayout.Fullscreen) {
                    MaterialTheme.typography.displaySmall
                } else {
                    MaterialTheme.typography.headlineLarge
                },
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (rating != null || metaItems.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    if (rating != null) {
                        MetaChip(text = "★ $rating", gold = true)
                    }
                    metaItems.forEach { MetaChip(text = it) }
                }
            }

            when {
                isLoading -> Text(
                    text = "Lädt Details…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 14.dp),
                )

                !plot.isNullOrBlank() -> {
                    // Die Beschreibung ist nur dann ein Fokus-Stopp, wenn sie tatsächlich abgeschnitten
                    // ist - dann öffnet OK den vollständigen Text in einem Dialog.
                    var plotOverflows by remember(plot) { mutableStateOf(false) }
                    var showFullPlot by remember { mutableStateOf(false) }
                    val plotFocus = remember { FocusRequester() }
                    val plotStyle = if (layout == DetailHeroLayout.Fullscreen) {
                        MaterialTheme.typography.bodyLarge
                    } else {
                        MaterialTheme.typography.bodyMedium
                    }
                    // Passt der Text, ist er schlichter Text. Eine nur deaktivierte Surface ginge
                    // nicht: tv-material dimmt deaktivierte Flächen pauschal auf 60 % - kurze
                    // Beschreibungen wirkten dadurch ausgegraut. Gleiche Innenabstände in beiden
                    // Zweigen, damit der Umbruch (und damit das Overflow-Ergebnis) stabil bleibt.
                    if (!plotOverflows) {
                        Text(
                            text = plot,
                            style = plotStyle,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                            maxLines = plotMaxLines,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = { plotOverflows = it.hasVisualOverflow },
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
                        )
                    } else Surface(
                        onClick = { showFullPlot = true },
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .focusRequester(plotFocus),
                        shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.field),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            focusedContainerColor = Color.White.copy(alpha = 0.08f),
                            focusedContentColor = MaterialTheme.colorScheme.onSurface,
                            pressedContainerColor = Color.White.copy(alpha = 0.12f),
                            pressedContentColor = MaterialTheme.colorScheme.onSurface,
                            disabledContainerColor = Color.Transparent,
                            disabledContentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                        border = StreamHubFocus.surfaceBorder(StreamHubShapes.field),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(
                                text = plot,
                                style = plotStyle,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                                maxLines = plotMaxLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = listOfNotNull("OK · ganze Beschreibung", plotSource?.label).joinToString("  ·  "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    if (showFullPlot) {
                        FullPlotDialog(
                            title = title,
                            plot = plot,
                            credit = plotSource?.credit,
                            onClose = {
                                showFullPlot = false
                                runCatching { plotFocus.requestFocus() }
                            },
                        )
                    }
                }
            }

            if (!isLoading && !credits.isNullOrBlank()) {
                Text(
                    text = credits,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp),
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(top = 20.dp).then(if (footer != null) Modifier.keepsFocusInRow() else Modifier),
            ) {
                actions(primaryFocus)
            }
            footer?.invoke()
        }
    }
}

/**
 * Vollständige Beschreibung als eigenes Fenster (androidx `Dialog`): eigene Window-Ebene, also
 * über beiden Hero-Layouts, Fokus bleibt darin gefangen und BACK landet zuverlässig bei
 * [onClose]. Hoch/Runter scrollt lange Texte, OK schließt.
 */
@Composable
private fun FullPlotDialog(title: String, plot: String, credit: String?, onClose: () -> Unit) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val density = LocalDensity.current
    val stepPx = with(density) { 140.dp.toPx() }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background.copy(alpha = 0.86f))
                .focusRequester(focusRequester)
                .focusable()
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_DOWN -> { scope.launch { scrollState.animateScrollBy(stepPx) }; true }
                        KeyEvent.KEYCODE_DPAD_UP -> { scope.launch { scrollState.animateScrollBy(-stepPx) }; true }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK -> { onClose(); true }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxHeight(0.78f)
                    .background(MaterialTheme.colorScheme.surface, StreamHubShapes.chrome)
                    .padding(horizontal = 32.dp, vertical = 26.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = plot,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 14.dp)
                        .verticalScroll(scrollState),
                )
                if (credit != null) {
                    Text(
                        text = credit,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
                Text(
                    text = "▲▼ Scrollen  ·  OK schließen",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }
        }
    }
}

/** Pillen-Button mit Icon für die Hero-Aktionen (Abspielen, Trailer). */
@Composable
fun HeroActionButton(
    text: String,
    iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = if (primary) StreamHubButtons.primary() else StreamHubButtons.secondary(),
        shape = StreamHubButtons.shape(),
        glow = StreamHubButtons.glow(),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

/** "Action, Abenteuer, Fantasy" → bis zu drei einzelne Chips. */
fun splitGenres(genre: String?, max: Int = 3): List<String> =
    genre.orEmpty().split(",", "/").map { it.trim() }.filter { it.isNotBlank() }.take(max)
