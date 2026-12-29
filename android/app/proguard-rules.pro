-keepattributes *Annotation*,InnerClasses,EnclosingMethod,Signature
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep class dev.kinbridge.data.local.**_Impl { *; }

-keep,includedescriptorclasses class dev.kinbridge.**$$serializer { *; }
-keep class dev.kinbridge.** implements kotlinx.serialization.KSerializer { *; }
-keepclassmembers class dev.kinbridge.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp supplies its public suffix and optional TLS provider rules.

-keep class androidx.glance.** { *; }
-keep class dev.kinbridge.widget.** { *; }
-keep class dev.kinbridge.service.** { *; }
-keep class dev.kinbridge.** extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class dev.kinbridge.telemetry.BootReceiver { public <init>(); }
-keep class dev.kinbridge.network.**Dto { *; }
-keep class dev.kinbridge.ble.**Dto { *; }
