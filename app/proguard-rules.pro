# FacultyConnect AI - Release R8 / ProGuard Rules

# Preserve Kotlin metadata, annotations, signatures, and serialization attributes
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

# Kotlinx Serialization
-keepattributes *Annotation*
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.facultyconnect.ai.**$$serializer { *; }
-keepclassmembers class com.facultyconnect.ai.** {
    *** Companion;
}
-keepclasseswithmembers class com.facultyconnect.ai.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep @kotlinx.serialization.Serializable class com.facultyconnect.ai.** { *; }

# Retrofit2 & OkHttp3
-keepattributes Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn okhttp3.**
-dontwarn okio.**

# Room entities, DAOs, and TypeConverters
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# Google Generative AI SDK
-keep class com.google.ai.client.generativeai.** { *; }
-dontwarn com.google.ai.client.generativeai.**

# Domain models & Coroutines
-keepclassmembers class kotlinx.coroutines.internal.** { *; }
-dontwarn kotlinx.coroutines.**

# WorkManager + HiltWorker
-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(...);
}
-keepclassmembers class * extends androidx.work.CoroutineWorker {
    public <init>(...);
}
