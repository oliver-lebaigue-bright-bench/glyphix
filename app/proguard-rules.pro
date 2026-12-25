-keep class com.nothing.ketchum.** { *; }
-dontwarn com.nothing.ketchum.**
-keep class com.nothing.thirdparty.** { *; }
-dontwarn com.nothing.thirdparty.**

# Keep models for Firebase Realtime Database
-keep class com.glyphix.app.model.** { *; }
-keepclassmembers class com.glyphix.app.model.** {
    <init>(...);
    private <fields>;
    public <fields>;
}
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn javax.script.ScriptEngineFactory


# Rhino's optional desktop JavaBeans-to-JSON bridge is never selected by the
# Android runtime (class access denied, safe standard objects, no BEAN converter).
# Keep the normal Android direct runtime; do not broadly suppress missing classes.
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor

# JNI entrypoints for the optional native projectM Worlds preview.
-keep class com.glyphix.app.logic.worlds.ProjectMPreview {
    native <methods>;
}

# Optional local model backend is discovered only when its explicit build flag is enabled.
-keep class com.glyphix.app.logic.localai.LiteRtLocalAiBackend { *; }
