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
include(":voiceengine")  // offline dictation engine: whisper.cpp (JNI), voice activity, microphone, session (Android library)
include(":voice")        // the older Kaon Voice add-on app (separate APK, model bundled); the keyboard has voice built in now
include(":translate")    // offline translation: model catalog and pins, model store, routes, text preparation (pure Kotlin)
include(":translateengine") // the offline translation engine: Bergamot (JNI), run in its own process by the keyboard app (Android library)
include(":writing")      // writing help: the catalog and pins of its download, prompts, clean-up of the answers (pure Kotlin)
include(":writingengine") // the writing help engine: llama.cpp (JNI), run in its own process by the keyboard app (Android library)
include(":updater")      // the user-tapped update check and download (pure Kotlin): the only module with network code
