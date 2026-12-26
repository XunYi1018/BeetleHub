package moe.shizuku.manager

import android.app.Application
import android.content.Context
import android.os.Build
import com.topjohnwu.superuser.Shell
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuProvider

lateinit var application: ShizukuApplication
    private set

class ShizukuApplication : Application() {

    companion object {
        init {
            // 必须在任何 Shell.getShell() 调用前完成 libsu 默认构建器配置
            Shell.enableVerboseLogging = BuildConfig.DEBUG
            Shell.setDefaultBuilder(
                Shell.Builder.create()
                    .setFlags(Shell.FLAG_MOUNT_MASTER)
                    .setTimeout(10)
            )
        }
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        application = this
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        }
    }

    override fun onCreate() {
        super.onCreate()
        HubPrefs.init(this)
        ShizukuProvider.enableMultiProcessSupport(false)
    }
}
