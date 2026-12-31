package moe.shizuku.manager

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import moe.shizuku.manager.adb.AdbPairingService
import moe.shizuku.manager.ui.AppManagerTab
import moe.shizuku.manager.ui.DevicesTab
import moe.shizuku.manager.ui.MainViewModel
import moe.shizuku.manager.ui.ShizukuHomeTab
import moe.shizuku.manager.ui.TerminalTab
import moe.shizuku.manager.ui.theme.CalLiquidBackdrop
import moe.shizuku.manager.ui.theme.CalLiveDot
import moe.shizuku.manager.ui.theme.CalSecondaryButton
import moe.shizuku.manager.ui.theme.CalPillPrimaryButton
import moe.shizuku.manager.ui.theme.CalTokens
import moe.shizuku.manager.ui.theme.ShizukuHubTheme
import moe.shizuku.manager.ui.theme.liquidGlass
import moe.shizuku.manager.ui.theme.liquidPressScale
import moe.shizuku.manager.ui.theme.resolveIsDark

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleShortcutIntent(intent)
        }
        setContent {
            val state by vm.state.collectAsState()
            val isDark = resolveIsDark(state.themeMode)
            val view = LocalView.current
            SideEffect {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
            ShizukuHubTheme(themeMode = state.themeMode) {
                BeetleHubApp(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        when (intent?.action) {
            "moe.shizuku.manager.ACTION_WIRELESS_PAIR" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    runCatching { startForegroundService(AdbPairingService.startIntent(this)) }
                    vm.openOemWirelessDebug(this)
                }
            }
            "moe.shizuku.manager.ACTION_OPEN_WIRELESS_DEBUG" -> vm.openOemWirelessDebug(this)
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshEnvironment()
    }
}

@Composable
private fun BeetleHubApp(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LaunchedEffect(state.statusBanner) {
        val msg = state.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.clearBanner()
        }
    }

    val titles = listOf("首页", "应用", "设备", "终端")
    val pageSubtitles = listOf("", "应用管理", "设备连接", "命令终端")
    val icons = listOf(
        Icons.Outlined.Shield,
        Icons.Outlined.Apps,
        Icons.Outlined.Devices,
        Icons.Outlined.Terminal
    )
    val backendChipText = if (state.activeBackendId == "local") "本机" else state.activeBackendName.take(10)
    val targetConnected = if (state.activeBackendId == "local") state.shizukuRunning else state.target.isConnected

    Box(modifier = Modifier.fillMaxSize()) {
        // 全屏动态液态光影背景画布
        CalLiquidBackdrop()

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 680.dp

            val mainContent: @Composable (Modifier, Dp) -> Unit = { mod, bottomPad ->
                AnimatedContent(
                    targetState = tabIndex,
                    transitionSpec = {
                        val forward = targetState >= initialState
                        (fadeIn(tween(220)) + slideInHorizontally(
                            animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                            initialOffsetX = { if (forward) it / 16 else -it / 16 }
                        )) togetherWith (fadeOut(tween(150)) + slideOutHorizontally(
                            animationSpec = tween(150),
                            targetOffsetX = { if (forward) -it / 24 else it / 24 }
                        ))
                    },
                    modifier = mod.clipToBounds(),
                    label = "tabTransition"
                ) { currentTab ->
                    if ((currentTab == 1 || currentTab == 3) && state.activeBackendId == "local" && !state.shizukuRunning) {
                        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                Text("选择连接方式", color = CalTokens.Ink, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                                Text("本机工具需要 Shizuku 或 ADB，也可直接连接其他设备。", color = CalTokens.Ink2)
                                CalPillPrimaryButton("启动或连接本机", { tabIndex = 0 })
                                CalSecondaryButton("连接其他设备", { tabIndex = 2 })
                            }
                        }
                    } else when (currentTab) {
                        0 -> ShizukuHomeTab(state, vm, isWide = isWide, bottomPadding = bottomPad, modifier = Modifier.fillMaxSize())
                        1 -> androidx.compose.runtime.key(state.target) { AppManagerTab(state, vm, isWide = maxWidth >= 760.dp, bottomPadding = bottomPad, modifier = Modifier.fillMaxSize()) }
                        2 -> DevicesTab(state, vm, isWide = isWide, bottomPadding = bottomPad, modifier = Modifier.fillMaxSize())
                        3 -> androidx.compose.runtime.key(state.target) { TerminalTab(state, vm, isWide = maxWidth >= 760.dp, bottomPadding = bottomPad, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    // 宽屏悬浮液态玻璃侧边导航栏
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start))
                            .width(74.dp)
                            .fillMaxHeight()
                            .liquidGlass(
                                shape = RoundedCornerShape(24.dp),
                                strong = true,
                                borderWidth = 1.dp,
                                elevation = if (CalTokens.isDark) 12.dp else 14.dp
                            )
                            .padding(vertical = 16.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(CalTokens.Brand)
                        ) {
                            Text(
                                text = "虫",
                                color = CalTokens.OnBrand,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                        titles.forEachIndexed { idx, label ->
                            val selected = tabIndex == idx
                            val interactionSource = remember { MutableInteractionSource() }
                            val tint by animateColorAsState(
                                targetValue = if (selected) CalTokens.Ink else CalTokens.Ink4,
                                animationSpec = tween(160),
                                label = "railTint"
                            )
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .fillMaxWidth()
                                    .liquidPressScale(interactionSource, 0.92f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .then(
                                        if (selected) {
                                            Modifier
                                                .background(CalTokens.Cell)
                                                .border(0.75.dp, CalTokens.Hairline, RoundedCornerShape(14.dp))
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .clickable(
                                        interactionSource = interactionSource,
                                        indication = null
                                    ) { tabIndex = idx }
                                    .padding(vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = icons[idx],
                                    contentDescription = label,
                                    tint = tint,
                                    modifier = Modifier.size(21.dp)
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = tint
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        CalLiveDot(
                            color = if (state.shizukuRunning) CalTokens.Live else CalTokens.Ink4,
                            size = 7.dp,
                            pulse = state.shizukuRunning
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (state.shizukuRunning) "运行" else "待启",
                            fontSize = 10.5.sp,
                            color = CalTokens.Ink3
                        )
                    }

                    Scaffold(
                        modifier = Modifier.weight(1f),
                        containerColor = Color.Transparent,
                        snackbarHost = { CalSnackbarHost(snackbarHostState) },
                        topBar = {
                            GlassTopBar(
                                subtitle = pageSubtitles[tabIndex],
                                themeMode = state.themeMode,
                                onCycleTheme = { vm.cycleThemeMode() },
                                trailing = {
                                    CalSecondaryButton(
                                        text = backendChipText,
                                        showLiveDot = targetConnected,
                                        height = 34.dp,
                                        onClick = { tabIndex = 2 }
                                    )
                                }
                            )
                        }
                    ) { padding ->
                        mainContent(
                            Modifier
                                .fillMaxSize()
                                .padding(top = padding.calculateTopPadding())
                                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.End)),
                            padding.calculateBottomPadding()
                        )
                    }
                }
            } else {
                // 手机竖屏：悬浮液态玻璃顶栏 + 内容贯穿底层折射 + 28.dp 悬浮胶囊玻璃 Dock
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = {
                        Box(modifier = Modifier.padding(bottom = 4.dp)) {
                            CalSnackbarHost(snackbarHostState)
                        }
                    },
                    topBar = {
                        GlassTopBar(
                            subtitle = pageSubtitles[tabIndex],
                            themeMode = state.themeMode,
                            onCycleTheme = { vm.cycleThemeMode() },
                            trailing = {
                                if (tabIndex >= 1 && state.activeBackendId != "local") {
                                    CalSecondaryButton(
                                        text = backendChipText,
                                        showLiveDot = targetConnected,
                                        height = 32.dp,
                                        onClick = { tabIndex = 2 }
                                    )
                                } else if (tabIndex == 0 && state.shizukuRunning) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .height(30.dp)
                                            .liquidGlass(RoundedCornerShape(CalTokens.RadiusPill), strong = true, borderWidth = 0.75.dp)
                                            .padding(horizontal = 10.dp)
                                    ) {
                                        CalLiveDot(size = 6.dp, pulse = true)
                                        Spacer(Modifier.width(6.dp))
                                        Text("运行中", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = CalTokens.Ink2)
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (!imeVisible) {
                            FloatingGlassDock(
                                titles = titles,
                                icons = icons,
                                selectedIndex = tabIndex,
                                onSelect = { tabIndex = it }
                            )
                        }
                    }
                ) { padding ->
                    mainContent(
                        Modifier
                            .fillMaxSize()
                            .padding(top = padding.calculateTopPadding())
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
                        padding.calculateBottomPadding()
                    )
                }
            }
        }
    }

    if (state.busyMessage != null) {
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = {},
            confirmButton = {},
            title = { Text("处理中", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        color = CalTokens.Brand,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(state.busyMessage.orEmpty(), fontSize = 14.sp, color = CalTokens.Ink2)
                }
            }
        )
    }
}

@Composable
private fun GlassTopBar(
    subtitle: String,
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
    trailing: @Composable () -> Unit
) {
    val themeIcon = when (themeMode) {
        ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
        ThemeMode.LIGHT -> Icons.Outlined.LightMode
        ThemeMode.DARK -> Icons.Outlined.DarkMode
    }
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(10f)
            .background(
                Brush.verticalGradient(
                    0f to CalTokens.Canvas.copy(alpha = 0.90f),
                    0.75f to CalTokens.Canvas.copy(alpha = 0.62f),
                    1f to Color.Transparent
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .liquidGlass(
                    shape = RoundedCornerShape(22.dp),
                    strong = true,
                    borderWidth = 1.dp,
                    elevation = if (CalTokens.isDark) 8.dp else 10.dp
                )
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = "虫枢",
                fontSize = 17.5.sp,
                fontWeight = FontWeight.Bold,
                color = CalTokens.Ink
            )
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = CalTokens.Ink3
                )
            }
            Spacer(Modifier.weight(1f))
            trailing()
            Spacer(Modifier.width(8.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .liquidPressScale(interactionSource, 0.9f)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(CalTokens.Cell)
                    .border(0.75.dp, CalTokens.Hairline, CircleShape)
                    .clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onCycleTheme
                    )
            ) {
                Icon(
                    imageVector = themeIcon,
                    contentDescription = "切换外观：${themeMode.label}",
                    tint = CalTokens.Ink,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * 28.dp 悬浮胶囊液态玻璃底部 Dock，带物理弹簧滑动选中高光胶囊。
 */
@Composable
private fun FloatingGlassDock(
    titles: List<String>,
    icons: List<ImageVector>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    val dockShape = RoundedCornerShape(28.dp)
    val pillShape = RoundedCornerShape(22.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(10f)
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.35f to CalTokens.Canvas.copy(alpha = 0.72f),
                    1f to CalTokens.Canvas.copy(alpha = 0.95f)
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .liquidGlass(
                    shape = dockShape,
                    strong = true,
                    borderWidth = 1.dp,
                    elevation = if (CalTokens.isDark) 16.dp else 18.dp
                )
                .padding(5.dp)
        ) {
            val itemWidth = maxWidth / titles.size
            val indicatorOffset by animateDpAsState(
                targetValue = itemWidth * selectedIndex,
                animationSpec = spring(
                    dampingRatio = 0.76f,
                    stiffness = 400f
                ),
                label = "dockIndicator"
            )

            // 滑动选中玻璃胶囊
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(itemWidth)
                    .fillMaxHeight()
                    .clip(pillShape)
                    .background(
                        if (CalTokens.isDark) Color(0x28FFFFFF) else Color(0x160F172A)
                    )
                    .border(
                        0.85.dp,
                        if (CalTokens.isDark) Color(0x38FFFFFF) else Color(0xFFFFFFFF),
                        pillShape
                    )
            )

            Row(modifier = Modifier.fillMaxSize()) {
                titles.forEachIndexed { idx, label ->
                    val selected = idx == selectedIndex
                    val tint by animateColorAsState(
                        targetValue = if (selected) CalTokens.Ink else CalTokens.Ink3,
                        animationSpec = tween(160),
                        label = "dockTint"
                    )
                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .liquidPressScale(interactionSource, 0.92f)
                            .clip(pillShape)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = null
                            ) { onSelect(idx) }
                    ) {
                        Icon(
                            imageVector = icons[idx],
                            contentDescription = label,
                            tint = tint,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}

/**
 * 高对比度 Snackbar（浅色墨黑底白字 / 深色冷白底墨黑字）。
 */
@Composable
private fun CalSnackbarHost(hostState: SnackbarHostState) {
    SnackbarHost(hostState = hostState) { data ->
        Snackbar(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            shape = RoundedCornerShape(CalTokens.RadiusControl),
            containerColor = CalTokens.Brand,
            contentColor = CalTokens.OnBrand
        ) {
            Text(
                text = data.visuals.message,
                color = CalTokens.OnBrand,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
