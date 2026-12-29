plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "dev.atvrelay.tv"
    compileSdk { version = release(37) { minorApiLevel = 0 } }
    defaultConfig {
        applicationId = "dev.atvrelay.tv"
        minSdk = 26
        targetSdk = 36
        versionCode = 11
        versionName = "0.1.10-dev"
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    packaging {
        // Compress the four native player builds in the universal APK. Android
        // extracts only the device's matching ABI during installation.
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/INDEX.LIST","META-INF/DEPENDENCIES","META-INF/io.netty.versions.properties","META-INF/AL2.0","META-INF/LGPL2.1","META-INF/LICENSE*","META-INF/NOTICE*")
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":protocol"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.webkit:webkit:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
    listOf("exoplayer", "exoplayer-hls", "exoplayer-dash", "ui", "datasource-okhttp", "session").forEach {
        implementation("androidx.media3:media3-$it:1.8.0")
    }
    implementation("dev.jdtech.mpv:libmpv:1.1.0")
}

tasks.withType<Test>().configureEach {
    inputs.property("browserIntegration", providers.environmentVariable("ATV_BROWSER_TEST").orElse("0"))
    inputs.files("src/main/assets", "../tools/browser-test.py", "../tools/embedded_test.py")
}
