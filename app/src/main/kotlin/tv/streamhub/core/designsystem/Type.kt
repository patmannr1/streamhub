package tv.streamhub.core.designsystem

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Typography
import tv.streamhub.R

/**
 * Inter als Variable-Font (eine Datei, Gewicht über die wght-Achse). Compose setzt die Achse ab
 * API 26 automatisch aus dem FontWeight; auf API 24/25 (Fire OS 6) bleibt Regular + synthetisches
 * Fett - akzeptiert.
 */
val InterFontFamily = FontFamily(
    Font(R.font.inter, FontWeight.Normal),
    Font(R.font.inter, FontWeight.Medium),
    Font(R.font.inter, FontWeight.SemiBold),
    Font(R.font.inter, FontWeight.Bold),
)

private fun inter(
    size: Int,
    weight: FontWeight,
    lineHeight: Int = (size * 1.3f).toInt(),
    letterSpacing: Float = 0f,
) = TextStyle(
    fontFamily = InterFontFamily,
    fontSize = size.sp,
    fontWeight = weight,
    lineHeight = lineHeight.sp,
    letterSpacing = letterSpacing.em,
)

/** TV-Sichtabstand: nichts unter 12 sp, Zeilenhöhe ≈ 1,3×. */
val StreamHubTypography = Typography(
    displayLarge = inter(48, FontWeight.SemiBold, letterSpacing = -0.02f),
    displayMedium = inter(40, FontWeight.SemiBold, letterSpacing = -0.02f),
    displaySmall = inter(34, FontWeight.SemiBold, letterSpacing = -0.01f),
    headlineLarge = inter(30, FontWeight.SemiBold),
    headlineMedium = inter(26, FontWeight.SemiBold),
    headlineSmall = inter(22, FontWeight.SemiBold),
    titleLarge = inter(20, FontWeight.SemiBold),
    titleMedium = inter(17, FontWeight.Medium),
    titleSmall = inter(15, FontWeight.Medium),
    bodyLarge = inter(17, FontWeight.Normal, lineHeight = 24),
    bodyMedium = inter(15, FontWeight.Normal, lineHeight = 21),
    bodySmall = inter(13, FontWeight.Normal, lineHeight = 18),
    labelLarge = inter(14, FontWeight.Medium),
    labelMedium = inter(13, FontWeight.Medium),
    labelSmall = inter(12, FontWeight.Medium, letterSpacing = 0.02f),
)
