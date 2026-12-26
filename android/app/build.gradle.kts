plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.bysmuth"
    compileSdk = 36
    buildToolsVersion = "35.0.1"
    defaultConfig {
        applicationId = "app.bysmuth"     // can still change, but not after the first store release
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        // The release build's speed, with the test signature and the USB driver from src/debug. For measuring only.
        create("measure") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    sourceSets["measure"].run { manifest.srcFile("src/debug/AndroidManifest.xml"); kotlin.srcDir("src/debug/java") }
    // Spotify only reaches the private builds. The store's gets empty stand-ins, and no internet access.
    for (name in listOf("debug", "measure")) sourceSets[name].kotlin.srcDir("src/spotify/java")
    sourceSets["release"].kotlin.srcDir("src/store/java")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    implementation(project(":ui-glass"))
    implementation(project(":library"))
    implementation(project(":player"))
    implementation(project(":lyrics"))
    debugImplementation(project(":spotify"))
    "measureImplementation"(project(":spotify"))
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
}
