// The only module with network code (java.net): the user-tapped update check and download of the keyboard.
// Pure Kotlin/JVM with no Android types and no dependency on the keyboard, prediction, swipe or gesture modules, so its
// unit tests run in seconds and so that what it can reach is easy to audit (see docs/UPDATES.md). Nothing here runs unless
// the settings app calls it after a tap; NetworkIsolationTest fails the build if network classes appear anywhere else.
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
    // NetworkIsolationTest scans the sources of every module
    systemProperty("kaon.rootDir", rootDir.absolutePath)
    // ... so a change in any module's sources must run it again, not be skipped as "up to date"
    for (module in rootProject.subprojects) {
        inputs.files(
            fileTree(module.projectDir) {
                include("build.gradle.kts", "src/**/*.kt", "src/**/*.java", "src/**/*.c", "src/**/*.cc", "src/**/*.cpp", "src/**/*.h", "src/**/*.hpp", "src/**/AndroidManifest.xml")
            },
        ).withPropertyName("sources-${module.name}").withPathSensitivity(PathSensitivity.RELATIVE)
    }
}
