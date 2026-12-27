package io.github.namanwtf.kaon.langpacks

import io.github.namanwtf.kaon.translate.ModelStore
import java.io.File
import java.io.InputStream

/** What a file of a language pack is for. */
enum class PackFileKind(val id: String) {
    /** The language's `.kdic` dictionary: suggestions, corrections, swipe words, the spell checker. */
    DICTIONARY("dictionary"),

    /**
     * The dictionary's next-word table (`<lang>.kdp`, from language-packs-2 on): the word pairs that suggest the next word.
     * Optional: without it the language types exactly as with language-packs-1 (a pack downloaded then still works, and
     * offers it as an update in Settings, Languages).
     */
    NEXT_WORDS("nextword"),

    /** The Latin-letters table of a transliterating layout (`translit/<lang>.tsv`). */
    TRANSLIT("translit"),

    /** The rules a transliterating layout uses for a word the table lacks (`translit/<lang>.rules`). */
    RULES("rules"),

    /** The emoji names and search keywords in the language (`emoji/names_<lang>.txt`). */
    EMOJI("emoji"),

    /** A "Better suggestions" download: the next-word model of a language (`<lang>.kdlm`, docs/PREDICTION_PACKS.md). */
    PREDICTION("prediction"),

    /** An "Emoji in your languages" list: the words and phrases that suggest an emoji (`emoji/suggest_<lang>.txt`, `chat_<lang>.txt`). */
    EMOJI_WORDS("emojiwords"),
    /** "Kaon in <language>": the texts of Kaon's own screens and keyboard in a language (`<lang>.kui`, docs/TRANSLATIONS.md). */
    UI("strings"),
}

/**
 * The catalogs of downloads per language, read the same way: the language packs (`assets/langpacks.tsv`, releases
 * `language-packs-N`), the "Better suggestions" downloads (`assets/predictionpacks.tsv`, releases `prediction-packs-N`) and the
 * "Emoji in your languages" downloads (`assets/emojipacks.tsv`, releases `emoji-packs-N`, docs/EMOJI.md).
 * [path] is what a line's repository path must look like: the unpacked file the release's `.gz` is made from (language packs),
 * or the committed `.gz` itself (prediction packs, [pathIsName]).
 */
enum class PackFlavor(val asset: String, val firstRelease: String, internal val release: Regex, internal val path: Regex, internal val pathIsName: Boolean, internal val kinds: Set<PackFileKind>) {
    LANGUAGE(
        "langpacks.tsv", "language-packs-1", Regex("language-packs-[1-9][0-9]{0,3}"),
        Regex("app/src/main/assets/(dicts|translit|emoji)/[A-Za-z0-9._-]+"), false,
        setOf(PackFileKind.DICTIONARY, PackFileKind.NEXT_WORDS, PackFileKind.TRANSLIT, PackFileKind.RULES, PackFileKind.EMOJI),
    ),
    PREDICTION(
        "predictionpacks.tsv", "prediction-packs-1", Regex("prediction-packs-[1-9][0-9]{0,3}"),
        Regex("tools/dicts/predpacks/[a-z]{2}(-latn)?\\.kdlm\\.gz"), true, setOf(PackFileKind.PREDICTION),
    ),
    EMOJI(
        "emojipacks.tsv", "emoji-packs-1", Regex("emoji-packs-[1-9][0-9]{0,3}"),
        Regex("app/src/main/assets/emoji/(suggest|chat|names)_[a-z_]+\\.txt"), false, setOf(PackFileKind.EMOJI_WORDS, PackFileKind.EMOJI),
    ),

    /** "Kaon in <language>" (assets/uipacks.tsv, releases ui-translations-N); the layouts column holds the language's tag. */
    UI(
        "uipacks.tsv", "ui-translations-1", Regex("ui-translations-[1-9][0-9]{0,3}"),
        Regex("tools/i18n/packs/[a-z]{2}\\.kui\\.gz"), true, setOf(PackFileKind.UI),
    ),
}

/** Whether a layout of the pack can type without this file: the next-word table, and the Latin-letters files on any layout but a Latin-letters one. */
fun PackFileKind.optionalFor(layoutId: String): Boolean = when (this) {
    PackFileKind.NEXT_WORDS -> true
    PackFileKind.TRANSLIT, PackFileKind.RULES -> !LanguagePack.isTranslitLayout(layoutId)
    else -> false
}

/**
 * One file of a pack, as the release `language-packs-N` carries it: [name] (gzip compressed, `.gz`), the SHA-256 [sha256] and
 * size [bytes] of that compressed file (what the phone downloads and checks), and the SHA-256 and size of the file once unpacked.
 * [path] is where it is built in Kaon's repository (`app/src/main/assets/...`, left out of the APK).
 */
data class PackFile(
    val pack: String,
    val kind: PackFileKind,
    val name: String,
    val sha256: String,
    val bytes: Long,
    val unpackedSha256: String,
    val unpackedBytes: Long,
    val path: String,
) {
    /** The name on the phone: unpacked, without `.gz` (`bn.kdic`, `names_bn.txt`). */
    val localName: String get() = name.removeSuffix(".gz")
}

/**
 * A language added after 0.1.30, as the user adds it: [id] (`bn`, `hr`, `sr-latn`), the [layouts] it serves and its [files].
 * Croatian, Bosnian and Serbian in Latin letters share one dictionary file (`sh.kdic`), each with its own emoji names.
 */
data class LanguagePack(val id: String, val layouts: List<String>, val files: List<PackFile>) {
    val downloadBytes: Long get() = files.sumOf { it.bytes }
    val diskBytes: Long get() = files.sumOf { it.unpackedBytes }
    val kinds: List<PackFileKind> get() = files.map { it.kind }.distinct()

    /** The files the layout [layoutId] cannot type without (every file but the optional ones, [optionalFor]). */
    fun neededFor(layoutId: String): List<PackFile> = files.filterNot { it.kind.optionalFor(layoutId) }

    /** The files every layout of the pack needs: its dictionary and emoji names (what language-packs-1 put on the phone for each). */
    val core: List<PackFile> get() = files.filter { f -> layouts.none { f.kind.optionalFor(it) } }

    companion object {
        /** A layout that writes the language's script from Latin letters (`bn_translit_qwerty`). */
        fun isTranslitLayout(layoutId: String): Boolean = layoutId.contains("_translit_")
    }
}

/**
 * The packs this build knows: `assets/langpacks.tsv` (written by tools/dicts/language_packs.py from the files it pins), read
 * from the APK. Every file has a SHA-256 pin; a downloaded file whose bytes are not exactly these is never kept.
 */
class LanguagePackCatalog(
    val packs: List<LanguagePack>,
    /** The release that carries the files (`language-packs-N`, the catalog's `release` line): new pins need a new tag. */
    val release: String = FIRST_RELEASE,
    /** Which catalog this is. */
    val flavor: PackFlavor = PackFlavor.LANGUAGE,
    /**
     * The files an earlier release carries byte for byte (the catalog's `fallback` lines, by release name): while [release] is
     * not published, such a file may come from there instead ([fallbackFor]). CI checks each against that release's manifest.
     */
    val fallbacks: Map<String, Fallback> = emptyMap(),
    /**
     * The files an earlier release carried in another version (the catalog's `older` lines, by file name): what an earlier Kaon
     * put on the phone from there stays in use after an update ([LanguagePackStore.usableFile]), with this catalog's version
     * offered as an update, downloaded only on a tap; and while [release] is not published (or, in the offline edition, not
     * imported) the older version may still come from its own release. CI checks each against that release's manifest.
     */
    val olders: Map<String, List<Older>> = emptyMap(),
) {
    /** A `fallback` line: the file [name] is also in the release [release], with this SHA-256 and size. */
    data class Fallback(val release: String, val name: String, val sha256: String, val bytes: Long)

    /**
     * An `older` line: the release [release] carries another version of the file [name], the SHA-256 [sha256] and size [bytes] of
     * its compressed file (what the phone downloaded and checked, and what its pin note holds) and [unpackedBytes] once unpacked.
     */
    data class Older(val release: String, val name: String, val sha256: String, val bytes: Long, val unpackedBytes: Long)

    /** The older versions of [file] this build still accepts, newest first (none for a file no earlier release had otherwise). */
    fun olderFor(file: PackFile): List<Older> = olders[file.name].orEmpty()

    /**
     * The earlier release [file] may also be fetched from, or null: only when its `fallback` line pins exactly the file's own
     * SHA-256 and size (a file a newer release added or changed, such as a next-word table, never has one). The bytes are checked
     * against the same pin wherever they come from.
     */
    fun fallbackFor(file: PackFile): String? =
        fallbacks[file.name]?.takeIf { it.sha256 == file.sha256 && it.bytes == file.bytes && it.release != release }?.release

    private val byLayout: Map<String, LanguagePack> = packs.flatMap { p -> p.layouts.map { it to p } }.toMap()
    private val byLocalName: Map<String, PackFile> = packs.flatMap { it.files }.associateBy { it.localName }

    fun pack(id: String): LanguagePack? = packs.firstOrNull { it.id == id }

    /**
     * The pack the layout [layoutId] needs, or null: every layout of 0.1.30 needs none (its data is in the APK). A layout of the
     * user's own needs its base layout's pack.
     */
    fun packOf(layoutId: String): LanguagePack? = byLayout[io.github.namanwtf.kaon.keyboard.custom.CustomLayoutIds.baseOf(layoutId)]

    /** Every layout that needs a pack. */
    val layouts: Set<String> get() = byLayout.keys

    /** The file a pack puts on the phone under [localName] (`bn.kdic`), or null for a file of the APK. */
    fun file(localName: String): PackFile? = byLocalName[localName]

    companion object {
        /** The catalog in the app's assets. */
        const val ASSET = "langpacks.tsv"

        const val FIRST_RELEASE = "language-packs-1"

        private val PIN = Regex("[0-9a-f]{64}")
        private val NAME = Regex("[A-Za-z0-9._-]+\\.gz")
        private val ID = Regex("[a-z]{2}(-latn|-hant)?")

        /**
         * Reads the catalog's lines (`pack layouts kind name sha256 bytes unpacked_sha256 unpacked_bytes path`, tab separated;
         * `#` starts a comment), its one `release<TAB>language-packs-N` line, its `fallback<TAB>release<TAB>name<TAB>sha256<TAB>bytes`
         * lines and its `older<TAB>release<TAB>name<TAB>sha256<TAB>bytes<TAB>unpacked_bytes` lines. A malformed line is an error: the
         * file is part of the build, and a test reads it.
         */
        fun parse(input: InputStream, flavor: PackFlavor = PackFlavor.LANGUAGE): LanguagePackCatalog {
            val files = LinkedHashMap<String, MutableList<PackFile>>()
            val layouts = HashMap<String, List<String>>()
            val releases = ArrayList<String>()
            val fallbacks = LinkedHashMap<String, Fallback>()
            val olders = LinkedHashMap<String, MutableList<Older>>()
            input.bufferedReader(Charsets.UTF_8).forEachLine { raw ->
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) return@forEachLine
                val f = line.split('\t')
                if (f[0] == "release") {
                    require(f.size == 2 && flavor.release.matches(f[1])) { "bad release line: $line" }
                    releases += f[1]
                    return@forEachLine
                }
                if (f[0] == "fallback") {
                    require(f.size == 5 && flavor.release.matches(f[1]) && NAME.matches(f[2]) && PIN.matches(f[3])) { "bad fallback line: $line" }
                    val bytes = f[4].toLong()
                    require(bytes > 0 && f[2] !in fallbacks) { "bad fallback line: $line" }
                    fallbacks[f[2]] = Fallback(f[1], f[2], f[3], bytes)
                    return@forEachLine
                }
                if (f[0] == "older") {
                    require(f.size == 6 && flavor.release.matches(f[1]) && NAME.matches(f[2]) && PIN.matches(f[3])) { "bad older line: $line" }
                    val bytes = f[4].toLong()
                    val unpacked = f[5].toLong()
                    require(bytes > 0 && unpacked > 0 && olders[f[2]].orEmpty().none { it.release == f[1] }) { "bad older line: $line" }
                    olders.getOrPut(f[2]) { mutableListOf() } += Older(f[1], f[2], f[3], bytes, unpacked)
                    return@forEachLine
                }
                require(f.size == 9) { "pack line has ${f.size} fields: $line" }
                require(ID.matches(f[0])) { "bad pack: ${f[0]}" }
                val kind = PackFileKind.entries.firstOrNull { it.id == f[2] && it in flavor.kinds } ?: throw IllegalArgumentException("bad kind: ${f[2]}")
                require(NAME.matches(f[3])) { "bad file name: ${f[3]}" }
                require(PIN.matches(f[4]) && PIN.matches(f[6])) { "bad SHA-256 for ${f[3]}" }
                val bytes = f[5].toLong()
                val unpacked = f[7].toLong()
                require(bytes > 0 && unpacked > 0) { "bad size for ${f[3]}" }
                val named = if (flavor.pathIsName) f[8].substringAfterLast('/') else f[8].substringAfterLast('/') + ".gz"
                require(flavor.path.matches(f[8]) && named == f[3]) { "bad path for ${f[3]}: ${f[8]}" }
                val l = f[1].split(',')
                require(l.isNotEmpty() && l.all { it.isNotBlank() }) { "bad layouts: ${f[1]}" }
                require(layouts[f[0]]?.let { it == l } ?: true) { "${f[0]} lists other layouts on another line" }
                layouts[f[0]] = l
                files.getOrPut(f[0]) { mutableListOf() } += PackFile(f[0], kind, f[3], f[4], bytes, f[6], unpacked, f[8])
            }
            val packs = files.map { (id, list) -> LanguagePack(id, layouts.getValue(id), list) }
            // a file shared by packs (sh.kdic) is one file: the same pin wherever it is listed
            packs.flatMap { it.files }.groupBy { it.localName }.forEach { (name, same) ->
                require(same.map { Triple(it.sha256, it.bytes, it.unpackedBytes) }.toSet().size == 1) { "$name is pinned twice differently" }
            }
            require(packs.flatMap { it.layouts }.let { it.size == it.toSet().size }) { "a layout is in two packs" }
            require(releases.size == 1) { "the catalog needs one release line, has ${releases.size}" }
            val names = packs.flatMap { it.files }.map { it.name }.toSet()
            require(fallbacks.keys.all { it in names }) { "a fallback line names a file the catalog does not pin" }
            require(fallbacks.values.none { it.release == releases[0] }) { "a fallback to the catalog's own release" }
            val pins = packs.flatMap { it.files }.associateBy { it.name }
            for ((name, list) in olders) {
                val pin = requireNotNull(pins[name]) { "an older line names a file the catalog does not pin: $name" }
                require(list.none { it.release == releases[0] }) { "an older line for the catalog's own release: $name" }
                require(list.none { it.sha256 == pin.sha256 }) { "an older line pins the current file: $name" }
                require(name !in fallbacks) { "$name has a fallback and an older line" }
            }
            return LanguagePackCatalog(packs, releases[0], flavor, fallbacks, olders)
        }
    }
}

/**
 * Where the packs live on the phone: `<root>/<file>`, unpacked, each with a pin note (`<file>.sha256`) holding the SHA-256 the
 * download was verified against, as the translation models ([ModelStore]). [root] is in the app's private no-backup folder.
 *
 * A file is in place only when its note equals this build's pin and its size is the catalog's unpacked size: a file without a
 * note, verified for another pin (an older or newer Kaon), or cut short, counts as missing; one verified for the pin of an
 * `older` line (an earlier release's version, kept from an earlier Kaon) is still used, with this build's version offered as an
 * update. Checking is a few file lookups and a 64-byte read, never a hash of the whole file (the whole file was hashed when it
 * was downloaded or imported). Nothing here touches the network.
 */
class LanguagePackStore(val root: File, val catalog: LanguagePackCatalog) {

    /** [file] is on the phone, verified: this build's version of it. */
    fun inPlace(file: PackFile): Boolean = ModelStore.verified(root, file.localName, file.sha256, file.unpackedBytes)

    /**
     * The older version of [file] on the phone ([LanguagePackCatalog.olderFor]: what an earlier Kaon downloaded and verified, its
     * pin note and size those of an earlier release), or null. The same check as [inPlace], against that release's pin.
     */
    fun olderInPlace(file: PackFile): LanguagePackCatalog.Older? =
        catalog.olderFor(file).firstOrNull { ModelStore.verified(root, file.localName, it.sha256, it.unpackedBytes) }

    /** [file] can be used: this build's version, or an older one this build still accepts ([olderInPlace]). */
    fun usableFile(file: PackFile): Boolean = inPlace(file) || olderInPlace(file) != null

    /** Every file of the pack [id] is on the phone, verified. */
    fun installed(id: String): Boolean = catalog.pack(id)?.files?.all(::inPlace) == true

    /**
     * The pack [id] can be typed with: its [LanguagePack.core] files are on the phone, verified (a pack of an older release, without
     * a file a newer one added, such as the next-word table, still is; so is one whose file is an older version, [usableFile]).
     */
    fun usable(id: String): Boolean = catalog.pack(id)?.core?.all(::usableFile) == true

    /** The files of [id] not on the phone in this build's version (all of them for a pack never downloaded; an older one too). */
    fun missing(id: String): List<PackFile> = catalog.pack(id)?.files?.filterNot(::inPlace).orEmpty()

    /** The packs on the phone, in the catalog's order. */
    fun installedPacks(): List<String> = catalog.packs.filter { installed(it.id) }.map { it.id }

    /**
     * The files on the phone that a pack put there, verified, by their local name (`bn.kdic` to its file): what the keyboard
     * reads instead of an asset; an older version this build accepts ([usableFile]) as well. Empty, after one lookup of a folder
     * that does not exist, for whoever never added a language.
     */
    fun verifiedFiles(): Map<String, File> {
        if (!root.isDirectory) return emptyMap()
        val out = HashMap<String, File>()
        for (f in catalog.packs.flatMap { it.files }.distinctBy { it.localName }) {
            if (usableFile(f)) out[f.localName] = File(root, f.localName)
        }
        return out
    }

    /** Bytes the files of [id] take on the phone (the files and their notes; a shared file counts for each pack). */
    fun bytesOnDisk(id: String): Long {
        val pack = catalog.pack(id) ?: return 0
        return pack.files.sumOf { f ->
            listOf(File(root, f.localName), File(root, f.localName + ModelStore.NOTE_SUFFIX)).filter { it.isFile }.sumOf { it.length() }
        }
    }

    /**
     * Deletes the files of [id], with their notes and partial downloads, except a file another pack on the phone still uses
     * (Croatian's dictionary while Bosnian stays), or one of the packs in [keep] needs (one being downloaded). Another pack counts
     * as on the phone when it can be typed with ([usable]): a pack of an older release, without a file a newer one added (the
     * next-word table), still uses the dictionary it shares. With [only], just those of its files (by local name).
     */
    fun remove(id: String, keep: Set<String> = emptySet(), only: Set<String>? = null): Boolean {
        val pack = catalog.pack(id) ?: return true
        val kept = catalog.packs.filter { other -> other.id != id && (other.id in keep || usable(other.id)) }
            .flatMap { it.files }.map { it.localName }.toSet()
        var ok = true
        for (f in pack.files) {
            if (f.localName in kept || (only != null && f.localName !in only)) continue
            for (name in listOf(f.localName, f.localName + ModelStore.NOTE_SUFFIX, f.name + PART, f.localName + TMP)) {
                val file = File(root, name)
                if (file.exists() && !file.delete()) ok = false
            }
        }
        return ok
    }

    private companion object {
        const val PART = ".part"
        const val TMP = ".tmp"
    }
}
