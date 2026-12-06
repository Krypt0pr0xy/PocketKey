# Modellklassen werden als JSON gespeichert und synchronisiert.
-keepclassmembers enum app.pocketkey.** { *; }
-keep,includedescriptorclasses class app.pocketkey.**$$serializer { *; }
-keepclassmembers class app.pocketkey.** { *** Companion; }
-keepclasseswithmembers class app.pocketkey.** { kotlinx.serialization.KSerializer serializer(...); }
-dontwarn org.bouncycastle.**
# Keine Log-Ausgaben im Release
-assumenosideeffects class android.util.Log { *; }
