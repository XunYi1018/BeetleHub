-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

# JNI 绑定与无线配对核心
-keep class moe.shizuku.manager.adb.PairingContext { *; }
-keep class moe.shizuku.manager.adb.AdbPairingClient { *; }

# Shizuku 服务端、API、Provider 与 Binder 入口（供 app_process 与第三方应用反射调用）
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.server.** { *; }
-keep class moe.shizuku.api.** { *; }
-keep class moe.shizuku.common.** { *; }
-keep class moe.shizuku.starter.ServiceStarter {
    public static void main(java.lang.String[]);
}
-keep class moe.shizuku.starter.util.** { *; }
-keep class moe.shizuku.manager.shell.Shell {
    public static void main(java.lang.String[], java.lang.String, android.os.IBinder, android.os.Handler);
}
-keep class rikka.hidden.** { *; }
-keep class rikka.parcelablelist.** { *; }
-keep class rikka.rish.** { *; }

# 虫枢核心数据模型（Gson 序列化）与后台/授权组件
-keep class moe.shizuku.manager.SavedDevice { *; }
-keep class moe.shizuku.manager.QuickScript { *; }
-keep class moe.shizuku.manager.LaunchMethod { *; }
-keep class moe.shizuku.manager.ThemeMode { *; }
-keep class dev.shizukuhub.privileged.** { *; }
-keep class dev.shizukuhub.backend.** { *; }
-keep class moe.shizuku.manager.ShizukuManagerProvider { *; }
-keep class moe.shizuku.manager.receiver.** { *; }
-keep class moe.shizuku.manager.authorization.** { *; }
-keep class moe.shizuku.manager.legacy.** { *; }
-keep class moe.shizuku.manager.tile.** { *; }

# BouncyCastle / Conscrypt / Hidden API  stub 警告抑制
-dontwarn com.android.org.conscrypt.**
-dontwarn android.content.pm.**
-dontwarn android.internal.**
-dontwarn com.android.internal.**
-dontwarn android.os.ServiceManager
-dontwarn org.bouncycastle.**
