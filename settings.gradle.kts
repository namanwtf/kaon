pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "kaon"

include(":app")          // the keyboard (Android): input method service, keyboard view, settings
include(":prediction")   // dictionary, next-word prediction, autocorrect (pure Kotlin)
include(":swipe")        // swipe typing decoder (pure Kotlin + ONNX Runtime)
include(":gestures")     // flick / trackpad / delete-word gesture classifier (pure Kotlin)
include(":voicecleanup") // rules-based dictation clean-up (pure Kotlin)
include(":voiceclient")  // keyboard-side client for the Kaon Voice add-on (Android library, no permissions)
include(":voice")        // the Kaon Voice add-on app: offline dictation with whisper.cpp (separate APK)
include(":updater")      // the user-tapped update check and download (pure Kotlin): the only module with network code
