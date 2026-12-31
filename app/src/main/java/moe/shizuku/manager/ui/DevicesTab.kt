package moe.shizuku.manager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.shizuku.manager.ui.theme.CalBadge
import moe.shizuku.manager.ui.theme.CalDangerOutlineButton
import moe.shizuku.manager.ui.theme.CalLiveDot
import moe.shizuku.manager.ui.theme.CalPillPrimaryButton
import moe.shizuku.manager.ui.theme.CalSecondaryButton
import moe.shizuku.manager.ui.theme.CalSectionHeader
import moe.shizuku.manager.ui.theme.CalTableFrame
import moe.shizuku.manager.ui.theme.CalTableRow
import moe.shizuku.manager.ui.theme.CalTokens
import moe.shizuku.manager.ui.theme.calOutlinedTextFieldColors

@Composable
fun DevicesTab(
    state: HubUiState,
    vm: MainViewModel,
    isWide: Boolean,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }
    var showPairDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        vm.startLanDiscovery()
        onDispose { vm.stopLanDiscovery() }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = CalTokens.Gutter),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(CalTokens.SectionGap)
    ) {

        item {
            if (isWide) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("设备连接", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = CalTokens.Ink)
                        Text("默认控制本机，也可无线连接同一 Wi-Fi 下的其他安卓设备", fontSize = 13.sp, color = CalTokens.Ink3)
                    }
                    Spacer(Modifier.width(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CalSecondaryButton(text = "无线配对", onClick = { showPairDialog = true })
                        CalPillPrimaryButton(text = "输入 IP", height = 38.dp, onClick = { showAddDialog = true })
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("设备连接", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = CalTokens.Ink)
                        Text("默认控制本机，也可无线连接同一 Wi-Fi 下的其他安卓设备", fontSize = 13.sp, color = CalTokens.Ink3)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CalSecondaryButton(text = "无线配对", onClick = { showPairDialog = true })
                        CalPillPrimaryButton(text = "输入 IP", height = 38.dp, onClick = { showAddDialog = true })
                    }
                }
            }
        }

        // 本机 + 已保存设备统一放入 1.dp hairline 细线表
        item {
            val hasLocalAdb = state.activeBackendId == "local-adb"
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalSectionHeader(title = "已添加设备 (${(if (hasLocalAdb) 2 else 1) + state.savedDevices.size})")
                CalTableFrame {
                    val localActive = state.activeBackendId == "local"
                    CalTableRow(
                        title = "本机 Shizuku",
                        subtitle = if (state.shizukuRunning) "服务已就绪" else "等待启动服务",
                        onClick = { vm.selectLocalDevice() },
                        showBottomDivider = hasLocalAdb || state.savedDevices.isNotEmpty(),
                        leading = {
                            CalLiveDot(color = if (state.shizukuRunning) CalTokens.Live else CalTokens.Ink4, size = 6.dp)
                        },
                        trailing = {
                            if (localActive) CalBadge("当前") else CalSecondaryButton(text = "切换", height = 32.dp, onClick = { vm.selectLocalDevice() })
                        }
                    )

                    if (hasLocalAdb) {
                        CalTableRow(
                            title = "本机 ADB",
                            subtitle = "断开后回到 Shizuku",
                            showBottomDivider = state.savedDevices.isNotEmpty(),
                            leading = {
                                CalLiveDot(color = CalTokens.Live, size = 6.dp)
                            },
                            trailing = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    CalBadge("当前")
                                    CalSecondaryButton("断开", height = 32.dp, onClick = vm::selectLocalDevice)
                                }
                            }
                        )
                    }
                    state.savedDevices.forEachIndexed { idx, dev ->
                        val isActive = state.activeBackendId == dev.id
                        CalTableRow(
                            title = dev.name,
                            subtitle = "${dev.host}:${dev.port}",
                            onClick = { vm.connectSavedDevice(dev) },
                            showBottomDivider = idx < state.savedDevices.lastIndex,
                            leading = {
                                CalLiveDot(color = if (isActive) CalTokens.Live else CalTokens.CellStrong, size = 6.dp)
                            },
                            trailing = {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    if (isActive) {
                                        CalBadge("当前")
                                    } else {
                                        CalSecondaryButton(text = "连接", height = 32.dp, onClick = { vm.connectSavedDevice(dev) })
                                    }
                                    CalDangerOutlineButton(text = "删除", height = 32.dp, onClick = { vm.deleteSavedDevice(dev) })
                                }
                            }
                        )
                    }
                }
            }
        }

        // 局域网发现列表
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CalSectionHeader(
                    title = "附近的设备 (${state.discoveredServices.size})",
                    trailing = {
                        CalSecondaryButton(text = "重新扫描", height = 32.dp, onClick = { vm.startLanDiscovery() })
                    }
                )
                CalTableFrame {
                    if (state.discoveredServices.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("打开另一台设备的「无线调试」后会自动出现在这里", fontSize = 13.5.sp, color = CalTokens.Ink3)
                        }
                    } else {
                        state.discoveredServices.forEachIndexed { idx, svc ->
                            CalTableRow(
                                title = svc.serviceName,
                                slug = if (svc.isLocalDevice) "本机" else null,
                                subtitle = "${svc.host}:${svc.port}",
                                showBottomDivider = idx < state.discoveredServices.lastIndex,
                                trailing = {
                                    CalSecondaryButton(
                                        text = "连接",
                                        height = 32.dp,
                                        onClick = { if (svc.isLocalDevice) vm.startWireless(port = svc.port, toolsOnly = true) else vm.saveAndConnectDevice(svc.serviceName.take(24), svc.host, svc.port) }
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showAddDialog) {
        var name by remember { mutableStateOf("") }
        var host by remember { mutableStateOf("") }
        var port by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { showAddDialog = false },
            title = { Text("输入 IP 连接设备", fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("备注名称（可选）") }, singleLine = true, shape = RoundedCornerShape(CalTokens.RadiusCell), colors = calOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = host, onValueChange = { host = it; errorText = null }, label = { Text("IP 地址或主机名") }, singleLine = true, shape = RoundedCornerShape(CalTokens.RadiusCell), colors = calOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it.filter(Char::isDigit).take(5); errorText = null },
                        label = { Text("连接端口（无线调试首页）") },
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
                    text = "连接并保存",
                    height = 40.dp,
                    onClick = {
                        val cleanHost = host.trim()
                        val p = port.toIntOrNull()
                        when {
                            cleanHost.isEmpty() -> errorText = "请输入设备 IP 地址"
                            p == null || p !in 1..65535 -> errorText = "端口必须为 1–65535 之间的数字"
                            else -> {
                                vm.saveAndConnectDevice(name, cleanHost, p)
                                showAddDialog = false
                            }
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }

    if (showPairDialog) {
        var name by remember { mutableStateOf("") }
        var host by remember { mutableStateOf("") }
        var pairPort by remember { mutableStateOf("") }
        var code by remember { mutableStateOf("") }
        var connectPort by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { showPairDialog = false },
            title = { Text("无线调试配对", fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("设备名称") }, singleLine = true, shape = RoundedCornerShape(CalTokens.RadiusCell), colors = calOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = host, onValueChange = { host = it; errorText = null }, label = { Text("IP 地址或主机名") }, singleLine = true, shape = RoundedCornerShape(CalTokens.RadiusCell), colors = calOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = pairPort,
                        onValueChange = { pairPort = it.filter(Char::isDigit).take(5); errorText = null },
                        label = { Text("配对端口（1–65535）") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(CalTokens.RadiusCell),
                        colors = calOutlinedTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it.filter(Char::isDigit).take(6); errorText = null },
                        label = { Text("6 位配对码") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(CalTokens.RadiusCell),
                        colors = calOutlinedTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = connectPort,
                        onValueChange = { connectPort = it.filter(Char::isDigit).take(5); errorText = null },
                        label = { Text("连接端口（可选，1–65535）") },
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
                    text = "开始配对",
                    height = 40.dp,
                    onClick = {
                        val cleanHost = host.trim()
                        val pp = pairPort.toIntOrNull()
                        val cp = if (connectPort.isBlank()) null else connectPort.toIntOrNull()
                        when {
                            cleanHost.isEmpty() -> errorText = "请输入目标设备 IP 地址"
                            pp == null || pp !in 1..65535 -> errorText = "配对端口必须为 1–65535 之间的数字"
                            code.length != 6 || !code.all(Char::isDigit) -> errorText = "请输入完整的 6 位数字配对码"
                            connectPort.isNotBlank() && (cp == null || cp !in 1..65535) -> errorText = "连接端口必须为 1–65535 之间的数字"
                            else -> {
                                vm.pairAndSaveDevice(name.trim(), cleanHost, pp, code, cp)
                                showPairDialog = false
                            }
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showPairDialog = false }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }
}
