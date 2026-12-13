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

        private val CODE = Regex("[a-z]{2}")
    }
}

/** What a file of a model is for: the network itself, its SentencePiece vocabulary, or the lexical shortlist. */
enum class FileKind { MODEL, VOCAB, LEX }

/**
 * One file of a model as Kaon's release carries it: [name] (gzip compressed, `.gz`), its SHA-256 [sha256] (of the compressed
 * file, the bytes that are downloaded), its size [bytes] and its size once unpacked [unpackedBytes]. [source] is where Mozilla
 * publishes it (for the record; the app never asks Mozilla for anything).
 */
data class CatalogFile(
    val direction: Direction,
    val kind: FileKind,
    val name: String,
    val sha256: String,
    val bytes: Long,
    val unpackedBytes: Long,
    val source: String,
) {
    /** The name on the phone: unpacked, without `.gz`. */
    val localName: String get() = name.removeSuffix(".gz")
}

/** The model of one [direction]: its three files and Mozilla's name for its size ("tiny", "base-memory"). */
data class DirectionModel(val direction: Direction, val architecture: String, val files: List<CatalogFile>) {
    fun file(kind: FileKind): CatalogFile = files.first { it.kind == kind }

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
) {
    private val byDirection: Map<Direction, DirectionModel> =
        languages.flatMap { it.directions }.associateBy { it.direction }

    fun model(direction: Direction): DirectionModel? = byDirection[direction]

    fun language(code: String): CatalogLanguage? = languages.firstOrNull { it.code == code }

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
        private val NAME = Regex("[A-Za-z0-9._-]+\\.gz")

        /**
         * Reads the catalog's lines (`direction architecture kind name sha256 bytes unpacked_bytes source`, tab separated; `#`
         * starts a comment), and its one `release<TAB>translate-models-N` line. A malformed line is an error: the file is part
         * of the build, and a test reads it.
         */
        fun parse(input: InputStream): ModelCatalog {
            val files = LinkedHashMap<Direction, MutableList<CatalogFile>>()
            val architectures = HashMap<Direction, String>()
            val releases = ArrayList<String>()
            input.bufferedReader(Charsets.UTF_8).forEachLine { raw ->
                val line = raw.trimEnd('\r')
                if (line.isBlank() || line.startsWith("#")) return@forEachLine
                val f = line.split('\t')
                if (f[0] == "release") {
                    require(f.size == 2 && RELEASE.matches(f[1])) { "bad release line: $line" }
                    releases += f[1]
                    return@forEachLine
                }
                require(f.size == 8) { "catalog line has ${f.size} fields: $line" }
                val direction = requireNotNull(Direction.parse(f[0])) { "bad direction: ${f[0]}" }
                require(ENGLISH == direction.from || ENGLISH == direction.to) { "not to or from English: $direction" }
                val kind = when (f[2]) {
                    "model" -> FileKind.MODEL
                    "vocab" -> FileKind.VOCAB
                    "lex" -> FileKind.LEX
                    else -> throw IllegalArgumentException("bad kind: ${f[2]}")
                }
                require(NAME.matches(f[3])) { "bad file name: ${f[3]}" }
                require(PIN.matches(f[4])) { "bad SHA-256 for ${f[3]}" }
                val bytes = f[5].toLong()
                val unpacked = f[6].toLong()
                require(bytes > 0 && unpacked > 0) { "bad size for ${f[3]}" }
                architectures[direction] = f[1]
                files.getOrPut(direction) { mutableListOf() } += CatalogFile(direction, kind, f[3], f[4], bytes, unpacked, f[7])
            }
            val models = files.map { (d, list) ->
                require(list.map { it.kind }.sorted() == FileKind.entries.sorted()) { "$d needs one file of each kind" }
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
            return ModelCatalog(languages, releases[0])
        }
    }
}
