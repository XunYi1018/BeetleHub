# 虫枢 2.0 · 无线 ADB 与 Shizuku
## 用户决策
- 保留 moe.shizuku.privileged.api、签名、授权协议、已配对身份、设备、脚本和主题。
- 首次无线配对成功后自动发现本机连接端口，经 ADB 启动 Shizuku。已配对用户直接启动。
- 以 Binder 可用为准，成功释放启动用 ADB，本机应用管理与终端默认走 Shizuku。
- 保留单独连接本机 ADB 的入口。远端设备维持独立的连接和选择，不因本机启动而误切换。
- Root 只在用户主动点击时请求。删除开机/联网拉起、保活开关、自动授权及系统调试开关写入。
- 不开启或关闭系统网络调试，不改变已有系统设置，不做真实设备安装和远端发布。
- 基于只读读取 `adb_enabled` 与 `adb_wifi_enabled` 精确分级提示保活条件（Root / ADB 已开 USB 调试 / ADB 未开 USB 调试 / 未启动），严禁在未开启 USB 调试时虚假提示可断网使用。

## 架构与验收
1. LocalActivation 统一通知、页内、磁贴启动，配对端口与连接端口分开，失败可重试。
2. 首页按当前状态（含 `shizukuUid` 与 `adb_enabled` 保活分级）提供操作，通过 `ContentObserver` 实时同步调试开关并提供 `enable_adb` 高亮只读直达引导；手机/平板渲染检查。保留授权、应用、设备、终端与快捷脚本。
3. 目标切换清空详情与终端，挂起的写操作不得转投新目标，未知结果不自动重放。
4. 修复 ADB 挂起读取超时与本机组件状态。用模拟测试覆盖启动和异常路径。
5. JDK 21 / Gradle 8.13 跑 :adb-core:testDebugUnitTest :privileged-core:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease。
6. 验证 APK 包名、签名及版本，在隔离模拟器实测。发布、刷机、真实设备调试均不在范围。
