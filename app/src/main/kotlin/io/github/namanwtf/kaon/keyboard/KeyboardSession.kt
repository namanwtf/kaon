package io.github.namanwtf.kaon.keyboard

/**
 * Which page the keyboard shows: current language, current page (letters / symbols), the kind of field and the number-row
 * setting. Pure state on top of [LayoutRepository], so it is tested without a device.
 */
class KeyboardSession(private val repo: LayoutRepository) {
    var languageId: String = LayoutRepository.DEFAULT_LANGUAGE
        private set

    /** The page the user navigated to inside a letters field. */
    var layer: LayerKind = LayerKind.LETTERS
        private set

    /** What the field needs: [LayerKind.LETTERS] for text, or a pad for number and phone fields. */
    var fieldLayer: LayerKind = LayerKind.LETTERS
        private set
    var variant: FieldVariant = FieldVariant.TEXT
        private set
    var numberRow: Boolean = false

    /** Show the microphone key on plain text pages (the keyboard sets it when dictation is switched on and the add-on is installed). */
    var voiceKey: Boolean = false

    /** Show the emoji key on plain text pages (where the microphone key goes; the keyboard sets one or the other). */
    var emojiKey: Boolean = false

    /** Show the globe key; false with only one language in use (see `KaonPrefs.Keys.ONE_LANGUAGE_GLOBE`). */
    var languageKey: Boolean = true

    /** What a long press on the comma key offers besides its characters ([PopupActions]). */
    var commaActions: List<String> = emptyList()

    fun setLanguage(id: String) {
        languageId = if (repo.getOrNull(id)?.isLetterPage == true) id else LayoutRepository.DEFAULT_LANGUAGE
        layer = LayerKind.LETTERS
    }

    /**
     * A new field started: go back to its home page. With [keepPage] (the same field restarting, e.g. after the app
     * re-attached) the page the user navigated to stays, as long as the kind of field is the same.
     */
    fun startField(fieldLayer: LayerKind, variant: FieldVariant, keepPage: Boolean = false) {
        val same = keepPage && fieldLayer == this.fieldLayer && variant == this.variant
        this.fieldLayer = fieldLayer
        this.variant = variant
        if (!same) layer = LayerKind.LETTERS
    }

    fun switchLayer(target: LayerKind) {
        if (fieldLayer != LayerKind.LETTERS) return // pads have no other pages
        layer = target
    }

    /** The page to draw now. */
    fun current(): KeyboardLayout =
        if (fieldLayer != LayerKind.LETTERS) repo.resolve(languageId, fieldLayer, FieldVariant.TEXT, false, languageKey = languageKey)
        else repo.resolve(languageId, layer, variant, numberRow, voiceKey, emojiKey, languageKey, commaActions)

    /** The language layout of the current language (for its name and locale). */
    fun language(): KeyboardLayout = repo.get(languageId)

    /**
     * The language after the current one in [enabled] (wrapping), or null if there is no other usable one.
     * Unknown ids are skipped.
     */
    fun nextLanguage(enabled: List<String>): String? {
        val usable = enabled.filter { repo.getOrNull(it)?.isLetterPage == true }.distinct()
        if (usable.size < 2 && usable.firstOrNull() == languageId) return null
        if (usable.isEmpty()) return null
        val at = usable.indexOf(languageId)
        val next = usable[(at + 1) % usable.size]
        return if (next == languageId) null else next
    }
}
