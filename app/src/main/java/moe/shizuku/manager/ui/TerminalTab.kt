package moe.shizuku.manager.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.shizuku.manager.ui.theme.CalDangerOutlineButton
import moe.shizuku.manager.ui.theme.CalLiveDot
import moe.shizuku.manager.ui.theme.CalPillPrimaryButton
import moe.shizuku.manager.ui.theme.CalSecondaryButton
import moe.shizuku.manager.ui.theme.CalSegmentedControl
import moe.shizuku.manager.ui.theme.CalTableFrame
import moe.shizuku.manager.ui.theme.CalTableRow
import moe.shizuku.manager.ui.theme.CalTokens
import moe.shizuku.manager.ui.theme.calOutlinedTextFieldColors

@Composable
fun TerminalTab(
    state: HubUiState,
    vm: MainViewModel,
    isWide: Boolean,
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    var input by rememberSaveable { mutableStateOf("") }
    var historyIdx by remember { mutableIntStateOf(-1) }
    var showAddScript by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { vm.ensureTerminalConnected() }
    LaunchedEffect(state.terminalLines.size) {
        if (state.terminalLines.isNotEmpty()) listState.scrollToItem(state.terminalLines.lastIndex)
    }

    val consolePane: @Composable (Modifier) -> Unit = { mod ->
        fun runInput() {
            if (input.isNotBlank()) {
                vm.sendTerminalCommand(input, state.target)
                input = ""
                historyIdx = -1
            }
        }

        Column(
            modifier = mod
                .fillMaxHeight()
                .imePadding()
                .padding(horizontal = if (isWide) CalTokens.Gutter else 16.dp)
                .padding(top = 12.dp, bottom = bottomPadding + 10.dp)
        ) {
            // 1. 顶部状态与操作栏
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
            ) {
                CalLiveDot(color = if (state.terminalConnected) CalTokens.Live else CalTokens.Ink4, size = 6.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = state.activeBackendName,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = CalTokens.Ink,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CalSecondaryButton(text = "重连", height = 30.dp, onClick = { vm.reconnectTerminal() })
                    CalSecondaryButton(
                        text = "复制",
                        height = 30.dp,
                        onClick = {
                            if (state.terminalLines.isEmpty()) {
                                vm.showBanner("暂无可复制的输出")
                            } else {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("terminal", state.terminalLines.joinToString("\n")))
                                vm.showBanner("已复制终端输出")
                            }
                        }
                    )
                    CalSecondaryButton(text = "清屏", height = 30.dp, onClick = { vm.clearTerminal() })
                }
            }

            // 2. 命令输入框上移至顶部，彻底避开软键盘遮挡
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("输入 Shell 命令，回车执行…", color = CalTokens.Ink4, fontSize = 13.5.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { runInput() }),
                    shape = RoundedCornerShape(CalTokens.RadiusControl),
                    colors = calOutlinedTextFieldColors(),
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                CalPillPrimaryButton(
                    text = "执行",
                    height = 46.dp,
                    onClick = { runInput() }
                )
            }

            // 3. 快捷符号格紧贴输入框下方（radius 6 灰阶小格）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TerminalKeyCell("Ctrl+C") { vm.sendCtrlC() }
                TerminalKeyCell("↑历史") {
                    if (state.commandHistory.isNotEmpty()) {
                        historyIdx = (historyIdx + 1) % state.commandHistory.size
                        input = state.commandHistory[historyIdx]
                    }
                }
                listOf("id", "ls -la", "wm size", "|", "&&", "/", "-", ">").forEach { sym ->
                    TerminalKeyCell(sym) { input = if (sym.length > 2) sym else input + sym }
                }
            }

            // 4. 终端输出区占剩余空间，并在唤起软键盘时自动收缩在键盘上方
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(CalTokens.RadiusCard))
                    .background(CalTokens.TerminalBg)
                    .border(1.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCard))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(state.terminalLines) { line ->
                    Text(
                        text = line,
                        color = if (line.startsWith("$ ")) Color(0xFFFFFFFF) else Color(0xFFD1D5DB),
                        fontSize = 12.5.sp,
                        fontWeight = if (line.startsWith("$ ")) FontWeight.SemiBold else FontWeight.Normal,
                        lineHeight = 17.sp
                    )
                }
            }
        }
    }

    val scriptsPane: @Composable (Modifier) -> Unit = { mod ->
        Column(
            modifier = mod
                .fillMaxHeight()
                .padding(horizontal = if (isWide) 16.dp else CalTokens.Gutter)
                .padding(top = 12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)
            ) {
                Text(
                    "快捷脚本 (${state.scripts.size})",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = CalTokens.Ink,
                    modifier = Modifier.weight(1f)
                )
                CalSecondaryButton(text = "新建脚本", height = 32.dp, onClick = { showAddScript = true })
            }

            LazyColumn(contentPadding = PaddingValues(bottom = bottomPadding + 20.dp)) {
                item {
                    CalTableFrame {
                        state.scripts.forEachIndexed { idx, script ->
                            CalTableRow(
                                title = script.title,
                                subtitle = script.description.ifBlank { script.command },
                                showBottomDivider = idx < state.scripts.lastIndex,
                                trailing = {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (!script.builtIn) {
                                            CalDangerOutlineButton(
                                                text = "删",
                                                height = 30.dp,
                                                onClick = { vm.deleteCustomScript(script.id) }
                                            )
                                        }
                                        CalSecondaryButton(
                                            text = "执行",
                                            height = 30.dp,
                                            onClick = {
                                                mode = 0
                                                vm.sendTerminalCommand(script.command, state.target)
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (isWide) {
        Row(modifier = modifier.fillMaxSize()) {
            consolePane(Modifier.weight(0.60f))
            VerticalDivider(thickness = 1.dp, color = CalTokens.Hairline)
            scriptsPane(Modifier.weight(0.40f))
        }
    } else {
        Column(modifier = modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxWidth().padding(horizontal = CalTokens.Gutter, vertical = 10.dp)) {
                CalSegmentedControl(
                    options = listOf("终端控制台", "快捷脚本 (${state.scripts.size})"),
                    selectedIndex = mode,
                    onSelect = { mode = it },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (mode == 0) consolePane(Modifier.weight(1f)) else scriptsPane(Modifier.weight(1f))
        }
    }

    if (showAddScript) {
        var title by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var cmd by remember { mutableStateOf("") }
        var errorText by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            containerColor = CalTokens.GlassSurfaceStrong,
            shape = RoundedCornerShape(CalTokens.RadiusSheet),
            onDismissRequest = { showAddScript = false },
            title = { Text("新建自定义脚本", fontWeight = FontWeight.Bold, color = CalTokens.Ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it; errorText = null }, label = { Text("脚本名称") }, singleLine = true, shape = RoundedCornerShape(CalTokens.RadiusCell), colors = calOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("说明（可选）") }, singleLine = true, shape = RoundedCornerShape(CalTokens.RadiusCell), colors = calOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = cmd, onValueChange = { cmd = it; errorText = null }, label = { Text("Shell 命令") }, minLines = 2, shape = RoundedCornerShape(CalTokens.RadiusCell), colors = calOutlinedTextFieldColors(), modifier = Modifier.fillMaxWidth())
                    if (errorText != null) {
                        Text(errorText.orEmpty(), fontSize = 12.5.sp, color = CalTokens.Danger)
                    }
                }
            },
            confirmButton = {
                CalPillPrimaryButton(
                    text = "保存",
                    height = 40.dp,
                    onClick = {
                        when {
                            title.isBlank() -> errorText = "请输入脚本名称"
                            cmd.isBlank() -> errorText = "请输入 Shell 命令"
                            else -> {
                                vm.addCustomScript(title, desc, cmd)
                                showAddScript = false
                            }
                        }
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = { showAddScript = false }) { Text("取消", color = CalTokens.Ink2) }
            }
        )
    }
}

@Composable
private fun TerminalKeyCell(label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(30.dp)
            .clip(RoundedCornerShape(CalTokens.RadiusCell))
            .background(CalTokens.Cell)
            .border(0.75.dp, CalTokens.Hairline, RoundedCornerShape(CalTokens.RadiusCell))
            .clickable { onClick() }
            .padding(horizontal = 10.dp)
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = CalTokens.Ink)
    }
}
