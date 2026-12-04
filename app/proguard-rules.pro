# Release (R8) keep rules for Marksy. Room, WorkManager, OkHttp, ML Kit and zxing ship their own consumer rules;
# manifest components (activities, services, receivers) are kept by AAPT. The app parses JSON by hand with org.json
# and uses no reflection of its own, so its models need no keep rules.

# MediaPipe LLM inference (Gemma): native code calls back into these Java classes by name. GUESS: not verified on a device.
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.mediapipe.**

# MediaPipe's protobuf-lite messages are read reflectively by field name. GUESS: not verified on a device.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }

# Readable stack traces in crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
