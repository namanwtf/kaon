package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.PickedFilesClient
import io.github.namanwtf.kaon.updater.UpdateException
import io.github.namanwtf.kaon.updater.ErrorKind

/**
 * How the downloads of the settings reach their files. The offline edition has no INTERNET permission: every "download" is
 * served from the files the user picked ([ImportedFiles]), the one whose SHA-256 is the file's pin, and the updater's
 * [io.github.namanwtf.kaon.updater.ModelDownloader] verifies, unpacks and keeps it exactly as it does a download. No class of this
 * edition refers to the updater's connection class, so the release build (R8) does not even contain it (tools/privacy_check.py
 * --offline checks the finished APK).
 */
internal object Transport {
    fun forFiles(files: List<ModelFile>): HttpClient = PickedFilesClient(files, ImportedFiles::all)

    /** There is no update check in this edition: nothing ever asks for it. */
    fun forUpdates(): HttpClient = object : HttpClient {
        override fun get(url: String, headers: Map<String, String>) = throw UpdateException(ErrorKind.NOT_IMPORTED, "update check")
    }
}
