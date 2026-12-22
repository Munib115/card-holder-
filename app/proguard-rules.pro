# Keep Room database implementations
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn androidx.room.paging.**

# Keep BiometricPrompt callbacks
-keep class androidx.biometric.** { *; }

# Keep CameraX internals
-keep class androidx.camera.** { *; }

# Strip debug/info/verbose logging calls in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
