// The offline translation engine (docs/TRANSLATE.md): Mozilla's Bergamot translator, compiled from the mozilla/translations
// submodule (tools/translate/checkout_engine.sh) into libkaontranslate.so with its JNI glue. An Android library used by the
// keyboard app, which runs it in a process of its own (TranslationService, ":translate"), never in the keyboard's. No
// permission, no component and no network code here; the models are files the settings downloaded and verified.
plugins {
    id("com.android.library")
}

// 64-bit ARM phones and x86_64 emulators only: Bergamot's ARM code needs ARMv8 (NEON and the int8 dot products of Ruy), so a
// 32-bit phone (armeabi-v7a) gets no engine and Settings says translation is not available on it. -Pkaon.abis narrows the
// native build as for the other modules.
val kaonAbis = ((project.findProperty("kaon.abis") as String?)
    ?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
    ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64"))
    .filter { it == "arm64-v8a" || it == "x86_64" }

android {
    namespace = "io.github.namanwtf.kaon.translateengine"
    compileSdk = 37
    ndkVersion = "28.0.13004108"

    defaultConfig {
        minSdk = 26
        if (kaonAbis.isNotEmpty()) {
            ndk { abiFilters += kaonAbis }
            externalNativeBuild {
                cmake {
                    // 16 KB page alignment and a static C++ runtime, as voice typing's engine. API 28: Marian's path library
                    // needs iconv and glob, which Android has from 9; the app loads the library only there (TranslationSupport).
                    arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON", "-DANDROID_PLATFORM=android-28")
                    targets += "kaontranslate"
                }
            }
        }
        consumerProguardFiles("consumer-rules.pro")
    }

    // No engine ABI asked for (e.g. -Pkaon.abis=armeabi-v7a): no native build at all, rather than an empty filter that would
    // build every ABI. The app then has no libkaontranslate.so and Settings says translation is not available.
    if (kaonAbis.isNotEmpty()) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = "3.22.1"
            }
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

// The real-model test (BergamotEngineTest) runs on the JVM with a host build of the same library and a real model, both
// optional: tools/translate/build_host_engine.sh builds the library, tools/translate/fetch_test_model.sh fetches English to
// Hindi. Without them the test is skipped (CI's translate job has both).
tasks.withType<Test>().configureEach {
    systemProperty("kaon.translateHostLib", rootProject.file("build/translate-host/libkaontranslate.so").absolutePath)
    systemProperty("kaon.translateTestModels", rootProject.file("build/translate-test-models").absolutePath)
    systemProperty("kaon.translateRequireReal", (project.findProperty("kaon.translateRequireReal") ?: "").toString())
    testLogging {
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    api(project(":translate"))

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.0")
    testImplementation("junit:junit:4.13.2")
}
