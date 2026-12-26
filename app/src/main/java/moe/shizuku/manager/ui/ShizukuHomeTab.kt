package moe.shizuku.manager.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import moe.shizuku.manager.ThemeMode
import moe.shizuku.manager.adb.AdbPairingService
import moe.shizuku.manager.oem.OemDebugNavigator
import moe.shizuku.manager.oem.OemFamily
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
    val context = LocalContext.current
    val snap = state.debugSnapshot
    val guide = snap.oemGuide

    var showDirectPairDialog by remember { mutableStateOf(false) }
    var showAuthSubpage by rememberSaveable { mutableStateOf(false) }
    var selectedBrandIdx by remember(guide.family) {
        mutableIntStateOf(
            when (guide.family) {
                OemFamily.XIAOMI -> 0
                OemFamily.VIVO_ORIGINOS -> 1
                OemFamily.OPPO_COLOROS -> 2
                else -> 3
            }
        )
    }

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

    fun openAppDetailsSettings() {
        runCatching {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null)
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        vm.refreshNotificationPermission()
        if (granted) startPairingServiceAndOpenWireless()
    }

    val onlyGrantNotifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        vm.refreshNotificationPermission()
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

    val grantedCount = state.authorizedApps.count { it.granted }
    val totalAuthApps = state.authorizedApps.size
    val isRootActive = state.shizukuRunning && state.shizukuUid == 0
    val isAdbActive = state.shizukuRunning && state.shizukuUid == 2000

    val activeGuide = when (selectedBrandIdx) {
        0 -> OemDebugNavigator.getGuide(OemFamily.XIAOMI)
        1 -> OemDebugNavigator.getGuide(OemFamily.VIVO_ORIGINOS)
        2 -> OemDebugNavigator.getGuide(OemFamily.OPPO_COLOROS)
        else -> when (guide.family) {
            OemFamily.HUAWEI_HONOR, OemFamily.SAMSUNG -> guide
            else -> OemDebugNavigator.getGuide(OemFamily.HUAWEI_HONOR)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = CalTokens.Gutter),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(CalTokens.SectionGap)
    ) {

        // 1. Hero 状态头：墨黑实心高对比主胶囊强调当前激活方式
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        CalLiveDot(
                            color = if (state.shizukuRunning) CalTokens.Live else CalTokens.Ink4,
                            size = 8.dp,
                            pulse = state.shizukuRunning
                        )
                        Text(
                            text = if (state.shizukuRunning) "服务已就绪" else "服务未启动",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = CalTokens.Ink
                        )
                    }

                    when {
                        !state.shizukuRunning && state.tcpIp5555Alive -> {
                            CalPillPrimaryButton(
                                text = "一键启动",
                                onClick = { vm.reviveViaWirelessAdb() }
                            )
                        }
                        !state.shizukuRunning && state.rootGranted -> {
                            CalPillPrimaryButton(
                                text = "一键启动",
                                onClick = { vm.startViaRootWithConsole() }
                            )
                        }
                        !state.shizukuRunning -> {
                            CalPillPrimaryButton(
                                text = "开始激活",
                                onClick = {
                                    if (!snap.devOptionsEnabled) vm.openOemDevUnlock(context)
                                    else triggerWirelessPairing()
                                }
                            )
                        }
                        !isRootActive && !state.tcpIp5555Alive -> {
                            CalPillPrimaryButton(
                                text = "开启断网保活",
                                onClick = { vm.activatePersistentTcpIp5555WithConsole() }
                            )
                        }
                        else -> {
                            CalSecondaryButton(
                                text = "刷新",
                                height = 36.dp,
                                onClick = {
                                    vm.refreshEnvironment()
                                    vm.probeRoot()
                                },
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
                }

                // 高对比度激活方式强调徽章行
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (state.shizukuRunning) {
                        val activeMethodBadge = when {
                            isRootActive -> "当前方式：Root 激活 (UID 0)"
                            isAdbActive && state.tcpIp5555Alive -> "当前方式：无线 ADB + 断网 5555"
                            isAdbActive -> "当前方式：无线 ADB (UID 2000)"
                            else -> "当前方式：UID ${state.shizukuUid}"
                        }
                        CalBadge(
                            text = activeMethodBadge,
                            emphasized = true,
                            showLiveDot = true
                        )
                        CalBadge(if (state.tcpIp5555Alive) "断网可用" else "断网保活未开")
                        if (state.shizukuApiVersion > 0) {
                            CalBadge("API v${state.shizukuApiVersion}")
                        }
                    } else {
                        CalBadge("未运行")
                        CalBadge(
                            when {
                                state.tcpIp5555Alive -> "离线 5555 就绪"
                                state.rootGranted -> "Root 可一键启"
                                else -> "无线调试待激活"
                            }
                        )
                    }
                }

                val heroSubtitle = when {
                    isRootActive -> "当前通过 Root 权限激活运行，无需无线调试且持续有效"
                    state.shizukuRunning && state.tcpIp5555Alive -> "当前通过无线 ADB 激活运行，已开启断网 5555，重启前断网可用"
                    state.shizukuRunning -> "当前通过无线 ADB 激活运行，建议开启断网保活防止掉线"
                    !state.shizukuRunning && state.tcpIp5555Alive -> "本机离线 5555 通道在线，点右侧即可一键复活"
                    !state.shizukuRunning && state.rootGranted -> "已检测到 Root 权限，点右侧即可一键启动"
                    else -> "免电脑，按下方权限准备与激活入口即可使用"
                }
                Text(
                    text = heroSubtitle,
                    fontSize = 13.5.sp,
                    lineHeight = 20.sp,
                    color = CalTokens.Ink3
                )
            }
        }

        // 2. 仿原版 Shizuku：应用授权独立二级入口卡
        item {
            CalTableFrame {
                CalTableRow(
                    title = "应用授权",
                    subtitle = if (totalAuthApps > 0) {
                        "已授权 $grantedCount / $totalAuthApps 个应用 · 点击管理"
                    } else {
                        "点击查看与管理支持 Shizuku 的应用"
                    },
                    onClick = { showAuthSubpage = true },
                    leading = {
                        CalLiveDot(
                            color = if (state.shizukuRunning && grantedCount > 0) CalTokens.Live else CalTokens.CellStrong,
                            size = 6.dp
                        )
                    },
                    trailing = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            CalBadge("$grantedCount/$totalAuthApps")
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                                contentDescription = "进入应用授权",
                                tint = CalTokens.Ink3,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                )
            }
        }

        // 3. 前置区块：使用前权限准备（通知栏输码 + 读取应用列表）
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalSectionHeader(title = "使用前权限准备")
                CalTableFrame {
                    CalTableRow(
                        title = "通知栏输码权限",
                        subtitle = if (state.notificationPermissionGranted) {
                            "已允许，无线配对时可直接在通知栏输入配对码"
                        } else {
                            "未允许，请先授权以免无线配对通知无法弹出"
                        },
                        showBottomDivider = true,
                        leading = {
                            CalLiveDot(
                                color = if (state.notificationPermissionGranted) CalTokens.Live else CalTokens.CellStrong,
                                size = 6.dp
                            )
                        },
                        trailing = {
                            if (state.notificationPermissionGranted) {
                                CalBadge("已允许")
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CalSecondaryButton(
                                        text = "一键授权",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                onlyGrantNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            }
                                        }
                                    )
                                    CalSecondaryButton(
                                        text = "设置",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = {
                                            context.startActivity(
                                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    )

                    CalTableRow(
                        title = "读取应用列表权限",
                        subtitle = if (state.installedAppsPermissionGranted) {
                            "已允许，可自动识别设备上的 Shizuku 兼容应用"
                        } else {
                            "自动识别支持 Shizuku 的应用，防止国产系统不弹窗导致列表为空"
                        },
                        leading = {
                            CalLiveDot(
                                color = if (state.installedAppsPermissionGranted) CalTokens.Live else CalTokens.CellStrong,
                                size = 6.dp
                            )
                        },
                        trailing = {
                            if (state.installedAppsPermissionGranted) {
                                CalBadge("已允许")
                            } else if (state.supportsRuntimeInstalledAppsPerm) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CalSecondaryButton(
                                        text = "一键授权",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = {
                                            installedAppsPermLauncher.launch(
                                                MainViewModel.PERMISSION_GET_INSTALLED_APPS
                                            )
                                        }
                                    )
                                    CalSecondaryButton(
                                        text = "设置",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = { openAppDetailsSettings() }
                                    )
                                }
                            } else {
                                CalSecondaryButton(
                                    text = "去设置",
                                    height = 32.dp,
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    onClick = { openAppDetailsSettings() }
                                )
                            }
                        }
                    )
                }
            }
        }

        // 4. 激活与保活（与顶部激活方式联动强调）
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalSectionHeader(
                    title = "激活与保活",
                    trailing = if (!state.shizukuRunning || (!isRootActive && !state.tcpIp5555Alive)) {
                        {
                            CalSecondaryButton(
                                text = "刷新",
                                height = 32.dp,
                                onClick = {
                                    vm.refreshEnvironment()
                                    vm.probeRoot()
                                },
                                leading = {
                                    Icon(
                                        Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            )
                        }
                    } else null
                )

                CalTableFrame {
                    CalTableRow(
                        title = "无线调试激活",
                        slug = if (isAdbActive) "· 当前激活" else null,
                        subtitle = when {
                            !snap.devOptionsEnabled -> "需先开开发者选项：${guide.devUnlockPath}"
                            state.discoveredPairingPort != null -> "已发现配对端口 ${state.discoveredPairingPort}，点右侧输入配对码"
                            else -> "免电脑免 Root，打开无线调试并配对即可启动"
                        },
                        showBottomDivider = true,
                        leading = {
                            CalLiveDot(
                                color = if (isAdbActive) CalTokens.Live else CalTokens.CellStrong,
                                size = 6.dp
                            )
                        },
                        trailing = {
                            if (!snap.devOptionsEnabled) {
                                CalSecondaryButton(
                                    text = "去开启",
                                    height = 32.dp,
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    onClick = { vm.openOemDevUnlock(context) }
                                )
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CalSecondaryButton(
                                        text = "输码",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = { showDirectPairDialog = true }
                                    )
                                    CalSecondaryButton(
                                        text = "去配对",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = { triggerWirelessPairing() }
                                    )
                                }
                            }
                        }
                    )

                    CalTableRow(
                        title = "断网防掉线",
                        slug = if (state.tcpIp5555Alive) "· 已开启" else null,
                        subtitle = if (state.tcpIp5555Alive) {
                            "当前监听 0.0.0.0:5555（局域网可达，受 RSA 公钥鉴权保护）；公共 Wi-Fi 环境下建议及时关闭"
                        } else {
                            "无线激活后可开启 tcpip:5555（实际监听 0.0.0.0:5555，局域网可达，公共 Wi-Fi 勿点未知授权弹窗）"
                        },
                        showBottomDivider = true,
                        leading = {
                            CalLiveDot(
                                color = if (state.tcpIp5555Alive) CalTokens.Live else CalTokens.CellStrong,
                                size = 6.dp
                            )
                        },
                        trailing = {
                            if (state.tcpIp5555Alive) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CalDangerOutlineButton(
                                        text = "关闭 5555",
                                        height = 32.dp,
                                        onClick = { vm.disableTcpIp5555() }
                                    )
                                    CalSecondaryButton(
                                        text = "验证",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = { vm.activatePersistentTcpIp5555WithConsole() }
                                    )
                                }
                            } else {
                                CalSecondaryButton(
                                    text = "一键开启",
                                    height = 32.dp,
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    onClick = { vm.activatePersistentTcpIp5555WithConsole() }
                                )
                            }
                        }
                    )

                    CalTableRow(
                        title = "Root 激活",
                        slug = if (isRootActive) "· 当前激活" else null,
                        subtitle = if (state.rootGranted) {
                            "已获取 Root 权限，无需无线调试一键启停"
                        } else {
                            state.rootDetail
                        },
                        leading = {
                            CalLiveDot(
                                color = if (isRootActive || state.rootGranted) CalTokens.Live else CalTokens.CellStrong,
                                size = 6.dp
                            )
                        },
                        trailing = {
                            if (state.shizukuRunning && state.rootGranted) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CalDangerOutlineButton(
                                        text = "停止",
                                        height = 32.dp,
                                        onClick = { vm.stopShizukuViaRoot() }
                                    )
                                    CalSecondaryButton(
                                        text = "重启",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = { vm.startViaRootWithConsole() }
                                    )
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CalSecondaryButton(
                                        text = "重检",
                                        height = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = { vm.probeRoot() }
                                    )
                                    CalSecondaryButton(
                                        text = "Root 启动",
                                        height = 32.dp,
                                        showLiveDot = state.rootGranted,
                                        contentPadding = PaddingValues(horizontal = 10.dp),
                                        onClick = { vm.startViaRootWithConsole() }
                                    )
                                }
                            }
                        }
                    )
                }
            }
        }

        // 5. 无线调试与多品牌机型适配（默认自动选中本机品牌，可切换查看小米/vivo/OPPO/其他）
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalSectionHeader(title = "无线调试与机型适配")
                CalTableFrame {
                    CalTableRow(
                        title = "无线调试快捷开关",
                        subtitle = if (state.hasWriteSecureSettings || state.rootGranted) {
                            "可直接在此开关无线调试，免进系统设置"
                        } else {
                            "点击将跳转系统无线调试页；授权后可本页直接开关"
                        },
                        showBottomDivider = true,
                        trailing = {
                            CalSwitch(
                                checked = snap.wirelessDebugEnabled,
                                onCheckedChange = { vm.toggleWirelessDebuggingDirect(it) }
                            )
                        }
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CalTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "机型操作指引",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = CalTokens.Ink,
                                modifier = Modifier.weight(1f)
                            )
                            CalBadge("本机：${guide.brandDisplay}")
                        }

                        CalSegmentedControl(
                            options = listOf("小米", "vivo", "OPPO", "其他"),
                            selectedIndex = selectedBrandIdx,
                            onSelect = { selectedBrandIdx = it },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "① 开启开发者选项：${activeGuide.devUnlockPath}",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = CalTokens.Ink2
                            )
                            Text(
                                text = "② 进入无线调试：${activeGuide.wirelessDebugPath}",
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                color = CalTokens.Ink2
                            )
                            if (activeGuide.oemTips.isNotEmpty()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "③ ${activeGuide.brandDisplay} 必看要点：",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = CalTokens.Ink
                                )
                                activeGuide.oemTips.forEach { tip ->
                                    Text(
                                        text = "· $tip",
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                        color = CalTokens.Ink3
                                    )
                                }
                            }
                        }

                        HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (!snap.devOptionsEnabled) {
                                CalSecondaryButton(
                                    text = "去开开发者选项",
                                    height = 34.dp,
                                    modifier = Modifier.weight(1f),
                                    onClick = { vm.openOemDevUnlock(context) }
                                )
                            } else {
                                CalSecondaryButton(
                                    text = "开发者磁贴",
                                    height = 34.dp,
                                    modifier = Modifier.weight(1f),
                                    onClick = { vm.openDevQuickSettingsTiles(context) }
                                )
                            }
                            CalSecondaryButton(
                                text = "直达无线调试",
                                height = 34.dp,
                                modifier = Modifier.weight(1f),
                                onClick = { vm.openOemWirelessDebug(context) }
                            )
                        }
                    }
                }
            }
        }

        // 6. 自动保活策略（已移除重复的通知栏权限行）
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalSectionHeader(title = "自动保活策略")
                CalTableFrame {
                    CalTableRow(
                        title = "配对后自动开启断网保活",
                        subtitle = "无线配对成功后自动保持断网可用，直到下次重启",
                        showBottomDivider = true,
                        trailing = {
                            CalSwitch(
                                checked = state.autoEnableTcpIp5555,
                                onCheckedChange = { vm.setAutoEnableTcpIp5555(it) }
                            )
                        }
                    )
                    CalTableRow(
                        title = "开机 / 联网自动恢复服务",
                        subtitle = "优先通过离线保活或 Root 静默启动",
                        showBottomDivider = true,
                        trailing = {
                            CalSwitch(
                                checked = state.autoReviveEnabled,
                                onCheckedChange = { vm.setAutoRevive(it) }
                            )
                        }
                    )
                    CalTableRow(
                        title = "启动后自动关闭无线调试",
                        subtitle = "不影响已开启的断网保活，减少系统提醒",
                        showBottomDivider = true,
                        trailing = {
                            CalSwitch(
                                checked = state.autoDisableWifiAdb,
                                onCheckedChange = { vm.setAutoDisableWifiAdb(it) }
                            )
                        }
                    )
                    CalTableRow(
                        title = "系统安全配置权限",
                        subtitle = if (state.hasWriteSecureSettings) "已就绪，支持自动启停无线调试开关" else "未授予，启动服务后可自动赋予",
                        trailing = {
                            if (state.hasWriteSecureSettings) {
                                CalBadge("已就绪")
                            } else {
                                CalSecondaryButton(
                                    text = "自动授权",
                                    height = 32.dp,
                                    onClick = { vm.grantWriteSecureSettingsNow() }
                                )
                            }
                        }
                    )
                }
            }
        }

        // 7. 外观模式切换（跟随系统 / 浅色 / 深色）
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalSectionHeader(title = "外观模式")
                CalTableFrame {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(CalTokens.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "液态玻璃界面与光影会随浅色 / 深色模式实时切换",
                            fontSize = 12.5.sp,
                            color = CalTokens.Ink3
                        )
                        val modeOptions = listOf(ThemeMode.SYSTEM, ThemeMode.LIGHT, ThemeMode.DARK)
                        CalSegmentedControl(
                            options = modeOptions.map { it.label },
                            selectedIndex = modeOptions.indexOf(state.themeMode).coerceAtLeast(0),
                            onSelect = { idx -> vm.setThemeMode(modeOptions[idx]) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // 8. 底部浅灰一行技术详情
        item {
            val techLine = buildString {
                append("运行详情：")
                if (state.shizukuRunning) {
                    append("UID ${state.shizukuUid} · API v${state.shizukuApiVersion}")
                    if (state.shizukuSeLinux.isNotBlank()) append(" · ${state.shizukuSeLinux}")
                } else {
                    append("未运行")
                }
                append(" · ")
                append(if (state.tcpIp5555Alive) "127.0.0.1:5555 已开启" else "5555 未开启")
                append(" · ${snap.model} Android ${snap.androidVersion}")
            }
            Text(
                text = techLine,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = CalTokens.Ink4,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
    }

    // 应用内无线配对弹窗（配对成功后自动启动 Shizuku + tcpip:5555）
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
                        "与系统「无线调试 → 使用配对码配对设备」分屏配合，配对成功后会自动启动服务并开启断网保活。",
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
                                vm.pairLocalInApp(port, codeText)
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

    // 执行日志控制台弹窗（Root / 断网保活共用）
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
