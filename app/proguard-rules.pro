# Keep the deliberately narrow JavaScript bridge methods exposed to the bundled UI.
-keepclassmembers class app.aks.journal.MainActivity$NativeBridge {
    @android.webkit.JavascriptInterface <methods>;
}
# Preserve the WebView bridge entry class and its annotations through R8.
-keep class app.aks.journal.MainActivity$NativeBridge { *; }
