// The offline translation engine (docs/TRANSLATE.md): Mozilla's Bergamot translator, compiled from the mozilla/translations
// submodule (tools/translate/checkout_engine.sh) into libkaontranslate.so with its JNI glue. An Android library used by the
// keyboard app, which runs it in a process of its own (TranslationService, ":translate"), never in the keyboard's. No
// permission, no component and no network code here; the models and the library itself are files the settings downloaded and
// verified.
plugins {
    id("com.android.library")
}

android {
    namespace = "io.github.namanwtf.kaon.translateengine"
    compileSdk = 37

    // No native build here: libkaontranslate.so is not in the APK. tools/translate/build_engine.sh builds it from
    // src/main/cpp/CMakeLists.txt, reproducibly, for arm64-v8a and x86_64 (Bergamot's ARM code needs ARMv8: no 32-bit build);
    // the app downloads that file with the first translation language, pinned by SHA-256 (engine.tsv in :translate), and
    // loads it from its private storage after checking the pin again (EngineStore in :translate, BergamotNative.load here).
    // CI's engine job rebuilds it and compares.
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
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
