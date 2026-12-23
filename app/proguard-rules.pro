# The instrumentation broker is started by component name from the
# manifest, and Shizuku/HiddenApiBypass rely on reflection.
-keep class local.pixelbackupcalling.PrivilegedBroker { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**
