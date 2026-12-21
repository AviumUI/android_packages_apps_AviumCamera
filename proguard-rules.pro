# CameraX & Camera2 Interop
-keep class androidx.camera.** { *; }
-keep interface androidx.camera.** { *; }
-keep class * extends androidx.camera.core.CameraXConfig$Provider { *; }
-keep class androidx.camera.camera2.Camera2Config$DefaultProvider { *; }
-keep class androidx.camera.extensions.** { *; }

# Keep ZXing core barcode decoders
-keep class com.google.zxing.** { *; }

# Keep Kotlin coroutines & Compose runtime classes used reflectively
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
