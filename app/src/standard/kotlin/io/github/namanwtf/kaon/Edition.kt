package io.github.namanwtf.kaon

/**
 * Which edition of Kaon this build is (docs/UPDATES.md, "The offline edition"). This is the standard edition: it holds the
 * INTERNET permission for what the user taps in Settings (the update check, and the downloads of voice typing, translation,
 * language and prediction packs). The offline edition (`-Pkaon.edition=offline`, app/src/offline) has no INTERNET permission at
 * all and imports those files from the phone instead. Only a constant here, so any class may read it without reaching the
 * updater.
 */
object Edition {
    const val OFFLINE = false
}
