package tv.streamhub.feature.festive

import android.app.ActivityManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import tv.streamhub.core.designsystem.TvSafeArea
import tv.streamhub.core.festive.Festival
import tv.streamhub.core.festive.FestiveMoment
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Startseite: zurückhaltend, der Inhalt bleibt lesbar. Bildschirmschoner: darf üppiger sein. */
enum class FestiveStyle { HOME, SCREENSAVER }

/** Das Fest von heute, springt zum Minutenwechsel um (Mitternacht an Silvester). */
@Composable
fun rememberFestiveMoment(enabled: Boolean): State<FestiveMoment?> =
    produceState(initialValue = if (enabled) FestiveMoment.at(Calendar.getInstance()) else null, enabled) {
        while (enabled) {
            value = FestiveMoment.at(Calendar.getInstance())
            delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
        }
        value = null
    }

/**
 * Festliche Deko als reine Zeichenschicht: nimmt keinen Fokus, löst je Bild nur ein Neuzeichnen aus
 * (die Zeit wird erst in onDrawBehind gelesen, nichts wird neu zusammengesetzt oder vermessen).
 * Alle Teilchen sind Funktionen der Zeit - es gibt keinen Zustand, der mitwächst.
 */
@Composable
fun FestiveDecor(moment: FestiveMoment, style: FestiveStyle, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val weak = remember { isWeakDevice(context) }
    val time = rememberDecorTime(if (weak) 50L else 33L)
    val home = style == FestiveStyle.HOME
    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxSize().drawWithCache {
                when (moment.festival) {
                    Festival.CHRISTMAS -> {
                        val garland = Garland(size, top = (if (home) 64.dp else 0.dp).toPx(), dp = 1.dp.toPx())
                        val count = if (home) 45 else 130
                        onDrawBehind {
                            snow(time.value, if (weak) count / 2 else count, home)
                            garland(garland, time.value)
                        }
                    }
                    Festival.NEW_YEAR -> {
                        val rockets = if (home) 2 else 5
                        val brush = SparkBrush(sparks = if (weak) 30 else 45)
                        val dust = (if (home) 24 else 60) / (if (weak) 2 else 1)
                        onDrawBehind {
                            goldDust(time.value, dust, home)
                            fireworks(time.value, rockets, brush, home)
                        }
                    }
                    Festival.EASTER -> {
                        val meadow = Meadow(size, dp = 1.dp.toPx(), home = home)
                        val count = if (home) 22 else 60
                        onDrawBehind {
                            petals(time.value, if (weak) count / 2 else count, home)
                            meadow(meadow, time.value)
                        }
                    }
                }
            },
        )
        val greeting = moment.newYear?.takeIf { !home || moment.justAfterMidnight }
        if (greeting != null) {
            Text(
                text = "Frohes neues Jahr $greeting!",
                style = (if (home) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.displayMedium)
                    .copy(shadow = Shadow(Color.Black.copy(alpha = 0.8f), blurRadius = 16f)),
                color = GOLD,
                modifier = if (home) {
                    Modifier.align(Alignment.TopEnd).padding(top = 92.dp, end = TvSafeArea.horizontal)
                } else {
                    Modifier.align(Alignment.TopCenter).padding(top = 120.dp)
                },
            )
        }
    }
}

/** Alte oder knapp ausgestattete Geräte (z. B. Fire TV Stick mit Android 7): weniger Teilchen, 20 statt 30 Bilder/s. */
private fun isWeakDevice(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    return Build.VERSION.SDK_INT < Build.VERSION_CODES.P || manager?.isLowRamDevice == true
}

/** Sekunden seit dem Erscheinen. Zwischen zwei Bildern schläft die Schleife, statt jedes Bild anzufordern. */
@Composable
private fun rememberDecorTime(frameMs: Long): State<Float> {
    // Nicht bei null beginnen: Schnee und Blüten sollen schon verteilt, ein Feuerwerk schon unterwegs sein.
    val time = remember { mutableFloatStateOf(START_SECONDS) }
    LaunchedEffect(frameMs) {
        val start = withFrameNanos { it }
        while (true) {
            delay(frameMs - 8)
            withFrameNanos { time.floatValue = START_SECONDS + (it - start) / 1_000_000_000f }
        }
    }
    return time
}

private const val START_SECONDS = 40f
private const val TAU = (2 * PI).toFloat()
private val GOLD = Color(0xFFFFD77A)

/** Gleichverteilt 0..1, für dieselben Zahlen immer gleich. */
internal fun noise(a: Int, b: Int): Float {
    var h = a * 374761393 + b * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFFFF) / 16777216f
}

private fun fract(v: Float) = v - floor(v)

/** Auf der Startseite über den Zeilen blasser als über dem großen Bild - dort stehen die Titel. */
private fun DrawScope.calm(y: Float, home: Boolean): Float =
    if (!home) 1f else 0.8f - 0.5f * ((y - 250.dp.toPx()) / 80.dp.toPx()).coerceIn(0f, 1f)

// --- Weihnachten -----------------------------------------------------------------------------

private fun DrawScope.snow(t: Float, count: Int, home: Boolean) {
    val dp = 1.dp.toPx()
    for (i in 0 until count) {
        val depth = noise(i, 1)
        val radius = (1.2f + 2.6f * depth) * dp
        val travel = size.height + 40 * dp
        val y = fract(noise(i, 2) + t * (18 + 34 * depth) * dp / travel) * travel - 20 * dp
        val x = noise(i, 3) * size.width + sin(t * (0.3f + 0.4f * noise(i, 4)) + i) * 18 * dp
        val alpha = (0.35f + 0.5f * depth) * calm(y, home)
        // Im Bildschirmschoner sind die nächsten Flocken echte Sterne, der Rest bleibt ein Punkt.
        if (!home && i % 9 == 0) {
            val arm = radius * 2.4f
            val turn = t * 0.25f + i
            for (k in 0 until 3) {
                val dx = cos(turn + k * TAU / 6) * arm
                val dy = sin(turn + k * TAU / 6) * arm
                drawLine(Color.White, Offset(x - dx, y - dy), Offset(x + dx, y + dy), 1.3f * dp, StrokeCap.Round, alpha = alpha)
            }
        } else {
            drawCircle(Color.White, radius, Offset(x, y), alpha = alpha)
        }
    }
}

private val BULBS = listOf(Color(0xFFFF5A4F), Color(0xFFFFC94D), Color(0xFF59D47A), Color(0xFF5AA9FF), Color(0xFFFF8AD0))

/** Lichterkette in Bögen quer übers Bild - Kabel und Lampenplätze stehen fest, nur das Leuchten ändert sich. */
private class Garland(size: Size, top: Float, val dp: Float) {
    val wire = Path()
    val bulbs = ArrayList<Offset>()

    init {
        val arcs = 6
        val width = size.width / arcs
        val sag = 13 * dp
        wire.moveTo(0f, top)
        for (a in 0 until arcs) {
            wire.quadraticBezierTo((a + 0.5f) * width, top + 2 * sag, (a + 1) * width, top)
            for (k in 0 until 5) {
                val p = (k + 0.5f) / 5
                bulbs += Offset((a + p) * width, top + 4 * sag * p * (1 - p) + 4 * dp)
            }
        }
    }
}

private fun DrawScope.garland(garland: Garland, t: Float) {
    val dp = garland.dp
    drawPath(garland.wire, Color(0xFF2E5B3A), style = Stroke(1.4f * dp))
    garland.bulbs.forEachIndexed { i, at ->
        val glow = 0.5f + 0.5f * sin(t * 1.6f + i * 2.1f)
        val color = BULBS[i % BULBS.size]
        drawCircle(color, 8 * dp, at, alpha = 0.06f + 0.16f * glow)
        drawCircle(color, 3 * dp, at, alpha = 0.5f + 0.5f * glow)
    }
}

// --- Silvester -------------------------------------------------------------------------------

private val ROCKETS = listOf(GOLD, Color(0xFFFF6B6B), Color(0xFF7CC8FF), Color(0xFF9BE58B), Color(0xFFD9A0FF), Color.White)

/**
 * Zeichnet alle Funken einer Farbe in einem Aufruf. Einzeln (drawLine/drawCircle je Funke) brauchte der
 * Fire TV Stick über 18 ms je Bild und der Bildschirmschoner ruckelte.
 */
private class SparkBrush(val sparks: Int) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val lines = FloatArray(sparks * 4)
    private val points = FloatArray(sparks * 2)
    private var lineCount = 0
    private var pointCount = 0

    fun tail(x1: Float, y1: Float, x2: Float, y2: Float) {
        lines[lineCount++] = x1
        lines[lineCount++] = y1
        lines[lineCount++] = x2
        lines[lineCount++] = y2
    }

    fun head(x: Float, y: Float) {
        points[pointCount++] = x
        points[pointCount++] = y
    }

    fun flush(canvas: Canvas, color: Color, tailWidth: Float, headSize: Float, alpha: Float) {
        paint.color = color.copy(alpha = alpha * 0.55f).toArgb()
        paint.strokeWidth = tailWidth
        canvas.drawLines(lines, 0, lineCount, paint)
        paint.color = color.copy(alpha = alpha).toArgb()
        paint.strokeWidth = headSize
        canvas.drawPoints(points, 0, pointCount, paint)
        lineCount = 0
        pointCount = 0
    }
}

private fun DrawScope.fireworks(t: Float, rockets: Int, brush: SparkBrush, home: Boolean) {
    val dp = 1.dp.toPx()
    val sparks = brush.sparks
    val canvas = drawContext.canvas.nativeCanvas
    for (r in 0 until rockets) {
        val period = 3.6f + 1.3f * noise(r, 9)
        val clock = t / period + r.toFloat() / rockets
        val shot = floor(clock).toInt()
        val p = clock - shot
        val seed = r * 1000 + shot
        // Startseite: nur rechts oben im großen Bild, links steht dort der Text.
        val x = (if (home) 0.62f + 0.32f * noise(seed, 1) else 0.08f + 0.84f * noise(seed, 1)) * size.width
        val y = if (home) (110 + 80 * noise(seed, 2)) * dp else (0.14f + 0.36f * noise(seed, 2)) * size.height
        val reach = (if (home) 46 + 26 * noise(seed, 3) else 90 + 80 * noise(seed, 3)) * dp
        val color = ROCKETS[(noise(seed, 4) * ROCKETS.size).toInt()]
        val strength = if (home) 0.75f else 1f
        val launch = 0.25f
        if (p < launch) {
            val rise = p / launch
            val from = if (home) 290 * dp else size.height
            val head = from + (y - from) * (1 - (1 - rise) * (1 - rise))
            drawLine(GOLD, Offset(x, head), Offset(x, head + 14 * dp * (1 - rise)), 2 * dp, StrokeCap.Round, alpha = 0.8f * strength)
            continue
        }
        val q = (p - launch) / (1 - launch)
        val spread = reach * (1 - (1 - q) * (1 - q) * (1 - q))
        // Der Schweif hängt dem Funken hinterher: wo er kurz zuvor war, etwas höher und weiter innen.
        val before = (q - 0.13f).coerceAtLeast(0f)
        val tailSpread = reach * (1 - (1 - before) * (1 - before) * (1 - before))
        val fall = 60 * dp * q * q
        val tailFall = 60 * dp * before * before
        val alpha = (1 - q * q * q) * strength
        if (q < 0.2f) {
            val flash = reach * 0.45f
            drawCircle(
                brush = Brush.radialGradient(listOf(Color.White, color.copy(alpha = 0.4f), Color.Transparent), Offset(x, y), flash),
                radius = flash,
                center = Offset(x, y),
                alpha = (1 - q / 0.2f) * 0.8f * strength,
            )
        }
        // Erst die Funken in der Farbe der Rakete (Ring 0 und 1), dann die goldenen innen (Ring 2).
        for (gold in 0..1) {
            for (s in 0 until sparks) {
                if ((s % 3 == 2) != (gold == 1)) continue
                // Drei Ringe und leicht ungleiche Weiten ergeben eine gefüllte Kugel statt eines Reifens.
                val ring = (if (s % 3 == 0) 1f else if (s % 3 == 1) 0.74f else 0.46f) * (0.88f + 0.2f * noise(seed + s, 6))
                val angle = s * TAU / sparks + noise(seed, 5)
                val dx = cos(angle) * ring
                val dy = sin(angle) * ring
                val headX = x + dx * spread
                val headY = y + dy * spread + fall
                brush.tail(x + dx * tailSpread, y + dy * tailSpread + tailFall, headX, headY)
                // Gegen Ende knistern die Funken: mal leuchtet der eine, mal der andere.
                if (q < 0.55f || noise(s, (t * 12).toInt()) > 0.4f) brush.head(headX, headY)
            }
            brush.flush(canvas, if (gold == 1) GOLD else color, (1.8f - 0.9f * q) * dp, (4.4f - 2f * q) * dp, alpha)
        }
    }
}

private fun DrawScope.goldDust(t: Float, count: Int, home: Boolean) {
    val dp = 1.dp.toPx()
    for (i in 0 until count) {
        val y = fract(noise(i, 12) + t * (0.008f + 0.015f * noise(i, 13))) * size.height
        val x = noise(i, 11) * size.width + sin(t * 0.4f + i) * 10 * dp
        val twinkle = 0.5f + 0.5f * sin(t * (1.5f + 2 * noise(i, 14)) + i)
        drawCircle(GOLD, (0.8f + 1.2f * noise(i, 15)) * dp, Offset(x, y), alpha = 0.75f * twinkle * calm(y, home))
    }
}

// --- Ostern ----------------------------------------------------------------------------------

private val PETALS = listOf(Color(0xFFFFC7DD), Color(0xFFFFE3EE), Color(0xFFFFA9C9), Color.White)

private fun DrawScope.petals(t: Float, count: Int, home: Boolean) {
    val dp = 1.dp.toPx()
    for (i in 0 until count) {
        val depth = noise(i, 21)
        val length = (9 + 9 * depth) * dp
        val travel = size.height + 60 * dp
        val y = fract(noise(i, 22) + t * (14 + 20 * depth) * dp / travel) * travel - 30 * dp
        val drift = size.width + 60 * dp
        val x = fract(noise(i, 23) + t * 10 * dp / drift) * drift - 30 * dp + sin(t * 0.7f + i) * 22 * dp
        // Das Blatt taumelt: es dreht sich und zeigt dabei mal die Fläche, mal die Kante.
        val flip = 0.35f + 0.65f * kotlin.math.abs(cos(t * (0.6f + 0.5f * noise(i, 24)) + i))
        withTransform({ rotate(t * 28 * (if (i % 2 == 0) 1 else -1) + i * 47, Offset(x, y)) }) {
            drawOval(
                color = PETALS[i % PETALS.size],
                topLeft = Offset(x - length / 2, y - length * 0.3f * flip),
                size = Size(length, length * 0.6f * flip),
                alpha = (0.5f + 0.35f * depth) * calm(y, home),
            )
        }
    }
}

private val EGGS = listOf(
    Color(0xFFFF8FA3) to Color(0xFFFFF1C9),
    Color(0xFF7CC6FE) to Color.White,
    Color(0xFFFFD166) to Color(0xFFEF6F6C),
    Color(0xFF9BE08A) to Color(0xFFFFF6D6),
    Color(0xFFC6A4F5) to Color(0xFFFFE17D),
)

/** Bunte Eier im Gras am unteren Rand; rechts bleibt frei, dort steht im Bildschirmschoner der Hinweis. */
private class Meadow(size: Size, val dp: Float, home: Boolean) {
    val ground = size.height
    val height = (if (home) 20 else 40) * dp
    val eggX = (if (home) listOf(0.06f, 0.1f, 0.52f, 0.9f) else listOf(0.05f, 0.1f, 0.2f, 0.36f, 0.42f, 0.56f, 0.66f)).map { it * size.width }
    val grass = Path()

    /** Ei-Umriss um (0, 0) als Fußpunkt, oben schmaler als unten. */
    val egg = Path().apply {
        val w = height * 0.37f
        moveTo(0f, 0f)
        cubicTo(w * 0.62f, 0f, w, -height * 0.16f, w, -height * 0.38f)
        cubicTo(w, -height * 0.72f, w * 0.5f, -height, 0f, -height)
        cubicTo(-w * 0.5f, -height, -w, -height * 0.72f, -w, -height * 0.38f)
        cubicTo(-w, -height * 0.16f, -w * 0.62f, 0f, 0f, 0f)
        close()
    }

    init {
        eggX.forEachIndexed { e, x ->
            for (b in 0 until 12) {
                val bx = x + (b - 5.5f) * height * 0.11f
                val tip = height * (0.28f + 0.22f * noise(e * 20 + b, 31))
                val lean = (noise(e * 20 + b, 32) - 0.5f) * height * 0.22f
                grass.moveTo(bx - 1.6f * dp, ground)
                grass.lineTo(bx + lean, ground - tip)
                grass.lineTo(bx + 1.6f * dp, ground)
                grass.close()
            }
        }
    }
}

private fun DrawScope.meadow(meadow: Meadow, t: Float) {
    val h = meadow.height
    meadow.eggX.forEachIndexed { i, x ->
        val (shell, pattern) = EGGS[i % EGGS.size]
        withTransform({
            translate(x, meadow.ground - h * 0.06f)
            rotate(6 * sin(t * 0.9f + i * 1.7f), Offset.Zero)
        }) {
            drawPath(meadow.egg, shell)
            if (i % 2 == 0) {
                for (k in -1..1) drawCircle(pattern, h * 0.055f, Offset(k * h * 0.19f, -h * 0.34f))
                for (k in 0..1) drawCircle(pattern, h * 0.055f, Offset((k - 0.5f) * h * 0.2f, -h * 0.58f))
            } else {
                drawLine(pattern, Offset(-h * 0.29f, -h * 0.34f), Offset(h * 0.29f, -h * 0.34f), h * 0.07f, StrokeCap.Round)
                drawLine(pattern, Offset(-h * 0.21f, -h * 0.56f), Offset(h * 0.21f, -h * 0.56f), h * 0.07f, StrokeCap.Round)
            }
        }
    }
    drawPath(meadow.grass, Color(0xFF4F9D4A))
}
