package moe.shizuku.manager.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.shizuku.manager.adb.AdbPairingService
import moe.shizuku.manager.starter.evaluateShizukuPersistence
import moe.shizuku.manager.ui.theme.CalBadge
import moe.shizuku.manager.ui.theme.CalDangerOutlineButton
import moe.shizuku.manager.ui.theme.CalLiveDot
import moe.shizuku.manager.ui.theme.CalPillPrimaryButton
import moe.shizuku.manager.ui.theme.CalSecondaryButton
import moe.shizuku.manager.ui.theme.CalSectionHeader
import moe.shizuku.manager.ui.theme.CalSegmentedControl
import moe.shizuku.manager.ui.theme.CalSwitch
import moe.shizuku.manager.ui.theme.CalTableFrame
import moe.shizuku.manager.ui.theme.CalTableRow
import moe.shizuku.manager.ui.theme.CalTokens
import moe.shizuku.manager.ui.theme.calOutlinedTextFieldColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShizukuHomeTab(
    state: HubUiState,
    vm: MainViewModel,
    isWide: Boolean,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val free = state.activation == null
    val context = LocalContext.current
    val snap = state.debugSnapshot
    val guide = snap.oemGuide

    var showDirectPairDialog by remember { mutableStateOf(false) }
    var showAuthSubpage by rememberSaveable { mutableStateOf(false) }
    var showConnection by remember { mutableStateOf(false) }
    var showStop by remember { mutableStateOf(false) }
    BackHandler(enabled = showAuthSubpage) {
        showAuthSubpage = false
    }

    AnimatedContent(
        targetState = showAuthSubpage,
        transitionSpec = {
            if (targetState) {
                (fadeIn(tween(220)) + slideInHorizontally { it / 10 }) togetherWith
                    (fadeOut(tween(150)) + slideOutHorizontally { -it / 16 })
            } else {
                (fadeIn(tween(200)) + slideInHorizontally { -it / 16 }) togetherWith
                    (fadeOut(tween(150)) + slideOutHorizontally { it / 10 })
            }
        },
        modifier = modifier,
        label = "homeAuthSubpage"
    ) { inAuth ->
        if (inAuth) {
            AuthorizedAppsSubpage(
                state = state,
                vm = vm,
                bottomPadding = bottomPadding,
                onBack = { showAuthSubpage = false },
                modifier = Modifier.fillMaxSize()
            )
            return@AnimatedContent
        }

        fun startPairingServiceAndOpenWireless() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    context.startForegroundService(AdbPairingService.startIntent(context))
                }.onFailure {
                    vm.showBanner("无法启动无线配对服务：${it.message ?: "请检查后台启动与通知权限"}")
                    return
                }
                vm.openOemWirelessDebug(context)
            }
        }

        val notifPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            vm.refreshNotificationPermission()
            if (granted) startPairingServiceAndOpenWireless() else showDirectPairDialog = true
        }

        val installedAppsPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) {
            vm.refreshEnvironment()
        }

        fun triggerWirelessPairing() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !state.notificationPermissionGranted) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                startPairingServiceAndOpenWireless()
            }
        }


        val running = state.shizukuRunning
        val wireless = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        val localAdb = state.activeBackendId == "local-adb"
        val paired = state.paired || localAdb
        val persistence = evaluateShizukuPersistence(
            shizukuRunning = running,
            shizukuUid = state.shizukuUid,
            usbDebugEnabled = snap.usbDebugEnabled,
            wirelessDebugEnabled = snap.wirelessDebugEnabled
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = CalTokens.Gutter),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                CalTableFrame {
                    Column(Modifier.padding(if (isWide) 24.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            CalLiveDot(if (running) CalTokens.Live else CalTokens.Ink4, 10.dp, pulse = running)
                            Text(if (running) "Shizuku 已运行" else "Shizuku 未启动",
                                fontWeight = FontWeight.Bold, color = CalTokens.Ink, fontSize = 22.sp,
                                modifier = Modifier.weight(1f))
                            if (running) CalBadge("API ${state.shizukuApiVersion}")
                        }
                        val showUsbWarn = state.activation == null && running && persistence.needsUsbDebugWarning
                        Text(state.activation ?: when {
                            running -> persistence.heroSummary
                            localAdb -> "本机 ADB 已连接，可直接使用应用管理和终端，或继续启动 Shizuku。"
                            !wireless -> "此系统需要通过 Root 或电脑启动 Shizuku。"
                            paired -> "开启无线调试后，点下方按钮启动。通常无需再次配对。"
                            else -> "首次使用请打开无线调试，选择「使用配对码配对设备」，在虫枢通知中输入六位配对码。"
                        }, fontSize = 14.sp, lineHeight = 21.sp,
                            fontWeight = if (showUsbWarn) FontWeight.Medium else FontWeight.Normal,
                            color = if (showUsbWarn) CalTokens.Warning else CalTokens.Ink2)
                        if (showUsbWarn && persistence.usbDebugActionNote != null) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(CalTokens.RadiusControl))
                                    .background(CalTokens.WarningSurface)
                                    .border(1.dp, CalTokens.WarningBorder, RoundedCornerShape(CalTokens.RadiusControl))
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = persistence.usbDebugActionNote,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    color = CalTokens.Ink2
                                )
                            }
                        }
                        if (!free) {
                            androidx.compose.material3.LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CalTokens.Brand)
                        } else if (running) {
                            if (persistence.needsUsbDebugWarning) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CalPillPrimaryButton("去开启 USB 调试", { vm.openOemUsbDebug(context) }, height = 40.dp)
                                    CalSecondaryButton("停止服务", { showStop = true }, height = 40.dp)
                                }
                            } else {
                                CalSecondaryButton("停止服务", { showStop = true }, height = 38.dp)
                            }
                        } else if (wireless) {
                            CalPillPrimaryButton(if (paired) "启动 Shizuku" else "无线配对并启动",
                                { if (paired) vm.startWireless() else triggerWirelessPairing() },
                                modifier = Modifier.fillMaxWidth(), height = 46.dp)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                CalSecondaryButton(if (paired) "重新配对" else "已配对，直接启动",
                                    { if (paired) triggerWirelessPairing() else vm.startWireless() })
                                CalSecondaryButton("手动配对", { showDirectPairDialog = true })
                            }
                        }
                    }
                }
            }
            item {
                CalTableFrame {
                    CalTableRow(title = "应用授权", subtitle = if (running) "已授权 ${state.authorizedApps.count { it.granted }} 个应用" else "查看支持 Shizuku 的应用",
                        onClick = { showAuthSubpage = true }, showBottomDivider = true,
                        trailing = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = CalTokens.Ink3) })
                    CalTableRow(title = "工具当前使用", subtitle = state.activeBackendName,
                        trailing = {
                            if (localAdb) CalSecondaryButton("断开 ADB", vm::selectLocalDevice)
                            else if (state.activeBackendId != "local") CalSecondaryButton("切回本机", vm::selectLocalDevice)
                            else CalBadge(if (running) "已就绪" else "待连接", showLiveDot = running)
                        })
                }
            }
            if (wireless) item {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    CalSectionHeader("本机无线调试")
                    CalTableFrame {
                        CalTableRow("无线调试设置", subtitle = if (snap.wirelessDebugEnabled) "已开启" else guide.wirelessDebugPath,
                            showBottomDivider = true, onClick = { vm.openOemWirelessDebug(context) },
                            trailing = { CalSecondaryButton("打开", { vm.openOemWirelessDebug(context) }) })
                        CalTableRow("USB 调试",
                            subtitle = if (snap.usbDebugEnabled) "已开启（关闭无线调试或断网可保持运行）" else "未开启（关闭无线调试或断网将停止服务）",
                            subtitleColor = if (snap.usbDebugEnabled) CalTokens.Ink3 else CalTokens.Warning,
                            showBottomDivider = true, onClick = { vm.openOemUsbDebug(context) },
                            trailing = {
                                CalSecondaryButton(if (snap.usbDebugEnabled) "查看" else "去开启", { vm.openOemUsbDebug(context) })
                            })
                        CalTableRow("连接本机 ADB", subtitle = "单独使用 ADB 工具，或手动指定连接端口",
                            onClick = { showConnection = true }, trailing = {
                                CalSecondaryButton("连接", { showConnection = true }, enabled = free)
                            })
                    }
                    if (!running && persistence.preStartUsbDebugHint != null) {
                        Text(
                            text = persistence.preStartUsbDebugHint,
                            color = CalTokens.Warning,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    if (!running && state.pairingStatus != null && free) {
                        Text(state.pairingStatus, color = CalTokens.Ink2, fontSize = 13.sp)
                    }
                }
            }
            item {
                CalTableFrame {
                    if (!running) CalTableRow("Root 启动", subtitle = "仅在点击时请求超级用户权限", showBottomDivider = true,
                        trailing = { CalSecondaryButton("启动", vm::startViaRootWithConsole, enabled = free) })
                    if (state.supportsRuntimeInstalledAppsPerm && !state.installedAppsPermissionGranted) {
                        CalTableRow("读取应用列表", subtitle = "用于发现可授权的应用", showBottomDivider = true,
                            trailing = { CalSecondaryButton("授权", { installedAppsPermLauncher.launch(MainViewModel.PERMISSION_GET_INSTALLED_APPS) }) })
                    }
                    CalTableRow("开发者选项", subtitle = guide.devUnlockPath,
                        onClick = { vm.openOemDevUnlock(context) },
                        trailing = { CalSecondaryButton("查看", { vm.openOemDevUnlock(context) }) })
                }
            }
        }
    }

    if (showStop) {
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { showStop = false },
            title = { Text("停止 Shizuku？", fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = { Text("依赖此服务的本机应用将暂时无法使用相关权限。", fontSize = 13.5.sp, color = CalTokens.Ink2) },
            confirmButton = {
                CalDangerOutlineButton(
                    text = "停止",
                    height = 38.dp,
                    onClick = { showStop = false; vm.stopShizuku() }
                )
            },
            dismissButton = {
                TextButton(onClick = { showStop = false }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }
    if (showConnection) {
        var port by remember { mutableStateOf("") }
        val valid = port.isEmpty() || (port.toIntOrNull() ?: 0) in 1..65535
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { showConnection = false },
            title = { Text("连接本机 ADB", fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "已配对的设备可自动发现。手动连接时，请填写无线调试首页 IP 地址后的端口，配对弹窗中的端口仅用于配对。",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = CalTokens.Ink2
                    )
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5) },
                        label = { Text("连接端口，留空自动发现") },
                        singleLine = true,
                        isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(CalTokens.RadiusCell),
                        colors = calOutlinedTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!valid) {
                        Text("端口必须为 1–65535 之间的数字", fontSize = 12.5.sp, color = CalTokens.Danger)
                    }
                    if (!state.shizukuRunning) {
                        CalPillPrimaryButton(
                            text = "连接并启动 Shizuku",
                            enabled = valid && free,
                            height = 42.dp,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                showConnection = false
                                vm.startWireless(port = port.toIntOrNull())
                            }
                        )
                    }
                }
            },
            confirmButton = {
                CalSecondaryButton(
                    text = "仅连接 ADB",
                    enabled = valid && free,
                    height = 38.dp,
                    onClick = {
                        showConnection = false
                        vm.startWireless(port = port.toIntOrNull(), toolsOnly = true)
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showConnection = false }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }
    if (showDirectPairDialog) {
        var portText by remember { mutableStateOf(state.discoveredPairingPort?.toString().orEmpty()) }
        var codeText by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(state.discoveredPairingPort) {
            if (portText.isBlank() && state.discoveredPairingPort != null) {
                portText = state.discoveredPairingPort.toString()
            }
        }
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { showDirectPairDialog = false },
            title = { Text("输入无线配对码", fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "与系统「无线调试 → 使用配对码配对设备」分屏配合，配对成功后会自动启动服务。",
                        fontSize = 13.sp,
                        color = CalTokens.Ink3
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5); errorText = null },
                        label = { Text("配对端口 (1-65535)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(CalTokens.RadiusCell),
                        colors = calOutlinedTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = codeText,
                        onValueChange = { codeText = it.filter(Char::isDigit).take(6); errorText = null },
                        label = { Text("6 位配对码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(CalTokens.RadiusCell),
                        colors = calOutlinedTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (errorText != null) {
                        Text(errorText.orEmpty(), fontSize = 12.5.sp, color = CalTokens.Danger)
                    }
                }
            },
            confirmButton = {
                CalPillPrimaryButton(
                    text = "配对并启动",
                    height = 40.dp,
                    onClick = {
                        val port = portText.toIntOrNull()
                        when {
                            port == null || port !in 1..65535 -> errorText = "请输入有效配对端口（1–65535）"
                            codeText.length != 6 || !codeText.all(Char::isDigit) -> errorText = "请输入完整的 6 位数字配对码"
                            else -> {
                                vm.startWireless(pairPort = port, code = codeText)
                                showDirectPairDialog = false
                            }
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showDirectPairDialog = false }) {
                    Text("取消", color = CalTokens.Ink2)
                }
            }
        )
    }

    // 执行日志控制台弹窗（Root）
    if (state.starterDialogVisible) {
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { if (!state.starterRunning) vm.dismissStarterConsole() },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.starterRunning) {
                        CircularProgressIndicator(
                            color = CalTokens.Brand,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(state.starterTitle, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = CalTokens.Ink)
                }
            },
            text = {
                Surface(
                    shape = RoundedCornerShape(CalTokens.RadiusControl),
                    color = CalTokens.TerminalBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 340.dp)
                        .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusControl))
                ) {
                    LazyColumn(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        items(state.starterLogs.size) { idx ->
                            val line = state.starterLogs[idx]
                            Text(
                                text = line,
                                color = when {
                                    line.startsWith("✓") -> Color(0xFFFFFFFF)
                                    line.startsWith("✗") -> Color(0xFFFCA5A5)
                                    line.startsWith(">") -> Color(0xFF9CA3AF)
                                    else -> Color(0xFFE5E7EB)
                                },
                                fontSize = 12.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            },
            confirmButton = {
                CalPillPrimaryButton(
                    text = if (state.starterRunning) "执行中…" else "完成",
                    enabled = !state.starterRunning,
                    height = 38.dp,
                    onClick = { vm.dismissStarterConsole() }
                )
            }
        )
    }
}

/**
 * 仿原版 Shizuku 的「应用授权」独立二级界面。
 */
@Composable
private fun AuthorizedAppsSubpage(
    state: HubUiState,
    vm: MainViewModel,
    bottomPadding: Dp = 0.dp,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var search by remember { mutableStateOf("") }
    var filterIndex by remember { mutableIntStateOf(0) } // 0=全部, 1=已授权, 2=未授权

    val grantedCount = state.authorizedApps.count { it.granted }
    val ungrantedCount = state.authorizedApps.size - grantedCount

    val filteredApps = state.authorizedApps.filter { app ->
        val matchFilter = when (filterIndex) {
            1 -> app.granted
            2 -> !app.granted
            else -> true
        }
        val matchSearch = search.isBlank() ||
            app.label.contains(search, ignoreCase = true) ||
            app.packageName.contains(search, ignoreCase = true)
        matchFilter && matchSearch
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = CalTokens.Gutter),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {

        // 顶部返回栏
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CalSecondaryButton(
                    text = "返回",
                    height = 34.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    onClick = onBack,
                    leading = {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "返回",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                Text(
                    text = "应用授权 (${state.authorizedApps.size})",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = CalTokens.Ink,
                    modifier = Modifier.weight(1f)
                )
                CalSecondaryButton(
                    text = "刷新",
                    height = 34.dp,
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    onClick = { vm.refreshEnvironment() },
                    leading = {
                        Icon(
                            Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                )
            }
        }

        // 全宽搜索框（不锁死高度，杜绝手机端占位字裁切）
        item {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("搜索应用名或包名…", fontSize = 14.sp, color = CalTokens.Ink4) },
                singleLine = true,
                shape = RoundedCornerShape(CalTokens.RadiusCell),
                colors = calOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 全部 / 已授权 / 未授权 分段筛选
        item {
            CalSegmentedControl(
                options = listOf(
                    "全部 (${state.authorizedApps.size})",
                    "已授权 ($grantedCount)",
                    "未授权 ($ungrantedCount)"
                ),
                selectedIndex = filterIndex,
                onSelect = { filterIndex = it },
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (!state.shizukuRunning) {
            item {
                Text(
                    text = "服务尚未启动，启动后即可开启或撤回应用授权",
                    fontSize = 13.sp,
                    color = CalTokens.Ink3,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }

        // 授权应用列表
        item {
            CalTableFrame {
                if (filteredApps.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val emptyText = if (state.authorizedApps.isEmpty()) {
                            "未检测到应用：如已安装支持 Shizuku 的应用，请允许「读取应用列表」权限后点击刷新"
                        } else {
                            "当前筛选条件下暂无应用"
                        }
                        Text(
                            text = emptyText,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = CalTokens.Ink3
                        )
                    }
                } else {
                    filteredApps.forEachIndexed { idx, app ->
                        CalTableRow(
                            title = app.label,
                            subtitle = if (!state.shizukuRunning) "启动服务后可开启授权" else app.packageName,
                            showBottomDivider = idx < filteredApps.lastIndex,
                            trailing = {
                                CalSwitch(
                                    checked = app.granted,
                                    enabled = state.shizukuRunning,
                                    onCheckedChange = { vm.toggleAppAuth(app, it) }
                                )
                            }
                        )
                    }
                }
            }
        }

    }
}
