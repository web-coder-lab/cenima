plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val configuredServerUrl = providers.gradleProperty("serverUrl")
    .orElse(providers.environmentVariable("SERVER_URL"))
    .getOrElse("")
    .trim()
    .trimEnd('/')
val escapedServerUrl = configuredServerUrl.replace("\\", "\\\\").replace("\"", "\\\"")
android {
    namespace = "com.family.cinema"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.family.cinema"
        minSdk = 24
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.0"
        buildConfigField("String", "SERVER_URL", "\"$escapedServerUrl\"")
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("io.getstream:stream-webrtc-android:1.3.5")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.socket:socket.io-client:2.1.1") { exclude(group = "org.json", module = "json") }
}
