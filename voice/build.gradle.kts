// Kaon Voice: the older, optional dictation add-on (a separate APK with the speech model bundled). From 0.1.7 the keyboard has
// voice typing built in (the same engine, :voiceengine, with the model downloaded on the first use); the add-on keeps working
// for people who already have it and is still built. This module has RECORD_AUDIO and no INTERNET. See docs/VOICE.md.
plugins {
    id("com.android.application")
}

// 64-bit and 32-bit ARM phones and x86_64 emulators, split per ABI in release builds like the keyboard.
// -Pkaon.abis=x86_64 (comma separated) narrows the native build, e.g. for a quick CI check.
val kaonAbis = (project.findProperty("kaon.abis") as String?)
    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
    ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val splitAbis = project.hasProperty("kaon.splitAbis")

// The whisper.cpp release the submodule in third_party/whisper.cpp is pinned to (shown in the app's About line).
val whisperCppTag = "v1.9.6"

android {
    namespace = "io.github.namanwtf.kaon.voice"
    // No "dependency metadata" block in the APK's signature (docs/UPDATES.md, "F-Droid"): it is a blob encrypted with a key of
    // Google Play's, which F-Droid's scanner refuses and nobody else can read. The APK's contents and behaviour are the same.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    compileSdk = 37
    // the native library comes from :voiceengine; the NDK is still named here so that packaging can strip its debug symbols
    ndkVersion = "28.0.13004108"

    splits {
        abi {
            isEnable = splitAbis
            reset()
            include(*kaonAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    defaultConfig {
        applicationId = "io.github.namanwtf.kaon.voice"
        minSdk = 26
        targetSdk = 37
        versionCode = 137
        versionName = "0.1.37"
        if (!splitAbis) {
            ndk { abiFilters += kaonAbis }
        }
        buildConfigField("String", "WHISPER_CPP_TAG", "\"$whisperCppTag\"")
    }

    // Release signing: same keystore and environment variables as the keyboard (see .github/workflows/release.yml).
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
        buildConfig = true
    }

    // The model files are loaded straight from the APK; compressing them would only slow loading down.
    androidResources {
        noCompress += listOf("bin")
    }

    // Files the libraries carry for build tools only (the keyboard leaves them out too, see app/build.gradle.kts): the AndroidX
    // version stamps, Kotlin's builtins tables (for kotlin-reflect, not used) and the coroutines debug agent's probes.
    packaging {
        resources {
            excludes += setOf("/META-INF/*.version", "/kotlin/**.kotlin_builtins", "/DebugProbesKt.bin")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
    }
}

// tools/voice/models.sha256 (the pinned model hashes) is also packaged as an asset so the app can recognise
// a model file the user imports. The model binaries themselves are fetched by tools/voice/fetch_models.sh
// into src/main/assets/models/ and are never committed.
abstract class CopyModelPins : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val pins: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val models = outputDir.get().asFile.resolve("models")
        models.mkdirs()
        pins.get().asFile.copyTo(models.resolve("models.sha256"), overwrite = true)
    }
}

val copyModelPins = tasks.register<CopyModelPins>("copyModelPins") {
    pins.set(rootProject.layout.projectDirectory.file("tools/voice/models.sha256"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyModelPins, CopyModelPins::outputDir)
    }
}

dependencies {
    implementation(project(":voiceclient"))
    implementation(project(":voicecleanup"))
    implementation(project(":voiceengine")) // whisper.cpp (JNI), voice activity, microphone, the dictation session

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
}
