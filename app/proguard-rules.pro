# Código nativo do Discord: nomes das funções JNI não podem ser trocados
-keep class com.example.nickbar.DiscordPresence { *; }
-keepclasseswithmembernames class * { native <methods>; }

# SDK do Discord (chamado por reflexão)
-keep class com.discord.** { *; }
-dontwarn com.discord.**

# Media3 / Guava
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**

# O editor usa a implementação AndroidArtwork; as classes gráficas Java SE são opcionais.
-dontwarn java.awt.**
-dontwarn javax.imageio.**

# Studio calls these methods from its bundled WebView.
-keepclassmembers class com.example.nickbar.StudioPage$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
