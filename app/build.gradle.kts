import java.net.URI

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// A integração com o Discord só liga se o SDK estiver em app/libs/
val discordAar = file("libs/discord_partner_sdk.aar")
val hasDiscord = discordAar.exists()

val githubUpdates = providers.gradleProperty("nickbarGithubUpdates").orElse("true").get().toBooleanStrict()

val useExternalLyrics = providers.gradleProperty("nickbarUseExternalLyrics").orElse("true").get().toBooleanStrict()

fun rankingOrigin(property: String): String {
    val value = providers.gradleProperty(property).orElse("").get().trim().trimEnd('/')
    if (value.isNotEmpty()) {
        val uri = URI(value)
        require(uri.scheme == "https" && uri.host != null && uri.rawPath.isEmpty() &&
            uri.userInfo == null && uri.rawQuery == null && uri.rawFragment == null &&
            uri.port == -1 && uri.rawAuthority == uri.host) {
            "$property deve conter apenas a origem HTTPS."
        }
    }
    return value
}

val soundCloudUrl = rankingOrigin("nickbarSoundCloudUrl")
val storiesUrl = rankingOrigin("nickbarStoriesUrl")
val rankingUrl = rankingOrigin("nickbarRankingUrl")
val rankingAuthUrl = rankingOrigin("nickbarRankingAuthUrl")
val rankingAuthKey = providers.gradleProperty("nickbarRankingAuthKey").orElse("").get().trim()
require(rankingAuthKey.isEmpty() || rankingAuthKey.matches(Regex("sb_publishable_[A-Za-z0-9_-]+"))) {
    "nickbarRankingAuthKey deve ser uma chave sb_p ublishable_."
}

android {
    namespace = "com.example.nickbar"
    compileSdk = 35

    if (githubUpdates) {
        sourceSets["debug"].manifest.srcFile("src/githubUpdate/AndroidManifest.xml")
        sourceSets["release"].manifest.srcFile("src/githubUpdate/AndroidManifest.xml")
    }

    defaultConfig {
        applicationId = "com.example.nickbar"
        minSdk = 30
        targetSdk = 35
        versionCode = 20300
        versionName = "0.2.3"
        buildConfigField("String", "SOUNDCLOUD_URL", "\"$soundCloudUrl\"")
        buildConfigField("boolean", "GITHUB_UPDATES", githubUpdates.toString())
        buildConfigField("String", "STORIES_URL", "\"$storiesUrl\"")
        buildConfigField("String", "RANKING_URL", "\"$rankingUrl\"")
        buildConfigField("String", "RANKING_AUTH_URL", "\"$rankingAuthUrl\"")
        buildConfigField("String", "RANKING_AUTH_KEY", "\"$rankingAuthKey\"")
        buildConfigField("boolean", "USE_EXTERNAL_LYRICS", useExternalLyrics.toString())

        if (hasDiscord) {
            ndk { abiFilters += listOf("arm64-v8a") }
            externalNativeBuild { cmake { cppFlags += "-std=c++17" } }
        }
    }

    buildTypes {
        release {
            // versão otimizada: bem mais rápida e leve que a de depuração
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }

    if (hasDiscord) {
        packaging { jniLibs { pickFirsts += "**/libdiscord_partner_sdk.so" } }
        externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    }
}

dependencies {
    implementation("org.yaml:snakeyaml:2.4")
    implementation("net.jthink:jaudiotagger:3.0.1")
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    if (hasDiscord) {
        implementation(files("libs/discord_partner_sdk.aar"))
    }
}
