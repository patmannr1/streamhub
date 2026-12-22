package tv.streamhub.core.designsystem

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.focusable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ButtonColors
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ButtonGlow
import androidx.tv.material3.ButtonShape
import androidx.tv.material3.Card
import androidx.tv.material3.CardBorder
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.CardGlow
import androidx.tv.material3.CardScale
import androidx.tv.material3.ClickableSurfaceBorder
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ClickableSurfaceScale
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import java.util.Locale

/**
 * Fokus-Behandlung an einer Stelle: Goldrahmen + leichte Vergrößerung für alles Fokussierbare.
 * Glow (farbiger Elevation-Schatten) kostet auf dem Tegra Zeichenzeit - nur für wenige, große
 * Elemente (Hero-Buttons, Quick-Links), nicht für ganze Grids.
 */
object StreamHubFocus {
    @Composable
    fun cardBorder(shape: Shape = StreamHubShapes.tile): CardBorder = CardDefaults.border(
        focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), inset = 0.dp, shape = shape),
    )

    @Composable
    fun cardScale(focused: Float = 1.06f): CardScale = CardDefaults.scale(focusedScale = focused, pressedScale = 1.02f)

    @Composable
    fun cardGlow(): CardGlow = CardDefaults.glow(
        focusedGlow = Glow(elevationColor = StreamHubColors.goldGlow, elevation = 12.dp),
    )

    @Composable
    fun surfaceBorder(shape: Shape = StreamHubShapes.chrome): ClickableSurfaceBorder = ClickableSurfaceDefaults.border(
        focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), inset = 0.dp, shape = shape),
    )

    @Composable
    fun surfaceScale(focused: Float = 1.04f): ClickableSurfaceScale =
        ClickableSurfaceDefaults.scale(focusedScale = focused, pressedScale = 1f)
}

object StreamHubButtons {
    @Composable
    fun shape(): ButtonShape = ButtonDefaults.shape(shape = StreamHubShapes.pill)

    @Composable
    fun primary(): ButtonColors = ButtonDefaults.colors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        focusedContainerColor = StreamHubColors.GoldBright,
        focusedContentColor = MaterialTheme.colorScheme.onPrimary,
        pressedContainerColor = StreamHubColors.GoldBright,
        pressedContentColor = MaterialTheme.colorScheme.onPrimary,
    )

    @Composable
    fun secondary(): ButtonColors = ButtonDefaults.colors(
        containerColor = Color.White.copy(alpha = 0.12f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        focusedContainerColor = Color.White.copy(alpha = 0.92f),
        focusedContentColor = Color.Black,
        pressedContainerColor = Color.White,
        pressedContentColor = Color.Black,
    )

    @Composable
    fun glow(): ButtonGlow = ButtonDefaults.glow(
        focusedGlow = Glow(elevationColor = StreamHubColors.goldGlow, elevation = 12.dp),
    )
}

enum class MediaTileVariant(val aspect: Float) {
    Poster(2f / 3f),
    Landscape(16f / 9f),
    Square(1f),
}

/**
 * Die eine Inhaltskachel für Filme, Serien, Emby-Items, Suchtreffer und Verlauf. Das Bild trägt
 * das Seitenverhältnis, der Titel steht darunter - im Grid `fillMaxWidth()`, in einer Row eine
 * feste `width(...)` übergeben.
 */
@Composable
fun MediaTile(
    title: String,
    imageUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: MediaTileVariant = MediaTileVariant.Poster,
    subtitle: String? = null,
    progress: Float? = null,
    badge: String? = null,
    rating: String? = null,
    onFocused: (() -> Unit)? = null,
    /** Langes OK - auf der Startseite "aus dem Verlauf entfernen". */
    onLongClick: (() -> Unit)? = null,
    titleMaxLines: Int = 2,
    /** Liegt unter [imageUrl]: schlägt z. B. ein Backdrop-Abruf fehl, scheint das Poster durch. */
    fallbackImageUrl: String? = null,
) {
    Card(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.onFocusChanged { if (it.isFocused) onFocused?.invoke() },
        shape = CardDefaults.shape(shape = StreamHubShapes.tile),
        colors = CardDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = MaterialTheme.colorScheme.primary,
            pressedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            pressedContentColor = MaterialTheme.colorScheme.primary,
        ),
        scale = StreamHubFocus.cardScale(),
        border = StreamHubFocus.cardBorder(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(variant.aspect)) {
                if (!fallbackImageUrl.isNullOrBlank() && fallbackImageUrl != imageUrl) {
                    AsyncImage(
                        model = fallbackImageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                TileImage(imageUrl = imageUrl, title = title, modifier = Modifier.fillMaxSize())
                if (badge != null) {
                    Badge(text = badge, modifier = Modifier.align(Alignment.TopStart).padding(6.dp))
                }
                if (rating != null) {
                    Badge(text = "★ $rating", gold = true, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
                }
                if (progress != null) {
                    ProgressBar(
                        fraction = progress,
                        height = 4.dp,
                        rounded = false,
                        modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(),
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                Text(
                    text = title,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TileImage(imageUrl: String?, title: String, modifier: Modifier = Modifier) {
    if (!imageUrl.isNullOrBlank()) {
        AsyncImage(
            model = imageUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title.take(1).uppercase(),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                style = MaterialTheme.typography.headlineMedium,
            )
        }
    }
}

/**
 * Kleine Pille über einem Bild ("NEU", "Noch 42 Min", "LIVE", "★ 7.8"). Immer dunkler Grund -
 * `gold` färbt nur den Text: 18 voll goldene Pillen in einem Grid ziehen sonst den Blick von den
 * Postern weg.
 */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, gold: Boolean = false) {
    Box(
        modifier = modifier
            .background(color = StreamHubColors.overlayScrim, shape = StreamHubShapes.pill)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (gold) MaterialTheme.colorScheme.primary else Color.White,
        )
    }
}

/** Nicht fokussierbare Meta-Pille (Jahr, Genre, Laufzeit); `gold` für die Bewertung. */
@Composable
fun MetaChip(text: String, modifier: Modifier = Modifier, gold: Boolean = false) {
    Box(
        modifier = modifier
            .background(
                color = if (gold) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.10f),
                shape = StreamHubShapes.pill,
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (gold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun ProgressBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    height: Dp = 3.dp,
    rounded: Boolean = true,
) {
    val shape = if (rounded) StreamHubShapes.bar else RectangleShape
    Box(modifier = modifier.height(height).background(StreamHubColors.progressTrack, shape)) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(MaterialTheme.colorScheme.primary, shape),
        )
    }
}

/** tv-material 1.1.0 hat keinen CircularProgressIndicator - eigener Ring reicht. */
@Composable
fun LoadingSpinner(modifier: Modifier = Modifier, size: Dp = 40.dp, strokeWidth: Dp = 3.dp) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "angle",
    )
    val accent = MaterialTheme.colorScheme.primary
    val track = StreamHubColors.progressTrack
    Canvas(modifier = modifier.size(size).rotate(angle)) {
        val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        val inset = strokeWidth.toPx() / 2
        val arcSize = Size(this.size.width - strokeWidth.toPx(), this.size.height - strokeWidth.toPx())
        drawArc(color = track, startAngle = 0f, sweepAngle = 360f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = stroke)
        drawArc(color = accent, startAngle = 0f, sweepAngle = 270f, useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = stroke)
    }
}

/**
 * Doppelter Verlauf für Hero-Bilder: links dunkel (Text liegt darauf), unten dunkel (Übergang in
 * den Screen). Ersetzt die fünf kopierten Schwarz-Verläufe der Detailscreens.
 */
@Composable
fun HeroScrim(modifier: Modifier = Modifier, horizontal: Boolean = true, color: Color = MaterialTheme.colorScheme.background) {
    val bg = color
    Box(modifier = modifier.fillMaxSize()) {
        if (horizontal) {
            Box(
                modifier = Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0f to bg.copy(alpha = 0.92f),
                        0.35f to bg.copy(alpha = 0.55f),
                        0.65f to Color.Transparent,
                    ),
                ),
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.45f to Color.Transparent,
                    1f to bg.copy(alpha = 0.95f),
                ),
            ),
        )
    }
}

/** Kategorie-/Bibliothekszeile in den Seitenleisten. Ausgewählt = goldener Text + Balken links. */
@Composable
fun SidebarItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        shape = ClickableSurfaceDefaults.shape(shape = StreamHubShapes.chrome),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) accent.copy(alpha = 0.12f) else Color.Transparent,
            contentColor = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            focusedContentColor = if (selected) accent else MaterialTheme.colorScheme.onSurface,
            pressedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            pressedContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = StreamHubFocus.surfaceBorder(StreamHubShapes.chrome),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f, pressedScale = 1f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .padding(start = 6.dp)
                    .width(3.dp)
                    .height(20.dp)
                    .background(if (selected) accent else Color.Transparent, StreamHubShapes.bar),
            )
            Text(
                text = label,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier.padding(start = 9.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            )
        }
    }
}

/** Überschrift in der Seitenleiste (Name des Anbieters) - nicht anwählbar. */
@Composable
fun SidebarHeading(text: String) {
    Text(
        text = text,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 9.dp, end = 12.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** Textfeld mit Goldrahmen bei Fokus - bisher waren fokussiertes und unfokussiertes Feld identisch. */
@Composable
fun StreamHubTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    isPassword: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    // Zwei Zustände statt eines Dauer-Textfelds. Grund: Compose fordert die Bildschirmtastatur
    // an, SOBALD ein BasicTextField den Fokus bekommt. Auf Fire OS ist diese Tastatur
    // bildschirmfüllend und verschluckt Zurück selbst - schließt man sie, hat das Feld sofort
    // wieder den Fokus und ruft sie erneut auf. Ergebnis war eine Endlosschleife: man kam weder
    // aus der Tastatur noch mit Hoch/Runter zum nächsten Feld. Solange nicht getippt wird, liegt
    // deshalb gar kein Textfeld in der Komposition, sondern nur eine fokussierbare Fläche.
    var editing by rememberSaveable { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    // Nach dem Editieren gehört der Fokus zurück auf dieses Feld. Solange die Tastatur offen ist,
    // kommt beim Textfeld ohnehin kein Hoch/Runter an - die Tastatur bekommt alle Tasten. Jeder
    // Fokusverlust hier heißt also "Tastatur ist zu", nicht "Nutzer ist weitergewandert".
    var returnFocus by remember { mutableStateOf(false) }
    // Hoch/Runter im Tippmodus: erst zurück auf die Fläche, dann in diese Richtung weiter.
    var moveOn by remember { mutableStateOf<FocusDirection?>(null) }
    val focusManager = LocalFocusManager.current
    val boxFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    fun leaveEditing() {
        editing = false
        returnFocus = true
        keyboard?.hide()
    }

    // Beim Verlassen des Editiermodus verschwindet das fokussierte Textfeld aus der Komposition;
    // Compose sucht sich daraufhin SELBST ein neues Ziel (zuletzt den Anmelden-Knopf) - und zwar
    // nach unserem ersten Versuch. Deshalb wird so lange angefordert, bis die Fläche den Fokus
    // wirklich meldet; ein erfolgreicher requestFocus()-Aufruf allein sagt darüber nichts aus.
    // Schlüssel ist NUR editing: stünde returnFocus mit drin, würde das Zurücksetzen weiter unten
    // den Effekt sofort neu starten und damit abbrechen, bevor er etwas tut.
    LaunchedEffect(editing) {
        if (!editing && returnFocus) {
            returnFocus = false
            repeat(15) {
                withFrameNanos { }
                if (focused) {
                    moveOn?.let { focusManager.moveFocus(it) }
                    moveOn = null
                    return@LaunchedEffect
                }
                runCatching { boxFocus.requestFocus() }
            }
            moveOn = null
        }
    }

    val boxModifier = modifier
        .background(MaterialTheme.colorScheme.surfaceVariant, StreamHubShapes.field)
        .border(
            if (focused || editing) 2.dp else 1.dp,
            if (focused || editing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.border,
            StreamHubShapes.field,
        )
        .padding(horizontal = 14.dp, vertical = 12.dp)

    if (!editing) {
        Box(
            modifier = boxModifier
                .focusRequester(boxFocus)
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .onKeyEvent { event ->
                    val keyCode = event.nativeKeyEvent.keyCode
                    val isOk = keyCode == NativeKeyEvent.KEYCODE_DPAD_CENTER ||
                        keyCode == NativeKeyEvent.KEYCODE_ENTER ||
                        keyCode == NativeKeyEvent.KEYCODE_NUMPAD_ENTER
                    if (isOk && event.type == KeyEventType.KeyDown) {
                        // Die Fläche verschwindet gleich - beim Zurückkommen muss sie sich neu melden.
                        focused = false
                        editing = true
                        true
                    } else {
                        false
                    }
                },
        ) {
            when {
                value.isEmpty() -> Text(
                    text = placeholder ?: "OK zum Eingeben",
                    style = textStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                isPassword -> Text(
                    text = "•".repeat(value.length.coerceAtMost(32)),
                    style = textStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                else -> Text(
                    text = value,
                    style = textStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    } else {
        // Erst nachdem das Feld wirklich einmal den Fokus hatte, darf Fokusverlust das Editieren
        // beenden - direkt nach dem Umschalten ist es noch unfokussiert.
        var everFocused by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { fieldFocus.requestFocus() }
            keyboard?.show()
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = keyboardOptions.copy(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { leaveEditing() }),
            modifier = boxModifier
                .focusRequester(fieldFocus)
                .onFocusChanged {
                    if (it.isFocused) {
                        everFocused = true
                    } else if (everFocused) {
                        // Fire OS verschluckt das Zurück in seiner Tastatur selbst; hier kommt nur
                        // noch der Fokusverlust an, und der ist das Signal zum Aufräumen.
                        leaveEditing()
                    }
                }
                // Die Tastatur verschluckt das erste Zurück selbst; das zweite landet hier und
                // beendet das Editieren zuverlässig. Auf Android TV behält das Feld nach dem ersten
                // Zurück den Fokus und schluckte Hoch/Runter - die kommen hier nur an, wenn die
                // Tastatur zu ist, und heißen dann "weiter zum nächsten Feld".
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.nativeKeyEvent.keyCode) {
                        NativeKeyEvent.KEYCODE_BACK -> leaveEditing()
                        NativeKeyEvent.KEYCODE_DPAD_UP -> {
                            moveOn = FocusDirection.Up
                            leaveEditing()
                        }
                        NativeKeyEvent.KEYCODE_DPAD_DOWN -> {
                            moveOn = FocusDirection.Down
                            leaveEditing()
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
            decorationBox = { inner ->
                Box {
                    if (value.isEmpty() && placeholder != null) {
                        Text(text = placeholder, style = textStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    inner()
                }
            },
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}

/**
 * Langsamer Lauftext für einzeilige Texte, die nicht in ihre Kachel passen (passt der Text, bewegt
 * sich nichts). Bewusst gemächlich und mit Pause am Anfang - auf dem Fernseher soll man mitlesen
 * können, und ein Raster voller hektischer Laufschrift wirkt unruhig.
 */
fun Modifier.slowMarquee(): Modifier = basicMarquee(
    iterations = Int.MAX_VALUE,
    initialDelayMillis = 1500,
    repeatDelayMillis = 2000,
    velocity = 26.dp,
)

/** "12:34" bzw. "1:02:03" - für "Fortsetzen ab …". */
fun formatPlaybackTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

/** Xtream liefert Bewertungen als String ("7.2", "0", ""), Emby als Double - eine Darstellung für beide. */
fun formatRating(raw: String?): String? =
    raw?.trim()?.toFloatOrNull()?.takeIf { it > 0f }?.let { String.format(Locale.US, "%.1f", it) }

fun formatRating(raw: Double?): String? =
    raw?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }
