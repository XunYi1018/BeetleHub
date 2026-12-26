package moe.shizuku.manager.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.LaunchMethod
import moe.shizuku.manager.revive.AutoReviveController
import rikka.shizuku.Shizuku

class ShizukuTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val tile = qsTile ?: return
        if (Shizuku.pingBinder()) {
            refreshTile()
            return
        }
        tile.state = Tile.STATE_UNAVAILABLE
        tile.subtitle = "激活中…"
        tile.updateTile()

        scope.launch {
            // 优先离线 127.0.0.1:5555 -> 其次 Root -> 最后无线调试
            val (ok5555, _) = if (AutoReviveController.isLocalTcpIp5555Listening()) {
                AutoReviveController.reviveViaLocalTcpIp5555(applicationContext)
            } else {
                false to ""
            }
            if (!ok5555) {
                if (HubPrefs.lastLaunchMethod == LaunchMethod.ROOT) {
                    AutoReviveController.startRoot()
                } else {
                    AutoReviveController.reviveViaWirelessAdb(applicationContext, timeoutSec = 8L)
                }
            }
            refreshTile()
        }
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val running = Shizuku.pingBinder()
        val offlineReady = AutoReviveController.isLocalTcpIp5555Listening()
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            running && offlineReady -> "运行 · 5555就绪"
            running -> "运行中"
            offlineReady -> "5555离线可拉起"
            else -> "点击启动"
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
