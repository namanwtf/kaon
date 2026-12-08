// Pure Kotlin/JVM library: no Android dependencies, so its unit tests run in seconds.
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
    // The accuracy and speed tests print their measured numbers.
    testLogging {
        showStandardStreams = true
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
    // Optional: -Pkaon.split=dev prints/asserts only the tuning half of the typo table.
    // The tests read the shipped dictionaries, so they must re-run when those change.
    inputs.dir(rootProject.file("app/src/main/assets/dicts")).withPropertyName("dicts")
    for (key in listOf("kaon.split", "kaon.debug", "kaon.tune")) {
        systemProperty(key, (project.findProperty(key) ?: "").toString())
    }
    systemProperty("kaon.reportDir", layout.buildDirectory.dir("reports/prediction").get().asFile.absolutePath)
}

// Kaon Bench (docs/BENCHMARK.md): `./gradlew kaonBench` runs this module's part (the flick-up words on held-out text) and
// writes its numbers to build/kaon-bench/ at the root, where the app's part collects them. The ordinary test task skips it.
val kaonBench by tasks.registering(Test::class) {
    description = "Kaon Bench: this module's measurements (see docs/BENCHMARK.md)"
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnit()
    filter { includeTestsMatching("io.github.namanwtf.kaon.prediction.bench.*") }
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
