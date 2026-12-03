# Chaquopy: Python <-> Java bridge (reflection / JNI)
-keep class com.chaquo.python.** { *; }
-dontwarn com.chaquo.python.**

# App code (providers' Python side calls back into / reflects on a few classes, TMDb JSON models)
-keep class com.tvplayer.poc.** { *; }

# Media3 / ExoPlayer (reflection-created renderers / extractors)
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# OkHttp / Okio / Coil
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class coil3.** { *; }
-dontwarn coil3.**

# Libraries not used today (Gson / Retrofit / Ktor) - keep rules in case they are added
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod
-dontwarn com.google.gson.**
-dontwarn retrofit2.**
-dontwarn io.ktor.**

# Compose
-keep class androidx.compose.** { *; }
-dontwarn androidx.compose.**
-keep class kotlin.Metadata { *; }
-dontwarn kotlinx.coroutines.**
