# Safe Optimization Configuration (No Aggressive Class Repackaging/Minification Crashes)
-allowaccessmodification
-optimizationpasses 3

# Keep AndroidManifest entry points & framework components
-keep public class * extends android.app.Activity {
    public <init>();
}
-keep public class * extends android.app.Application {
    public <init>();
}
-keep public class * extends android.app.Service {
    public <init>();
}
-keep public class * extends android.content.BroadcastReceiver {
    public <init>();
}
-keep public class * extends android.content.ContentProvider {
    public <init>();
}

# Preserve auth gate activity name and @Keep Firestore/reflection models; allow R8 to obfuscate internal engine & security classes
-keep class com.my.apk.WorkSelectorActivity { *; }
-keep @androidx.annotation.Keep class com.my.apk.** { *; }
-keepclassmembers @androidx.annotation.Keep class com.my.apk.** { *; }

# Preserve WebView, JavascriptInterface & AndroidX callbacks
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keepattributes JavascriptInterface, *Annotation*, Signature, InnerClasses, EnclosingMethod

# Firestore reflection serialization
-keepclassmembers class * {
    @com.google.firebase.firestore.PropertyName <methods>;
    @com.google.firebase.firestore.PropertyName <fields>;
}

# OkHttp / Okio / Conscrypt rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Firebase & Google Play Services
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**
-dontwarn kotlinx.coroutines.**
-dontwarn androidx.credentials.**
-dontwarn com.google.android.libraries.identity.googleid.**