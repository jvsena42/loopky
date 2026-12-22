# R8 rules for the release build. A rule belongs here only when something is reached by name at
# runtime and its library ships no rule of its own.
#
# Stack traces: line numbers stay, source file names go. `docs/releasing.md` says how to retrace.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# JNA finds its own classes, Structure fields and Callback methods by name, from Java and from
# libjnidispatch.so. It refers to AWT, which Android does not have.
-keep class com.sun.jna.** { *; }
-dontwarn java.awt.**

# The UniFFI bindings: `UniffiLib` method names are the symbols JNA looks up in libpubkycore.so.
# Covers `RustlsInit` too, whose JNI symbol spells out its class and method.
-keep class uniffi.pubkycore.** { *; }

# Rust calls this over JNI, private members included. Without it every TLS handshake fails and the
# app says "You're offline".
-keep class org.rustls.platformverifier.** { *; }

# ML Kit builds its registrars by class name from the manifest. The rule the library ships keeps the
# class but not the constructor.
-keep class * implements com.google.firebase.components.ComponentRegistrar { void <init>(); }

# Play's review and update libraries refer to this compile-time annotation without shipping it.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite
