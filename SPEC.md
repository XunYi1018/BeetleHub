# Shizuku ADB Hub — 工程规范（SPEC.md）

## 1. 产品定位与开源合规
- **定位**：深度融合官方 Shizuku 核心协议与甲壳虫 ADB 助手高频极客工具箱的一体化替代版。
- **包名（`applicationId`）**：`moe.shizuku.privileged.api`（与原版 Shizuku 二选一安装，100% 兼容现有第三方 Shizuku 应用的 Binder / Provider / 权限协议）。
- **开源协议**：纯 **Apache-2.0** 路线（基于 `RikkaApps/Shizuku` 与 `RikkaApps/Shizuku-API` 扩展，不引入 GPLv3 库如 `libadb-android`）。

## 2. 架构设计
### 2.1 多模块结构
- `upstream/`：官方 `RikkaApps/Shizuku` 与 `RikkaApps/Shizuku-API` 核心模块快照（记录精确 commit SHA 于 `upstream/UPSTREAM_COMMITS.txt`）
  - `:server`, `:starter`, `:shell`, `:common`
  - `:aidl`, `:rish`, `:shared`, `:api`, `:provider`, `:server-shared`, `:hidden-api-stub`
- `:adb-core`（Apache-2.0）：可扩展 ADB 协议栈与多路传输层
  - 保留 `moe.shizuku.manager.adb.AdbPairingClient` 原生 JNI 类名，无缝对接 `libadb.so`（BoringSSL SPAKE2）。
  - 抽象 `AdbTransport`（`TcpAdbTransport` / `TlsAdbTransport` / `UsbOtgAdbTransport` 骨架）。
  - 支持多路流复用 `AdbConnection`（`shell:` / `exec:` / `sync:` push/pull）与持久流式会话 `AdbShellSession`。
- `:privileged-core`：本机与远端共用的重度应用管控核心
  - 统一数据模型：`AppSummary`、`AppDetail`、`ComponentEntry`、`AppOpEntry`、`ApkInstallRequest`、`InstallResult`。
  - `HiddenApiPrivilegedOps`（在 `uid=2000` 进程下直调系统 `PackageManager`/`IPackageManager` 与 `AppOpsManager`/`IAppOpsService`）。
  - `ShellFallbackPrivilegedOps`（受限目标的纯 `pm` / `appops` / `dumpsys` 兜底实现）。
  - JSON-Line RPC 编解码（Gson），供远端 `remote_agent.dex` 经 stdio 通信。
- `:remote-agent`：无 UI 微型单 dex 代理（构建产物按变体输出至 `app/build/generated/remoteAgentAssets/<variant>/remote_agent.dex` 并通过 `sourceSets` 注入，避免并发构建污染）
  - 由 `RemoteAdbBackend` 按需推送到远端 `/data/local/tmp/shizuku_hub_agent.dex`，用 `app_process` 启动，断开自动清理。
- `:app`：纯 Jetpack Compose + Material 3 替代壳层
  - 原生二进制：`libshizuku.so`（`useLegacyPackaging = true` 保证解压到 `nativeLibraryDir`）、`libadb.so`。
  - 完整保留 `ShizukuManagerProvider`（`authorities="${applicationId}.shizuku"`）、`RequestPermissionActivity`、`ShellRequestHandlerActivity`、`ShizukuReceiver`、`BootCompleteReceiver`、`AdbPairingService`、`ShizukuTileService`。

### 2.2 统一后端抽象（`DeviceBackend`）
- `LocalShizukuBackend`：直通本机 Shizuku Binder（当前通过 `ShizukuShellHelper` 调起 `uid=2000` Shell 并配合 `ShellFallbackPrivilegedOps` 实现应用管理；后续迭代可平滑升级为 `UserService` 托管 `HiddenApiPrivilegedOps`）。
- `RemoteAdbBackend`：经 `:adb-core` 连接局域网 Wi-Fi（TCP/TLS，后续阶段补齐 USB OTG 真机适配），优先拉起 `remote_agent.dex`，不可用时自动降级为 `ShellFallbackPrivilegedOps`。

## 3. v1 极客精简版功能边界
1. **Shizuku 增强保活中枢**
   - 首次激活（`uid=2000`）自动授予自身 `WRITE_SECURE_SETTINGS`。
   - 连上 Wi-Fi / 开机 / 服务掉线时：有 Root 优先 `libsu` 静默拉起；否则自动临时开启 `adb_wifi_enabled=1` → mDNS 发现 → `AdbClient` 拉起 `libshizuku.so` → **拉起后立即恢复 `adb_wifi_enabled=0`**。
   - 通知栏内联输入配对码（`AdbPairingService`）与快捷设置磁贴（`ShizukuTileService`）。
   - 第三方 Shizuku 授权管理列表与 Compose 授权弹窗。
2. **连接管理（设备 Tab）**
   - 本机 + 已保存 Wi-Fi 设备 + mDNS 实时发现 + 手动 IP:Port/配对码对话框 + USB OTG 就绪态接口。
3. **增强流式交互终端 + 快捷脚本卡片（终端 Tab）**
   - 纯 Compose 渲染持久会话、实时流式输出、`Ctrl+C`、历史命令回溯、快捷符号栏、一键复制。
   - 内置快捷脚本（开远端 `tcpip 5555`、激活远端 Shizuku、DPI/分辨率调整、动画倍率）+ 自定义脚本持久化。
4. **重度应用管理（应用 Tab）**
   - 搜索与筛选（用户 / 系统 / 已冻结）、多选批量操作（冻结/解冻/卸载）。
   - 单 APK 与 Split APK（`.apks` / `.xapk`）流式安装会话（SAF 选择）。
   - 应用详情：冻结/解冻、强停、清数据/缓存、卸载（含 `--user 0`）、提取 APK、**四大组件独立开关**、**AppOps 逐项模式管理**。

## 4. 明确延期至 v2
- 内置文件管理器与互传 UI
- `scrcpy` 实时投屏与远程触控
- 完整 VT100/PTY 全屏终端模式（如 `vim`/`top`）
- USB OTG 物理设备兼容性矩阵真机打磨
