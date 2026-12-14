# yt-dlp engine (youtubedl-android) maps yt-dlp's JSON with Jackson via reflection.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
-dontwarn java.beans.**
-dontwarn org.w3c.dom.bootstrap.**
# Python and yt-dlp are unpacked with Apache Commons Compress / Commons IO, which use reflection.
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
