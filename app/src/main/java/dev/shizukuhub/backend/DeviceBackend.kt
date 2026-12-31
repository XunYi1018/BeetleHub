package dev.shizukuhub.backend

import dev.shizukuhub.privileged.PrivilegedOps
import kotlinx.coroutines.flow.Flow
import java.io.Closeable
import java.io.File

enum class BackendKind(val label: String) {
    LOCAL_ADB("本机 ADB"),
    LOCAL_SHIZUKU("本机 Shizuku"),
    REMOTE_WIFI("远端 Wi-Fi ADB"),
    REMOTE_USB("远端 USB OTG")
}

interface ShellSessionHandle : Closeable {
    val output: Flow<String>
    val isAlive: Boolean
    fun sendCommand(command: String)
    fun sendCtrlC()
}

/**
 * 统一设备控制后端契约：屏蔽本机 Binder / 远端 ADB TCP-TLS / USB OTG 差异。
 */
interface DeviceBackend : Closeable {
    val id: String
    val name: String
    val kind: BackendKind
    val isConnected: Boolean

    fun privilegedOps(): PrivilegedOps
    fun exec(command: String): String
    fun openShell(): ShellSessionHandle
    fun pushBytes(remotePath: String, bytes: ByteArray): Boolean
    fun pushFile(remotePath: String, localFile: File): Boolean
}
