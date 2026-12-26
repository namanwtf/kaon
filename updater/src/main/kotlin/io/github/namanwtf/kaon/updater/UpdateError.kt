package io.github.namanwtf.kaon.updater

/** Why a check, download or install did not work. The app turns each kind into one plain sentence; [detail] is for tests and logs. */
enum class ErrorKind {
    /** No connection, DNS or TLS failure, timeout. */
    NETWORK,

    /** GitHub answered with an HTTP error ([UpdateError.detail] holds the code). */
    HTTP,

    /** GitHub's anonymous request limit was reached; try again later. */
    RATE_LIMITED,

    /** The answer was not what was expected (not JSON, no tag, ...). */
    BAD_RESPONSE,

    /** A file or answer was bigger than the allowed size. */
    TOO_LARGE,

    /** A redirect pointed somewhere that is not allowed (another host, plain http, too many hops). */
    REDIRECT_REFUSED,

    /** The latest release is a draft or a pre-release, or its tag is not a version. */
    NO_STABLE_RELEASE,

    /** The release has no APK for this phone. */
    NO_MATCHING_APK,

    /** The release has no usable SHA256SUMS.txt entry for the APK, so it cannot be verified. */
    NO_CHECKSUM,

    /** The downloaded file does not match the published SHA-256. */
    CHECKSUM_MISMATCH,

    /** The downloaded file is not a readable APK. */
    UNREADABLE_APK,

    /** The APK is for another package ([UpdateError.detail] holds it). */
    WRONG_PACKAGE,

    /** The APK is not newer than the installed app. */
    NOT_NEWER,

    /** The APK is signed with another key than the installed app. */
    SIGNER_MISMATCH,

    /** The phone's storage could not be written. */
    STORAGE,

    /** The user cancelled. */
    CANCELLED,

    /** A debug or QA build: it has another application id than the releases, so a release cannot replace it. */
    TEST_BUILD,

    /** The release carries no Kaon Voice add-on (the keyboard's release page may be a build without one). */
    NO_ADDON,

    /** The add-on on the phone is signed with another key than this keyboard, so Android would refuse an update over it: uninstall it first. */
    ADDON_SIGNER_DIFFERS,

    /** Android's installer refused or failed ([UpdateError.detail] holds its short message). */
    INSTALL_FAILED,

    /**
     * The offline edition (no internet permission): a file this needs was not among the files the user picked, or could not be
     * read ([UpdateError.detail] holds its name in the release). Never raised by the standard edition, which downloads.
     */
    NOT_IMPORTED,
}

data class UpdateError(val kind: ErrorKind, val detail: String? = null)

/** Thrown by the updater's blocking calls; the glue catches it and shows [error]. */
class UpdateException(val error: UpdateError, cause: Throwable? = null) :
    Exception("${error.kind}${error.detail?.let { ": $it" } ?: ""}", cause) {
    constructor(kind: ErrorKind, detail: String? = null, cause: Throwable? = null) : this(UpdateError(kind, detail), cause)
}
