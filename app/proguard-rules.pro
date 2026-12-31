# Keep AGSL shader strings & backdrop engine
-keep class com.kyant.backdrop.** { *; }
-keep class com.kyant.shapes.** { *; }
-dontwarn com.kyant.**

# ZXing
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Services referenced from manifest are kept automatically.
# Keep JSON model field names used via reflection-free org.json (no rules needed).
