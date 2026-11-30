# Project-specific ProGuard/R8 rules.
# Minification is disabled for now (isMinifyEnabled = false in app/build.gradle.kts).

# kotlinx.serialization: keep generated serializers for @Serializable classes.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.nsr.evdashboard.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
