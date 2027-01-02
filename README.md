# 虫枢 BeetleHub 2.0

虫枢把本机 Shizuku 授权、无线 ADB、应用管理和命令终端放在一个 Android 应用里。保留包名 `moe.shizuku.privileged.api`。同包名、不同签名的版本不能直接覆盖安装。

## 本机启动

1. Android 11 及以上设备打开开发者选项和无线调试，连接可信 Wi-Fi。
2. 初次使用点「无线配对并启动」，允许通知，在系统无线调试页选择「使用配对码配对设备」，通过通知输入六位数字。也可以分屏选择「手动配对」。
3. 配对成功后，虫枢查找本机 ADB 连接端口，通过 ADB 启动 Shizuku。确认 Binder 在线后才显示已运行，并关闭启动用的 ADB 连接。
4. 本机应用管理、终端和第三方授权随后通过 Shizuku 工作。在非 Root（`ADB · UID 2000`）模式下，`shizuku_server` 由 `adbd` 派生并与之共享同一 cgroup，仅当「USB 调试（`adb_enabled`）」保持开启时，关闭无线调试或断开 Wi-Fi 才不会触发系统 `ctl.stop=adbd` 强杀服务；若未开启 USB 调试，关闭无线调试或断开 Wi-Fi 会立即停止服务。首次从关切开 USB 调试时系统会重置一次调试服务，返回虫枢点一次「启动 Shizuku」即可免配对恢复。重启、系统清理进程或部分厂商调试策略也可能导致服务停止；配对失效时重新配对。
5. 已有 Root 可以直接点「Root 启动」。打开首页或切换网络不会请求 Root。

若发现端口失败，在「连接本机 ADB」填写无线调试首页的连接端口。配对弹窗中的临时端口只用于配对。旧版升级后若已配对，可直接选择「已配对，直接启动」。

虫枢不自动修改 USB 或无线调试开关，不开启固定 TCP 端口，也不接管系统中已存在的调试服务；仅通过只读读取 `development_settings_enabled`、`adb_enabled`、`adb_wifi_enabled` 与 `ContentObserver` 实时同步状态，并提供高亮直达「USB 调试（`enable_adb`）」与「无线调试」的只读引导。旧版手动开启的传统 TCP 调试可能仍会运行到重启。请根据系统设置自行确认。

## 工具与目标

- 本机默认使用 Shizuku。需要直接用 ADB 时，在「连接本机 ADB」选「仅连接 ADB」。此模式依赖无线调试。在「设备」页可切回 Shizuku。
- 远端设备可以独立配对和连接，无需先启动本机 Shizuku。远端必须保持网络可达。切换设备将关闭旧终端，清空应用详情和多选状态。
- 「应用」支持安装、冻结、卸载、强停、清数据、组件和 AppOps。提取 APK 仅导出主包，分包应用需另行保存拆分包。
- 「终端」提供流式 Shell、常用脚本和自定义脚本。执行前确认目标设备。远程写入回执丢失后请核对实际状态。
- 「应用授权」管理第三方 Shizuku 客户端。ADB 启动时运行身份通常为 shell，Root 启动时为 root，两者权限范围不同。

## 构建和测试

使用 JDK 21、SDK 36、Build Tools 36.0.0、NDK 29.0.14206865 和 CMake 3.22.1。

```powershell
.\gradlew.bat :adb-core:testDebugUnitTest :privileged-core:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --no-daemon --no-parallel
```

签名版使用根目录未跟踪的 `keystore.properties`，也可通过 `BEETLE_SIGNING_FILE` 指向现有配置。字段包括 storeFile、storePassword、keyAlias、keyPassword。相对路径以配置文件所在目录为基准。切勿提交密钥或密码。

```powershell
.\gradlew.bat :app:assembleRelease --no-daemon --no-parallel
```

未签名验证可显式传入 `-Pbeetlehub.allowUnsignedRelease=true`。验收步骤见 [SPEC.md](SPEC.md)。

## 致谢与许可

[Apache License 2.0](LICENSE)。核心服务与 API 来自 [Shizuku](https://github.com/RikkaApps/Shizuku) 和 [Shizuku-API](https://github.com/RikkaApps/Shizuku-API)，保留[上游版本记录](upstream/UPSTREAM_COMMITS.txt)。Root 功能使用 [libsu](https://github.com/topjohnwu/libsu)。
