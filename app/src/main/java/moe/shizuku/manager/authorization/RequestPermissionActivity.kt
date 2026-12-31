package moe.shizuku.manager.authorization

import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.shizuku.manager.HubPrefs
import moe.shizuku.manager.ui.theme.CalBadge
import moe.shizuku.manager.ui.theme.CalDangerOutlineButton
import moe.shizuku.manager.ui.theme.CalPillPrimaryButton
import moe.shizuku.manager.ui.theme.CalSecondaryButton
import moe.shizuku.manager.ui.theme.CalTableFrame
import moe.shizuku.manager.ui.theme.CalTokens
import moe.shizuku.manager.ui.theme.ShizukuHubTheme
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED
import rikka.shizuku.ShizukuApiConstants.REQUEST_PERMISSION_REPLY_IS_ONETIME

/**
 * 第三方 Shizuku 应用请求授权时弹出的纯 Compose 极简细线对话框。
 */
class RequestPermissionActivity : ComponentActivity() {

    private var requestCode: Int = 0
    private var requestUid: Int = -1
    private var requestPid: Int = -1
    private var requestPackageName: String = ""
    private var resultDispatched: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestUid = intent.getIntExtra("uid", -1)
        val pid = intent.getIntExtra("pid", -1)
        requestPid = pid
        requestCode = intent.getIntExtra("requestCode", 0)

        // ShizukuService 通过 "applicationInfo" Parcelable 传递调用方信息，兼容回退到 "packageName"
        val appInfo: ApplicationInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra("applicationInfo", ApplicationInfo::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra("applicationInfo")
        }
        requestPackageName = appInfo?.packageName
            ?: intent.getStringExtra("packageName").orEmpty()

        if (requestUid < 0 || requestPackageName.isEmpty() || !Shizuku.pingBinder()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        val appLabel = runCatching {
            appInfo?.let { packageManager.getApplicationLabel(it).toString() }
                ?: packageManager.getApplicationLabel(
                    packageManager.getApplicationInfo(requestPackageName, 0)
                ).toString()
        }.getOrDefault(requestPackageName)

        setContent {
            ShizukuHubTheme(themeMode = HubPrefs.themeMode) {
                Box(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                    CalTableFrame {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CalBadge(text = "Shizuku 授权")
                                CalBadge(text = "UID $requestUid")
                            }
                            Text(
                                text = "允许「$appLabel」访问特权接口？",
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                color = CalTokens.Ink
                            )
                            Text(
                                text = "/$requestPackageName 请求通过虫枢 Shizuku 调用系统级 API。你可以随时在首页「应用授权」中撤回。",
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                color = CalTokens.Ink3
                            )
                            Spacer(Modifier.height(4.dp))
                            CalPillPrimaryButton(
                                text = "始终允许",
                                onClick = { reply(pid, allowed = true, oneTime = false) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                CalDangerOutlineButton(
                                    text = "拒绝",
                                    onClick = { reply(pid, allowed = false, oneTime = true) },
                                    modifier = Modifier.weight(1f)
                                )
                                CalSecondaryButton(
                                    text = "仅本次允许",
                                    onClick = { reply(pid, allowed = true, oneTime = true) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun reply(pid: Int, allowed: Boolean, oneTime: Boolean) {
        if (resultDispatched) return
        resultDispatched = true
        val data = Bundle().apply {
            putBoolean(REQUEST_PERMISSION_REPLY_ALLOWED, allowed)
            putBoolean(REQUEST_PERMISSION_REPLY_IS_ONETIME, oneTime)
        }
        runCatching {
            Shizuku.dispatchPermissionConfirmationResult(requestUid, pid, requestCode, data)
        }
        setResult(if (allowed) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    override fun onDestroy() {
        // 若用户通过返回键/点击外部关闭弹窗而未选择按钮，主动回传拒绝以免调用方永久挂起
        if (!resultDispatched && isFinishing && requestUid >= 0 && requestPackageName.isNotEmpty()) {
            resultDispatched = true
            val data = Bundle().apply {
                putBoolean(REQUEST_PERMISSION_REPLY_ALLOWED, false)
                putBoolean(REQUEST_PERMISSION_REPLY_IS_ONETIME, true)
            }
            runCatching {
                Shizuku.dispatchPermissionConfirmationResult(requestUid, requestPid, requestCode, data)
            }
        }
        super.onDestroy()
    }
}
