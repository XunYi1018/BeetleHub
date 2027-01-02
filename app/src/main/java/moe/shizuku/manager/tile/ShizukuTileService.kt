package moe.shizuku.manager.tile

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import moe.shizuku.manager.oem.OemDebugNavigator
import moe.shizuku.manager.starter.LocalActivation
import moe.shizuku.manager.starter.formatShizukuTileSubtitle
import android.os.Build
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
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = "正在启动"
        tile.updateTile()
        scope.launch {
            val result = LocalActivation.wireless(applicationContext)
            kotlinx.coroutines.withContext(Dispatchers.Main) { refreshTile(result.second) }
        }
    }

    private fun refreshTile(message: String? = null) {
        val tile = qsTile ?: return
        val running = Shizuku.pingBinder()
        tile.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) {
            val uid = if (running) runCatching { Shizuku.getUid() }.getOrDefault(-1) else -1
            val snapshot = OemDebugNavigator.readSnapshot(this)
            tile.subtitle = formatShizukuTileSubtitle(
                shizukuRunning = running,
                shizukuUid = uid,
                usbDebugEnabled = snapshot.usbDebugEnabled,
                wirelessDebugEnabled = snapshot.wirelessDebugEnabled,
                idleMessage = message
            )
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
