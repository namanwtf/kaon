plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 64-bit and 32-bit ARM phones and x86_64 emulators. The release build is split per ABI (plus a universal APK)
// with -Pkaon.splitAbis=true, so a phone only downloads the native libraries it can use.
val kaonAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val splitAbis = project.findProperty("kaon.splitAbis")?.toString() == "true"

android {
    namespace = "io.github.namanwtf.kaon"
    compileSdk = 37

    splits {
        abi {
            isEnable = splitAbis
            reset()
            include(*kaonAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    defaultConfig {
        applicationId = "io.github.namanwtf.kaon"
        minSdk = 26
        targetSdk = 37
        versionCode = 100
        versionName = "0.1.0-dev"
        if (!splitAbis) {
            ndk { abiFilters += kaonAbis }
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Release signing: the CI release job writes the keystore to the runner's temp dir and passes
    // its location and passwords through these environment variables. Nothing is stored in the repo.
    signingConfigs {
        val ksFile = System.getenv("KAON_RELEASE_KEYSTORE_FILE")
        if (!ksFile.isNullOrEmpty()) {
            create("kaonRelease") {
                storeFile = file(ksFile)
                storePassword = System.getenv("KAON_RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KAON_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("KAON_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("kaonRelease")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
    }
}

dependencies {
    implementation(project(":prediction"))
    implementation(project(":gestures"))
    implementation(project(":voicecleanup"))

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.datastore:datastore-preferences:1.3.0")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}
