# Project-specific R8 rules. Add keep rules here only when a release build proves they are needed.

# OkHttp optional TLS providers are not on Android.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# libtorrent4j: the native library calls into this JNI class by name, so it must not be renamed or removed.
-keep class org.libtorrent4j.swig.libtorrent_jni {*;}

# NewPipe Extractor (YouTube): the keep rules its README requires.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**

# Rhino (used by NewPipe Extractor) references desktop-JVM classes that Android does not have.
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

# ffmpeg-kit calls into native code by name.
-keep class com.arthenica.ffmpegkit.** { *; }
-keep class com.arthenica.smartexception.** { *; }
-dontwarn com.arthenica.**

# TEST: keep the browser and ad-blocking classes whole.
-keep class com.deeper.download.browser.** { *; }
-keep class com.deeper.download.core.** { *; }
