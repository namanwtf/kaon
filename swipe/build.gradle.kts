// Kaon swipe-typing engine: pure Kotlin/JVM library, no Android dependencies.
// ONNX Runtime is compileOnly: the app supplies com.microsoft.onnxruntime:onnxruntime-android at
// runtime (same ai.onnxruntime Java API); the JVM unit tests use the desktop artifact.
plugins {
    kotlin("jvm")
}

val onnxRuntimeVersion = "1.20.0" // onnxruntime-android 1.21+ requires minSdk 24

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
}

tasks.test {
    useJUnit()
    maxHeapSize = "1g"
    testLogging {
        events("failed")
        showStandardStreams = false
    }
}
