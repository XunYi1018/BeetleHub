package moe.shizuku.manager.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.LaunchMethod
import moe.shizuku.manager.revive.AutoReviveController
import rikka.shizuku.Shizuku

class BootCompleteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            return
        }
        if (Process.myUid() / 100000 > 0 || Shizuku.pingBinder()) return
        val enabled = runCatching { HubPrefs.autoReviveEnabled }.getOrDefault(false)
        if (!enabled) return
        val method = runCatching { HubPrefs.lastLaunchMethod }.getOrDefault(LaunchMethod.UNKNOWN)

        when (method) {
            LaunchMethod.ROOT -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        AutoReviveController.startRoot()
                    } finally {
                        pending.finish()
                    }
                }
            }
            LaunchMethod.ADB -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        AutoReviveController.reviveViaWirelessAdb(context, timeoutSec = 8L)
                    } finally {
                        pending.finish()
                    }
                }
            }
            LaunchMethod.UNKNOWN -> Unit
        }
    }
}
