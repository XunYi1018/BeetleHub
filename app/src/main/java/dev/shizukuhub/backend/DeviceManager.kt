package dev.shizukuhub.backend

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.SavedDevice

object DeviceManager {

    private val localBackend = LocalShizukuBackend()
    private val remoteBackends = linkedMapOf<String, RemoteAdbBackend>()

    private val _activeBackend = MutableStateFlow<DeviceBackend>(localBackend)
    val activeBackend: StateFlow<DeviceBackend> = _activeBackend.asStateFlow()

    fun getLocalBackend(): LocalShizukuBackend = localBackend

    fun selectLocal() {
        _activeBackend.value = localBackend
    }

    fun connectAndSelectRemote(context: Context, device: SavedDevice): Result<RemoteAdbBackend> {
        return runCatching {
            val existing = remoteBackends[device.id]
            if (existing != null && existing.isConnected) {
                _activeBackend.value = existing
                return@runCatching existing
            }
            val backend = RemoteAdbBackend(
                context = context.applicationContext,
                id = device.id,
                name = device.name,
                host = device.host,
                port = device.port
            )
            backend.connect()
            remoteBackends[device.id] = backend
            _activeBackend.value = backend
            backend
        }
    }

    fun removeRemote(deviceId: String) {
        remoteBackends.remove(deviceId)?.close()
        if (_activeBackend.value.id == deviceId) {
            _activeBackend.value = localBackend
        }
        val remaining = HubPrefs.getSavedDevices().filterNot { it.id == deviceId }
        HubPrefs.saveDevices(remaining)
    }

    fun disconnectAll() {
        remoteBackends.values.forEach { it.close() }
        remoteBackends.clear()
        _activeBackend.value = localBackend
    }
}
