package io.github.namanwtf.kaon.updates

import io.github.namanwtf.kaon.updater.HttpClient
import io.github.namanwtf.kaon.updater.ModelFile
import io.github.namanwtf.kaon.updater.UrlConnectionClient

/**
 * How the downloads of the settings reach their files. The standard edition: over HTTPS from Kaon's GitHub releases, through
 * the updater's only connection class (the offline edition's [Transport] serves the files the user picked instead).
 */
internal object Transport {
    /** The client for the model files [files] (the standard edition does not need them: every file comes from GitHub). */
    @Suppress("UNUSED_PARAMETER")
    fun forFiles(files: List<ModelFile>): HttpClient = UrlConnectionClient()

    /** The client of the update check and the add-on's download. */
    fun forUpdates(): HttpClient = UrlConnectionClient()
}
