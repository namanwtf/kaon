// The offline dictation engine: whisper.cpp (JNI, native library libkaonwhisper.so), voice-activity detection, the
// microphone capture and the dictation session. An Android library used by two apps: the keyboard (:app, voice typing built
// in, model downloaded on the first use) and the older separate add-on (:voice, model bundled). No permission and no network
// code here: the app that uses it declares RECORD_AUDIO. See docs/VOICE.md.
plugins {
    id("com.android.library")
}

// 64-bit and 32-bit ARM phones and x86_64 emulators: the ABIs both apps ship. -Pkaon.abis=x86_64 (comma separated) narrows
// the native build, e.g. for a quick CI check on an emulator.
val kaonAbis = (project.findProperty("kaon.abis") as String?)
    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
    ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")

android {
    namespace = "io.github.namanwtf.kaon.voiceengine"
    compileSdk = 37
    ndkVersion = "28.0.13004108"

    defaultConfig {
        minSdk = 26
        ndk { abiFilters += kaonAbis }
        externalNativeBuild {
            cmake {
                // 16 KB page alignment (Android 15+ devices with 16 KB pages) and a static C++ runtime
                arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
        // the JNI entry points are looked up by name: keep them in every app that uses this library
        consumerProguardFiles("consumer-rules.pro")
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    api(project(":voiceclient"))   // the shared result types (VoiceError, EndReason)
    implementation(project(":voicecleanup"))

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.0")
    testImplementation("junit:junit:4.13.2")
}
