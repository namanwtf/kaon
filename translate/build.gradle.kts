// Offline translation, the pure Kotlin part (docs/TRANSLATE.md): the catalog of Mozilla's models that Kaon's release carries
// (models.tsv, with their SHA-256 pins), where the downloaded models live and whether they are complete, the routes between two
// languages (directly or through English), the preparation of the text (Hinglish in Latin letters is written in Devanagari
// first) and the engine interface. No Android types and no network code: the engine itself is :translateengine (native,
// Bergamot), the download is the settings' job through :updater. Its unit tests run in seconds with a tiny fake engine.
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
