// Kaon swipe-typing engine: pure Kotlin/JVM library, no Android dependencies.
// ONNX Runtime is compileOnly: the app supplies com.microsoft.onnxruntime:onnxruntime-android at
// runtime (same ai.onnxruntime Java API, same version); the JVM unit tests use the desktop artifact.
plugins {
    kotlin("jvm")
}

val onnxRuntimeVersion = "1.23.0" // same version as the app's onnxruntime-android (its AAR has minSdk 24, below the app's 26)

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly("com.microsoft.onnxruntime:onnxruntime:$onnxRuntimeVersion")

    testImplementation("com.microsoft.onnxruntime:onnxruntime:$onnxRuntimeVersion")
    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    // SwipeWordsVsFlickUpTest: swiped words run through the touch-gesture classifier (test only, no dependency of the engine)
    testImplementation(project(":gestures"))
}

tasks.test {
    useJUnit()
    maxHeapSize = "1g"
    // OnnxRuntimeReferenceTest: -Pkaon.writeOrtReference=true writes the encoder's reference outputs again (after a change of
    // the model), with the full ONNX Runtime of the desktop artifact
    if (providers.gradleProperty("kaon.writeOrtReference").orNull == "true") {
        systemProperty("kaon.writeOrtReference", file("src/test/resources/swipe/ort/encoder_reference.bin").absolutePath)
        outputs.upToDateWhen { false }
    }
    testLogging {
        events("failed")
        showStandardStreams = false
        // the assertion's message in the CI log (the golden-data tests say there what differs)
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Kaon Bench (docs/BENCHMARK.md): `./gradlew kaonBench` runs this module's part (swipe accuracy and decode time with the
// shipped dictionaries' words) and writes its numbers to build/kaon-bench/ at the root. The ordinary test task skips it.
dependencies {
    testImplementation(project(":prediction")) // the shipped .kdic word lists, read as the app reads them (bench only)
}

val kaonBench by tasks.registering(Test::class) {
    description = "Kaon Bench: this module's measurements (see docs/BENCHMARK.md)"
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnit()
    maxHeapSize = "1g"
    filter { includeTestsMatching("io.github.namanwtf.kaon.swipe.bench.*") }
    systemProperty("kaon.bench", "run")
    systemProperty("kaon.benchOut", rootProject.layout.buildDirectory.dir("kaon-bench").get().asFile.absolutePath)
    inputs.dir(rootProject.file("app/src/main/assets/dicts")).withPropertyName("dicts")
    outputs.upToDateWhen { false }
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
