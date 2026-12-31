package dev.shizukuhub.backend

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.SavedDevice

import java.io.Closeable

/**
 * 线程安全的后端连接注册表（便于并发管理与纯 JVM 单元测试）。
 */
internal class BackendRegistry<T : Closeable> {
    private val map = linkedMapOf<String, T>()

    @Synchronized
    fun get(id: String): T? = map[id]

    @Synchronized
    fun putAndCloseReplaced(id: String, backend: T): T? {
        val old = map.put(id, backend)
        if (old != null && old !== backend) {
            runCatching { old.close() }
        }
        return old
    }

    @Synchronized
    fun remove(id: String): T? = map.remove(id)

    @Synchronized
    fun drainAll(): List<T> {
        val items = map.values.toList()
        map.clear()
        return items
    }

    @Synchronized
    fun size(): Int = map.size
}

object DeviceManager {

    private val lock = Any()
    private val localBackend = LocalShizukuBackend()
    private val remoteBackends = BackendRegistry<RemoteAdbBackend>()

    private val _activeBackend = MutableStateFlow<DeviceBackend>(localBackend)
    val activeBackend: StateFlow<DeviceBackend> = _activeBackend.asStateFlow()

    fun getLocalBackend(): LocalShizukuBackend = localBackend

    fun localAdb(): RemoteAdbBackend? =
        (_activeBackend.value as? RemoteAdbBackend)?.takeIf { it.kind == BackendKind.LOCAL_ADB && it.isConnected }

    fun openLocalAdb(context: Context, port: Int): RemoteAdbBackend {
        val backend = RemoteAdbBackend(
            context.applicationContext, "local-adb", "本机 ADB", "127.0.0.1", port, BackendKind.LOCAL_ADB
        )
        try {
            backend.connect()
            return backend
        } catch (t: Throwable) {
            backend.close()
            throw t
        }
    }

    fun selectLocalAdb(context: Context, port: Int) {
        val current = localAdb()
        if (current?.port == port) return
        select(openLocalAdb(context, port))
    }

    private fun select(next: DeviceBackend, onlyLocal: Boolean = false) {
        val old = synchronized(lock) {
            val current = _activeBackend.value
            if (onlyLocal && current.kind != BackendKind.LOCAL_ADB) return
            _activeBackend.value = next
            current
        }
        if (old !== next && old.kind == BackendKind.LOCAL_ADB) old.close()
    }

    fun selectLocal() = select(localBackend)
    fun preferShizuku() = select(localBackend, onlyLocal = true)

    fun connectAndSelectRemote(context: Context, device: SavedDevice): Result<RemoteAdbBackend> {
        return runCatching {
            val existing = synchronized(lock) { remoteBackends.get(device.id) }
            if (existing != null && existing.isConnected) {
                select(existing)
                return@runCatching existing
            }
            if (existing != null) {
                synchronized(lock) { remoteBackends.remove(device.id) }
                runCatching { existing.close() }
            }
            val backend = RemoteAdbBackend(
                context = context.applicationContext,
                id = device.id,
                name = device.name,
                host = device.host,
                port = device.port
            )
            try {
                backend.connect()
            } catch (e: Throwable) {
                runCatching { backend.close() }
                throw e
            }
            synchronized(lock) {
                remoteBackends.putAndCloseReplaced(device.id, backend)
            }
            select(backend)
            backend
        }
    }

    fun removeRemote(deviceId: String) {
        val removed = synchronized(lock) {
            val r = remoteBackends.remove(deviceId)
            if (_activeBackend.value.id == deviceId) {
                _activeBackend.value = localBackend
            }
            r
        }
        runCatching { removed?.close() }
        val remaining = HubPrefs.getSavedDevices().filterNot { it.id == deviceId }
        HubPrefs.saveDevices(remaining)
    }

    fun disconnectAll() {
        preferShizuku()
        val all = synchronized(lock) {
            _activeBackend.value = localBackend
            remoteBackends.drainAll()
        }
        all.forEach { runCatching { it.close() } }
    }
}
