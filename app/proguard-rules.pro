# Project-specific R8 rules. Add keep rules here only when a release build proves they are needed.

# OkHttp optional TLS providers are not on Android.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# libtorrent4j: the native library calls into this JNI class by name, so it must not be renamed or removed.
-keep class org.libtorrent4j.swig.libtorrent_jni {*;}
