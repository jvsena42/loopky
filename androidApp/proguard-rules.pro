# R8 rules for the release build. A rule belongs here only when something is reached by name at
# runtime and its library ships no rule of its own.
#
# Stack traces: line numbers stay, source file names go. `docs/releasing.md` says how to retrace.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The rules for JNA and the UniFFI bindings come with `pubky-core-ffi-android`. This class is ours, and
# its JNI symbol spells out its class and method.
-keep class uniffi.pubkycore.RustlsInit { *; }

# Rust calls this over JNI, private members included. Without it every TLS handshake fails and the
# app says "You're offline".
-keep class org.rustls.platformverifier.** { *; }

# ML Kit builds its registrars by class name from the manifest. The rule the library ships keeps the
# class but not the constructor.
-keep class * implements com.google.firebase.components.ComponentRegistrar { void <init>(); }

# Play's review and update libraries refer to this compile-time annotation without shipping it.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite
