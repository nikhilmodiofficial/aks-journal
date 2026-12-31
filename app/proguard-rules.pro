# SQLCipher calls back into its Java classes from native code.
-keep class net.zetetic.database.** { *; }
-keep interface net.zetetic.database.** { *; }

# Keep TinyASR JNI bridge intact under R8 minification.
-keep class app.aks.journal.TinyAsrNative { *; }

# Strip verbose logging from release builds; Aks never logs journal content.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
