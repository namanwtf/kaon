// Keyboard-side client for the Kaon Voice add-on. Declares no permissions (only <queries>), so a keyboard
// that depends on it still has no INTERNET and no RECORD_AUDIO. Also holds the wire protocol, which the
// add-on shares (:voice depends on this module).
plugins {
    id("com.android.library")
}

android {
    namespace = "io.github.namanwtf.kaon.voiceclient"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

dependencies {
    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
}
