package moe.shizuku.manager.ui

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppManagerTab(
    state: HubUiState,
    vm: MainViewModel,
    isWide: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) } // 0=用户, 1=全部, 2=系统, 3=已冻结
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedPackages by remember { mutableStateOf(setOf<String>()) }

    val apkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            var name = "package.apk"
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && c.moveToFirst()) name = c.getString(idx)
            }
            vm.installApkFromUri(context, uri, name)
        }
    }

    LaunchedEffect(state.activeBackendId) {
        vm.loadApps(includeSystem = true)
    }

    val filtered = remember(state.apps, query, filter) {
        state.apps.filter { app ->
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
                .background(CalTokens.Canvas)
                .padding(horizontal = if (isWide) 16.dp else CalTokens.Gutter, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索包名或应用名…", color = CalTokens.Ink4, fontSize = 13.5.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(CalTokens.RadiusCell),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = CalTokens.Brand,
                        unfocusedBorderColor = CalTokens.BorderStrong,
                        focusedContainerColor = CalTokens.Canvas,
                        unfocusedContainerColor = CalTokens.Canvas
                    ),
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
                    CalSecondaryButton(text = "冻结", height = 28.dp, onClick = { vm.batchSetEnabled(selectedPackages, false); selectedPackages = emptySet(); multiSelectMode = false })
                    CalSecondaryButton(text = "解冻", height = 28.dp, onClick = { vm.batchSetEnabled(selectedPackages, true); selectedPackages = emptySet(); multiSelectMode = false })
                    CalDangerOutlineButton(text = "卸载", height = 28.dp, onClick = { vm.batchUninstall(selectedPackages); selectedPackages = emptySet(); multiSelectMode = false })
                }
            }

            Spacer(Modifier.height(10.dp))

            if (state.appsLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = CalTokens.Brand, strokeWidth = 2.dp)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(CalTokens.RadiusCard))
                        .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCard))
                ) {
                    itemsIndexed(filtered, key = { _, it -> it.packageName }) { idx, app ->
                        val checked = app.packageName in selectedPackages
                        val isSelectedDetail = isWide && state.selectedAppDetail?.summary?.packageName == app.packageName
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelectedDetail) CalTokens.Cell else CalTokens.Canvas)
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
        Row(modifier = modifier.fillMaxSize().background(CalTokens.Canvas)) {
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
                    else -> AppDetailContent(detail = detail, vm = vm, modifier = Modifier.fillMaxSize())
                }
            }
        }
    } else {
        listPane(modifier.fillMaxSize())
        val detail = state.selectedAppDetail
        if (detail != null || state.appDetailLoading) {
            ModalBottomSheet(
                containerColor = CalTokens.Canvas,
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
                        vm = vm,
                        modifier = Modifier.fillMaxWidth().height(540.dp).padding(horizontal = CalTokens.Gutter)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppDetailContent(
    detail: AppDetail,
    vm: MainViewModel,
    modifier: Modifier = Modifier
) {
    var tab by remember { mutableIntStateOf(0) }
    val app = detail.summary

    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(app.label, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = CalTokens.Ink)
            if (app.isEnabled) CalLiveDot(size = 6.dp) else CalBadge("已冻结")
        }
        Text(
            text = "${app.packageName} · v${app.versionName.ifBlank { "?" }} (${app.versionCode})",
            fontSize = 12.5.sp,
            color = CalTokens.Ink3
        )
        Spacer(Modifier.height(14.dp))

        CalSegmentedControl(
            options = listOf("常用操作", "组件 (${detail.components.size})", "权限 (${detail.appOps.size})"),
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(14.dp))

        when (tab) {
            0 -> {
                CalTableFrame {
                    CalTableRow(
                        title = if (app.isEnabled) "冻结应用" else "解冻应用",
                        subtitle = if (app.isEnabled) "停用应用但保留数据" else "恢复应用正常使用",
                        showBottomDivider = true,
                        trailing = {
                            CalSecondaryButton(
                                text = if (app.isEnabled) "冻结" else "解冻",
                                height = 32.dp,
                                onClick = { vm.setAppEnabled(app.packageName, !app.isEnabled) }
                            )
                        }
                    )
                    CalTableRow(
                        title = "强行停止",
                        subtitle = "立即结束后台进程",
                        showBottomDivider = true,
                        trailing = {
                            CalSecondaryButton(text = "强停", height = 32.dp, onClick = { vm.forceStopApp(app.packageName) })
                        }
                    )
                    CalTableRow(
                        title = "清除数据",
                        subtitle = "清空应用缓存与本地数据",
                        showBottomDivider = true,
                        trailing = {
                            CalSecondaryButton(text = "清除", height = 32.dp, onClick = { vm.clearAppData(app.packageName) })
                        }
                    )
                    CalTableRow(
                        title = "提取安装包",
                        subtitle = "导出安装包到下载目录",
                        showBottomDivider = true,
                        trailing = {
                            CalSecondaryButton(text = "提取 APK", height = 32.dp, onClick = { vm.extractApk(app) })
                        }
                    )
                    CalTableRow(
                        title = "卸载应用",
                        subtitle = "从设备移除此应用",
                        trailing = {
                            CalDangerOutlineButton(text = "卸载", height = 32.dp, onClick = { vm.uninstallApp(app.packageName) })
                        }
                    )
                }
            }
            1 -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(CalTokens.RadiusCard))
                        .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCard))
                ) {
                    itemsIndexed(detail.components, key = { _, it -> "${it.kind}:${it.name}" }) { idx, comp ->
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
                            showBottomDivider = idx < detail.components.lastIndex,
                            trailing = {
                                CalSwitch(
                                    checked = comp.enabled,
                                    onCheckedChange = { vm.toggleComponent(app.packageName, comp.name, it) }
                                )
                            }
                        )
                    }
                }
            }
            2 -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(CalTokens.RadiusCard))
                        .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCard))
                ) {
                    itemsIndexed(detail.appOps, key = { _, it -> it.opName }) { idx, op ->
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
                                            .clickable { vm.setAppOpMode(app.packageName, app.uid, op.opName, mode) }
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
                        if (idx < detail.appOps.lastIndex) {
                            HorizontalDivider(thickness = 1.dp, color = CalTokens.Hairline)
                        }
                    }
                }
            }
        }
    }
}
