package moe.shizuku.manager.adb

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

data class DiscoveredAdbService(
    val serviceName: String,
    val host: String,
    val port: Int,
    val serviceType: String,
    val isLocalDevice: Boolean
)

@RequiresApi(Build.VERSION_CODES.R)
class AdbMdns(
    context: Context,
    private val serviceType: String,
    private val localOnly: Boolean = true,
    private val onServiceChanged: (DiscoveredAdbService?) -> Unit
) {
    constructor(
        context: Context,
        serviceType: String,
        observer: (Int) -> Unit
    ) : this(
        context = context,
        serviceType = serviceType,
        localOnly = true,
        onServiceChanged = { svc -> observer(svc?.port ?: -1) }
    )

    @Volatile
    private var registered = false

    @Volatile
    private var running = false

    @Volatile
    private var currentServiceName: String? = null

    private val lock = Any()
    private val listener = DiscoveryListener(this)
    private val nsdManager: NsdManager = context.getSystemService(NsdManager::class.java)
    private val infoCallbacks = ConcurrentHashMap<String, NsdManager.ServiceInfoCallback>()

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
            if (!registered) {
                runCatching {
                    nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
                }.onFailure {
                    Log.w(TAG, "discoverServices failed: ${it.message}")
                    running = false
                    registered = false
                }
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!running) return
            running = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val callbacks = infoCallbacks.values.toList()
                infoCallbacks.clear()
                callbacks.forEach { cb ->
                    runCatching { nsdManager.unregisterServiceInfoCallback(cb) }
                }
            }
            if (registered) {
                runCatching { nsdManager.stopServiceDiscovery(listener) }
                registered = false
            }
        }
        // 绝不 shutdownNow() 共享线程池：NsdManager.unregisterServiceInfoCallback 会在 ConnectivityThread 异步回传，终止线程池必然抛 RejectedExecutionException 闪退
    }

    private fun onDiscoveryStart() {
        registered = true
    }

    private fun onDiscoveryStartFailed() {
        synchronized(lock) {
            registered = false
            running = false
        }
    }

    private fun onDiscoveryStop() {
        registered = false
    }

    @Suppress("DEPRECATION")
    private fun onServiceFound(info: NsdServiceInfo) {
        if (!running) return
        val name = info.serviceName ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (infoCallbacks.containsKey(name)) return
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    Log.w(TAG, "ServiceInfoCallback registration failed for $name: code=$errorCode")
                    infoCallbacks.remove(name)
                }

                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    if (!running) return
                    val host = serviceInfo.hostAddresses.firstOrNull { !it.isLinkLocalAddress }
                        ?: serviceInfo.hostAddresses.firstOrNull()
                    handleResolved(serviceInfo.serviceName, host, serviceInfo.port)
                }

                override fun onServiceLost() {
                    infoCallbacks.remove(name)
                    if (!running) return
                    if (name == currentServiceName || !localOnly) {
                        onServiceChanged(null)
                    }
                }

                override fun onServiceInfoCallbackUnregistered() {
                    infoCallbacks.remove(name)
                }
            }
            infoCallbacks[name] = callback
            runCatching {
                nsdManager.registerServiceInfoCallback(info, safeExecutor, callback)
            }.onFailure {
                Log.w(TAG, "registerServiceInfoCallback failed: ${it.message}")
                infoCallbacks.remove(name)
            }
        } else {
            runCatching {
                nsdManager.resolveService(info, ResolveListener(this))
            }
        }
    }

    private fun onServiceLost(info: NsdServiceInfo) {
        val name = info.serviceName
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && name != null) {
            infoCallbacks.remove(name)?.let { cb ->
                runCatching { nsdManager.unregisterServiceInfoCallback(cb) }
            }
        }
        if (name == currentServiceName || !localOnly) {
            onServiceChanged(null)
        }
    }

    @Suppress("DEPRECATION")
    private fun onServiceResolved(resolvedService: NsdServiceInfo) {
        handleResolved(resolvedService.serviceName, resolvedService.host, resolvedService.port)
    }

    private fun handleResolved(serviceName: String?, inetAddress: InetAddress?, port: Int) {
        if (!running || inetAddress == null || port <= 0) return
        val normalizedHost = normalizeAddress(inetAddress.hostAddress) ?: return
        val isLocal = isLocalAddress(normalizedHost)
        Log.d(TAG, "Resolved $serviceType: name=$serviceName host=$normalizedHost port=$port isLocal=$isLocal")

        if (localOnly) {
            val portOk = if (serviceType == TLS_PAIRING) {
                // 配对端口直接信任本机地址解析，避免 ServerSocket bind 差异误丢有效端口
                true
            } else {
                isLocalPortListening(port)
            }
            if (isLocal && portOk) {
                currentServiceName = serviceName
                onServiceChanged(
                    DiscoveredAdbService(
                        serviceName = serviceName.orEmpty(),
                        host = normalizedHost,
                        port = port,
                        serviceType = serviceType,
                        isLocalDevice = true
                    )
                )
            }
        } else {
            onServiceChanged(
                DiscoveredAdbService(
                    serviceName = serviceName.orEmpty(),
                    host = normalizedHost,
                    port = port,
                    serviceType = serviceType,
                    isLocalDevice = isLocal
                )
            )
        }
    }

    private fun normalizeAddress(raw: String?): String? =
        raw?.substringBefore('%')?.trim()?.takeIf { it.isNotEmpty() }

    private fun isLocalAddress(normalizedAddress: String): Boolean {
        if (normalizedAddress == "127.0.0.1" || normalizedAddress == "::1") return true
        return runCatching {
            NetworkInterface.getNetworkInterfaces()
                .asSequence()
                .any { iface ->
                    iface.inetAddresses.asSequence().any { addr ->
                        normalizeAddress(addr.hostAddress).equals(normalizedAddress, ignoreCase = true)
                    }
                }
        }.getOrDefault(false)
    }

    private fun isLocalPortListening(port: Int): Boolean {
        val v4Busy = try {
            ServerSocket().use {
                it.bind(InetSocketAddress("127.0.0.1", port), 1)
                false
            }
        } catch (_: IOException) {
            true
        }
        if (v4Busy) return true
        return try {
            ServerSocket().use {
                it.bind(InetSocketAddress("::1", port), 1)
                false
            }
        } catch (_: IOException) {
            true
        }
    }

    internal class DiscoveryListener(private val adbMdns: AdbMdns) : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {
            Log.d(TAG, "onDiscoveryStarted: $serviceType")
            adbMdns.onDiscoveryStart()
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            Log.w(TAG, "onStartDiscoveryFailed: $serviceType, code=$errorCode")
            adbMdns.onDiscoveryStartFailed()
        }

        override fun onDiscoveryStopped(serviceType: String) {
            Log.d(TAG, "onDiscoveryStopped: $serviceType")
            adbMdns.onDiscoveryStop()
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            Log.w(TAG, "onStopDiscoveryFailed: $serviceType, code=$errorCode")
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            Log.d(TAG, "onServiceFound: ${serviceInfo.serviceName}")
            adbMdns.onServiceFound(serviceInfo)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            Log.d(TAG, "onServiceLost: ${serviceInfo.serviceName}")
            adbMdns.onServiceLost(serviceInfo)
        }
    }

    internal class ResolveListener(private val adbMdns: AdbMdns) : NsdManager.ResolveListener {
        override fun onResolveFailed(nsdServiceInfo: NsdServiceInfo, errorCode: Int) {
            Log.d(TAG, "onResolveFailed: ${nsdServiceInfo.serviceName}, code=$errorCode")
        }

        override fun onServiceResolved(nsdServiceInfo: NsdServiceInfo) {
            adbMdns.onServiceResolved(nsdServiceInfo)
        }
    }

    companion object {
        const val TLS_CONNECT = "_adb-tls-connect._tcp"
        const val TLS_PAIRING = "_adb-tls-pairing._tcp"
        const val TAG = "AdbMdns"

        private val sharedPool = ThreadPoolExecutor(
            0,
            4,
            30L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(64),
            { r -> Thread(r, "AdbMdns-worker").apply { isDaemon = true } },
            ThreadPoolExecutor.DiscardPolicy()
        )

        private val safeExecutor = Executor { task ->
            runCatching { sharedPool.execute(task) }
        }
    }
}
