package io.github.namanwtf.kaon.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.namanwtf.kaon.ui.state.UiThemeSpec

/** The Kaon look for the settings app: navy / blue / violet, Material You as an option, AMOLED black. */
@Composable
fun KaonTheme(spec: UiThemeSpec, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val target = remember(spec, context) {
        if (spec.dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = if (spec.dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            if (spec.amoled) base.toAmoled() else base
        } else {
            KaonColorSchemes.of(spec)
        }
    }
    MaterialTheme(
        colorScheme = animated(target),
        typography = KaonTypography,
        shapes = KaonShapes,
        content = content,
    )
}

/** Fades every colour to its new value when the theme changes (and does nothing on the first frame). */
@Composable
private fun animated(t: ColorScheme): ColorScheme {
    val spec = tween<Color>(durationMillis = 260)

    @Composable
    fun a(c: Color): Color = animateColorAsState(c, spec, label = "scheme").value
    return t.copy(
        primary = a(t.primary), onPrimary = a(t.onPrimary),
        primaryContainer = a(t.primaryContainer), onPrimaryContainer = a(t.onPrimaryContainer),
        secondary = a(t.secondary), onSecondary = a(t.onSecondary),
        secondaryContainer = a(t.secondaryContainer), onSecondaryContainer = a(t.onSecondaryContainer),
        tertiary = a(t.tertiary), onTertiary = a(t.onTertiary),
        tertiaryContainer = a(t.tertiaryContainer), onTertiaryContainer = a(t.onTertiaryContainer),
        error = a(t.error), onError = a(t.onError),
        errorContainer = a(t.errorContainer), onErrorContainer = a(t.onErrorContainer),
        background = a(t.background), onBackground = a(t.onBackground),
        surface = a(t.surface), onSurface = a(t.onSurface),
        surfaceVariant = a(t.surfaceVariant), onSurfaceVariant = a(t.onSurfaceVariant),
        surfaceDim = a(t.surfaceDim), surfaceBright = a(t.surfaceBright),
        surfaceContainerLowest = a(t.surfaceContainerLowest), surfaceContainerLow = a(t.surfaceContainerLow),
        surfaceContainer = a(t.surfaceContainer), surfaceContainerHigh = a(t.surfaceContainerHigh),
        surfaceContainerHighest = a(t.surfaceContainerHighest),
        outline = a(t.outline), outlineVariant = a(t.outlineVariant),
        inverseSurface = a(t.inverseSurface), inverseOnSurface = a(t.inverseOnSurface), inversePrimary = a(t.inversePrimary),
    )
}

object KaonColorSchemes {
    fun of(spec: UiThemeSpec): ColorScheme = when {
        spec.dark && spec.amoled -> from(KaonPalette.amoled)
        spec.dark -> from(KaonPalette.dark)
        else -> from(KaonPalette.light)
    }

    fun from(p: KaonPalette.Set): ColorScheme {
        val c = { v: Int -> Color(v) }
        val base = if (p.dark) darkColorScheme() else lightColorScheme()
        return base.copy(
            primary = c(p.primary), onPrimary = c(p.onPrimary),
            primaryContainer = c(p.primaryContainer), onPrimaryContainer = c(p.onPrimaryContainer),
            inversePrimary = c(p.inversePrimary),
            secondary = c(p.secondary), onSecondary = c(p.onSecondary),
            secondaryContainer = c(p.secondaryContainer), onSecondaryContainer = c(p.onSecondaryContainer),
            tertiary = c(p.tertiary), onTertiary = c(p.onTertiary),
            tertiaryContainer = c(p.tertiaryContainer), onTertiaryContainer = c(p.onTertiaryContainer),
            error = c(p.error), onError = c(p.onError),
            errorContainer = c(p.errorContainer), onErrorContainer = c(p.onErrorContainer),
            background = c(p.background), onBackground = c(p.onBackground),
            surface = c(p.surface), onSurface = c(p.onSurface),
            surfaceVariant = c(p.containerHighest), onSurfaceVariant = c(p.onSurfaceVariant),
            surfaceTint = c(p.primary),
            inverseSurface = c(p.inverseSurface), inverseOnSurface = c(p.inverseOnSurface),
            outline = c(p.outline), outlineVariant = c(p.outlineVariant),
            surfaceDim = c(p.surfaceDim), surfaceBright = c(p.surfaceBright),
            surfaceContainerLowest = c(p.containerLowest), surfaceContainerLow = c(p.containerLow),
            surfaceContainer = c(p.container), surfaceContainerHigh = c(p.containerHigh),
            surfaceContainerHighest = c(p.containerHighest),
        )
    }
}

/** Material You dark scheme with the background pushed to pure black and the cards stepping up from it. */
private fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = surfaceContainerLow.blendToward(Color.Black, 0.6f),
    surfaceContainer = surfaceContainer.blendToward(Color.Black, 0.5f),
    surfaceContainerHigh = surfaceContainerHigh.blendToward(Color.Black, 0.4f),
    surfaceContainerHighest = surfaceContainerHighest.blendToward(Color.Black, 0.3f),
)

private fun Color.blendToward(other: Color, fraction: Float): Color =
    Color(
        red = red + (other.red - red) * fraction,
        green = green + (other.green - green) * fraction,
        blue = blue + (other.blue - blue) * fraction,
        alpha = 1f,
    )

/** A larger type scale than the Material default: the settings are meant to be read at a glance. */
val KaonTypography = Typography(
    displayLarge = TextStyle(fontSize = 56.sp, lineHeight = 62.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
    displayMedium = TextStyle(fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    displaySmall = TextStyle(fontSize = 36.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold),
    headlineLarge = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    titleSmall = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.15.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.2.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
)

val KaonShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
