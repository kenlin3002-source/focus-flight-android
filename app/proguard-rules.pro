# ==============================================================================
# Seat 31F (Focus Flight Android) — R8 / ProGuard Rules
# ==============================================================================

# Preserve stack trace readability for Play Console & future Crashlytics deobfuscation
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve annotations, generics, and enclosing metadata required by serialization,
# Room, Firestore, and Kotlin reflection/interop
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature

# ------------------------------------------------------------------------------
# 1. kotlinx.serialization & Background Timer (ActiveFlightSnapshot, AviationModels, LocalPersistence)
# ------------------------------------------------------------------------------
-keep class com.example.timer.** { *; }
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.data.**$$serializer { *; }
-keep,includedescriptorclasses class com.example.timer.**$$serializer { *; }
-keepclassmembers class com.example.data.** {
    *** Companion;
}
-keepclassmembers class com.example.timer.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.example.timer.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ------------------------------------------------------------------------------
# 2. Room Database (FocusFlightDatabase, generated _Impl, @Entity, @Dao)
# ------------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class com.example.data.FocusFlightDatabase_Impl { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# ------------------------------------------------------------------------------
# 3. Firebase Firestore (@Keep, @IgnoreExtraProperties, DocumentSnapshot.toObject)
# ------------------------------------------------------------------------------
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep @com.google.firebase.firestore.IgnoreExtraProperties class * { *; }
-keepclassmembers class * {
    @com.google.firebase.firestore.DocumentId *;
    @com.google.firebase.firestore.ServerTimestamp *;
    @com.google.firebase.firestore.PropertyName *;
}
-keep class com.example.data.FirestoreUserAccount { *; }
-keep class com.example.data.FirestoreFlightLog { *; }

# ------------------------------------------------------------------------------
# 4. Jetpack Credential Manager & Google Identity Services
# ------------------------------------------------------------------------------
-keep class androidx.credentials.** { *; }
-keep class * implements androidx.credentials.CredentialProvider {
    public <init>(android.content.Context);
}
-keep class com.google.android.libraries.identity.googleid.** { *; }
