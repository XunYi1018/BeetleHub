package moe.shizuku.manager.authorization

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Parcel
import rikka.parcelablelist.ParcelableListSlice
import rikka.shizuku.Shizuku
import rikka.shizuku.server.ServerConstants

object AuthorizationManager {

    const val SHIZUKU_PERMISSION = "moe.shizuku.manager.permission.API_V23"
    private const val V3_SUPPORT_META = "moe.shizuku.client.V3_SUPPORT"
    private const val SHIZUKU_PROVIDER_CLASS = "rikka.shizuku.ShizukuProvider"

    private const val FLAG_ALLOWED = 1 shl 1
    private const val FLAG_DENIED = 1 shl 2
    private const val MASK_PERMISSION = FLAG_ALLOWED or FLAG_DENIED

    /**
     * 从服务端拉取已知 Shizuku 客户端应用（支持多用户/工作资料与历史授权配置）。
     */
    @Suppress("UNCHECKED_CAST")
    fun getServerPackages(): List<PackageInfo> {
        val binder = Shizuku.getBinder() ?: return emptyList()
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken("moe.shizuku.server.IShizukuService")
            data.writeInt(-1)
            binder.transact(ServerConstants.BINDER_TRANSACTION_getApplications, data, reply, 0)
            reply.readException()
            val slice = ParcelableListSlice.CREATOR.createFromParcel(reply) as ParcelableListSlice<PackageInfo>
            slice.list.orEmpty()
        } catch (_: Throwable) {
            emptyList()
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    /**
     * 扫描本机已安装的 Shizuku 兼容应用（兼容现代 API v11-v13，不依赖旧 V3_SUPPORT meta-data）。
     */
    fun getLocalShizukuPackages(context: Context): List<PackageInfo> {
        val pm = context.packageManager
        val selfPkg = context.packageName
        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_PROVIDERS or
            PackageManager.GET_META_DATA
        return runCatching {
            pm.getInstalledPackages(flags).filter { pi ->
                if (pi.packageName == selfPkg || pi.applicationInfo == null) {
                    false
                } else {
                    isShizukuClientPackage(pi)
                }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * 双源合并：先读服务端（binder 在线时），再补充本机 PackageManager 扫描结果并按 packageName:uid 去重。
     */
    fun getPackages(context: Context): List<PackageInfo> {
        val merged = LinkedHashMap<String, PackageInfo>()
        if (Shizuku.pingBinder()) {
            getServerPackages().forEach { pi ->
                val key = "${pi.packageName}:${pi.applicationInfo?.uid ?: -1}"
                merged[key] = pi
            }
        }
        getLocalShizukuPackages(context).forEach { pi ->
            val key = "${pi.packageName}:${pi.applicationInfo?.uid ?: -1}"
            merged.putIfAbsent(key, pi)
        }
        return merged.values.toList()
    }

    private fun isShizukuClientPackage(pi: PackageInfo): Boolean {
        if (pi.requestedPermissions?.contains(SHIZUKU_PERMISSION) == true) {
            return true
        }
        val expectedAuthority = "${pi.packageName}.shizuku"
        if (pi.providers?.any {
                it.authority == expectedAuthority ||
                    it.name == SHIZUKU_PROVIDER_CLASS ||
                    it.name.endsWith(".ShizukuProvider")
            } == true
        ) {
            return true
        }
        return pi.applicationInfo?.metaData?.getBoolean(V3_SUPPORT_META, false) == true
    }

    fun granted(packageName: String, uid: Int): Boolean {
        if (uid < 0 || !Shizuku.pingBinder()) return false
        return runCatching {
            (Shizuku.getFlagsForUid(uid, MASK_PERMISSION) and FLAG_ALLOWED) == FLAG_ALLOWED
        }.getOrDefault(false)
    }

    fun grant(packageName: String, uid: Int) {
        runCatching {
            Shizuku.updateFlagsForUid(uid, MASK_PERMISSION, FLAG_ALLOWED)
        }
    }

    fun revoke(packageName: String, uid: Int) {
        runCatching {
            Shizuku.updateFlagsForUid(uid, MASK_PERMISSION, 0)
        }
    }
}
