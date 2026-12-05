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
