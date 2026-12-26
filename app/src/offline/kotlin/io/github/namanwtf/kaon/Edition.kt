package io.github.namanwtf.kaon

/**
 * Which edition of Kaon this build is (docs/UPDATES.md, "The offline edition"). This is the offline edition: no INTERNET
 * permission, no update check, no download. Voice typing's models, translation, writing help and the language and prediction
 * packs are imported from files the user picked on the phone, each checked against the same SHA-256 pins as a download. Only a
 * constant here, so any class may read it without reaching the updater.
 */
object Edition {
    const val OFFLINE = true
}
