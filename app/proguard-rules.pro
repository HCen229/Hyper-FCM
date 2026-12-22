# Shizuku UserService instantiated by class name and bound to libhfc_core.so via JNI
-keep class io.github.hcen229.hyperosfcmfix.shizuku.ShizukuPrivilegedService {
    *;
}
-keep class io.github.hcen229.hyperosfcmfix.IPrivilegedService { *; }
-keep class io.github.hcen229.hyperosfcmfix.IPrivilegedService$* { *; }

# Keep native method signatures
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.hcen229.hyperosfcmfix.core.**$$serializer { *; }
-keepclassmembers class io.github.hcen229.hyperosfcmfix.core.** {
    *** Companion;
}
-keepclasseswithmembers class io.github.hcen229.hyperosfcmfix.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}
