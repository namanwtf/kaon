package io.github.namanwtf.kaon.prediction

import java.io.File

/** Access to the shipped dictionaries (app/src/main/assets/dicts) from the module's tests. */
object TestDicts {
    val dir: File = listOf("../app/src/main/assets/dicts", "app/src/main/assets/dicts").map(::File).firstOrNull { it.isDirectory }
        ?: error("assets/dicts not found from ${File(".").absolutePath}")

    private val cache = HashMap<String, KdicDictionary>()

    fun languages(): List<String> = dir.listFiles { f -> f.extension == "kdic" }!!.map { it.nameWithoutExtension }.sorted()

    /**
     * The dictionary of [lang] as the keyboard reads it: a language pack's dictionary (no pairs of its own) with its next-word
     * table `<lang>.kdp` when there is one.
     */
    @Synchronized
    fun load(lang: String): KdicDictionary = cache.getOrPut(lang) {
        val d = KdicDictionary.read(File(dir, "$lang.kdic").readBytes())
        val pairs = File(dir, "$lang.kdp")
        if (!d.hasBigrams && pairs.isFile) d.withPairsFrom(pairs.readBytes()) else d
    }

    /** The dictionary file of [lang] alone, without a pack's next-word table. */
    fun loadWithoutPackPairs(lang: String): KdicDictionary = KdicDictionary.read(File(dir, "$lang.kdic").readBytes())

    /** Standard QWERTY geometry: rows are staggered by 1/4 and 3/4 key. */
    val qwerty: KeyNeighbours = neighboursFromRows(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), listOf(0f, 0.25f, 0.75f))

    fun engine(vararg langs: String, user: UserDictionary? = null, config: PredictionConfig = PredictionConfig()) =
        PredictionEngine(langs.map { load(it) }, user, qwerty, config)
}
