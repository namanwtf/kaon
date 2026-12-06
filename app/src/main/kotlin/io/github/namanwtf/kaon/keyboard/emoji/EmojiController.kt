package io.github.namanwtf.kaon.keyboard.emoji

import io.github.namanwtf.kaon.keyboard.StripSearch

/**
 * The emoji panel's brain, with no views in it (so it is tested on the JVM): which of panel, search and letters is showing,
 * what the sections and the search results are, and what choosing an emoji does (insert it, remember it as recent, remember
 * a skin tone). The service owns one and draws what it says.
 */
class EmojiController(
    private val repo: EmojiRepository,
    private val store: EmojiStore,
    private val host: Host,
) {
    interface Host {
        /** Inserts [text] at the cursor of the field; false when there is no field. */
        fun insertEmoji(text: String): Boolean

        /** Whether the field allows remembering what is done in it (false in password, incognito and no-suggestion fields). */
        fun mayRemember(): Boolean

        /** The id of the layout in use, for the language of the names. */
        fun layoutId(): String

        fun categoryTitle(category: EmojiCategory): String
        val recentsTitle: String
        val searchHint: String
        val searchEmpty: String

        /** What is shown changed: draw it again. Main thread. */
        fun changed()

        /**
         * Inserts [text], an emoji suggested for the word at the cursor, after that word (keeping the word, with the spacing a
         * picked word gets); false when there is no field.
         */
        fun insertSuggestedEmoji(text: String): Boolean

        /** The emoji suggested for the word being typed changed ([items], empty for none). Main thread. */
        fun suggestionsChanged(items: List<EmojiItem>) {}
    }

    enum class Mode { CLOSED, PANEL, SEARCH }

    var mode = Mode.CLOSED
        private set

    var query = ""
        private set

    private var cachedSections: List<EmojiSection>? = null
    private var cachedResults: List<EmojiItem>? = null

    val data: EmojiData? get() = repo.data

    // ---- suggestions while typing ----

    /** Whether emoji are suggested while typing (the service sets it from the "Suggest emoji" preference). */
    var suggestEnabled = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                suggester?.reset()
                setShown(NONE)
            } else evaluate()
        }

    /** The emoji now suggested, best first (empty for none). */
    var suggestions: List<EmojiItem> = NONE
        private set

    private var suggester: EmojiSuggester? = null
    private var suggesterIndex: EmojiWordIndex? = null
    private var ctxWord = ""
    private var ctxCompleted = false
    private var ctxStartsSentence = false
    private var loadRequested = false

    /**
     * What is typed changed ([InputLogic.Listener.onEmojiContext]): [word] is the word being typed, or just finished when
     * [completed], or empty when there is none; [startsSentence]: it is the first word of its sentence.
     */
    fun onWordContext(word: String, completed: Boolean, startsSentence: Boolean) {
        ctxWord = word
        ctxCompleted = completed
        ctxStartsSentence = startsSentence
        evaluate()
    }

    private fun evaluate() {
        if (ctxWord.isEmpty() || !suggestEnabled || mode != Mode.CLOSED || !host.mayRemember()) {
            if (ctxWord.isEmpty()) suggester?.update("", false, false)
            setShown(NONE)
            return
        }
        val d = data
        if (d == null) {
            // the first word typed starts reading the data; the answer comes when it is there
            if (!loadRequested) {
                loadRequested = true
                repo.ensureLoaded(host.layoutId()) {
                    loadRequested = false
                    invalidate(notify = false)
                    evaluate()
                }
            }
            setShown(NONE)
            return
        }
        val index = d.suggest
        if (index == null) {
            setShown(NONE)
            return
        }
        var s = suggester
        if (s == null || suggesterIndex !== index) {
            s = EmojiSuggester(index)
            suggester = s
            suggesterIndex = index
        }
        val n = s.update(ctxWord, ctxCompleted, ctxStartsSentence)
        if (n == 0) {
            setShown(NONE)
            return
        }
        var items: ArrayList<EmojiItem>? = null
        for (k in 0 until n) {
            val e = d.list.entries.getOrNull(s.picks[k]) ?: continue
            if (!d.isSupported(e)) continue
            if (items == null) items = ArrayList(2)
            items += itemFor(d, e, if (e.tones != null) store.tone(e.text) else -1)
        }
        if (items == null) {
            setShown(NONE)
            return
        }
        val old = suggestions
        if (old.size == items.size && old.indices.all { old[it].display == items[it].display }) return
        setShown(items)
    }

    private fun setShown(items: List<EmojiItem>) {
        if (suggestions.isEmpty() && items.isEmpty()) return
        suggestions = items
        host.suggestionsChanged(items)
    }

    /** The user tapped suggested emoji [index]: it goes in after the word, counts in the recents, and what was suggested goes away. */
    fun chooseSuggestion(index: Int) {
        val item = suggestions.getOrNull(index) ?: return
        if (!host.insertSuggestedEmoji(item.display)) return
        if (host.mayRemember()) {
            store.addRecent(item.display)
            cachedSections = null
        }
        suggester?.chosen()
        setShown(NONE)
    }

    /** Starts reading the emoji data in the background (no effect once it is loaded). Cheap enough to call when the toolbar is shown. */
    fun preload() {
        repo.ensureLoaded(host.layoutId()) { invalidate() }
    }

    fun openPanel() {
        setShown(NONE)
        mode = Mode.PANEL
        query = ""
        invalidate(notify = false)
        repo.ensureLoaded(host.layoutId()) { invalidate() }
        host.changed()
    }

    fun closeAll() {
        if (mode == Mode.CLOSED && query.isEmpty()) return
        mode = Mode.CLOSED
        query = ""
        cachedResults = null
        host.changed()
        evaluate()
    }

    fun openSearch() {
        if (mode == Mode.CLOSED) return
        setShown(NONE)
        mode = Mode.SEARCH
        query = ""
        cachedResults = null
        host.changed()
    }

    /** Leaves the search and shows the panel again. */
    fun closeSearch() {
        if (mode != Mode.SEARCH) return
        mode = Mode.PANEL
        query = ""
        cachedResults = null
        host.changed()
    }

    /** A new field starts: everything closes. */
    fun reset() {
        suggester?.reset()
        suggestions = NONE
        ctxWord = ""
        mode = Mode.CLOSED
        query = ""
        cachedResults = null
        cachedSections = null
    }

    /** The emoji data was freed or the language changed: the next [sections] is read again. */
    fun invalidate(notify: Boolean = true) {
        cachedSections = null
        cachedResults = null
        if (notify) host.changed()
    }

    fun release() {
        repo.release()
        loadRequested = false
        cachedSections = null
        cachedResults = null
    }

    // ---- the panel ----

    /** The sections of the panel: recent emoji (when there are any), then the categories. Empty while the data is loading. */
    fun sections(): List<EmojiSection> {
        cachedSections?.let { return it }
        val d = data ?: return emptyList()
        val out = ArrayList<EmojiSection>(10)
        val recents = recentItems(d)
        if (recents.isNotEmpty()) out += EmojiSection(EmojiSection.RECENTS_KEY, host.recentsTitle, RECENTS_TAB, recents, isRecents = true)
        for (c in EmojiCategory.entries) {
            val items = ArrayList<EmojiItem>()
            for (e in d.list.inCategory(c)) {
                if (!d.isSupported(e)) continue
                items += itemFor(d, e, if (e.tones != null) store.tone(e.text) else -1)
            }
            if (items.isNotEmpty()) out += EmojiSection(c.ordinal, host.categoryTitle(c), c.tabGlyph, items)
        }
        cachedSections = out
        return out
    }

    private fun recentItems(d: EmojiData): List<EmojiItem> {
        val out = ArrayList<EmojiItem>()
        for (r in store.recents()) {
            val e = d.list.find(r) ?: continue
            if (!d.isSupported(e)) continue
            out += EmojiItem(r, e, e.tones?.indexOf(r) ?: -1)
        }
        return out
    }

    private fun itemFor(d: EmojiData, e: EmojiEntry, tone: Int): EmojiItem {
        val text = d.textFor(e, tone)
        return EmojiItem(text, e, if (text == e.text) -1 else tone)
    }

    // ---- choosing ----

    fun choose(item: EmojiItem) {
        if (!host.insertEmoji(item.display)) return
        if (host.mayRemember()) store.addRecent(item.display)
    }

    /** [tone] 0..4 chosen for [item] on the tone popup (or -1 for the plain emoji): inserted, and remembered for this emoji. */
    fun chooseTone(item: EmojiItem, tone: Int) {
        val e = item.entry ?: return
        val d = data ?: return
        val text = if (tone < 0) e.text else d.textFor(e, tone)
        if (!host.insertEmoji(text)) return
        if (host.mayRemember()) {
            store.setTone(e.text, if (text == e.text) -1 else tone)
            store.addRecent(text)
            invalidate()
        }
    }

    fun removeRecent(item: EmojiItem) {
        store.removeRecent(item.display)
        invalidate()
    }

    // ---- search ----

    fun typeSearch(text: String) {
        if (mode != Mode.SEARCH || text.isEmpty()) return
        if (query.length + text.length > MAX_QUERY) return
        query += text
        cachedResults = null
        host.changed()
    }

    /** Backspace in the search field. */
    fun deleteSearch() {
        if (mode != Mode.SEARCH || query.isEmpty()) return
        query = query.substring(0, query.offsetByCodePoints(query.length, -1))
        cachedResults = null
        host.changed()
    }

    /** Removes the last word of the query (the delete-word gesture). */
    fun deleteSearchWord() {
        if (mode != Mode.SEARCH || query.isEmpty()) return
        query = query.trimEnd().substringBeforeLast(' ', "")
        cachedResults = null
        host.changed()
    }

    private fun results(): List<EmojiItem> {
        cachedResults?.let { return it }
        val d = data
        val out = ArrayList<EmojiItem>()
        if (d != null) {
            if (query.isBlank()) {
                out += recentItems(d)
            } else {
                for (e in d.search.search(query, accept = d::isSupported)) out += itemFor(d, e, if (e.tones != null) store.tone(e.text) else -1)
            }
        }
        cachedResults = out
        return out
    }

    /** What the strip shows while searching. */
    fun searchState(): StripSearch {
        val r = results()
        return StripSearch(query, r.map { it.display }, r.map { it.entry?.name?.ifEmpty { null } ?: it.display }, host.searchHint, host.searchEmpty)
    }

    /** The user tapped result [index] of the strip. */
    fun chooseResult(index: Int) {
        val item = results().getOrNull(index) ?: return
        choose(item)
    }

    companion object {
        const val RECENTS_TAB = "🕒"
        const val MAX_QUERY = 40
        private val NONE: List<EmojiItem> = emptyList()
    }
}
