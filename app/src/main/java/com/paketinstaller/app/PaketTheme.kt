package com.paketinstaller.app

import android.os.Build
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.Modifier
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFF315B3E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCDEBCC),
    onPrimaryContainer = Color(0xFF123721),
    secondaryContainer = Color(0xFFDCE8D7),
    onSecondaryContainer = Color(0xFF253D2A),
    tertiaryContainer = Color(0xFFD7E8F3),
    onTertiaryContainer = Color(0xFF213D4D),
    background = Color(0xFFF9FAF3),
    onBackground = Color(0xFF1B201A),
    surface = Color(0xFFF9FAF3),
    onSurface = Color(0xFF1B201A),
    onSurfaceVariant = Color(0xFF414B40),
    surfaceContainerLow = Color(0xFFF1F3EB),
    surfaceContainer = Color(0xFFEDF0E7),
    surfaceContainerHigh = Color(0xFFE6E9E0),
)
private val Dark = darkColorScheme(
    primary = Color(0xFFAAD8B2),
    onPrimary = Color(0xFF153A23),
    primaryContainer = Color(0xFF254C31),
    onPrimaryContainer = Color(0xFFD3EED5),
    secondaryContainer = Color(0xFF374B39),
    onSecondaryContainer = Color(0xFFD7E7D3),
    tertiaryContainer = Color(0xFF2B4655),
    onTertiaryContainer = Color(0xFFD2EAF6),
    background = Color(0xFF121611),
    onBackground = Color(0xFFE1E7DC),
    surface = Color(0xFF121611),
    onSurface = Color(0xFFE1E7DC),
    onSurfaceVariant = Color(0xFFBFCABE),
    surfaceContainerLow = Color(0xFF1A211A),
    surfaceContainer = Color(0xFF202720),
    surfaceContainerHigh = Color(0xFF2B322B),
)
private val PaketShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

internal val LocalPaketDarkFraction = compositionLocalOf { 0f }

private data class Palette(val scheme: ColorScheme, val darkFraction: Float)

@Composable
internal fun PaketTheme(preferences: PaketPreferences, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val dark = preferences.amoled || preferences.theme.isDark(isSystemInDarkTheme())
    val target = remember(context, configuration, preferences.amoled, preferences.accent, dark) {
        val accent = preferences.accent
        val base = when {
            accent == Accent.MONET && Build.VERSION.SDK_INT >= 31 ->
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            accent == Accent.MONET -> if (dark) Dark else Light
            else -> accentScheme(accent, dark)
        }
        if (preferences.amoled) base.copy(
            background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
            surfaceContainerLowest = Color.Black,
        ) else base
    }
    val motion = remember { MotionScheme.expressive() }
    val targetDark = if (dark) 1f else 0f
    var rendered by remember { mutableStateOf(Palette(target, targetDark)) }
    LaunchedEffect(target, targetDark) {
        val start = rendered
        if (start.scheme === target && start.darkFraction == targetDark) return@LaunchedEffect
        animate(0f, 1f, animationSpec = tween(380, easing = FastOutSlowInEasing)) { fraction, _ ->
            rendered = Palette(
                blendSchemes(start.scheme, target, fraction),
                start.darkFraction + (targetDark - start.darkFraction) * fraction,
            )
        }
        rendered = Palette(target, targetDark)
    }
    val palette = rendered
    CompositionLocalProvider(LocalPaketDarkFraction provides palette.darkFraction) {
        MaterialExpressiveTheme(colorScheme = palette.scheme, shapes = PaketShapes, motionScheme = motion, content = content)
    }
}

private fun accentScheme(accent: Accent, dark: Boolean): ColorScheme {
    val seed = Color(accent.rgb)
    val colors = if (dark) Dark else Light
    fun tone(neutral: Color, amount: Float) = lerp(neutral, seed, amount)
    val primary = if (dark) tone(Color.White, .53f) else tone(Color.Black, .64f)
    val onPrimary = if (dark) tone(Color.Black, .28f) else Color.White
    val primaryContainer = if (dark) tone(Color.Black, .42f) else tone(Color.White, .25f)
    val onPrimaryContainer = if (dark) tone(Color.White, .22f) else tone(Color.Black, .32f)
    val secondary = if (dark) tone(Color(0xFFC9CDD0), .27f) else tone(Color(0xFF4F5459), .29f)
    val secondaryContainer = if (dark) tone(Color(0xFF303437), .27f) else tone(Color(0xFFE3E6E8), .18f)
    val onSecondaryContainer = if (dark) tone(Color.White, .14f) else tone(Color.Black, .20f)
    val surface = tone(if (dark) Color(0xFF111315) else Color(0xFFFBFAFC), .045f)
    return colors.copy(
        primary = primary, onPrimary = onPrimary, primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer, inversePrimary = if (dark) tone(Color.Black, .64f) else tone(Color.White, .53f),
        secondary = secondary, onSecondary = if (dark) onPrimary else Color.White,
        secondaryContainer = secondaryContainer, onSecondaryContainer = onSecondaryContainer,
        tertiary = secondary, onTertiary = if (dark) onPrimary else Color.White,
        tertiaryContainer = secondaryContainer, onTertiaryContainer = onSecondaryContainer,
        primaryFixed = tone(Color.White, .25f), primaryFixedDim = tone(Color.White, .47f),
        onPrimaryFixed = tone(Color.Black, .25f), onPrimaryFixedVariant = tone(Color.Black, .42f),
        secondaryFixed = tone(Color(0xFFE3E6E8), .18f), secondaryFixedDim = tone(Color(0xFFC9CDD0), .27f),
        onSecondaryFixed = tone(Color.Black, .20f), onSecondaryFixedVariant = tone(Color.Black, .35f),
        tertiaryFixed = tone(Color(0xFFE3E6E8), .18f), tertiaryFixedDim = tone(Color(0xFFC9CDD0), .27f),
        onTertiaryFixed = tone(Color.Black, .20f), onTertiaryFixedVariant = tone(Color.Black, .35f),
        background = surface, surface = surface, surfaceTint = primary,
        onBackground = if (dark) Color(0xFFEAE9EC) else Color(0xFF1B1C1E),
        onSurface = if (dark) Color(0xFFEAE9EC) else Color(0xFF1B1C1E),
        surfaceVariant = secondaryContainer, onSurfaceVariant = if (dark) tone(Color(0xFFC4C6CA), .10f) else tone(Color(0xFF48494D), .10f),
        surfaceContainerLowest = if (dark) Color(0xFF0D0E0F) else Color.White,
        surfaceContainerLow = tone(if (dark) Color(0xFF1A1C1E) else Color(0xFFF5F4F6), .04f),
        surfaceContainer = tone(if (dark) Color(0xFF202224) else Color(0xFFF0EFF1), .05f),
        surfaceContainerHigh = tone(if (dark) Color(0xFF292B2D) else Color(0xFFEAE9EB), .06f),
        surfaceContainerHighest = tone(if (dark) Color(0xFF333537) else Color(0xFFE4E3E5), .07f),
        surfaceDim = if (dark) surface else tone(Color(0xFFDDDCE0), .04f),
        surfaceBright = if (dark) tone(Color(0xFF393B3E), .06f) else surface,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PaketTopAppBar(
    title: @Composable () -> Unit,
    navigationIcon: @Composable () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val palette = MaterialTheme.colorScheme
    TopAppBar(
        title = title,
        modifier = Modifier.background(palette.surface),
        navigationIcon = navigationIcon,
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
        ),
    )
}

private fun blendSchemes(from: ColorScheme, to: ColorScheme, progress: Float): ColorScheme {
    fun mix(start: Color, end: Color) = if (start == end) start else lerp(start, end, progress)
    return from.copy(
        primary = mix(from.primary, to.primary),
        onPrimary = mix(from.onPrimary, to.onPrimary),
        primaryContainer = mix(from.primaryContainer, to.primaryContainer),
        onPrimaryContainer = mix(from.onPrimaryContainer, to.onPrimaryContainer),
        inversePrimary = mix(from.inversePrimary, to.inversePrimary),
        secondary = mix(from.secondary, to.secondary),
        onSecondary = mix(from.onSecondary, to.onSecondary),
        secondaryContainer = mix(from.secondaryContainer, to.secondaryContainer),
        onSecondaryContainer = mix(from.onSecondaryContainer, to.onSecondaryContainer),
        tertiary = mix(from.tertiary, to.tertiary),
        onTertiary = mix(from.onTertiary, to.onTertiary),
        tertiaryContainer = mix(from.tertiaryContainer, to.tertiaryContainer),
        onTertiaryContainer = mix(from.onTertiaryContainer, to.onTertiaryContainer),
        background = mix(from.background, to.background),
        onBackground = mix(from.onBackground, to.onBackground),
        surface = mix(from.surface, to.surface),
        onSurface = mix(from.onSurface, to.onSurface),
        surfaceVariant = mix(from.surfaceVariant, to.surfaceVariant),
        onSurfaceVariant = mix(from.onSurfaceVariant, to.onSurfaceVariant),
        surfaceTint = mix(from.surfaceTint, to.surfaceTint),
        inverseSurface = mix(from.inverseSurface, to.inverseSurface),
        inverseOnSurface = mix(from.inverseOnSurface, to.inverseOnSurface),
        error = mix(from.error, to.error),
        onError = mix(from.onError, to.onError),
        errorContainer = mix(from.errorContainer, to.errorContainer),
        onErrorContainer = mix(from.onErrorContainer, to.onErrorContainer),
        outline = mix(from.outline, to.outline),
        outlineVariant = mix(from.outlineVariant, to.outlineVariant),
        scrim = mix(from.scrim, to.scrim),
        surfaceBright = mix(from.surfaceBright, to.surfaceBright),
        surfaceDim = mix(from.surfaceDim, to.surfaceDim),
        surfaceContainer = mix(from.surfaceContainer, to.surfaceContainer),
        surfaceContainerHigh = mix(from.surfaceContainerHigh, to.surfaceContainerHigh),
        surfaceContainerHighest = mix(from.surfaceContainerHighest, to.surfaceContainerHighest),
        surfaceContainerLow = mix(from.surfaceContainerLow, to.surfaceContainerLow),
        surfaceContainerLowest = mix(from.surfaceContainerLowest, to.surfaceContainerLowest),
        primaryFixed = mix(from.primaryFixed, to.primaryFixed),
        primaryFixedDim = mix(from.primaryFixedDim, to.primaryFixedDim),
        onPrimaryFixed = mix(from.onPrimaryFixed, to.onPrimaryFixed),
        onPrimaryFixedVariant = mix(from.onPrimaryFixedVariant, to.onPrimaryFixedVariant),
        secondaryFixed = mix(from.secondaryFixed, to.secondaryFixed),
        secondaryFixedDim = mix(from.secondaryFixedDim, to.secondaryFixedDim),
        onSecondaryFixed = mix(from.onSecondaryFixed, to.onSecondaryFixed),
        onSecondaryFixedVariant = mix(from.onSecondaryFixedVariant, to.onSecondaryFixedVariant),
        tertiaryFixed = mix(from.tertiaryFixed, to.tertiaryFixed),
        tertiaryFixedDim = mix(from.tertiaryFixedDim, to.tertiaryFixedDim),
        onTertiaryFixed = mix(from.onTertiaryFixed, to.onTertiaryFixed),
        onTertiaryFixedVariant = mix(from.onTertiaryFixedVariant, to.onTertiaryFixedVariant),
    )
}
