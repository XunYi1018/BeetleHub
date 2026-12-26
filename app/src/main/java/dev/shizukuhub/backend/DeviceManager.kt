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

    fun selectLocal() {
        synchronized(lock) {
            _activeBackend.value = localBackend
        }
    }

    fun connectAndSelectRemote(context: Context, device: SavedDevice): Result<RemoteAdbBackend> {
        return runCatching {
            val existing = synchronized(lock) { remoteBackends.get(device.id) }
            if (existing != null && existing.isConnected) {
                synchronized(lock) { _activeBackend.value = existing }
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
                _activeBackend.value = backend
            }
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
        val all = synchronized(lock) {
            _activeBackend.value = localBackend
            remoteBackends.drainAll()
        }
        all.forEach { runCatching { it.close() } }
    }
}
