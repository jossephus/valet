# Preserve line numbers for crash reports
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# === JNI: native method names must match the Zig exports ===
-keepclasseswithmembernames class com.jossephus.valet.service.asr.NativeAsrBridge {
    native <methods>;
}

# === Kotlin coroutines ===
-dontwarn kotlinx.coroutines.**

# === Serialization ===
-keepattributes *Annotation*, Signature, ExceptionHandler
