package moe.shizuku.manager.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.shizuku.manager.ThemeMode

/**
 * 虫枢（BeetleHub）双色 + 液态玻璃（Liquid Glass）语义色板。
 * 保留受几何极简语言启发的墨黑/冷白秩序，严禁使用第三方商标或业务素材。
 */
@Immutable
data class CalColors(
    val canvas: Color,
    val subtle: Color,
    val cell: Color,
    val cellStrong: Color,
    val hairline: Color,
    val borderStrong: Color,
    val ink: Color,
    val brand: Color,
    val brandPressed: Color,
    val ink2: Color,
    val ink3: Color,
    val ink4: Color,
    val onBrand: Color,
    val live: Color,
    val warning: Color,
    val warningSurface: Color,
    val warningBorder: Color,
    val danger: Color,
    val glassSurface: Color,
    val glassSurfaceStrong: Color,
    val glassTopSheen: Color,
    val glassBorderStart: Color,
    val glassBorderEnd: Color,
    val terminalBg: Color,
    val ambientOrbA: Color,
    val ambientOrbB: Color,
    val ambientOrbC: Color,
    val isDark: Boolean
)

val LightCalColors = CalColors(
    canvas = Color(0xFFF3F5FA),
    subtle = Color(0x99ECEFF6),
    cell = Color(0xA8E8ECF4),
    cellStrong = Color(0xFFD5DCE8),
    hairline = Color(0x1C0F172A),
    borderStrong = Color(0x300F172A),
    ink = Color(0xFF0F172A),
    brand = Color(0xFF111318),
    brandPressed = Color(0xFF2D333F),
    ink2 = Color(0xFF334155),
    ink3 = Color(0xFF64748B),
    ink4 = Color(0xFF94A3B8),
    onBrand = Color(0xFFFFFFFF),
    live = Color(0xFF16A34A),
    warning = Color(0xFFB45309),
    warningSurface = Color(0x1AD97706),
    warningBorder = Color(0x52D97706),
    danger = Color(0xFFDC2626),
    glassSurface = Color(0xCCFFFFFF),
    glassSurfaceStrong = Color(0xF2FFFFFF),
    glassTopSheen = Color(0xC8FFFFFF),
    glassBorderStart = Color(0xEEFFFFFF),
    glassBorderEnd = Color(0x3A94A3B8),
    terminalBg = Color(0xFF0E1117),
    ambientOrbA = Color(0x66BDD6FF),
    ambientOrbB = Color(0x52BCEEEB),
    ambientOrbC = Color(0x52DFD3FC),
    isDark = false
)

val DarkCalColors = CalColors(
    canvas = Color(0xFF06090F),
    subtle = Color(0x70161D2B),
    cell = Color(0x881D2636),
    cellStrong = Color(0xFF2B364B),
    hairline = Color(0x1EFFFFFF),
    borderStrong = Color(0x36FFFFFF),
    ink = Color(0xFFF1F5F9),
    brand = Color(0xFFF8FAFC),
    brandPressed = Color(0xFFCBD5E1),
    ink2 = Color(0xFFCBD5E1),
    ink3 = Color(0xFF94A3B8),
    ink4 = Color(0xFF64748B),
    onBrand = Color(0xFF0B0E14),
    live = Color(0xFF34D399),
    warning = Color(0xFFFBBF24),
    warningSurface = Color(0x1FF59E0B),
    warningBorder = Color(0x59FBBF24),
    danger = Color(0xFFF87171),
    glassSurface = Color(0x96121926),
    glassSurfaceStrong = Color(0xEC0E1420),
    glassTopSheen = Color(0x2BFFFFFF),
    glassBorderStart = Color(0x47FFFFFF),
    glassBorderEnd = Color(0x12FFFFFF),
    terminalBg = Color(0xFF04060A),
    ambientOrbA = Color(0x481E3A8A),
    ambientOrbB = Color(0x380F766E),
    ambientOrbC = Color(0x3A4C1D95),
    isDark = true
)

val LocalCalColors = staticCompositionLocalOf { LightCalColors }

/**
 * 响应式 Design Tokens：颜色随 LocalCalColors 自动在浅色/深色液态玻璃间切换。
 */
object CalTokens {
    val Canvas: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.canvas
    val Subtle: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.subtle
    val Cell: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.cell
    val CellStrong: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.cellStrong
    val Hairline: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.hairline
    val BorderStrong: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.borderStrong
    val Ink: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.ink
    val Brand: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.brand
    val BrandPressed: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.brandPressed
    val Ink2: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.ink2
    val Ink3: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.ink3
    val Ink4: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.ink4
    val OnBrand: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.onBrand
    val Live: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.live
    val Warning: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.warning
    val WarningSurface: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.warningSurface
    val WarningBorder: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.warningBorder
    val Danger: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.danger

    val GlassSurface: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.glassSurface
    val GlassSurfaceStrong: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.glassSurfaceStrong
    val GlassTopSheen: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.glassTopSheen
    val GlassBorderStart: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.glassBorderStart
    val GlassBorderEnd: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.glassBorderEnd
    val TerminalBg: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.terminalBg
    val AmbientOrbA: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.ambientOrbA
    val AmbientOrbB: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.ambientOrbB
    val AmbientOrbC: Color @Composable @ReadOnlyComposable get() = LocalCalColors.current.ambientOrbC
    val isDark: Boolean @Composable @ReadOnlyComposable get() = LocalCalColors.current.isDark

    val RadiusCell = 8.dp
    val RadiusControl = 12.dp
    val RadiusCard = 18.dp
    val RadiusSheet = 26.dp
    val RadiusPill = 999.dp

    val Gutter = 20.dp
    val SectionGap = 22.dp
    val CardPadding = 16.dp
    val RowSingleHeight = 56.dp
    val RowDoubleHeight = 68.dp
    val PrimaryHeight = 46.dp
    val ControlHeight = 38.dp
}

private fun buildColorScheme(c: CalColors) = if (c.isDark) {
    darkColorScheme(
        primary = c.brand,
        onPrimary = c.onBrand,
        primaryContainer = c.cell,
        onPrimaryContainer = c.ink,
        secondary = c.ink2,
        onSecondary = c.onBrand,
        secondaryContainer = c.subtle,
        onSecondaryContainer = c.ink,
        background = c.canvas,
        onBackground = c.ink,
        surface = c.glassSurfaceStrong,
        onSurface = c.ink,
        surfaceVariant = c.cell,
        onSurfaceVariant = c.ink3,
        outline = c.borderStrong,
        outlineVariant = c.hairline,
        error = c.danger,
        onError = c.onBrand,
        errorContainer = c.glassSurfaceStrong,
        onErrorContainer = c.danger,
        inverseSurface = c.brand,
        inverseOnSurface = c.onBrand,
        inversePrimary = c.onBrand
    )
} else {
    lightColorScheme(
        primary = c.brand,
        onPrimary = c.onBrand,
        primaryContainer = c.cell,
        onPrimaryContainer = c.ink,
        secondary = c.ink2,
        onSecondary = c.onBrand,
        secondaryContainer = c.subtle,
        onSecondaryContainer = c.ink,
        background = c.canvas,
        onBackground = c.ink,
        surface = c.glassSurfaceStrong,
        onSurface = c.ink,
        surfaceVariant = c.cell,
        onSurfaceVariant = c.ink3,
        outline = c.borderStrong,
        outlineVariant = c.hairline,
        error = c.danger,
        onError = c.onBrand,
        errorContainer = c.glassSurfaceStrong,
        onErrorContainer = c.danger,
        inverseSurface = c.brand,
        inverseOnSurface = c.onBrand,
        inversePrimary = c.onBrand
    )
}

private fun buildTypography(c: CalColors) = Typography(
    displaySmall = TextStyle(
        fontSize = 44.sp,
        lineHeight = 48.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        color = c.ink
    ),
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 31.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = c.ink
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.1).sp,
        color = c.ink
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = c.ink
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
        color = c.ink
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
        color = c.ink2
    ),
    bodySmall = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        color = c.ink3
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = c.ink2
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        color = c.ink3
    )
)

private val CalShapes = Shapes(
    extraSmall = RoundedCornerShape(CalTokens.RadiusCell),
    small = RoundedCornerShape(CalTokens.RadiusControl),
    medium = RoundedCornerShape(CalTokens.RadiusCard),
    large = RoundedCornerShape(CalTokens.RadiusSheet),
    extraLarge = RoundedCornerShape(CalTokens.RadiusSheet)
)

@Composable
fun resolveIsDark(themeMode: ThemeMode): Boolean = when (themeMode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun ShizukuHubTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = resolveIsDark(themeMode)
    val colors = if (isDark) DarkCalColors else LightCalColors
    val colorScheme = remember(colors) { buildColorScheme(colors) }
    val typography = remember(colors) { buildTypography(colors) }

    CompositionLocalProvider(LocalCalColors provides colors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = CalShapes,
            content = content
        )
    }
}
