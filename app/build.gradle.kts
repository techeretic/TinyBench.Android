import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// For Google Play only: a .properties file outside the repo names the upload key. See docs/RELEASE.md.
val uploadKey = System.getenv("TINYBENCH_ANDROID_SIGNING")?.let { path -> Properties().apply { file(path).inputStream().use { load(it) } } }

android {
    testOptions {
        animationsDisabled = true
        // Each class of tests on its own core.
        unitTests.all { it.maxParallelForks = 8 }
    }
    // The models that people download are only in the tests. scripts/get-models.ps1 gets them.
    sourceSets.getByName("androidTest").assets.directories.add(rootProject.file("build/models").path)
    namespace = "tools.tinybench.android"
    compileSdk = 36
    buildToolsVersion = "36.1.0"

    defaultConfig {
        applicationId = "tools.tinybench.android"
        minSdk = 29
        targetSdk = 36
        versionCode = System.getenv("BUILD_NUMBER")?.toInt() ?: 1
        versionName = "0.9.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    uploadKey?.let { key ->
        signingConfigs.create("upload") {
            storeFile = file(key.getProperty("storeFile"))
            storePassword = key.getProperty("storePassword")
            keyAlias = key.getProperty("keyAlias")
            keyPassword = key.getProperty("keyPassword")
        }
    }
    // Google Play would leave out the languages a phone doesn't use, and the app can't go online to get them later.
    bundle { language { enableSplit = false } }
    buildTypes {
        release {
            uploadKey?.let { signingConfig = signingConfigs.getByName("upload") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The languages of the app. Without this, the parts from Android would speak many more.
    androidResources { localeFilters += listOf("en", "es", "pt", "pt-rBR", "fr", "de") }
    buildFeatures { compose = true; buildConfig = true }
    // ImpliedQuantity: in French and Portuguese, "one" is for 0 as well. These texts are only shown for 1 or more.
    // Newer versions need a newer SDK than this project uses. See CLAUDE.md.
    lint { warningsAsErrors = true; disable += listOf("ImpliedQuantity", "GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "OldTargetApi") }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.12.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    // From 1.29 on it reports usage and asks for internet permission. See docs/PARITY.md.
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.28.0")
    // PdfBox asks for 1.72, which has known holes.
    constraints {
        for (part in listOf("bcprov", "bcpkix", "bcutil")) implementation("org.bouncycastle:$part-jdk15to18:1.87")
    }

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.12.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
