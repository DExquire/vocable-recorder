# Vocable release rules.

# kotlinx.serialization keeps generated serializers via @Serializable companions.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.vocable.recorder.**$$serializer { *; }
-keepclassmembers class com.vocable.recorder.** {
    *** Companion;
}
-keepclasseswithmembers class com.vocable.recorder.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Play Billing ships its own consumer rules; this is belt and braces for the
# listener interfaces that are referenced reflectively by the Play Store.
-keep class com.android.billingclient.api.** { *; }

# Keep Compose/Hilt generated entry points untouched (they already have rules,
# this only silences warnings from the optimizer).
-dontwarn javax.annotation.**
