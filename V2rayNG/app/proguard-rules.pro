# ============ PattNG-7Plus R8 rules ============

# --- gomobile JNI bindings (libgojni): go.Seq transport + generated libv2ray bindings.
# R8 must not rename or strip these: JNI registration and Seq reflection depend on exact names.
-keep class go.** { *; }
-keep class libv2ray.** { *; }
-keepclasseswithmembernames class * { native <methods>; }

# --- gomobile bind uses reflection over Object methods in proxies
-keepclassmembers class * extends go.Seq.Proxy { *; }

# --- MMKV (native library + multi-process)
-keep class com.tencent.mmkv.** { *; }

# --- Gson: profiles / subscriptions / API responses are (de)serialized by reflection.
-keep class com.v2ray.ang.dto.** { *; }
-keepattributes Signature, *Annotation*, EnclosingMethod, InnerClasses
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keep class com.google.gson.internal.** { *; }

# --- enums serialized by name (Gson + stored strings in MMKV)
-keepclassmembers enum com.v2ray.ang.** {
    values();
    valueOf(java.lang.String);
    <fields>;
}

# --- silence unverifiable references in bundled libs
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.naming.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn kotlinx.coroutines.debug.**
-dontwarn org.joml.**
