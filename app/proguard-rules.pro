# R8 full-mode optimization and keep rules for RusLin Cooler + Rust JNI Core

# 1. Keep JNI Bridge & native methods so R8 does not strip or rename FFI symbols
-keep class app.ruslin.cooler.core.CoolerNative {
    public static final app.ruslin.cooler.core.CoolerNative INSTANCE;
    native <methods>;
}

# 2. Keep foreground & Quick Settings Tile services for Android system binding
-keep public class app.ruslin.cooler.service.CoolerForegroundService {
    public <init>();
}
-keep public class app.ruslin.cooler.tile.CoolerQsTileService {
    public <init>();
}

# 3. Strip verbose/debug logging in release builds
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# 4. Prevent R8 from repackaging Kotlin stdlib multi-file facade chains out of their package
-keeppackagenames kotlin.**
-keep,allowshrinking,allowoptimization class kotlin.**Kt**
