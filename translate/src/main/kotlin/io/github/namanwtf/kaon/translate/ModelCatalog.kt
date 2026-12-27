package io.github.namanwtf.kaon.translate

import java.io.InputStream

/** One way of translating, between English and another language: "en-hi" is English to Hindi. */
data class Direction(val from: String, val to: String) {
    val id: String get() = "$from-$to"

    override fun toString(): String = id

    companion object {
        fun parse(id: String): Direction? {
            val parts = id.split('-')
            return if (parts.size == 2 && parts.all { CODE.matches(it) } && parts[0] != parts[1]) Direction(parts[0], parts[1]) else null
        }

        /** A language code as Mozilla's models name it: "hi", and "zh_hant" for Chinese in Traditional characters. */
        private val CODE = Regex("[a-z]{2}(_[a-z]{4})?")
    }
}

/**
 * What a file of a model is for: the network itself, its SentencePiece vocabulary, or the lexical shortlist. A model has one
 * vocabulary for both sides ([VOCAB]) or, like Mozilla's newer Chinese, Japanese and Korean models, one for the text it reads
 * ([SRC_VOCAB]) and one for the text it writes ([TRG_VOCAB]).
 */
enum class FileKind { MODEL, VOCAB, LEX, SRC_VOCAB, TRG_VOCAB }

/**
 * One file of a model as Kaon's release carries it: [name] (gzip compressed, `.gz`), its SHA-256 [sha256] (of the compressed
 * file, the bytes that are downloaded), its size [bytes] and its size once unpacked [unpackedBytes]. Where Mozilla publishes it
 * is recorded in tools/translate/sources.tsv, not in the app (which never asks Mozilla for anything).
 */
data class CatalogFile(
    val direction: Direction,
    val kind: FileKind,
    val name: String,
    val sha256: String,
    val bytes: Long,
    val unpackedBytes: Long,
) {
    /** The name on the phone: unpacked, without `.gz`. */
    val localName: String get() = name.removeSuffix(".gz")
}

/** The model of one [direction]: its three files and Mozilla's name for its size ("tiny", "base-memory"). */
data class DirectionModel(val direction: Direction, val architecture: String, val files: List<CatalogFile>) {
    fun file(kind: FileKind): CatalogFile = files.first { it.kind == kind }

    /** The vocabulary of the text it reads: the one vocabulary, or the source one of a model with two. */
    val sourceVocab: CatalogFile get() = files.firstOrNull { it.kind == FileKind.VOCAB } ?: file(FileKind.SRC_VOCAB)

    /** The vocabulary of the text it writes. */
    val targetVocab: CatalogFile get() = files.firstOrNull { it.kind == FileKind.VOCAB } ?: file(FileKind.TRG_VOCAB)

    /** What a download of it costs. */
    val downloadBytes: Long get() = files.sumOf { it.bytes }

    /** The room it takes once unpacked. */
    val diskBytes: Long get() = files.sumOf { it.unpackedBytes }
}

/**
 * A language the models translate to and from English: both [directions] are downloaded together, as one choice in Settings,
 * Translation. English itself is always there (it is the other side of every model) and is not a [CatalogLanguage].
 */
data class CatalogLanguage(val code: String, val toLanguage: DirectionModel, val toEnglish: DirectionModel) {
    val directions: List<DirectionModel> get() = listOf(toLanguage, toEnglish)
    val downloadBytes: Long get() = toLanguage.downloadBytes + toEnglish.downloadBytes
    val diskBytes: Long get() = toLanguage.diskBytes + toEnglish.diskBytes
}

/**
 * The models this build of Kaon knows: read from `models.tsv` (written by tools/translate/make_catalog.py), compiled into the
 * app. Every file has a SHA-256 pin; a file of the release whose bytes are not exactly these is never kept.
 */
class ModelCatalog(
    val languages: List<CatalogLanguage>,
    /**
     * The release that carries these files (`translate-models-N`, the catalog's `release` line): a release is never changed
     * once published, so new pins come with a new tag (CI compares them with tools/downloads/manifests/<tag>.tsv).
     */
    val release: String = FIRST_RELEASE,
    /**
     * The directions whose files an earlier release carries byte for byte (the catalog's `fallback` lines: direction to that
     * release): while [release] is not published, their files may come from there instead ([fallbackFor]). CI checks every
     * file of such a direction against that release's manifest.
     */
    val fallbacks: Map<Direction, String> = emptyMap(),
) {
    /**
     * The earlier release [file] may also be fetched from, or null (a model new in [release]). The bytes are checked against the
     * same pin wherever they come from.
     */
    fun fallbackFor(file: CatalogFile): String? = fallbacks[file.direction]?.takeIf { it != release }

    private val byDirection: Map<Direction, DirectionModel> =
        languages.flatMap { it.directions }.associateBy { it.direction }

    private val byName: Map<String, CatalogFile> by lazy { byDirection.values.flatMap { it.files }.associateBy { it.name } }

    fun model(direction: Direction): DirectionModel? = byDirection[direction]

    /** The file of the release named [name], or null. */
    fun file(name: String): CatalogFile? = byName[name]

    fun language(code: String): CatalogLanguage? = languages.firstOrNull { it.code == code }

    /**
     * Whether [code] is a language of the first release, translate-models-1 (both its directions are that release's files
     * byte for byte, or this catalog is that release): the languages 0.1.37 translated with translate-engine-1, which an
     * update keeps translating with that engine when it is still on the phone (docs/TRANSLATE.md).
     */
    fun inFirstRelease(code: String): Boolean = language(code)?.directions?.all {
        release == FIRST_RELEASE || fallbacks[it.direction] == FIRST_RELEASE
    } == true

    /** Every language that can be chosen on either side: English first, then the catalog's. */
    val codes: List<String> get() = listOf(ENGLISH) + languages.map { it.code }

    companion object {
        const val ENGLISH = "en"

        const val FIRST_RELEASE = "translate-models-1"
        private val RELEASE = Regex("translate-models-[1-9][0-9]{0,3}")

        /** The catalog compiled into this build. */
        /** Where the catalog is among the app's Java resources: an absolute path, so that a minified build finds it too. */
        const val RESOURCE = "/io/github/namanwtf/kaon/translate/models.tsv"

        val BUILT_IN: ModelCatalog by lazy {
            val stream = ModelCatalog::class.java.getResourceAsStream(RESOURCE) ?: error("models.tsv is missing from the build")
            stream.use { parse(it) }
        }

        private val PIN = Regex("[0-9a-f]{64}")

        /** The files a direction has: a model, one vocabulary or a source and a target one, and a shortlist. */
        private val KIND_SETS = listOf(
            listOf(FileKind.MODEL, FileKind.VOCAB, FileKind.LEX),
            listOf(FileKind.MODEL, FileKind.LEX, FileKind.SRC_VOCAB, FileKind.TRG_VOCAB),
        )
        private val NAME = Regex("[A-Za-z0-9._-]+\\.gz")

        /**
         * Reads the catalog's lines (`direction architecture kind name sha256 bytes unpacked_bytes`, tab separated; `#` starts a
         * comment), its one `release<TAB>translate-models-N` line and its `fallback<TAB>translate-models-N<TAB>direction`
         * lines. A malformed line is an error: the file is part of the build, and a test reads it.
         */
        fun parse(input: InputStream): ModelCatalog {
            val files = LinkedHashMap<Direction, MutableList<CatalogFile>>()
            val architectures = HashMap<Direction, String>()
            val releases = ArrayList<String>()
            val fallbacks = LinkedHashMap<Direction, String>()
            input.bufferedReader(Charsets.UTF_8).forEachLine { raw ->
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) return@forEachLine
                val f = line.split('\t')
                if (f[0] == "release") {
                    require(f.size == 2 && RELEASE.matches(f[1])) { "bad release line: $line" }
                    releases += f[1]
                    return@forEachLine
                }
                if (f[0] == "fallback") {
                    val d = if (f.size == 3 && RELEASE.matches(f[1])) Direction.parse(f[2]) else null
                    require(d != null && fallbacks.put(d, f[1]) == null) { "bad fallback line: $line" }
                    return@forEachLine
                }
                require(f.size == 7) { "catalog line has ${f.size} fields: $line" }
                val direction = requireNotNull(Direction.parse(f[0])) { "bad direction: ${f[0]}" }
                require(ENGLISH == direction.from || ENGLISH == direction.to) { "not to or from English: $direction" }
                val kind = when (f[2]) {
                    "model" -> FileKind.MODEL
                    "vocab" -> FileKind.VOCAB
                    "lex" -> FileKind.LEX
                    "srcvocab" -> FileKind.SRC_VOCAB
                    "trgvocab" -> FileKind.TRG_VOCAB
                    else -> throw IllegalArgumentException("bad kind: ${f[2]}")
                }
                require(NAME.matches(f[3])) { "bad file name: ${f[3]}" }
                require(PIN.matches(f[4])) { "bad SHA-256 for ${f[3]}" }
                val bytes = f[5].toLong()
                val unpacked = f[6].toLong()
                require(bytes > 0 && unpacked > 0) { "bad size for ${f[3]}" }
                architectures[direction] = f[1]
                files.getOrPut(direction) { mutableListOf() } += CatalogFile(direction, kind, f[3], f[4], bytes, unpacked)
            }
            val models = files.map { (d, list) ->
                require(list.map { it.kind }.sorted() in KIND_SETS) { "$d needs a model, a vocabulary (or two) and a shortlist" }
                DirectionModel(d, architectures.getValue(d), list.sortedBy { it.kind })
            }.associateBy { it.direction }
            require(models.values.flatMap { it.files }.map { it.name }.toSet().size == models.values.sumOf { it.files.size }) {
                "a file name is used twice"
            }
            val codes = models.keys.flatMap { listOf(it.from, it.to) }.filter { it != ENGLISH }.distinct()
            val languages = codes.mapNotNull { code ->
                val to = models[Direction(ENGLISH, code)]
                val back = models[Direction(code, ENGLISH)]
                if (to != null && back != null) CatalogLanguage(code, to, back) else null
            }
            require(releases.size == 1) { "the catalog needs one release line, has ${releases.size}" }
            require(fallbacks.keys.all { it in models }) { "a fallback for a direction the catalog does not have" }
            return ModelCatalog(languages, releases[0], fallbacks)
        }
    }
}
