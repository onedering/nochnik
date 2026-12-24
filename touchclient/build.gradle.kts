plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.compose)
}

// Reuse the mobile Touch implementation. Only its launch entry point belongs to Nightlight.
android {
    namespace = "app.torsher.androidtv"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
        buildConfigField("String", "VERSION_NAME", "\"1.12.0-001\"")
        buildConfigField("int", "VERSION_CODE", "101100103")
    }
    val mainSources: com.android.build.api.dsl.AndroidSourceSet = sourceSets.getByName("main")
    with(mainSources) {
        kotlin.directories.add("../app/src/main/java")
        res.directories.add("../app/src/main/res")
        assets.directories.add("../app/src/main/assets")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.webkit)
    implementation(libs.kotlinx.coroutines.android)
}
