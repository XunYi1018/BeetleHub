# 虫枢 (BeetleHub)

[![License](https://img.shields.io/badge/License-Apache--2.0-111111.svg)](./LICENSE)
[![Platform](https://img.shields.io/badge/Android-8.0%2B%20(API%2026--36)-111111.svg)](#构建说明)

**虫枢 (BeetleHub)** 是一款基于 **Apache-2.0** 协议的 Android 原生工具，深度融合 **Shizuku 权限中枢**（100% 兼容 `moe.shizuku.privileged.api` 第三方生态）与 **ADB 极客工具箱**（远端 Wi-Fi ADB、实时终端与快捷脚本、应用冻结/卸载/分包安装/组件与权限管理）。

> ⚠️ **安全提示**：与原版 Shizuku 相同，虫枢使用 `moe.shizuku.privileged.api` 包名。若设备上已安装不同签名的其他 Shizuku，需先卸载旧版才能换装（`/data/user_de/0/com.android.shell/shizuku.json` 授权清单会保留）。启用「断网防掉线（`tcpip:5555`）」时，系统 `adbd` 仍强制校验 RSA 公钥，但请勿在公共 Wi-Fi 上点击来源不明的 ADB 授权弹窗。

## 核心特性

- **Shizuku 完整兼容 + 自动发现现代应用**：
  - 保留原版 `ShizukuManagerProvider` 与 Binder 协议，无缝支持现代 API v11–v13 第三方 Shizuku 应用（无需旧版 `V3_SUPPORT` meta-data 声明）。
  - 修复 `RequestPermissionActivity` 的 `applicationInfo` 参数解析，支持第三方应用弹窗授权与二级界面集中管理（搜索 + 全部/已授权/未授权筛选）。
- **多种激活方式与断网保活**：
  - **Root 激活**：基于 `libsu` 自动检测超级用户权限并流式输出启动日志，一键启停。
  - **无线调试配对**：支持通知栏内联输入框（`RemoteInput`）与首页应用内分屏输码双通道。
  - **断网防掉线（`tcpip:5555`）**：配对后通过原生 ADB `tcpip:5555` 切换本地通道，重启前断开 Wi-Fi / 飞行模式依旧可用。
  - **Direct Boot 保护**：配置保存于 Device-Protected (DE) 存储区，支持锁屏未解锁前安全自启检查。
- **国产机型适配指引（2025–2026 更新）**：
  - 自动识别本机品牌并支持手动切换查看 **小米 (HyperOS 2/3)**、**vivo / iQOO (OriginOS 5/6)**、**OPPO / 一加 / 真我 (ColorOS 15/16，含英文界面找回隐藏项方案)** 与 **华为 / 荣耀 / 三星** 的最新开启步骤与避坑要点。
  - 首页前置 **「使用前权限准备」**（通知栏输码权限 + 国产 ROM 统一 `GET_INSTALLED_APPS` 读取应用列表原生授权）。
- **ADB 极客工具箱**：
  - **设备连接**：本机直通 + 局域网 mDNS 自动发现 + IP/无线配对连接远端安卓设备（含 USB OTG 传输层框架）。
  - **应用管理**：解析本机真实中文应用名、按需批量冻结/解冻/卸载、单包详情提速、流式安装 APK / APKS / XAPK（规避大包 OOM 与免 Root 私有目录权限失败）、提取安装包、四大组件与 AppOps 管理。
  - **命令终端**：输入框置顶防软键盘遮挡（支持 `ImeAction.Send` 回车执行），内置 **15 条** 免 Root 可用常用快捷脚本（含「帮远端设备激活 Shizuku」）。

## 模块结构

| 模块 | 说明 |
| --- | --- |
| `:app` | Compose 界面、导航、授权管理、前置权限、多品牌适配、自动保活与 Shizuku 服务宿主 |
| `:adb-core` | 纯 Apache-2.0 的 ADB / TLS / SPAKE2 配对、mDNS 服务发现、Shell 会话与文件传输 |
| `:privileged-core` | 统一特权接口契约（`HiddenApiPrivilegedOps` + `ShellFallbackPrivilegedOps`） |
| `:remote-agent` | 单 Dex 远端代理（构建时打包至 `app/src/main/assets/remote_agent.dex`） |
| `upstream/` | 基于 Apache-2.0 上游 `RikkaApps/Shizuku` 与 `RikkaApps/Shizuku-API` 的兼容层与服务端修复 |

## 构建说明

环境要求：JDK 21、Android SDK (`compileSdk 36`, `buildTools 36.0.0`, `ndk 29.0.14206865`, `cmake 3.22.1`)。

```bash
# 运行单元测试并构建 Debug APK
./gradlew :adb-core:testDebugUnitTest :privileged-core:testDebugUnitTest :app:assembleDebug --no-daemon --no-parallel
```

如需构建签名版 **Release APK**，在项目根目录创建 `keystore.properties`（已被 `.gitignore` 忽略，切勿提交；`storeFile` 支持绝对路径或相对项目根目录的路径，4 个字段均必填）：

```properties
storeFile=/path/to/your-release.jks
storePassword=your_store_password
keyAlias=your_alias
keyPassword=your_key_password
```

然后执行（若确需构建未签名验证包，可显式追加 `-Pbeetlehub.allowUnsignedRelease=true`）：

```bash
./gradlew :app:assembleRelease --no-daemon --no-parallel
```

## 开源协议与致谢

- 本项目遵循 [Apache License 2.0](./LICENSE)。
- 核心服务端、API 与原生组件源自 [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku) 与 [RikkaApps/Shizuku-API](https://github.com/RikkaApps/Shizuku-API)（Apache-2.0），上游提交记录见 `upstream/UPSTREAM_COMMITS.txt`。
- Root Shell 能力基于 [topjohnwu/libsu](https://github.com/topjohnwu/libsu)（Apache-2.0）。
