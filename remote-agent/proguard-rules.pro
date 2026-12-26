-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keep class dev.shizukuhub.agent.RemoteAgentMain {
    public static void main(java.lang.String[]);
}
-keep class dev.shizukuhub.privileged.** { *; }
-dontwarn android.content.pm.**
-dontwarn com.android.internal.**
-dontwarn android.os.ServiceManager
