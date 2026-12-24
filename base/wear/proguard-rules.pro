# Rhino (the extensions' JavaScript engine, run on the watch too): reflection of its engine.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn java.lang.instrument.**
-keepclassmembers @kotlinx.serialization.Serializable class ** { *; }
-dontwarn jdk.dynalink.**

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Strip verbose logs and Kotlin parameter null-check string constants in release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
}
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    public static void checkNotNullParameter(java.lang.Object, java.lang.String);
    public static void checkParameterIsNotNull(java.lang.Object, java.lang.String);
}
