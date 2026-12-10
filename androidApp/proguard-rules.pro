# Proguard rules
-dontwarn coil3.compose.EqualityDelegate
-dontwarn coil3.**

# --- Kotlin serialization / Supabase models (reflection-free but keep generated serializers) ---
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, RuntimeVisibleAnnotations
-keep,includedescriptorclasses class com.nephclick.eyefield.**$$serializer { *; }
-keepclassmembers class com.nephclick.eyefield.** { *** Companion; }
-keepclasseswithmembers class com.nephclick.eyefield.** { kotlinx.serialization.KSerializer serializer(...); }
-keep class com.nephclick.eyefield.models.** { *; }
-keep class kotlin.Metadata { *; }

# --- Voyager navigation (screens are looked up by class name) ---
-keep class * implements cafe.adriel.voyager.core.screen.Screen { <init>(...); *; }
-keep class * extends cafe.adriel.voyager.core.screen.Screen { <init>(...); *; }
-keep class cafe.adriel.voyager.** { *; }
-dontwarn cafe.adriel.voyager.**
-keep class com.nephclick.eyefield.ui.** { <init>(...); *; }

# --- Java serialization for Voyager screens & models ---
-keepnames class * implements java.io.Serializable
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# --- Ktor / Supabase / Kotlinx Serialization & Datetime ---
-keep class io.ktor.** { *; }
-keep class io.github.jan.supabase.** { *; }
-keep class kotlinx.datetime.** { *; }
-keep class kotlinx.serialization.** { *; }
-keep class com.russhwolf.settings.** { *; }
-keep class androidx.browser.customtabs.** { *; }
-keep class androidx.credentials.** { *; }
-keep class com.google.android.gms.auth.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn androidx.credentials.**
-dontwarn com.google.android.libraries.identity.googleid.**
-keep,includedescriptorclasses class io.github.jan.supabase.**$$serializer { *; }
-keepclassmembers class io.github.jan.supabase.** { *** Companion; }
-keepclasseswithmembers class io.github.jan.supabase.** { kotlinx.serialization.KSerializer serializer(...); }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**

# --- Agora RTC (calls) ---
-keep class io.agora.** { *; }
-dontwarn io.agora.**

# --- Firebase messaging services/activities used by call wakeup ---
-keep class com.nephclick.eyefield.MyFirebaseMessagingService { *; }
-keep class com.nephclick.eyefield.services.** { *; }
-keep class com.nephclick.eyefield.ui.IncomingCallActivity { *; }
