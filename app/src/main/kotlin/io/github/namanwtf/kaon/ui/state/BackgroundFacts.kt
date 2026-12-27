package io.github.namanwtf.kaon.ui.state

import androidx.annotation.StringRes
import io.github.namanwtf.kaon.R

/**
 * The facts behind the "What Kaon does in the background" page. The page is drawn from these lists, and `BackgroundFactsTest`
 * holds each of them against the real thing (the merged manifest, the sources, the updater's host list, the add-on's
 * manifest), so the page cannot drift away from what the app is: a new permission, service, receiver or network host fails
 * a test until it is listed here with a sentence in plain words, and a sentence here that the code stops making true fails too.
 */
object BackgroundFacts {

    /** A permission in the manifest: its Android name, a title and what it is used for. */
    class Permission(val name: String, @StringRes val title: Int, @StringRes val what: Int)

    val permissions: List<Permission> = listOf(
        Permission("android.permission.VIBRATE", R.string.ui_bg_perm_vibrate, R.string.ui_bg_perm_vibrate_what),
        Permission("android.permission.INTERNET", R.string.ui_bg_perm_internet, R.string.ui_bg_perm_internet_what),
        Permission("android.permission.REQUEST_INSTALL_PACKAGES", R.string.ui_bg_perm_install, R.string.ui_bg_perm_install_what),
        Permission("android.permission.RECORD_AUDIO", R.string.ui_bg_perm_mic, R.string.ui_bg_perm_mic_what),
    ).filter { !io.github.namanwtf.kaon.Edition.OFFLINE || it.name !in NETWORK_PERMISSIONS }

    /** What the offline edition does not have (app/src/offline/AndroidManifest.xml removes them). */
    private val NETWORK_PERMISSIONS: Set<String>
        get() = setOf("android.permission.INTERNET", "android.permission.REQUEST_INSTALL_PACKAGES")

    enum class Kind { SERVICE, ACTIVITY, PROVIDER, RECEIVER }

    /**
     * A component in the merged manifest, matched on the tail of its class name (the debug build adds a package suffix).
     * [inManifestFile] is false for those that only a library's manifest declares: they are not in Kaon's own manifest file.
     */
    class Component(val kind: Kind, val classTail: String, @StringRes val title: Int, @StringRes val what: Int, val inManifestFile: Boolean)

    // the start-up provider is in Kaon's own manifest only to remove the initializers Kaon does not want
    val components: List<Component> = listOf(
        Component(Kind.SERVICE, ".ime.KaonInputMethodService", R.string.ui_bg_c_keyboard, R.string.ui_bg_c_keyboard_what, true),
        Component(Kind.SERVICE, ".spell.KaonSpellCheckerService", R.string.ui_bg_c_spellcheck, R.string.ui_bg_c_spellcheck_what, true),
        Component(Kind.SERVICE, ".translation.TranslationService", R.string.ui_bg_c_translate, R.string.ui_bg_c_translate_what, true),
        Component(Kind.SERVICE, ".writing.WritingService", R.string.ui_bg_c_writing, R.string.ui_bg_c_writing_what, true),
        Component(Kind.ACTIVITY, ".ui.SettingsActivity", R.string.ui_bg_c_settings, R.string.ui_bg_c_settings_what, true),
        Component(Kind.ACTIVITY, ".ui.VoiceSetupActivity", R.string.ui_bg_c_voice_setup, R.string.ui_bg_c_voice_setup_what, true),
        Component(Kind.PROVIDER, ".ime.swipe.SwipeExportProvider", R.string.ui_bg_c_swipe_export, R.string.ui_bg_c_swipe_export_what, true),
        Component(Kind.PROVIDER, ".keyboard.stickers.StickerProvider", R.string.ui_bg_c_stickers, R.string.ui_bg_c_stickers_what, true),
        Component(Kind.PROVIDER, "androidx.startup.InitializationProvider", R.string.ui_bg_c_startup, R.string.ui_bg_c_startup_what, true),
        Component(Kind.RECEIVER, "androidx.profileinstaller.ProfileInstallReceiver", R.string.ui_bg_c_profile, R.string.ui_bg_c_profile_what, false),
    )

    /**
     * Something Kaon does not do, said on the page, with the code patterns that would make the sentence false. The test scans
     * every shipped source (comments removed) and fails when a pattern appears, so adding such a feature means changing this
     * page on purpose. [onlyIn], when set, is the one file (path from the repository root) that may match: the sentence then
     * says what that file does and nothing else may.
     */
    class Never(val id: String, @StringRes val text: Int, val patterns: List<Regex>, val onlyIn: String? = null)

    val never: List<Never> = listOf(
        Never("jobs", R.string.ui_bg_never_jobs, regexes("AlarmManager", "JobScheduler", "JobService", "WorkManager", "\\bsetExact", "\\bsetAlarmClock")),
        Never("wake_lock", R.string.ui_bg_never_wake_lock, regexes("WAKE_LOCK", "newWakeLock")),
        Never("clipboard", R.string.ui_bg_never_clipboard, regexes("setPrimaryClip", "clearPrimaryClip", "PrimaryClipChangedListener", "LocalClipboard", "\\bClipData\\b")),
        Never(
            "clipboard_read", R.string.ui_bg_never_clipboard_read,
            regexes("ClipboardManager", "CLIPBOARD_SERVICE", "primaryClip", "getSystemService\\s*\\(\\s*\"clipboard\""),
            onlyIn = CLIPBOARD_FILE,
        ),
        Never("notifications", R.string.ui_bg_never_notifications, regexes("NotificationManager", "NotificationCompat", "NotificationListenerService", "POST_NOTIFICATIONS", "NotificationChannel", "Notification\\.Builder")),
        Never("accessibility", R.string.ui_bg_never_accessibility, regexes("AccessibilityService", "BIND_ACCESSIBILITY_SERVICE")),
        Never("boot", R.string.ui_bg_never_boot, regexes("BOOT_COMPLETED", "LOCKED_BOOT_COMPLETED", "RECEIVE_BOOT")),
        Never("own_services", R.string.ui_bg_never_services, regexes("\\bstartService\\s*\\(", "startForegroundService", "\\bstartForeground\\s*\\(", "JobIntentService", "FOREGROUND_SERVICE")),
        Never("analytics", R.string.ui_bg_never_analytics, regexes("(?i)firebase", "(?i)crashlytics", "(?i)sentry", "(?i)bugsnag", "(?i)mixpanel", "(?i)com\\.amplitude", "(?i)appcenter", "com\\.google\\.android\\.gms")),
    )

    /** The one file that reads the clipboard (see `ClipboardChip`): when the keyboard opens, for text copied a moment ago. */
    const val CLIPBOARD_FILE = "app/src/main/kotlin/io/github/namanwtf/kaon/ime/ClipboardChip.kt"

    /**
     * The one place a receiver is registered while the app runs: waiting for Android's reply to an install the user started.
     * The path from the repository root, so that a file of the same name in another module does not pass for it.
     */
    const val RUNTIME_RECEIVER_FILE = "app/src/main/kotlin/io/github/namanwtf/kaon/updates/ApkInstaller.kt"

    /**
     * The other one: the keyboard, while it runs before the first unlock after a restart, waits for the unlock
     * (`ACTION_USER_UNLOCKED`, not exported: only Android sends it) to read the user's settings and words. Said in the
     * keyboard's own sentence on the page.
     */
    const val UNLOCK_RECEIVER_FILE = "app/src/main/kotlin/io/github/namanwtf/kaon/ime/KaonInputMethodService.kt"

    /** The hosts the update check (and the speech model's one-time download) may talk to (see `HostPolicy.GITHUB` in the updater; the test compares them). */
    val updateHosts: List<String> = listOf("api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com")

    /** Where learned words live, under the app's private files folder. */
    const val LEARNED_FOLDER = "learned"

    /** What the Kaon Voice add-on's manifest may ask for: the microphone, and no internet. */
    val voiceAddonPermissions: Set<String> = setOf("android.permission.RECORD_AUDIO")

    private fun regexes(vararg p: String) = p.map { Regex(it) }
}
