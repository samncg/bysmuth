plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "app.bysmuth.player"
    compileSdk = 36
    buildToolsVersion = "35.0.1"
    defaultConfig { minSdk = 29 }
    testOptions { unitTests.isReturnDefaultValues = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

dependencies {
    testImplementation("junit:junit:4.13.2")
    implementation(project(":library"))
    implementation(libs.core.ktx)
    implementation(libs.media3.exoplayer)
    api(libs.media3.session)
}
