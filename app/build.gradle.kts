plugins { id("com.android.application") }

android {
    namespace = "com.akash.dot"
    compileSdk = 37
    testOptions.unitTests.isIncludeAndroidResources = true
    // Keep APK signature block clean of Play dependency metadata.
    dependenciesInfo { includeInApk = false }
    defaultConfig {
        applicationId = "com.akash.dot"
        minSdk = 33
        targetSdk = 37
        versionCode = 23
        versionName = "3.6.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    sourceSets.named("main") {
        java.directories.add("../kernel/service/src")
        kotlin.directories.add("../kernel/service/src")
        assets.directories.add("../kernel/runtime")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    val releaseStore = providers.environmentVariable("DOT_KEYSTORE").orNull
    if (releaseStore != null) {
        signingConfigs.create("release") {
            storeFile = file(releaseStore)
            storePassword = providers.environmentVariable("DOT_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("DOT_KEY_ALIAS").orElse("dot").get()
            keyPassword = providers.environmentVariable("DOT_KEY_PASSWORD")
                .orElse(providers.environmentVariable("DOT_KEYSTORE_PASSWORD")).get()
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (releaseStore != null) signingConfig = signingConfigs.getByName("release")
        }
        debug { applicationIdSuffix = ".debug" }
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.activity:activity:1.13.0")
    implementation("androidx.core:core:1.16.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}

// Package the pinned engines and models with both variants. No runtime downloads.
val tinyOutput = layout.buildDirectory.dir("tinyasr")
val prepareTinySpeech = tasks.register<Exec>("prepareTinySpeech") {
    inputs.dir(rootProject.file("native"))
    outputs.dirs(tinyOutput.map { it.dir("assets") }, tinyOutput.map { it.dir("jni") })
    commandLine("bash", rootProject.file("native/build.sh").absolutePath)
}
android.sourceSets.named("main") {
    assets.directories.add("build/tinyasr/assets")
    jniLibs.directories.add("build/tinyasr/jni")
}
tasks.named("preBuild") { dependsOn(prepareTinySpeech) }
