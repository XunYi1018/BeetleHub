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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.shizuku.manager.adb.AdbPairingService
import moe.shizuku.manager.ui.AppManagerTab
import moe.shizuku.manager.ui.DevicesTab
import moe.shizuku.manager.ui.MainViewModel
import moe.shizuku.manager.ui.ShizukuHomeTab
import moe.shizuku.manager.ui.TerminalTab
import moe.shizuku.manager.ui.theme.CalLiveDot
import moe.shizuku.manager.ui.theme.CalSecondaryButton
import moe.shizuku.manager.ui.theme.CalTokens
import moe.shizuku.manager.ui.theme.ShizukuHubTheme

class MainActivity : ComponentActivity() {

    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(AndroidColor.WHITE, AndroidColor.WHITE),
            navigationBarStyle = SystemBarStyle.light(AndroidColor.WHITE, AndroidColor.WHITE)
        )
        super.onCreate(savedInstanceState)
        handleShortcutIntent(intent)
        setContent {
            ShizukuHubTheme {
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
            "moe.shizuku.manager.ACTION_ACTIVATE_5555" -> vm.activatePersistentTcpIp5555WithConsole()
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
    var tabIndex by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(CalTokens.Canvas)
    ) {
        val isWide = maxWidth >= 680.dp

        val mainContent: @Composable (Modifier) -> Unit = { mod ->
            when (tabIndex) {
                0 -> ShizukuHomeTab(state, vm, isWide = isWide, modifier = mod)
                1 -> AppManagerTab(state, vm, isWide = maxWidth >= 760.dp, modifier = mod)
                2 -> DevicesTab(state, vm, isWide = isWide, modifier = mod)
                3 -> TerminalTab(state, vm, isWide = maxWidth >= 760.dp, modifier = mod)
            }
        }

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize().background(CalTokens.Canvas)) {
                // 宽屏极简左侧栏：无彩色胶囊，仅以字重与墨黑线条区分选中态
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(80.dp)
                        .fillMaxHeight()
                        .background(CalTokens.Canvas)
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .windowInsetsPadding(WindowInsets.navigationBars)
                        .padding(vertical = 16.dp)
                ) {
                    // 虫枢单色几何标识
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(CalTokens.RadiusControl))
                            .background(CalTokens.Brand)
                    ) {
                        Text(
                            text = "虫",
                            color = CalTokens.OnBrand,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                    }
                    Spacer(Modifier.height(28.dp))
                    titles.forEachIndexed { idx, label ->
                        val selected = tabIndex == idx
                        val tint = if (selected) CalTokens.Ink else CalTokens.Ink4
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { tabIndex = idx }
                                .padding(vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = icons[idx],
                                contentDescription = label,
                                tint = tint,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = tint
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    // 底部 6.dp 运行圆点
                    CalLiveDot(
                        color = if (state.shizukuRunning) CalTokens.Live else CalTokens.Ink4,
                        size = 6.dp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (state.shizukuRunning) "运行" else "待启",
                        fontSize = 10.5.sp,
                        color = CalTokens.Ink3
                    )
                }

                VerticalDivider(thickness = 1.dp, color = CalTokens.Hairline)

                Scaffold(
                    modifier = Modifier.weight(1f),
                    containerColor = CalTokens.Canvas,
                    snackbarHost = { CalSnackbarHost(snackbarHostState) },
                    topBar = {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(CalTokens.Canvas)
                                .windowInsetsPadding(WindowInsets.statusBars)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .padding(horizontal = CalTokens.Gutter)
                            ) {
                                Text(
                                    text = "虫枢",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = CalTokens.Ink
                                )
                                if (pageSubtitles[tabIndex].isNotEmpty()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = pageSubtitles[tabIndex],
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = CalTokens.Ink3
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                CalSecondaryButton(
                                    text = backendChipText,
                                    showLiveDot = state.shizukuRunning,
                                    height = 34.dp,
                                    onClick = { tabIndex = 2 }
                                )
                            }
                            HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)
                        }
                    }
                ) { padding ->
                    mainContent(
                        Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .consumeWindowInsets(padding)
                    )
                }
            }
        } else {
            // 手机竖屏：纯白顶部栏 + 1.dp hairline + 极简 4 项底部栏
            Scaffold(
                containerColor = CalTokens.Canvas,
                snackbarHost = { CalSnackbarHost(snackbarHostState) },
                topBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CalTokens.Canvas)
                            .windowInsetsPadding(WindowInsets.statusBars)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .padding(horizontal = CalTokens.Gutter)
                        ) {
                            Text(
                                text = "虫枢",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = CalTokens.Ink
                            )
                            if (pageSubtitles[tabIndex].isNotEmpty()) {
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = pageSubtitles[tabIndex],
                                    fontSize = 13.sp,
                                    color = CalTokens.Ink3
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            if (tabIndex >= 1 && state.activeBackendId != "local") {
                                CalSecondaryButton(
                                    text = backendChipText,
                                    showLiveDot = state.shizukuRunning,
                                    height = 30.dp,
                                    onClick = { tabIndex = 2 }
                                )
                            } else if (tabIndex == 0 && state.shizukuRunning) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CalLiveDot(size = 6.dp)
                                    Spacer(Modifier.width(6.dp))
                                    Text("运行中", fontSize = 12.sp, color = CalTokens.Ink3)
                                }
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)
                    }
                },
                bottomBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CalTokens.Canvas)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)
                        Row(modifier = Modifier.fillMaxWidth().height(58.dp)) {
                            titles.forEachIndexed { idx, label ->
                                val selected = tabIndex == idx
                                val tint = if (selected) CalTokens.Ink else CalTokens.Ink4
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable { tabIndex = idx }
                                ) {
                                    Icon(
                                        imageVector = icons[idx],
                                        contentDescription = label,
                                        tint = tint,
                                        modifier = Modifier.size(22.dp)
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
            ) { padding ->
                mainContent(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                )
            }
        }
    }

    if (state.busyMessage != null) {
        AlertDialog(
            containerColor = CalTokens.Canvas,
            shape = RoundedCornerShape(CalTokens.RadiusCard),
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

/**
 * 显式指定高对比度墨黑底 + 纯白字，避免 CalTypography.bodyMedium 固定深灰覆盖 Snackbar 文字颜色。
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
