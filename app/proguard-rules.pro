# Project-specific R8 rules. Add keep rules here only when a release build proves they are needed.

# OkHttp optional TLS providers are not on Android.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
