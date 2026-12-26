# LSPosed entry point is instantiated reflectively by the framework.
-keep class com.hyperos.iconcustomizer.xposed.** { *; }

# ContentProvider / Activities declared in AndroidManifest.xml.
-keep class com.hyperos.iconcustomizer.provider.** { *; }
-keep class com.hyperos.iconcustomizer.MainActivity { *; }
-keep class com.hyperos.iconcustomizer.AboutActivity { *; }

# libxposed API is provided by the framework at runtime.
-dontwarn io.github.libxposed.**
-dontwarn androidx.recyclerview.**
