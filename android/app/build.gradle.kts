plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.jossephus.valet"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jossephus.valet"
        minSdk = 26
        targetSdk = 36

        val major = (System.getenv("VERSION_MAJOR")?.toIntOrNull() ?: 0)
        val minor = (System.getenv("VERSION_MINOR")?.toIntOrNull() ?: 1)
        val patch = (System.getenv("VERSION_PATCH")?.toIntOrNull() ?: 0)
        val releaseBase = major * 10_000 + minor * 100 + patch
        versionCode = System.getenv("VERSION_CODE")?.toIntOrNull() ?: (releaseBase * 1_000)
        versionName = System.getenv("VERSION_NAME") ?: "$major.$minor.$patch"

        // libvalet_jni.so is only built for arm64 (see zig-src/build.zig).
        ndk {
            abiFilters += (System.getenv("ANDROID_ABI_FILTERS") ?: "arm64-v8a").split(',').map { it.trim() }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val keystoreFile = file("key.jks")
            val keystorePassword = System.getenv("KEYSTORE_PASSWORD")
            val keyAliasEnv = System.getenv("KEY_ALIAS")
            val keyPasswordEnv = System.getenv("KEY_PASSWORD")

            if (keystorePassword != null && keyAliasEnv != null && keyPasswordEnv != null && keystoreFile.exists()) {
                storeFile = keystoreFile
                storePassword = keystorePassword
                keyAlias = keyAliasEnv
                keyPassword = keyPasswordEnv
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Without the CI keystore (local builds), sign with the debug key so
            // assembleRelease still produces an installable APK.
            val release = signingConfigs.getByName("release")
            signingConfig = if (release.storeFile != null) release else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
    androidResources {
        // Models are copied to filesDir on first run; storing them uncompressed
        // makes that a plain copy and avoids inflating 40 MB on every install.
        noCompress += listOf("tzf", "onnx", "tpar")
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

// The native library and models are produced outside Gradle (`make build`,
// `make models`); fail early with a pointer instead of crashing at runtime.
val checkNativeInputs by tasks.registering {
    val jni = file("src/main/jniLibs/arm64-v8a/libvalet_jni.so")
    val model = file("src/main/assets/models/am.tzf")
    doLast {
        if (!jni.exists()) throw GradleException("Missing ${jni.path}: run `make build` first")
        if (!model.exists()) throw GradleException("Missing ${model.path}: run `make models` first")
    }
}
tasks.named("preBuild") { dependsOn(checkNativeInputs) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.savedstate.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
