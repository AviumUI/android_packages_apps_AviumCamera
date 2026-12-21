# App entry points & FileProvider
-keep class org.avium.camera.AviumCameraApp { *; }
-keep class org.avium.camera.CameraActivity { *; }
-keep class org.avium.camera.QrScannerActivity { *; }
-keep class androidx.core.content.FileProvider { *; }

# CameraX & Camera2 Interop
-keep class androidx.camera.** { *; }
-keep interface androidx.camera.** { *; }
-keep class * implements androidx.camera.core.CameraXConfig$Provider { *; }
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class androidx.camera.extensions.** { *; }

# Keep ZXing core barcode decoders
-keep class com.google.zxing.** { *; }

# Keep Kotlin coroutines ServiceLoader & Compose runtime classes used reflectively
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keep class * implements kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keep class * implements kotlinx.coroutines.CoroutineExceptionHandler { *; }

# Keep ViewModel constructors
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    public <init>();
}
