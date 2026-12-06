package io.github.namanwtf.kaon.updater

/** Where the updater looks. Everything else is refused (see [HostPolicy]). */
object UpdateSource {
    const val REPOSITORY = "namanwtf/kaon"

    /** GitHub's "latest release" (the newest published release that is not a draft or pre-release). */
    const val LATEST_RELEASE_URL = "https://api.github.com/repos/$REPOSITORY/releases/latest"

    /** The page the app opens in the browser (the add-on, release notes). Not fetched by the updater. */
    const val RELEASES_PAGE = "https://github.com/$REPOSITORY/releases/latest"

    /**
     * Release asset links must start like this, with the repository the release itself belongs to (see [ReleaseParser]: the
     * release document names it, so a renamed or transferred repository still works). This is the one for [REPOSITORY], used
     * when the release document does not name its repository.
     */
    const val DOWNLOAD_PREFIX = "https://github.com/$REPOSITORY/releases/download/"

    /** `owner/name` of a release page link (`https://github.com/<owner>/<name>/releases/...`), or null for any other link. */
    fun repositoryOfReleaseLink(link: String): String? {
        if (!link.startsWith(GITHUB_PREFIX)) return null
        val parts = link.substring(GITHUB_PREFIX.length).split('/', limit = 4)
        if (parts.size < 3 || parts[2] != "releases") return null
        val (owner, name) = parts
        if (!OWNER.matches(owner) || !NAME.matches(name)) return null
        if (owner.all { it == '.' } || name.all { it == '.' }) return null // no "." or ".."
        return "$owner/$name"
    }

    private const val GITHUB_PREFIX = "https://github.com/"
    private val OWNER = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
    private val NAME = Regex("[A-Za-z0-9._-]{1,100}")

    const val CHECKSUMS_NAME = "SHA256SUMS.txt"

    /** The generic client name sent as User-Agent (GitHub requires one). */
    const val USER_AGENT = "Kaon-Updater"
}

data class ReleaseAsset(val name: String, val url: String, val size: Long)

class Release(
    val tag: String,
    val version: SemVer,
    val title: String,
    val notes: String,
    val pageUrl: String,
    val assets: List<ReleaseAsset>,
)

/** Reads GitHub's release JSON. Strict about what it uses and ignores the rest. */
object ReleaseParser {
    /** Largest release document accepted. */
    const val MAX_BYTES = 1L shl 20

    /**
     * @throws UpdateException [ErrorKind.BAD_RESPONSE] for anything malformed, [ErrorKind.NO_STABLE_RELEASE] for a draft, a
     *   pre-release, or a tag that is not a plain version.
     */
    fun parse(json: String): Release {
        val root = try {
            Json.parse(json)
        } catch (e: JsonException) {
            throw UpdateException(ErrorKind.BAD_RESPONSE, "not JSON", e)
        } as? Map<*, *> ?: throw UpdateException(ErrorKind.BAD_RESPONSE, "not an object")

        if (root["draft"] == true || root["prerelease"] == true) throw UpdateException(ErrorKind.NO_STABLE_RELEASE, "draft or pre-release")
        val tag = (root["tag_name"] as? String)?.trim().orEmpty()
        if (tag.isEmpty()) throw UpdateException(ErrorKind.BAD_RESPONSE, "no tag")
        val version = SemVer.parse(tag) ?: throw UpdateException(ErrorKind.NO_STABLE_RELEASE, "tag is not a version")
        if (version.isPreRelease) throw UpdateException(ErrorKind.NO_STABLE_RELEASE, "pre-release version")

        // The repository the release belongs to, as GitHub reports it: when the repository was renamed or moved, the request
        // for `namanwtf/kaon` is redirected (to the same host) and the release then names the new owner and name. Its files
        // are accepted only under that same repository, never under a different one.
        val pageLink = root["html_url"] as? String
        val repository = pageLink?.let { UpdateSource.repositoryOfReleaseLink(it) } ?: UpdateSource.REPOSITORY
        val downloadPrefix = "https://github.com/$repository/releases/download/"

        val assets = ArrayList<ReleaseAsset>()
        val rawAssets = root["assets"]
        if (rawAssets != null && rawAssets !is List<*>) throw UpdateException(ErrorKind.BAD_RESPONSE, "assets is not a list")
        for (a in rawAssets as List<*>? ?: emptyList<Any?>()) {
            val m = a as? Map<*, *> ?: continue
            val name = m["name"] as? String ?: continue
            val url = m["browser_download_url"] as? String ?: continue
            if (name.isEmpty() || name.length > 128 || name.any { it == '/' || it == '\\' || it < ' ' }) continue
            if (!url.startsWith(downloadPrefix)) continue
            if (m["state"] != null && m["state"] != "uploaded") continue
            val size = (m["size"] as? Long) ?: -1L
            assets += ReleaseAsset(name, url, size)
        }

        val page = pageLink?.takeIf { UpdateSource.repositoryOfReleaseLink(it) != null } ?: UpdateSource.RELEASES_PAGE
        return Release(
            tag = tag,
            version = version,
            title = (root["name"] as? String)?.trim().orEmpty().take(120),
            notes = ReleaseNotes.plain(root["body"] as? String ?: ""),
            pageUrl = page,
            assets = assets,
        )
    }
}

/** Release notes as plain text for a small card: no markup interpretation, bounded length. */
object ReleaseNotes {
    const val MAX_CHARS = 1200

    fun plain(body: String, maxChars: Int = MAX_CHARS): String {
        val cleaned = buildString {
            for (c in body.replace("\r\n", "\n").replace('\r', '\n')) {
                if (c == '\n' || c == '\t' || c >= ' ') append(if (c == '\t') ' ' else c)
            }
        }.trim().replace(Regex("\n{3,}"), "\n\n")
        if (cleaned.length <= maxChars) return cleaned
        var cut = maxChars
        // never end between the halves of a surrogate pair
        if (Character.isHighSurrogate(cleaned[cut - 1])) cut--
        return cleaned.substring(0, cut).trimEnd() + "..."
    }
}
