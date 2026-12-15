# Preserve Xposed module entry point and hook classes
-keep class com.bezelpress.xposed.** { *; }

# Preserve self-hooked module activation status class
-keep class com.bezelpress.ModuleStatus { *; }

# Keep overlay view and shared config used across SystemUI/App boundary
-keep class com.bezelpress.overlay.BezelBulgeOverlayView { *; }
-keep class com.bezelpress.BezelConfig { *; }
-keep class com.bezelpress.BezelConfig$** { *; }

# Xposed API is compileOnly and provided by LSPosed at runtime
-dontwarn de.robv.android.xposed.**
