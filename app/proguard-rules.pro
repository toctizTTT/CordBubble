# Preserve line numbers for readable crash traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep FloatCord application classes referenced from XML/Manifest/JS bridges
-keep class com.cordbubble.app.CordBubbleApp { *; }
-keep class com.cordbubble.app.service.** { *; }
-keep class com.cordbubble.app.ui.** { *; }
-keep class com.cordbubble.app.overlay.** { *; }
-keep class com.cordbubble.app.config.** { *; }
-keep class com.cordbubble.app.web.** { *; }
-keep class com.cordbubble.app.compat.** { *; }
-keep class com.cordbubble.app.core.notify.** { *; }
-keep class com.cordbubble.app.core.perf.** { *; }
-keep class com.cordbubble.app.core.prefs.** { *; }
-keep class com.cordbubble.app.core.update.** { *; }
-keep class com.cordbubble.app.core.patcher.** { *; }
-keep class com.cordbubble.app.core.theme.** { *; }

# AndroidX WebKit
-keep class androidx.webkit.** { *; }
-dontwarn androidx.webkit.**

# DynamicAnimation
-keep class androidx.dynamicanimation.** { *; }

# Reflection used only for read-only OEM system property lookup
-keepclassmembers class android.os.SystemProperties {
    public static java.lang.String get(java.lang.String, java.lang.String);
}

# Remove verbose debug logs in release builds
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}
