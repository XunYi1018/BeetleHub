package moe.shizuku.manager.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shizukuhub.privileged.AppDetail
import dev.shizukuhub.privileged.AppOpMode
import dev.shizukuhub.privileged.ComponentKind
import moe.shizuku.manager.ui.theme.CalBadge
import moe.shizuku.manager.ui.theme.CalDangerOutlineButton
import moe.shizuku.manager.ui.theme.CalLiveDot
import moe.shizuku.manager.ui.theme.CalPillPrimaryButton
import moe.shizuku.manager.ui.theme.CalSecondaryButton
import moe.shizuku.manager.ui.theme.CalSegmentedControl
import moe.shizuku.manager.ui.theme.CalSwitch
import moe.shizuku.manager.ui.theme.CalTableFrame
import moe.shizuku.manager.ui.theme.CalTableRow
import moe.shizuku.manager.ui.theme.CalTokens
import moe.shizuku.manager.ui.theme.calOutlinedTextFieldColors
import moe.shizuku.manager.ui.theme.liquidGlass

private val CORE_SYSTEM_PACKAGES = setOf(
    "moe.shizuku.privileged.api",
    "android",
    "com.android.systemui",
    "com.android.settings",
    "com.android.phone",
    "com.android.providers.settings",
    "com.android.shell"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppManagerTab(
    state: HubUiState,
    vm: MainViewModel,
    isWide: Boolean,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) } // 0=用户, 1=全部, 2=系统, 3=已冻结
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedPackages by remember { mutableStateOf(setOf<String>()) }
    var confirmBatchUninstall by remember { mutableStateOf(false) }
    var confirmBatchFreeze by remember { mutableStateOf(false) }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            vm.installApkFromUri(state.target, uri)
        }
    }

    LaunchedEffect(state.activeBackendId) {
        vm.loadApps(includeSystem = true)
    }

    val filtered = remember(state.apps, query, filter) {
        state.apps
            .distinctBy { it.packageName }
            .filter { app ->
                val matchFilter = when (filter) {
                    0 -> !app.isSystem
                    2 -> app.isSystem
                    3 -> !app.isEnabled
                    else -> true
                }
                val matchQuery = query.isBlank() ||
                    app.packageName.contains(query, ignoreCase = true) ||
                    app.label.contains(query, ignoreCase = true)
                matchFilter && matchQuery
            }
    }

    val listPane: @Composable (Modifier) -> Unit = { mod ->
        Column(
            modifier = mod
                .fillMaxHeight()
                .padding(horizontal = if (isWide) 16.dp else CalTokens.Gutter)
                .padding(top = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索包名或应用名…", color = CalTokens.Ink4, fontSize = 13.5.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(CalTokens.RadiusControl),
                    colors = calOutlinedTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                CalPillPrimaryButton(
                    text = "安装",
                    height = 46.dp,
                    onClick = { apkPicker.launch(arrayOf("*/*")) }
                )
            }

            Spacer(Modifier.height(10.dp))
            CalSegmentedControl(
                options = listOf("用户", "全部", "系统", "冻结"),
                selectedIndex = filter,
                onSelect = { filter = it },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "共 ${filtered.size} 个应用",
                    fontSize = 12.5.sp,
                    color = CalTokens.Ink3,
                    modifier = Modifier.weight(1f)
                )
                CalSecondaryButton(
                    text = if (multiSelectMode) "完成" else "批量",
                    height = 30.dp,
                    onClick = {
                        multiSelectMode = !multiSelectMode
                        if (!multiSelectMode) selectedPackages = emptySet()
                    }
                )
                CalSecondaryButton(text = "刷新", height = 30.dp, onClick = { vm.loadApps(includeSystem = true) })
            }

            if (multiSelectMode && selectedPackages.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(CalTokens.RadiusCell))
                        .background(CalTokens.Cell)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("已选 ${selectedPackages.size}", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = CalTokens.Ink, modifier = Modifier.weight(1f))
                    CalSecondaryButton(
                        text = "冻结",
                        height = 28.dp,
                        onClick = {
                            if (selectedPackages.any { it in CORE_SYSTEM_PACKAGES }) {
                                confirmBatchFreeze = true
                            } else {
                                vm.batchSetEnabled(state.target, selectedPackages, false)
                                selectedPackages = emptySet()
                                multiSelectMode = false
                            }
                        }
                    )
                    CalSecondaryButton(text = "解冻", height = 28.dp, onClick = { vm.batchSetEnabled(state.target, selectedPackages, true); selectedPackages = emptySet(); multiSelectMode = false })
                    CalDangerOutlineButton(text = "卸载", height = 28.dp, onClick = { confirmBatchUninstall = true })
                }
            }

            Spacer(Modifier.height(10.dp))

            if (state.appsLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CalTokens.Brand, strokeWidth = 2.dp)
                }
            } else if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = bottomPadding + 20.dp)
                        .liquidGlass(RoundedCornerShape(CalTokens.RadiusCard), strong = false, borderWidth = 1.dp)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val hasError = state.apps.isEmpty() && state.appsError != null
                        val emptyTitle = when {
                            hasError -> "加载应用列表失败"
                            query.isNotBlank() -> "未找到匹配的应用"
                            filter == 3 -> "当前没有已冻结的应用"
                            filter == 0 -> "当前没有第三方用户应用"
                            else -> "未获取到应用列表"
                        }
                        val emptyDesc = when {
                            hasError -> state.appsError.orEmpty()
                            query.isNotBlank() -> "请尝试更换关键词或切换上方分类"
                            filter == 3 -> "冻结应用后会显示在这里"
                            filter == 0 -> "可切换到「全部」或「系统」查看预装应用"
                            else -> "请确认连接可用后点击下方按钮重试"
                        }
                        Text(emptyTitle, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = CalTokens.Ink)
                        Text(emptyDesc, fontSize = 13.sp, color = if (hasError) CalTokens.Danger else CalTokens.Ink3)
                        if (hasError || state.apps.isEmpty()) {
                            CalSecondaryButton(
                                text = if (hasError) "重新加载" else "刷新",
                                height = 34.dp,
                                onClick = { vm.loadApps(includeSystem = true) }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = bottomPadding + 20.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .liquidGlass(RoundedCornerShape(CalTokens.RadiusCard), strong = false, borderWidth = 1.dp)
                ) {
                    itemsIndexed(filtered, key = { _, it -> it.packageName }) { idx, app ->
                        val checked = app.packageName in selectedPackages
                        val isSelectedDetail = isWide && state.selectedAppDetail?.summary?.packageName == app.packageName
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelectedDetail) CalTokens.Cell else Color.Transparent)
                                    .clickable {
                                        if (multiSelectMode) {
                                            selectedPackages = if (checked) selectedPackages - app.packageName else selectedPackages + app.packageName
                                        } else {
                                            vm.openAppDetail(app.packageName)
                                        }
                                    }
                                    .padding(horizontal = if (multiSelectMode) 8.dp else 16.dp, vertical = 12.dp)
                            ) {
                                if (multiSelectMode) {
                                    Checkbox(
                                        checked = checked,
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = CalTokens.Brand,
                                            uncheckedColor = CalTokens.BorderStrong
                                        ),
                                        onCheckedChange = {
                                            selectedPackages = if (it) selectedPackages + app.packageName else selectedPackages - app.packageName
                                        }
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = app.label,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (app.isEnabled) CalTokens.Ink else CalTokens.Ink4,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!app.isEnabled) CalBadge("已冻结")
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = app.packageName,
                                        fontSize = 12.sp,
                                        color = CalTokens.Ink3,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (filter == 1) {
                                    CalBadge(if (app.isSystem) "系统" else "用户")
                                }
                            }
                            if (idx < filtered.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)
                            }
                        }
                    }
                }
            }
        }
    }

    if (isWide) {
        Row(modifier = modifier.fillMaxSize()) {
            listPane(Modifier.weight(0.45f))
            VerticalDivider(thickness = 1.dp, color = CalTokens.Hairline)
            Box(modifier = Modifier.weight(0.55f).fillMaxHeight().padding(20.dp)) {
                val detail = state.selectedAppDetail
                when {
                    state.appDetailLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = CalTokens.Brand, strokeWidth = 2.dp)
                    }
                    detail == null -> Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("选择左侧应用", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = CalTokens.Ink)
                        Spacer(Modifier.height(6.dp))
                        Text("可快速冻结、卸载、导出安装包或管理组件与权限", fontSize = 13.5.sp, color = CalTokens.Ink3)
                    }
                    else -> AppDetailContent(detail = detail, vm = vm, target = state.target, modifier = Modifier.fillMaxSize())
                }
            }
        }
    } else {
        listPane(modifier.fillMaxSize())
        val detail = state.selectedAppDetail
        if (detail != null || state.appDetailLoading) {
            ModalBottomSheet(
                containerColor = CalTokens.GlassSurfaceStrong,
                shape = RoundedCornerShape(topStart = CalTokens.RadiusSheet, topEnd = CalTokens.RadiusSheet),
                onDismissRequest = { vm.dismissAppDetail() }
            ) {
                if (state.appDetailLoading || detail == null) {
                    Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = CalTokens.Brand, strokeWidth = 2.dp)
                    }
                } else {
                    AppDetailContent(
                        detail = detail,
                        target = state.target,
                        vm = vm,
                        modifier = Modifier.fillMaxWidth().height(540.dp).padding(horizontal = CalTokens.Gutter)
                    )
                }
            }
        }
    }
    if (confirmBatchUninstall) {
        val coreHit = selectedPackages.filter { it in CORE_SYSTEM_PACKAGES }
        val systemHit = state.apps.filter { it.packageName in selectedPackages && it.isSystem }.map { it.packageName }
        val preview = selectedPackages.take(5).joinToString("\n") +
            if (selectedPackages.size > 5) "\n… 等共 ${selectedPackages.size} 个应用" else ""
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { confirmBatchUninstall = false },
            title = { Text("确认批量卸载 (${selectedPackages.size})", fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (coreHit.isNotEmpty()) {
                        Text(
                            "高危警告：所选包含自身或核心系统组件（${coreHit.joinToString("、")}），卸载可能导致系统崩溃或无法启动。",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = CalTokens.Danger
                        )
                    } else if (systemHit.isNotEmpty()) {
                        Text(
                            "注意：所选包含 ${systemHit.size} 个系统应用，卸载可能影响系统功能。",
                            fontSize = 13.sp,
                            color = CalTokens.Danger
                        )
                    }
                    Text("目标：${state.activeBackendName}\n将直接卸载且不保留数据：\n$preview", fontSize = 12.5.sp, color = CalTokens.Ink2)
                }
            },
            confirmButton = {
                CalDangerOutlineButton(
                    text = "确认卸载",
                    height = 38.dp,
                    onClick = {
                        vm.batchUninstall(state.target, selectedPackages)
                        selectedPackages = emptySet()
                        multiSelectMode = false
                        confirmBatchUninstall = false
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchUninstall = false }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }

    if (confirmBatchFreeze) {
        val coreHit = selectedPackages.filter { it in CORE_SYSTEM_PACKAGES }
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { confirmBatchFreeze = false },
            title = { Text("高危：冻结核心组件", fontWeight = FontWeight.Bold, color = CalTokens.Danger) },
            text = {
                Text(
                    "所选包含自身或核心系统包：${coreHit.joinToString("、")}。\n冻结后可能导致虫枢失联、桌面黑屏或系统异常，是否继续？",
                    fontSize = 13.sp,
                    color = CalTokens.Ink2
                )
            },
            confirmButton = {
                CalDangerOutlineButton(
                    text = "仍要冻结",
                    height = 38.dp,
                    onClick = {
                        vm.batchSetEnabled(state.target, selectedPackages, false)
                        selectedPackages = emptySet()
                        multiSelectMode = false
                        confirmBatchFreeze = false
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { confirmBatchFreeze = false }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }
}

@Composable
private fun AppDetailContent(
    detail: AppDetail,
    vm: MainViewModel,
    target: dev.shizukuhub.backend.DeviceBackend,
    modifier: Modifier = Modifier
) {
    var tab by remember { mutableIntStateOf(0) }
    var pendingAction by remember(detail.summary.packageName, target) { mutableStateOf<String?>(null) } // "uninstall" | "clear" | "freeze_core"
    val app = detail.summary
    val isCorePkg = app.packageName in CORE_SYSTEM_PACKAGES
    val uniqueComponents = remember(detail.components) {
        detail.components.distinctBy { "${it.kind}:${it.name}" }
    }
    val uniqueAppOps = remember(detail.appOps) {
        detail.appOps.distinctBy { it.opName }
    }

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(app.label, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = CalTokens.Ink)
            if (app.isEnabled) CalLiveDot(size = 6.dp) else CalBadge("已冻结")
            if (isCorePkg) CalBadge("核心保护")
        }
        Text(
            text = "${app.packageName} · v${app.versionName.ifBlank { "?" }} (${app.versionCode})",
            fontSize = 12.5.sp,
            color = CalTokens.Ink3
        )
        Spacer(Modifier.height(14.dp))

        CalSegmentedControl(
            options = listOf("常用操作", "组件 (${uniqueComponents.size})", "权限 (${uniqueAppOps.size})"),
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))

        when (tab) {
            0 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp)
                ) {
                    CalTableFrame {
                        CalTableRow(
                            title = if (app.isEnabled) "冻结应用" else "解冻应用",
                            subtitle = if (app.isEnabled) {
                                if (isCorePkg) "警告：核心系统/自身组件，冻结可能导致异常" else "停用应用但保留数据"
                            } else {
                                "恢复应用正常使用"
                            },
                            showBottomDivider = true,
                            trailing = {
                                CalSecondaryButton(
                                    text = if (app.isEnabled) "冻结" else "解冻",
                                    height = 32.dp,
                                    onClick = {
                                        if (app.isEnabled && isCorePkg) pendingAction = "freeze_core"
                                        else vm.setAppEnabled(target, app.packageName, !app.isEnabled)
                                    }
                                )
                            }
                        )
                        CalTableRow(
                            title = "强行停止",
                            subtitle = "立即结束后台进程",
                            showBottomDivider = true,
                            trailing = {
                                CalSecondaryButton(text = "强停", height = 32.dp, onClick = { vm.forceStopApp(target, app.packageName) })
                            }
                        )
                        CalTableRow(
                            title = "清除数据",
                            subtitle = "清空应用缓存与本地数据（不可恢复）",
                            showBottomDivider = true,
                            trailing = {
                                CalSecondaryButton(text = "清除", height = 32.dp, onClick = { pendingAction = "clear" })
                            }
                        )
                        CalTableRow(
                            title = "提取安装包",
                            subtitle = "导出主 APK 到下载目录（分包应用仅含主包）",
                            showBottomDivider = true,
                            trailing = {
                                CalSecondaryButton(text = "提取 APK", height = 32.dp, onClick = { vm.extractApk(target, app) })
                            }
                        )
                        CalTableRow(
                            title = "卸载应用",
                            subtitle = if (isCorePkg) "高危：自身或核心系统组件" else "从设备移除此应用",
                            trailing = {
                                CalDangerOutlineButton(text = "卸载", height = 32.dp, onClick = { pendingAction = "uninstall" })
                            }
                        )
                    }
                }
            }
            1 -> {
                if (uniqueComponents.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlass(RoundedCornerShape(CalTokens.RadiusCard), strong = false, borderWidth = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("此应用未声明组件", fontSize = 13.5.sp, color = CalTokens.Ink3)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlass(RoundedCornerShape(CalTokens.RadiusCard), strong = false, borderWidth = 1.dp)
                    ) {
                        itemsIndexed(uniqueComponents, key = { _, it -> "${it.kind}:${it.name}" }) { idx, comp ->
                            val kindLabel = when (comp.kind) {
                                ComponentKind.ACTIVITY -> "ACT"
                                ComponentKind.SERVICE -> "SVC"
                                ComponentKind.RECEIVER -> "RCV"
                                ComponentKind.PROVIDER -> "PRV"
                            }
                            CalTableRow(
                                title = comp.shortName,
                                slug = "[$kindLabel]",
                                subtitle = comp.name,
                                showBottomDivider = idx < uniqueComponents.lastIndex,
                                trailing = {
                                    CalSwitch(
                                        checked = comp.enabled,
                                        onCheckedChange = { vm.toggleComponent(target, app.packageName, comp.name, it) }
                                    )
                                }
                            )
                        }
                    }
                }
            }
            2 -> {
                if (uniqueAppOps.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlass(RoundedCornerShape(CalTokens.RadiusCard), strong = false, borderWidth = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("暂无可管理的 AppOps 权限记录", fontSize = 13.5.sp, color = CalTokens.Ink3)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .liquidGlass(RoundedCornerShape(CalTokens.RadiusCard), strong = false, borderWidth = 1.dp)
                    ) {
                        itemsIndexed(uniqueAppOps, key = { _, it -> it.opName }) { idx, op ->
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(op.opName, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = CalTokens.Ink)
                                Spacer(Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(AppOpMode.ALLOW, AppOpMode.IGNORE, AppOpMode.DENY, AppOpMode.DEFAULT).forEach { mode ->
                                        val selected = op.mode == mode
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .height(28.dp)
                                                .clip(RoundedCornerShape(CalTokens.RadiusCell))
                                                .background(if (selected) CalTokens.Brand else CalTokens.Cell)
                                                .clickable { vm.setAppOpMode(target, app.packageName, app.uid, op.opName, mode) }
                                                .padding(horizontal = 10.dp)
                                        ) {
                                            Text(
                                                text = mode.label,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (selected) CalTokens.OnBrand else CalTokens.Ink2
                                            )
                                        }
                                    }
                                }
                            }
                            if (idx < uniqueAppOps.lastIndex) {
                                HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)
                            }
                        }
                    }
                }
            }
        }
    }

    if (pendingAction != null) {
        val action = pendingAction
        val (titleText, bodyText, confirmText) = when (action) {
            "clear" -> Triple(
                "确认清除数据",
                buildString {
                    if (isCorePkg) append("高危警告：${app.packageName} 为自身或核心系统组件。\n")
                    append("将永久清空 ${app.label} (${app.packageName}) 的全部本地数据与登录状态，是否继续？")
                },
                "确认清除"
            )
            "freeze_core" -> Triple(
                "高危：冻结核心组件",
                "${app.label} (${app.packageName}) 是虫枢自身或核心系统组件，冻结后可能导致失联或系统异常，确认继续？",
                "仍要冻结"
            )
            else -> Triple(
                "确认卸载应用",
                buildString {
                    if (isCorePkg) append("高危警告：这是自身或核心系统组件，卸载可能造成系统无法启动！\n")
                    else if (app.isSystem) append("注意：这是系统应用，卸载可能影响系统功能。\n")
                    append("将卸载 ${app.label} (${app.packageName}) 且不保留数据，是否继续？")
                },
                "确认卸载"
            )
        }
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { pendingAction = null },
            title = { Text(titleText, fontWeight = FontWeight.Bold, color = if (isCorePkg) CalTokens.Danger else CalTokens.Ink) },
            text = { Text("目标：${target.name}\n$bodyText", fontSize = 13.sp, color = CalTokens.Ink2) },
            confirmButton = {
                CalDangerOutlineButton(
                    text = confirmText,
                    height = 38.dp,
                    onClick = {
                        when (action) {
                            "clear" -> vm.clearAppData(target, app.packageName)
                            "freeze_core" -> vm.setAppEnabled(target, app.packageName, false)
                            else -> vm.uninstallApp(target, app.packageName)
                        }
                        pendingAction = null
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { pendingAction = null }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }
}
