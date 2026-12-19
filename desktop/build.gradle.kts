import java.util.Properties
import java.net.URI
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.2.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.21"
    id("org.jetbrains.compose") version "1.9.3"
}
kotlin { jvmToolchain(21) }

// Both players compile the same non-Android source, without modifying the mobile project.
val sharedCore by tasks.registering(Sync::class) {
    from("../app/src/main/java/com/example/nickbar") {
        include("MixPlan.kt", "Fft.kt")
    }
    into(layout.buildDirectory.dir("generated/nickbar-core/com/example/nickbar"))
}
kotlin.sourceSets.named("main") {
    kotlin.srcDir(layout.buildDirectory.dir("generated/nickbar-core"))
}
tasks.named("compileKotlin") { dependsOn(sharedCore) }
tasks.named<org.gradle.language.jvm.tasks.ProcessResources>("processResources") {
    from("../app/src/main/assets/studio") { into("studio") }
    from("../app/src/main/res/drawable-nodpi/soundcloud_logo.png")
    // Only public service origins, plus the deliberately public Supabase publishable key; never private credentials, are copied into desktop resources.
    val origins = Properties().also { props ->
        file("../gradle.properties").inputStream().use { props.load(it) }
    }
    val generated = layout.buildDirectory.file("generated/desktop-services.properties")
    val keys = listOf("nickbarStoriesUrl", "nickbarSoundCloudUrl", "nickbarRankingUrl", "nickbarRankingAuthUrl")
    inputs.file("../gradle.properties")
    doFirst {
        val publicProps = Properties()
        keys.forEach { key ->
            val value = origins.getProperty(key, "").trim().trimEnd('/')
            val uri = runCatching { URI(value) }.getOrNull()
            if (uri?.scheme == "https" && uri.host != null && uri.userInfo == null &&
                uri.rawQuery == null && uri.rawFragment == null && uri.path.isNullOrEmpty() && uri.port == -1) {
                publicProps.setProperty(key, value)
            }
        }
        val publicKey = origins.getProperty("nickbarRankingAuthKey", "").trim()
        if (publicKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]{10,200}"))) publicProps.setProperty("nickbarRankingAuthKey", publicKey)
        generated.get().asFile.apply { parentFile.mkdirs(); outputStream().use { publicProps.store(it, null) } }
    }
    from(generated)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("net.jthink:jaudiotagger:3.0.1")
    implementation("org.json:json:20240303")
    implementation("org.yaml:snakeyaml:2.4")
    implementation("net.java.dev.jna:jna:5.17.0")
    implementation("org.bytedeco:ffmpeg:8.0.1-1.5.13")
    val nativeId = when {
        System.getProperty("os.name").startsWith("Windows", true) -> "windows-x86_64"
        System.getProperty("os.name").startsWith("Mac", true) -> if (System.getProperty("os.arch") == "aarch64") "macosx-arm64" else "macosx-x86_64"
        else -> if (System.getProperty("os.arch") == "aarch64") "linux-arm64" else "linux-x86_64"
    }
    runtimeOnly("org.bytedeco:ffmpeg:8.0.1-1.5.13:$nativeId")
    runtimeOnly("org.bytedeco:javacpp:1.5.13:$nativeId")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
}
compose.desktop {
    application {
        mainClass = "com.example.nickbar.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "NickBar"
            packageVersion = "0.1.0"
            windows { iconFile.set(project.file("src/main/resources/nickbar-icon.ico")) }
            modules("java.desktop", "java.prefs", "java.logging", "java.management", "jdk.unsupported", "java.net.http", "java.naming", "java.xml", "jdk.crypto.ec", "jdk.httpserver")
        }
    }
}
