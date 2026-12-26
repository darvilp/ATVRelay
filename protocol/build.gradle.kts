plugins { id("com.android.library"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "dev.atvrelay.protocol"
    compileSdk = 36
    defaultConfig { minSdk = 26 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    api("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    api("io.ktor:ktor-server-netty:3.6.3") {
        // Ktor pulls in desktop QUIC binaries. Both Android servers use HTTP/1.1.
        exclude(group = "io.netty", module = "netty-codec-native-quic")
    }
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    api("com.google.zxing:core:3.5.3")
    api("androidx.core:core-ktx:1.16.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
