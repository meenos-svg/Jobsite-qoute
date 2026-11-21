# ==============================================================================
# JobSite Quote — R8 / ProGuard Rules
# ==============================================================================
# Applied when code shrinking (isMinifyEnabled = true) is enabled for release
# builds via proguardFiles(..., "proguard-rules.pro").

# ------------------------------------------------------------------------------
# 1. Attributes, Stack Traces & Kotlin Metadata
# ------------------------------------------------------------------------------
# Preserve annotations and generic signatures (required by Firebase Firestore's
# CustomClassMapper to inspect @DocumentId, @ServerTimestamp, @IgnoreExtraProperties,
# and generic List<...> / Map<String, Any?> properties under R8 full mode).
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Preserve Kotlin metadata so reflection-based SDK mappers can inspect Kotlin
# data classes and default-value constructors reliably.
-keep class kotlin.Metadata { *; }

# Keep @androidx.annotation.Keep classes and members (all Cloud* Firestore DTOs).
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}

# ------------------------------------------------------------------------------
# 2. Firebase Firestore (DTOs, Annotations & Reflective Deserialization)
# ------------------------------------------------------------------------------
# Keep Firestore mapping annotations so CustomClassMapper can read them at runtime.
-keep class com.google.firebase.firestore.DocumentId
-keep class com.google.firebase.firestore.Exclude
-keep class com.google.firebase.firestore.IgnoreExtraProperties
-keep class com.google.firebase.firestore.PropertyName
-keep class com.google.firebase.firestore.ServerTimestamp
-keep class com.google.firebase.firestore.ThrowOnExtraProperties

# Keep all Firestore cloud models in com.example.data (CloudUserProfile,
# CloudCompanyWorkspace, CloudCompanyInvite, CloudCompanyMember, CloudEstimate,
# CloudActiveJob, CloudLineItem, CloudClient, CloudCompanyPriceBookItem,
# CloudCompanyRateLimit, CloudTemplate, CloudTemplateItem,
# CloudCompanyFinancialRecord, CloudJobReceipt, CloudChangeOrder, CloudJobPhoto)
# including no-arg / Kotlin default-argument constructors, fields, and getters/setters
# used by DocumentSnapshot.toObject() and QuerySnapshot.toObjects().
-keep class com.example.data.Cloud** { *; }
-keepclassmembers class com.example.data.Cloud** {
    <init>(...);
    <fields>;
    <methods>;
}

# Safety net for any future Firestore model annotated with @IgnoreExtraProperties
# or carrying Firestore field annotations anywhere in the app package.
-keep @com.google.firebase.firestore.IgnoreExtraProperties class com.example.** { *; }
-keepclassmembers class com.example.** {
    @com.google.firebase.firestore.DocumentId *;
    @com.google.firebase.firestore.ServerTimestamp *;
    @com.google.firebase.firestore.PropertyName *;
    @com.google.firebase.firestore.Exclude *;
}

# Keep Firestore value types referenced reflectively during document mapping.
-keep class com.google.firebase.Timestamp { *; }
-keep class com.google.firebase.firestore.GeoPoint { *; }
-keep class com.google.firebase.firestore.DocumentReference { *; }
-keep class com.google.firebase.firestore.FieldValue { *; }
-keep class com.google.firebase.firestore.Blob { *; }

# ------------------------------------------------------------------------------
# 3. Firebase Core, Auth, Storage, App Check, AI Logic & Credential Manager
# ------------------------------------------------------------------------------
# Keep Firebase ComponentRegistrar implementations discovered via manifest metadata.
-keep class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}

# Keep Firebase App Check provider factories (reCAPTCHA in release, debug in debug).
-keep class * implements com.google.firebase.appcheck.AppCheckProviderFactory { *; }
-keep class com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory { *; }
-keep class com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory { *; }

# AppCheckHelper resolves R.string.recaptcha_site_key dynamically via getIdentifier().
-keepclassmembers class com.example.R$string {
    public static int recaptcha_site_key;
}

# Keep Firebase Auth, Storage, and Firebase AI Logic reflective entry points & models.
-keep class com.google.firebase.auth.** { *; }
-keep class com.google.firebase.storage.** { *; }
-keep class com.google.firebase.ai.** { *; }

# Keep Jetpack Credential Manager providers & Google Identity Services models
# instantiated reflectively during Google Sign-In.
-keep class * implements androidx.credentials.CredentialProvider {
    <init>(android.content.Context);
}
-keep class com.google.android.libraries.identity.googleid.** { *; }

# ------------------------------------------------------------------------------
# 4. Room Database (JobSiteDatabase, KSP-Generated _Impl Classes, Entities & DAOs)
# ------------------------------------------------------------------------------
# Room instantiates JobSiteDatabase_Impl via Class.forName() from Room.databaseBuilder().
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
-keep @androidx.room.Database class * { *; }
-keep class com.example.data.*_Impl { *; }
-keep class com.example.data.*_Impl$* { *; }

# Keep Room @Entity data classes, @Dao interfaces/classes, and any @TypeConverter methods.
-keep @androidx.room.Entity class com.example.** { *; }
-keep @androidx.room.Dao class com.example.** { *; }
-keepclassmembers class com.example.** {
    @androidx.room.TypeConverter <methods>;
}

# Optional Room paging integration is not bundled; suppress benign R8 warnings if referenced.
-dontwarn androidx.room.paging.**
