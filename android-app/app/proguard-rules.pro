# Keep kotlinx.serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.musicdiscovery.app.**$$serializer { *; }
-keepclassmembers class com.musicdiscovery.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.musicdiscovery.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
