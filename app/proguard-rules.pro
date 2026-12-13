# Keep Moshi generated/reflective adapters and NovaSwarm models
-keepattributes Signature, *Annotation*, EnclosingMethod, InnerClasses
-keep class io.novaswarm.mobile.model.** { *; }
-keep class com.squareup.moshi.** { *; }

# BouncyCastle Ed25519
-dontwarn org.bouncycastle.**
-keep class org.bouncycastle.crypto.params.Ed25519* { *; }
-keep class org.bouncycastle.crypto.signers.Ed25519Signer { *; }
-keep class org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator { *; }

# OkHttp / Retrofit
-dontwarn okhttp3.**
-dontwarn okio.**
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
