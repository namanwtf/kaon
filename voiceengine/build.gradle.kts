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

// A real speech recording for the JVM tests only (QuietSpeechEvaluationTest, "Hear quieter speech"): samples/jfk.wav of the
// whisper.cpp submodule (MIT; a public domain speech of 1961), copied into this module's build folder and handed to the tests
// as the system property kaon.speechSample. Never packaged. The sparse checkout of tools/voice/checkout_whisper.sh keeps the
// file's blob but not the file, so it is read with `git show` when it is not on disk; without the submodule nothing is copied
// and the tests that need it are skipped (they fail on CI, where the submodule is always checked out).
val whisperDir = rootProject.file("third_party/whisper.cpp")
val speechSampleFile = layout.buildDirectory.file("speechSample/jfk.wav")
val speechSample = tasks.register("speechSampleForTests") {
    outputs.file(speechSampleFile)
    outputs.upToDateWhen { speechSampleFile.get().asFile.isFile }
    doLast {
        val target = speechSampleFile.get().asFile
        target.parentFile.mkdirs()
        target.delete()
        val onDisk = File(whisperDir, "samples/jfk.wav")
        when {
            onDisk.isFile -> onDisk.copyTo(target)
            !File(whisperDir, ".git").exists() -> logger.warn("$whisperDir is not checked out: no speech sample for the tests")
            else -> {
                val p = ProcessBuilder("git", "-C", whisperDir.path, "show", "HEAD:samples/jfk.wav").redirectOutput(target).start()
                if (p.waitFor() != 0) { target.delete(); logger.warn("could not read samples/jfk.wav from $whisperDir") }
            }
        }
    }
}
tasks.withType<Test>().configureEach {
    dependsOn(speechSample)
    systemProperty("kaon.speechSample", speechSampleFile.get().asFile.absolutePath)
    // LiveTextCostBench (what "Show words as I speak" costs): only with -Pkaon.voiceBench=DIR, see the class
    (project.findProperty("kaon.voiceBench") as String?)?.let { dir ->
        systemProperty("kaon.voiceBench", dir)
        systemProperty("java.library.path", "$dir/lib")
        for (k in listOf("Speed", "Threads", "Modes", "Model")) {
            (project.findProperty("kaon.voiceBench$k") as String?)?.let { systemProperty("kaon.voiceBench$k", it) }
        }
        outputs.upToDateWhen { false }
    }
}

dependencies {
    api(project(":voiceclient"))   // the shared result types (VoiceError, EndReason)
    implementation(project(":voicecleanup"))

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.0")
    testImplementation("junit:junit:4.13.2")
}
