-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**

-keep class dev.finall.hyperremind.model.** { *; }
-keepclassmembers @kotlinx.serialization.Serializable class dev.finall.hyperremind.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.finall.hyperremind.**$$serializer { *; }

# WorkManager 2.10 RoomDatabase & Worker reflection constructors
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
