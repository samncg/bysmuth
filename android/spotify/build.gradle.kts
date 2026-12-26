import java.util.Properties

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

// The app's public name at Spotify. It isn't secret, but it belongs to one developer account, so it stays out of the source.
val clientId = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties")).asText
    .map { Properties().apply { load(it.reader()) }.getProperty("spotify.clientId").orEmpty().trim() }.orElse("")

android {
    namespace = "app.bysmuth.spotify"
    compileSdk = 36
    buildToolsVersion = "35.0.1"
    defaultConfig {
        minSdk = 29
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "CLIENT_ID", "\"${clientId.get()}\"")
    }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    implementation("com.spotify.android:app-remote:0.8.0")
    implementation(libs.core.ktx)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
