// Writing help, the pure Kotlin part (docs/WRITING_HELP.md): the catalog of the download (writing.tsv: the model and the engine
// per ABI, with their SHA-256 pins), where the downloaded files live and whether they are complete, the prompts for each kind of
// help (Proofread, Clearer, Friendlier, Formal, Shorter), the clean-up of what the model writes, and the engine interface. No
// Android types and no network code: the engine itself is :writingengine (native, llama.cpp), the download is the settings' job
// through :updater. Its unit tests run in seconds with a fake engine.
plugins {
    kotlin("jvm")
}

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
    // the engine on the phone is checked exactly as the translation engine is (EngineStore: pin note, size, read-only, SHA-256)
    api(project(":translate"))

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    useJUnit()
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
