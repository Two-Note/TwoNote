# Keep reflective entry point used by main.kt on Linux Wayland sessions
-keep class org.twonote.twonote.WaylandLauncherKt {
    public static void launchWaylandWindow(java.lang.String, int, int, kotlin.jvm.functions.Function2);
}

# Keep UniFFI / JNA bindings for krwin-toolkit (accessed via reflection by JNA)
-keep class uniffi.krwin_toolkit.** { *; }
-keepclassmembers class uniffi.krwin_toolkit.** { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * implements com.sun.jna.Callback { *; }

# Keep MainDispatcherFactory service provider
-keep class org.twonote.twonote.WaylandMainDispatcherFactory { *; }
