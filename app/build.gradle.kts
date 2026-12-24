
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.licensee)
}

// Reset the Touch revision on a new server base. Android's installation counter never resets.
val productVersion = "1.12.0-001"
val installationCode = 101100103

// Production keys stay outside the checkout. Without credentials release artifacts stay unsigned.
val releaseKeystore = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
val releaseStorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
val releaseAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull
val signingInputs = listOf(releaseKeystore, releaseStorePassword, releaseAlias, releaseKeyPassword)
require(signingInputs.all { it == null } || signingInputs.all { !it.isNullOrBlank() }) {
    "Set all four Android signing variables or omit them for unsigned release builds."
}

android {
    namespace = "app.torsher.androidtv"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "local.torsher.touch"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Ниже 24 нет androidx.webkit
        minSdk = 24
        // 37 требует запрашивать доступ к локальной сети (ACCESS_LOCAL_NETWORK)
        targetSdk = 36
        versionName = productVersion
        versionCode = installationCode
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = releaseStorePassword
                keyAlias = releaseAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            // Instrumented tests must never run with a viewer's Preview cookies or history.
            applicationIdSuffix = ".debug"
        }
        create("preview") {
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += listOf("debug")
        }
        create("tvPreview") {
            initWith(getByName("preview"))
            applicationIdSuffix = ".tv"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Test TV-only components in the isolated debug package. Keep them out of mobile APKs.
    for (variant in listOf("debug", "tvPreview")) {
        sourceSets.getByName(variant).kotlin.directories.add("src/tvPlayback/java")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
        localeFilters += setOf("en", "ru", "zh-rCN")
    }
    // Language changes must work offline, including on an install from an app bundle.
    bundle.language.enableSplit = false

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        // targetSdk 36 осознанно (см. defaultConfig); баннер ТВ рисуется только в xhdpi
        disable += setOf("OldTargetApi", "IconMissingDensityFolder")
        // «Вышла новая версия» зависит от дня запуска, а не от кода: с
        // warningsAsErrors такие проверки роняют CI без единой правки
        disable += setOf("AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
        warningsAsErrors = true
    }
}

// Bundle only the reviewed text, never the project directory or a remote page.
abstract class BundleNotice : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val notice: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE)
    abstract val englishNotice: RegularFileProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction fun bundle() {
        notice.get().asFile.copyTo(assets.file("privacy.md").get().asFile, overwrite = true)
        englishNotice.get().asFile.copyTo(assets.file("privacy-en.md").get().asFile, overwrite = true)
    }
}

val noticeFile = rootProject.layout.projectDirectory.file("PRIVACY.md")
val englishNoticeFile = rootProject.layout.projectDirectory.file("docs/privacy-en.md")
androidComponents.onVariants { variant ->
    val bundle = tasks.register<BundleNotice>("bundle${variant.name.replaceFirstChar { it.uppercase() }}Notice") {
        notice.set(noticeFile)
        englishNotice.set(englishNoticeFile)
    }
    variant.sources.assets?.addGeneratedSourceDirectory(bundle, BundleNotice::assets)
}

// Список библиотек APK с их лицензиями генерируется в assets/licenses/artifacts.json, а тексты
// лицензий и NOTICE лежат рядом в src/main/assets/licenses. Разрешена только Apache-2.0:
// зависимость под другой лицензией валит сборку, пока её текст не добавлен туда же
licensee {
    allow("Apache-2.0")
    bundleAndroidAsset = true
    androidAssetReportPath = "licenses/artifacts.json"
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

    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // org.json в android.jar — заглушки; в JVM-тестах нужна настоящая реализация
    testImplementation(libs.json)
}

tasks.withType<Test>().configureEach {
    val reportsDir = layout.buildDirectory.dir("reports/visual/$name")
    outputs.dir(reportsDir)
    systemProperty("visual.reportDir", project.relativePath(reportsDir))
}
