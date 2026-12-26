// The writing help engine (docs/WRITING_HELP.md): llama.cpp, compiled from the ggml-org/llama.cpp submodule
// (tools/writing/checkout_engine.sh) into libkaonwriting.so with its JNI glue. An Android library used by the keyboard app,
// which runs it in a process of its own (WritingService, ":writing"), never in the keyboard's. No permission, no component and
// no network code here; the model and the library itself are files the settings downloaded and verified.
plugins {
    id("com.android.library")
}

android {
    namespace = "io.github.namanwtf.kaon.writingengine"
    compileSdk = 37

    // No native build here: libkaonwriting.so is not in the APK. tools/writing/build_engine.sh builds it from
    // src/main/cpp/CMakeLists.txt, reproducibly, for arm64-v8a and x86_64; the app downloads that file with the model, pinned
    // by SHA-256 (writing.tsv in :writing), and loads it from its private storage after checking the pin again (EngineStore in
    // :translate, the app's VerifiedEngine, LlamaNative.load here). CI's writing-engine job rebuilds it and compares.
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

// The engine test (LlamaEngineTest) runs on the JVM with a host build of the same library and a test model with random weights,
// both optional: tools/writing/build_host_engine.sh builds the library, tools/writing/make_test_model.py the model. Without
// them the test is skipped (CI's writing job has both and requires them).
tasks.withType<Test>().configureEach {
    systemProperty("kaon.writingHostLib", rootProject.file("build/writing-host/libkaonwriting.so").absolutePath)
    systemProperty("kaon.writingTestModel", rootProject.file("build/writing-test-model/tiny.gguf").absolutePath)
    systemProperty("kaon.writingMeasureModel", (project.findProperty("kaon.writingMeasureModel") ?: "").toString())
    systemProperty("kaon.writingRequireReal", (project.findProperty("kaon.writingRequireReal") ?: "").toString())
    testLogging {
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

dependencies {
    api(project(":writing"))

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.0")
    testImplementation("junit:junit:4.13.2")
}
