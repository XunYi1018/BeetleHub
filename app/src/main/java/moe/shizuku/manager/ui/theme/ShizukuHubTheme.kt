package moe.shizuku.manager.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * 受 Cal.com 设计语言启发的纯白几何极简 Design Tokens（严格锁定浅色墨黑秩序，无动态取色，无品牌彩）。
 * 严禁使用 Cal.com 的任何商标、Logo 与业务素材。
 */
object CalTokens {
    val Canvas = Color(0xFFFFFFFF)
    val Subtle = Color(0xFFF9FAFB)
    val Cell = Color(0xFFF3F4F6)
    val CellStrong = Color(0xFFE5E7EB)
    val Hairline = Color(0xFFE5E7EB)
    val BorderStrong = Color(0xFFD1D5DB)
    val Ink = Color(0xFF111827)
    val Brand = Color(0xFF111111)
    val BrandPressed = Color(0xFF374151)
    val Ink2 = Color(0xFF374151)
    val Ink3 = Color(0xFF6B7280)
    val Ink4 = Color(0xFF9CA3AF)
    val OnBrand = Color(0xFFFFFFFF)
    val Live = Color(0xFF22C55E)   // 仅用于 6.dp 实心状态圆点
    val Danger = Color(0xFFDC2626) // 仅用于破坏性操作的文字与 1.dp 描边

    val RadiusCell = 6.dp
    val RadiusControl = 8.dp
    val RadiusCard = 12.dp
    val RadiusSheet = 20.dp
    val RadiusPill = 999.dp

    val Gutter = 20.dp
    val SectionGap = 24.dp
    val CardPadding = 16.dp
    val RowSingleHeight = 56.dp
    val RowDoubleHeight = 68.dp
    val PrimaryHeight = 46.dp
    val ControlHeight = 38.dp
}

private val CalLightColorScheme = lightColorScheme(
    primary = CalTokens.Brand,
    onPrimary = CalTokens.OnBrand,
    primaryContainer = CalTokens.Cell,
    onPrimaryContainer = CalTokens.Ink,
    secondary = CalTokens.Ink2,
    onSecondary = CalTokens.OnBrand,
    secondaryContainer = CalTokens.Subtle,
    onSecondaryContainer = CalTokens.Ink,
    background = CalTokens.Canvas,
    onBackground = CalTokens.Ink,
    surface = CalTokens.Canvas,
    onSurface = CalTokens.Ink,
    surfaceVariant = CalTokens.Cell,
    onSurfaceVariant = CalTokens.Ink3,
    outline = CalTokens.BorderStrong,
    outlineVariant = CalTokens.Hairline,
    error = CalTokens.Danger,
    onError = CalTokens.OnBrand,
    errorContainer = CalTokens.Canvas,
    onErrorContainer = CalTokens.Danger,
    inverseSurface = CalTokens.Brand,
    inverseOnSurface = CalTokens.OnBrand,
    inversePrimary = CalTokens.OnBrand
)

private val CalTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 44.sp,
        lineHeight = 48.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        color = CalTokens.Ink
    ),
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 31.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
        color = CalTokens.Ink
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.1).sp,
        color = CalTokens.Ink
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = CalTokens.Ink
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
        color = CalTokens.Ink
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 21.sp,
        fontWeight = FontWeight.Normal,
        color = CalTokens.Ink2
    ),
    bodySmall = TextStyle(
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
        color = CalTokens.Ink3
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = CalTokens.Ink2
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.6.sp,
        color = CalTokens.Ink3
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
fun ShizukuHubTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = CalLightColorScheme,
        typography = CalTypography,
        shapes = CalShapes,
        content = content
    )
}
