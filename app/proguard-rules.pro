# OkHttp ships consumer rules, but these keep R8 quiet about optional TLS providers.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Tink (used by androidx.security:security-crypto) relies on its bundled consumer rules.
# If a release build ever reports a crypto class-not-found at runtime, add:
# -keep class com.google.crypto.tink.** { *; }
