# kotlinx.serialization: keep generated serializers for @Serializable classes (navigation routes, API models).
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}
# ass-media / libass and the FFmpeg decoder are called from native code.
-keep class io.github.peerless2012.ass.** { *; }
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-dontwarn org.slf4j.**
