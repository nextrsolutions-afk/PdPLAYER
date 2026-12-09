# Keep kotlinx.serialization models and generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class com.example.model.** {
    *;
}
-keep,includedescriptorclasses class com.example.model.**$$serializer { *; }
-keepclassmembers class com.example.model.**$Companion {
    kotlinx.serialization.KSerializer serializer();
}

# Media3 ExoPlayer & MediaSession (consumer rules are bundled in Media3 AARs)
-keep class com.example.player.PlaybackService { *; }
-dontwarn androidx.media3.**
