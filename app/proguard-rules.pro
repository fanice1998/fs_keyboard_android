# Preserve all classes and member names that declare native methods
-keepclasseswithmembernames class * {
    native <methods>;
}

# ONNX Runtime
-keep class ai.onnxruntime.** { *; }
