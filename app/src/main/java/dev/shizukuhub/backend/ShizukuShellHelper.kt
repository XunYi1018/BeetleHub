package dev.shizukuhub.backend

import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess

/**
 * 兼容新版 Shizuku-API（Shizuku.newProcess 被标记为 private，仍可通过反射访问底层 IShizukuService.newProcess）。
 */
object ShizukuShellHelper {
    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    fun newProcess(cmd: Array<String>, env: Array<String>? = null, dir: String? = null): ShizukuRemoteProcess {
        return newProcessMethod.invoke(null, cmd, env, dir) as ShizukuRemoteProcess
    }
}
