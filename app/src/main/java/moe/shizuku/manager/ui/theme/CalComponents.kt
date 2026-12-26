package moe.shizuku.manager.ui.theme

import android.animation.ValueAnimator
import android.os.PowerManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

/**
 * 液态玻璃环境光流体画布：三枚缓慢漂移的柔和径向光球，在浅/深色模式下为上层玻璃面板提供通透景深。
 * 纯 GPU 径向渐变绘制，避免重型 RenderEffect blur 带来的卡顿，全机型稳定 120Hz。
 */
@Composable
fun CalLiquidBackdrop(modifier: Modifier = Modifier) {
    val canvasColor = CalTokens.Canvas
    val orbA = CalTokens.AmbientOrbA
    val orbB = CalTokens.AmbientOrbB
    val orbC = CalTokens.AmbientOrbC
    val context = LocalContext.current
    val animateBackdrop = remember(context) {
        val powerSave = runCatching {
            context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        }.getOrDefault(false)
        val animatorsEnabled = runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)
        !powerSave && animatorsEnabled
    }

    val phase = if (animateBackdrop) {
        val transition = rememberInfiniteTransition(label = "liquidBackdrop")
        val animPhase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (Math.PI * 2.0).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 18000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "liquidPhase"
        )
        animPhase
    } else {
        0f
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .background(canvasColor)
    ) {
        val w = size.width
        val h = size.height
        val baseR = maxOf(w, h) * 0.56f

        val centerA = Offset(
            x = w * (0.18f + 0.08f * cos(phase)),
            y = h * (0.14f + 0.06f * sin(phase))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orbA, Color.Transparent),
                center = centerA,
                radius = baseR
            ),
            center = centerA,
            radius = baseR
        )

        val centerB = Offset(
            x = w * (0.86f + 0.07f * sin(phase + 1.4f)),
            y = h * (0.42f + 0.08f * cos(phase + 0.9f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orbB, Color.Transparent),
                center = centerB,
                radius = baseR * 0.92f
            ),
            center = centerB,
            radius = baseR * 0.92f
        )

        val centerC = Offset(
            x = w * (0.34f + 0.11f * cos(phase + 2.7f)),
            y = h * (0.86f + 0.06f * sin(phase + 2.1f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(orbC, Color.Transparent),
                center = centerC,
                radius = baseR * 0.95f
            ),
            center = centerC,
            radius = baseR * 0.95f
        )
    }
}

/**
 * 液态玻璃表面修饰器：半透明折射层 + 顶部高光光泽带 + 对角线高光渐变描边。
 */
fun Modifier.liquidGlass(
    shape: Shape,
    strong: Boolean = false,
    borderWidth: Dp = 1.dp,
    elevation: Dp = 0.dp
): Modifier = composed {
    val fill = if (strong) CalTokens.GlassSurfaceStrong else CalTokens.GlassSurface
    val sheen = CalTokens.GlassTopSheen
    val borderStart = CalTokens.GlassBorderStart
    val borderEnd = CalTokens.GlassBorderEnd
    val shadowColor = if (CalTokens.isDark) Color(0x66000000) else Color(0x1F0F172A)

    val borderBrush = remember(borderStart, borderEnd) {
        Brush.linearGradient(
            colors = listOf(borderStart, borderEnd, borderStart.copy(alpha = borderStart.alpha * 0.55f))
        )
    }
    val sheenBrush = remember(sheen) {
        Brush.verticalGradient(
            0f to sheen,
            0.32f to Color.Transparent
        )
    }

    this
        .then(
            if (elevation > 0.dp) {
                Modifier.shadow(
                    elevation = elevation,
                    shape = shape,
                    ambientColor = shadowColor,
                    spotColor = shadowColor,
                    clip = false
                )
            } else {
                Modifier
            }
        )
        .clip(shape)
        .background(fill)
        .drawBehind {
            drawRect(brush = sheenBrush)
        }
        .border(borderWidth, borderBrush, shape)
}

/**
 * 物理弹簧按压缩放反馈，为胶囊、卡片与开关带来轻盈弹性手感。
 */
fun Modifier.liquidPressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.965f
): Modifier = composed {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "liquidPressScale"
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * 统一的液态玻璃输入框配色，显式绑定前景色以保证深浅模式对比度。
 */
@Composable
fun calOutlinedTextFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedTextColor = CalTokens.Ink,
    unfocusedTextColor = CalTokens.Ink,
    cursorColor = CalTokens.Ink,
    focusedLabelColor = CalTokens.Ink2,
    unfocusedLabelColor = CalTokens.Ink3,
    focusedPlaceholderColor = CalTokens.Ink4,
    unfocusedPlaceholderColor = CalTokens.Ink4,
    focusedBorderColor = CalTokens.Brand,
    unfocusedBorderColor = CalTokens.BorderStrong,
    focusedContainerColor = CalTokens.GlassSurface,
    unfocusedContainerColor = CalTokens.GlassSurface
)

/**
 * 6–8.dp 状态圆点：pulse = true 时叠加柔和呼吸扩散光晕（用于运行中 Hero 指示）。
 */
@Composable
fun CalLiveDot(
    color: Color = CalTokens.Live,
    size: Dp = 6.dp,
    pulse: Boolean = false,
    modifier: Modifier = Modifier
) {
    Box(contentAlignment = Alignment.Center, modifier = modifier.size(size)) {
        if (pulse) {
            val transition = rememberInfiniteTransition(label = "livePulse")
            val progress by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "pulseProgress"
            )
            Box(
                modifier = Modifier
                    .size(size)
                    .scale(1f + 1.55f * progress)
                    .graphicsLayer { alpha = (1f - progress) * 0.55f }
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(color)
        )
    }
}

/**
 * 主胶囊按钮（浅色为墨黑实心，深色为冷白实心，叠加微弱高光与按压弹性）。
 */
@Composable
fun CalPillPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = CalTokens.PrimaryHeight,
    leading: (@Composable () -> Unit)? = null
) {
    val bg = if (enabled) CalTokens.Brand else CalTokens.CellStrong
    val fg = if (enabled) CalTokens.OnBrand else CalTokens.Ink4
    val interactionSource = remember { MutableInteractionSource() }
    val sheenColor = if (CalTokens.isDark) Color(0x33FFFFFF) else Color(0x28FFFFFF)

    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(CalTokens.RadiusPill),
        color = bg,
        contentColor = fg,
        modifier = modifier
            .liquidPressScale(interactionSource, pressedScale = 0.96f)
            .height(height)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .drawBehind {
                    if (enabled) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to sheenColor,
                                0.5f to Color.Transparent
                            )
                        )
                    }
                }
                .padding(horizontal = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (leading != null) {
                    CompositionLocalProvider(LocalContentColor provides fg) { leading() }
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = text,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 次级液态玻璃按钮（半透明磨砂底 + 渐变高光描边 + 按压弹性）。
 */
@Composable
fun CalSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showLiveDot: Boolean = false,
    height: Dp = CalTokens.ControlHeight,
    radius: Dp = CalTokens.RadiusControl,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp),
    leading: (@Composable () -> Unit)? = null
) {
    val fg = if (enabled) CalTokens.Ink else CalTokens.Ink4
    val interactionSource = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(radius)

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .liquidPressScale(interactionSource, pressedScale = 0.96f)
            .height(height)
            .liquidGlass(shape = shape, strong = enabled, borderWidth = 1.dp)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(contentPadding)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (showLiveDot) {
                CalLiveDot(size = 6.dp)
                Spacer(Modifier.width(6.dp))
            } else if (leading != null) {
                CompositionLocalProvider(LocalContentColor provides fg) { leading() }
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = fg,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 破坏性操作按钮（半透明玻璃底 + 1.dp 语义红描边 + 按压弹性）。
 */
@Composable
fun CalDangerOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = CalTokens.ControlHeight
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(CalTokens.RadiusControl),
        color = CalTokens.GlassSurface,
        border = BorderStroke(1.dp, CalTokens.Danger.copy(alpha = 0.78f)),
        contentColor = CalTokens.Danger,
        modifier = modifier
            .liquidPressScale(interactionSource, pressedScale = 0.96f)
            .height(height)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
            Text(
                text = text,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                color = CalTokens.Danger,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 液态玻璃分组卡片容器（radius 18，半透明折射底 + 顶部光泽 + 对角线描边）。
 */
@Composable
fun CalTableFrame(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(CalTokens.RadiusCard)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(shape = shape, strong = false, borderWidth = 1.dp, elevation = 0.dp),
        content = content
    )
}

/**
 * 细线表格行：主标题 15/600 + 同行强调短标 + 可选副标题 + 行尾控件。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalTableRow(
    title: String,
    slug: String? = null,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    showBottomDivider: Boolean = false,
    minHeight: Dp = CalTokens.RowSingleHeight,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null
) {
    val clickableMod = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .then(clickableMod)
                .padding(horizontal = CalTokens.CardPadding, vertical = 12.dp)
                .height(Dp.Unspecified)
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = CalTokens.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!slug.isNullOrBlank()) {
                        Text(
                            text = slug,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CalTokens.Ink2,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (!subtitle.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                        color = CalTokens.Ink3
                    )
                }
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
        }
        if (showBottomDivider) {
            HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)
        }
    }
}

/**
 * 属性徽章：默认中性玻璃片；emphasized=true 时为高对比主胶囊（用于强调当前激活方式）。
 */
@Composable
fun CalBadge(
    text: String,
    modifier: Modifier = Modifier,
    emphasized: Boolean = false,
    showLiveDot: Boolean = false
) {
    val bg = if (emphasized) CalTokens.Brand else CalTokens.Cell
    val fg = if (emphasized) CalTokens.OnBrand else CalTokens.Ink2
    val height = if (emphasized) 28.dp else 23.dp
    val radius = if (emphasized) CalTokens.RadiusPill else CalTokens.RadiusCell
    val padH = if (emphasized) 12.dp else 8.dp
    val fontSize = if (emphasized) 12.5.sp else 11.5.sp

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .then(
                if (!emphasized) {
                    Modifier.border(0.75.dp, CalTokens.Hairline, RoundedCornerShape(radius))
                } else {
                    Modifier
                }
            )
            .padding(horizontal = padH)
    ) {
        if (showLiveDot) {
            CalLiveDot(size = 6.dp, pulse = emphasized)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * 液态玻璃分段控制器：带真实物理弹簧滑动的高光玻璃胶囊指示器。
 */
@Composable
fun CalSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeIndex = selectedIndex.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    val trackShape = RoundedCornerShape(CalTokens.RadiusControl)
    val thumbShape = RoundedCornerShape(CalTokens.RadiusControl - 2.dp)

    BoxWithConstraints(
        modifier = modifier
            .height(38.dp)
            .clip(trackShape)
            .background(CalTokens.Subtle)
            .border(1.dp, CalTokens.Hairline, trackShape)
            .padding(3.dp)
    ) {
        val count = options.size.coerceAtLeast(1)
        val segWidth = maxWidth / count
        val offsetX by animateDpAsState(
            targetValue = segWidth * safeIndex,
            animationSpec = spring(
                dampingRatio = 0.78f,
                stiffness = 420f
            ),
            label = "segThumbOffset"
        )

        // 滑动液态玻璃指示块
        Box(
            modifier = Modifier
                .offset(x = offsetX)
                .width(segWidth)
                .fillMaxHeight()
                .liquidGlass(shape = thumbShape, strong = true, borderWidth = 0.85.dp, elevation = if (CalTokens.isDark) 2.dp else 4.dp)
        )

        Row(modifier = Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, label ->
                val selected = idx == safeIndex
                val textColor by animateColorAsState(
                    targetValue = if (selected) CalTokens.Ink else CalTokens.Ink3,
                    animationSpec = tween(durationMillis = 160),
                    label = "segTextColor"
                )
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(thumbShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(idx) }
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = textColor,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * 42×25 物理弹簧开关：兼容浅色（墨黑轨 + 白滑块）与深色（冷白轨 + 深色滑块）。
 */
@Composable
fun CalSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val targetTrack = when {
        !enabled -> CalTokens.Cell
        checked -> CalTokens.Brand
        else -> CalTokens.CellStrong
    }
    val trackColor by animateColorAsState(
        targetValue = targetTrack,
        animationSpec = tween(durationMillis = 180),
        label = "calSwitchTrack"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 17.dp else 0.dp,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = 460f
        ),
        label = "calSwitchOffset"
    )
    val thumbColor = when {
        !enabled -> if (CalTokens.isDark) Color(0x88CBD5E1) else Color(0xB8FFFFFF)
        checked -> CalTokens.OnBrand
        else -> if (CalTokens.isDark) Color(0xFFE2E8F0) else Color(0xFFFFFFFF)
    }
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .liquidPressScale(interactionSource, pressedScale = 0.94f)
            .size(width = 42.dp, height = 25.dp)
            .clip(RoundedCornerShape(CalTokens.RadiusPill))
            .background(trackColor)
            .border(0.75.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusPill))
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null
            ) {
                onCheckedChange(!checked)
            }
            .padding(horizontal = 3.dp)
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(19.dp)
                .shadow(
                    elevation = 2.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x33000000),
                    spotColor = Color(0x33000000)
                )
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

/**
 * 3 列液态玻璃指标条。
 */
@Composable
fun CalMetricGrid(
    items: List<Triple<String, String, Boolean>>,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(CalTokens.RadiusCard)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlass(shape = shape, strong = false, borderWidth = 1.dp)
            .padding(vertical = 14.dp)
    ) {
        items.forEachIndexed { idx, (value, label, showDot) ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFeatureSettings = "tnum",
                            fontSize = 20.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (showDot) CalLiveDot(size = 6.dp)
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    fontSize = 12.sp,
                    color = CalTokens.Ink3,
                    maxLines = 1
                )
            }
            if (idx < items.lastIndex) {
                VerticalDivider(
                    thickness = 1.dp,
                    color = CalTokens.Hairline,
                    modifier = Modifier.height(38.dp).align(Alignment.CenterVertically)
                )
            }
        }
    }
}

/**
 * 区块标题（左对齐 + 右侧可选动作）。
 */
@Composable
fun CalSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth()
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) trailing()
    }
}
