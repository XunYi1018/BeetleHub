package moe.shizuku.manager

import android.os.Bundle
import android.util.Log
import androidx.core.os.bundleOf
import moe.shizuku.api.BinderContainer
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants.USER_SERVICE_ARG_TOKEN
import rikka.shizuku.ShizukuProvider
import rikka.shizuku.server.ktx.workerHandler
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "ShizukuManagerProvider"

/**
 * 100% 兼容原版 Shizuku 的 ContentProvider（authorities="moe.shizuku.privileged.api.shizuku"）。
 */
class ShizukuManagerProvider : ShizukuProvider() {

    companion object {
        private const val EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER"
        private const val METHOD_SEND_USER_SERVICE = "sendUserService"
    }

    override fun onCreate(): Boolean {
        disableAutomaticSuiInitialization()
        return super.onCreate()
    }

    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (extras == null) return null
        if (method != METHOD_SEND_USER_SERVICE) {
            return super.call(method, arg, extras)
        }

        return try {
            extras.classLoader = BinderContainer::class.java.classLoader
            val token = extras.getString(USER_SERVICE_ARG_TOKEN) ?: return null
            val binder = extras.getParcelable<BinderContainer>(EXTRA_BINDER)?.binder ?: return null

            val latch = CountDownLatch(1)
            val replyRef = AtomicReference<Bundle?>(null)

            val listener = object : Shizuku.OnBinderReceivedListener {
                override fun onBinderReceived() {
                    val resultBundle = try {
                        val shizukuBinder = Shizuku.getBinder()
                        if (shizukuBinder == null) {
                            null
                        } else {
                            Shizuku.attachUserService(binder, bundleOf(USER_SERVICE_ARG_TOKEN to token))
                            Bundle().apply {
                                putParcelable(EXTRA_BINDER, BinderContainer(shizukuBinder))
                            }
                        }
                    } catch (e: Throwable) {
                        Log.e(TAG, "attachUserService $token failed", e)
                        null
                    }
                    replyRef.set(resultBundle)
                    Shizuku.removeBinderReceivedListener(this)
                    latch.countDown()
                }
            }

            Shizuku.addBinderReceivedListenerSticky(listener, workerHandler)
            val completed = latch.await(5, TimeUnit.SECONDS)
            if (!completed) {
                Shizuku.removeBinderReceivedListener(listener)
                Log.w(TAG, "sendUserService timed out waiting for Shizuku binder ($token)")
                return null
            }
            replyRef.get()
        } catch (e: Throwable) {
            Log.e(TAG, "sendUserService failed", e)
            null
        }
    }
}
