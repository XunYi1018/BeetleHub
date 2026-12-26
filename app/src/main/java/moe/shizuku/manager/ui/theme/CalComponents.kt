package moe.shizuku.manager.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 6.dp 绿色圆点：全屏唯一允许的彩色状态指示器。
 */
@Composable
fun CalLiveDot(
    color: Color = CalTokens.Live,
    size: Dp = 6.dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(color)
    )
}

/**
 * 墨黑实心胶囊主按钮（每屏最多一颗）。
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
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(CalTokens.RadiusPill),
        color = bg,
        contentColor = fg,
        modifier = modifier.height(height)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 20.dp)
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

/**
 * 次级描边按钮（白底 + 1.dp border-strong + 墨黑文字，零阴影）。
 */
@Composable
fun CalSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showLiveDot: Boolean = false,
    height: Dp = CalTokens.ControlHeight,
    radius: Dp = CalTokens.RadiusCell,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp),
    leading: (@Composable () -> Unit)? = null
) {
    val fg = if (enabled) CalTokens.Ink else CalTokens.Ink4
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(radius),
        color = CalTokens.Canvas,
        border = BorderStroke(1.dp, if (enabled) CalTokens.BorderStrong else CalTokens.Hairline),
        contentColor = fg,
        modifier = modifier.height(height)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(contentPadding)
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
 * 破坏性操作按钮（仅红字 + 1.dp 红框，绝不使用红色实心底）。
 */
@Composable
fun CalDangerOutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = CalTokens.ControlHeight
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(CalTokens.RadiusCell),
        color = CalTokens.Canvas,
        border = BorderStroke(1.dp, CalTokens.Danger),
        contentColor = CalTokens.Danger,
        modifier = modifier.height(height)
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
 * 1.dp 细线描边外框（radius 12，纯白底，零阴影）。
 */
@Composable
fun CalTableFrame(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CalTokens.RadiusCard))
            .background(CalTokens.Canvas)
            .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCard)),
        content = content
    )
}

/**
 * 细线表格行：主标题 15/600 + 同行灰色 /slug + 可选副标题/徽章 + 行尾控件。
 */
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
                .height(androidx.compose.ui.unit.Dp.Unspecified)
        ) {
            if (leading != null) {
                leading()
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = CalTokens.Ink3,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
 * 属性徽章：默认中性灰底；emphasized=true 时为墨黑实心高对比主胶囊（用于强调当前激活方式）。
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
    val height = if (emphasized) 26.dp else 22.dp
    val radius = if (emphasized) CalTokens.RadiusPill else CalTokens.RadiusCell
    val padH = if (emphasized) 10.dp else 8.dp
    val fontSize = if (emphasized) 12.5.sp else 11.5.sp

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(radius))
            .background(bg)
            .padding(horizontal = padH)
    ) {
        if (showLiveDot) {
            CalLiveDot(size = 6.dp)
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
 * 分段开关（subtle 轨道 + 1.dp hairline + 选中纯白小片）。
 */
@Composable
fun CalSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(CalTokens.RadiusControl))
            .background(CalTokens.Subtle)
            .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusControl))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        options.forEachIndexed { idx, label ->
            val selected = idx == selectedIndex
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(CalTokens.RadiusCell))
                    .background(if (selected) CalTokens.Canvas else Color.Transparent)
                    .then(
                        if (selected) {
                            Modifier.border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCell))
                        } else {
                            Modifier
                        }
                    )
                    .clickable { onSelect(idx) }
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (selected) CalTokens.Ink else CalTokens.Ink3,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * 40×24 几何开关：开启为墨黑 #111111，关闭为 #E5E7EB（严禁使用绿色）。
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
        animationSpec = tween(durationMillis = 150),
        label = "calSwitchTrack"
    )
    val thumbColor = if (enabled) CalTokens.Canvas else CalTokens.Canvas.copy(alpha = 0.72f)
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .size(width = 40.dp, height = 24.dp)
            .clip(RoundedCornerShape(CalTokens.RadiusPill))
            .background(trackColor)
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
                .offset(x = if (checked) 16.dp else 0.dp)
                .size(18.dp)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

/**
 * 3 列几何指标条（借鉴参考图第 4 屏个人页 3 列统计框）。
 */
@Composable
fun CalMetricGrid(
    items: List<Triple<String, String, Boolean>>, // (value, label, liveDot)
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(CalTokens.RadiusCard))
            .background(CalTokens.Canvas)
            .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCard))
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
 * 区块标题（左对齐 + 右侧可选动作），纯留白分隔不用色带。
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
