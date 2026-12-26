package moe.shizuku.manager.adb

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.shizuku.manager.MainActivity
import moe.shizuku.manager.R
import moe.shizuku.manager.revive.AutoReviveController
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "AdbPairingService"

/**
 * 通知栏无线调试快速配对服务：
 * - 修复 Android 14–17 / HyperOS 下 mDNS 发现与通知栏内联输入框显示问题；
 * - 暴露 live discoveredPairingPort 与 pairingStatus 供应用内/分屏配对同步使用。
 */
@RequiresApi(Build.VERSION_CODES.R)
class AdbPairingService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pairingInProgress = AtomicBoolean(false)
    private val destroyed = AtomicBoolean(false)
    private var adbMdns: AdbMdns? = null
    private var searching = false

    companion object {
        const val CHANNEL_ID = "adb_pairing"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START = "start"
        private const val ACTION_STOP = "stop"
        private const val ACTION_REPLY = "reply"
        private const val KEY_CODE = "pairing_code"
        private const val KEY_PORT = "pairing_port"

        private val _discoveredPairingPort = MutableStateFlow<Int?>(null)
        val discoveredPairingPort: StateFlow<Int?> = _discoveredPairingPort.asStateFlow()

        private val _pairingStatus = MutableStateFlow<String?>(null)
        val pairingStatus: StateFlow<String?> = _pairingStatus.asStateFlow()

        fun startIntent(context: Context): Intent =
            Intent(context, AdbPairingService::class.java).setAction(ACTION_START)

        fun stopIntent(context: Context): Intent =
            Intent(context, AdbPairingService::class.java).setAction(ACTION_STOP)
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "虫枢无线调试配对", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "用于在开发者选项内直接输入 6 位无线调试配对码"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = when (intent?.action) {
            ACTION_START -> {
                _pairingStatus.value = "正在搜索无线调试配对端口…"
                startSearch()
                buildSearchingNotification()
            }
            ACTION_REPLY -> {
                val code = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_CODE)
                    ?.toString()
                    .orEmpty()
                    .filter { it.isDigit() }
                val port = intent.getIntExtra(KEY_PORT, _discoveredPairingPort.value ?: -1)
                if (port > 0 && code.length >= 4) {
                    performPairing(port, code)
                    buildWorkingNotification(port)
                } else {
                    _pairingStatus.value = "配对码格式不正确，请重新输入"
                    startSearch()
                    if (port > 0) buildInputNotification(port) else buildSearchingNotification()
                }
            }
            ACTION_STOP -> {
                _discoveredPairingPort.value = null
                _pairingStatus.value = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                null
            }
            else -> return START_NOT_STICKY
        }

        if (notification != null) {
            postOrPromoteForeground(notification)
        }
        // 使用 START_NOT_STICKY 防止进程被杀重启后重放过期的配对码
        return START_NOT_STICKY
    }

    private fun postOrPromoteForeground(notification: Notification) {
        if (destroyed.get()) return
        val runBlock = {
            if (!destroyed.get()) {
                val nm = getSystemService(NotificationManager::class.java)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        startForeground(
                            NOTIFICATION_ID,
                            notification,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, notification)
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "startForeground failed: ${e.message}")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && e is ForegroundServiceStartNotAllowedException) {
                        nm.notify(NOTIFICATION_ID, notification)
                    } else {
                        nm.notify(NOTIFICATION_ID, notification)
                    }
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runBlock()
        } else {
            mainHandler.post(runBlock)
        }
    }

    private fun startSearch() {
        if (searching) return
        searching = true
        adbMdns = AdbMdns(this, AdbMdns.TLS_PAIRING, localOnly = true) { svc ->
            val port = svc?.port ?: -1
            if (port > 0) {
                Log.i(TAG, "Discovered pairing port: $port")
                _discoveredPairingPort.value = port
                _pairingStatus.value = "已发现配对端口 $port，请在通知栏输入配对码"
                postOrPromoteForeground(buildInputNotification(port))
            } else {
                _discoveredPairingPort.value = null
            }
        }.also { it.start() }
    }

    private fun stopSearch() {
        if (!searching) return
        searching = false
        adbMdns?.stop()
        adbMdns = null
    }

    private fun performPairing(port: Int, code: String) {
        if (!pairingInProgress.compareAndSet(false, true)) {
            Log.d(TAG, "Pairing already in progress; ignoring duplicate reply")
            return
        }
        _pairingStatus.value = "正在配对 $port …"
        scope.launch {
            try {
                val (ok, pairMsg) = AutoReviveController.pairLocalDirect(applicationContext, port, code)
                val nm = getSystemService(NotificationManager::class.java)
                if (ok) {
                    stopSearch()
                    _discoveredPairingPort.value = null
                    _pairingStatus.value = "配对成功，正在拉起 Shizuku…"
                    delay(400)
                    // 配对完成后无线调试处于开启状态，即使尚未授予 WRITE_SECURE_SETTINGS 也直接探测连接并拉起
                    val (started, startMsg) = AutoReviveController.reviveViaWirelessAdb(
                        applicationContext,
                        timeoutSec = 10L
                    )
                    _pairingStatus.value = startMsg
                    nm.notify(
                        NOTIFICATION_ID,
                        baseNotificationBuilder()
                            .setOngoing(false)
                            .setContentTitle(if (started) "配对并启动成功" else "配对成功，等待启动")
                            .setContentText(startMsg)
                            .build()
                    )
                } else {
                    _pairingStatus.value = pairMsg
                    nm.notify(
                        NOTIFICATION_ID,
                        baseNotificationBuilder()
                            .setOngoing(false)
                            .setContentTitle("无线调试配对失败")
                            .setContentText(pairMsg)
                            .addAction(buildStopAction())
                            .build()
                    )
                }
            } finally {
                pairingInProgress.set(false)
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    private fun baseNotificationBuilder(): Notification.Builder {
        val contentPi = PendingIntent.getActivity(
            this,
            100,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_system_icon)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(contentPi)
            .setShowWhen(false)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
    }

    private fun buildStopAction(): Notification.Action {
        val stopPi = PendingIntent.getService(
            this,
            101,
            stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_system_icon),
            "停止",
            stopPi
        ).build()
    }

    private fun buildSearchingNotification(): Notification {
        return baseNotificationBuilder()
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle("正在搜索无线调试配对服务…")
            .setContentText("请打开「开发者选项 → 无线调试 → 使用配对码配对设备」")
            .addAction(buildStopAction())
            .build()
    }

    private fun buildInputNotification(port: Int): Notification {
        val remoteInput = RemoteInput.Builder(KEY_CODE)
            .setLabel("输入 6 位配对码")
            .setAllowFreeFormInput(true)
            .build()
        val replyPi = PendingIntent.getForegroundService(
            this,
            200 + (port and 0x7FFF),
            Intent(this, AdbPairingService::class.java)
                .setAction(ACTION_REPLY)
                .putExtra(KEY_PORT, port),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val inputAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_system_icon),
            "输入配对码",
            replyPi
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(false)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
                }
            }
            .build()

        return baseNotificationBuilder()
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .setContentTitle("已发现配对端口 $port")
            .setContentText("点「输入配对码」填入 6 位数字，配对后自动拉起 Shizuku")
            .addAction(inputAction)
            .addAction(buildStopAction())
            .build()
    }

    private fun buildWorkingNotification(port: Int): Notification =
        baseNotificationBuilder()
            .setOngoing(true)
            .setContentTitle("正在配对端口 $port 并拉起 Shizuku…")
            .build()

    override fun onTimeout(startId: Int) {
        handleTimeout(startId)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout(startId)
    }

    private fun handleTimeout(startId: Int) {
        Log.w(TAG, "shortService timed out (startId=$startId), stopping cleanly")
        stopSearch()
        _discoveredPairingPort.value = null
        _pairingStatus.value = "配对搜索已超时自动停止"
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf(startId)
    }

    override fun onDestroy() {
        destroyed.set(true)
        mainHandler.removeCallbacksAndMessages(null)
        stopSearch()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
