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
    testLogging {
        events("failed")
        showStandardStreams = false
    }
}
