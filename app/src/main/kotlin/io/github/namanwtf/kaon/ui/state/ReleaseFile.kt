package io.github.namanwtf.kaon.ui.state

/**
 * A file the offline edition imports instead of downloading (docs/UPDATES.md, "The offline edition"): its [name] as an asset of
 * the Kaon release [release] on github.com/namanwtf/kaon, and an earlier release that carries the same bytes ([alsoIn], the
 * language packs' fallback), if any. The settings show these so the user can fetch them on any device.
 */
data class ReleaseFile(val name: String, val release: String, val alsoIn: String? = null)
