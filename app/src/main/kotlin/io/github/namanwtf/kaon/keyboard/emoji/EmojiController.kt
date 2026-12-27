package io.github.namanwtf.kaon.keyboard.emoji

import io.github.namanwtf.kaon.ime.cjk.Hangul
import io.github.namanwtf.kaon.keyboard.StripSearch
import io.github.namanwtf.kaon.keyboard.stickers.Sticker
import io.github.namanwtf.kaon.keyboard.stickers.StickerCatalog

/**
 * The emoji panel's brain, with no views in it (so it is tested on the JVM): which of panel, search and letters is showing,
 * what the sections and the search results are, and what choosing an emoji does (insert it, remember it as recent, remember
 * a skin tone). The service owns one and draws what it says.
 */
class EmojiController(
    private val repo: EmojiRepository,
    private val store: EmojiStore,
    private val host: Host,
    /** The recent stickers (docs/STICKERS.md), kept like the recent emoji; none: no recents. */
    private val stickerStore: EmojiStore? = null,
) {
    interface Host {
        /** Inserts [text] at the cursor of the field; false when there is no field. */
        fun insertEmoji(text: String): Boolean

        /** Whether the field allows remembering what is done in it (false in password, incognito and no-suggestion fields). */
        fun mayRemember(): Boolean

        /** The id of the layout in use, for the language of the names. */
        fun layoutId(): String

        fun categoryTitle(category: EmojiCategory): String

        /** The title of kaomoji group [id] ("joy", "love"... see [Kaomoji.GROUPS]); the tab's name is [kaomojiTabTitle]. */
        fun kaomojiTitle(id: String): String = id
        val kaomojiTabTitle: String get() = "Kaomoji"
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

        /** [insertSuggestedEmoji], finishing the word being typed as [completeTo] ("birthday" for "birthd") when it is not null. */
        fun insertSuggestedEmoji(text: String, completeTo: String?): Boolean = insertSuggestedEmoji(text)

        /** The emoji suggested for the word being typed changed ([items], empty for none). Main thread. */
        fun suggestionsChanged(items: List<EmojiItem>) {}

        /** Whether stickers may be shown in this field (the setting is on; not a password or incognito field, not locked). */
        fun stickersAllowed(): Boolean = false

        /** Sends [sticker] to the field's app. */
        fun insertSticker(sticker: Sticker): StickerSend = StickerSend.FAILED

        /** The titles of the sticker sections: the tab, the recent ones, the user's own. */
        val stickersTitle: String get() = "Stickers"
        val recentStickersTitle: String get() = "Recent stickers"
        val ownStickersTitle: String get() = "Your stickers"
        val stickerSearchHint: String get() = searchHint
    }

    /** What sending a sticker did: it went in, the field takes no pictures (nothing was inserted), or it failed. */
    enum class StickerSend { SENT, NOT_ACCEPTED, FAILED }

    enum class Mode { CLOSED, PANEL, SEARCH }

    var mode = Mode.CLOSED
        private set

    var query = ""
        private set

    private var cachedSections: List<EmojiSection>? = null
    private var cachedWithStickers = false

    /**
     * The stickers on the phone (the service reads them when the panel opens, off the main thread); [StickerCatalog.EMPTY]: none,
     * and the panel is that of 0.1.37.
     */
    var stickers: StickerCatalog = StickerCatalog.EMPTY
        set(value) {
            if (field === value) return
            field = value
            invalidate(notify = mode != Mode.CLOSED)
        }

    /** The search is for stickers (it was opened on the Stickers tab). */
    var stickerSearch = false
        private set

    /** A sticker the field could not take, offered to be shared instead (the panel says so); null: none. */
    var unsent: Sticker? = null
        private set

    /** Sending the last sticker failed (the panel says so calmly). */
    var sendFailed = false
        private set

    private fun stickersShown() = !stickers.isEmpty && host.stickersAllowed()
    private var cachedResults: List<EmojiItem>? = null

    /** The loaded data, if it is for the language of the layout in use (after a language switch it is null until the new one is read). */
    val data: EmojiData? get() = repo.data?.takeIf { repo.isFor(it, host.layoutId()) }

    /** "Kaomoji tab" (the service sets it from the preference): the panel ends with the kaomoji. Off: the panel of 0.1.13. */
    var kaomojiTab = false
        set(value) {
            if (field == value) return
            field = value
            repo.kaomojiWanted = value
            invalidate(notify = mode != Mode.CLOSED)
        }

    /** "Emoji search in your language" (the service sets it from the preference): the names are read again when it changes. */
    var localNames: Boolean
        get() = repo.localNames
        set(value) {
            if (repo.localNames == value) return
            repo.localNames = value
            languageChanged()
        }

    /** The data could not be read (and has not been tried again since): the panel says so instead of "loading" forever. */
    val loadFailed: Boolean get() = repo.hasFailed(host.layoutId())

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

    /** Kaon 0.1.6's rarity rules for the suggestions (the service sets it from "Fewer emoji suggestions"). */
    var fewerSuggestions = false
        set(value) {
            if (field == value) return
            field = value
            suggester?.fewer = value
            evaluate()
        }

    /** The emoji now suggested, best first (empty for none). */
    var suggestions: List<EmojiItem> = NONE
        private set

    private var suggester: EmojiSuggester? = null

    /** For each suggestion shown, which of the suggester's picks it is (a glyph the font cannot draw is left out). */
    private val shownSlots = IntArray(2)
    private var suggesterIndex: EmojiWordIndex? = null
    private var ctxWord = ""
    private var ctxCompleted = false
    private var ctxStartsSentence = false
    private var ctxSentence: List<String> = NO_WORDS
    private var loadRequested = false

    /**
     * What is typed changed ([InputLogic.Listener.onEmojiContext]): [word] is the word being typed, or just finished when
     * [completed], or empty when there is none; [startsSentence]: it is the first word of its sentence; [sentence]: the words
     * before it in its sentence, oldest first.
     */
    fun onWordContext(word: String, completed: Boolean, startsSentence: Boolean, sentence: List<String> = NO_WORDS) {
        ctxWord = word
        ctxCompleted = completed
        ctxStartsSentence = startsSentence
        ctxSentence = sentence
        evaluate()
    }

    private fun evaluate() {
        if (ctxWord.isEmpty() || !suggestEnabled || mode != Mode.CLOSED || !host.mayRemember()) {
            if (ctxWord.isEmpty()) suggester?.update("", false, false, NO_WORDS)
            setShown(NONE)
            return
        }
        val d = data
        if (d == null) {
            // the first word typed starts reading the data; the answer comes when it is there. A read that failed is not repeated.
            if (!loadRequested && !loadFailed) {
                loadRequested = true
                repo.ensureLoaded(host.layoutId()) {
                    loadRequested = false
                    invalidate(notify = false)
                    evaluate()
                }
            }
            if (data == null) setShown(NONE) // (a read that finished at once has already answered)
            return
        }
        val index = d.suggest
        if (index == null) {
            setShown(NONE)
            return
        }
        var s = suggester
        if (s == null || suggesterIndex !== index) {
            s = EmojiSuggester(index, d.chat, fewerSuggestions)
            suggester = s
            suggesterIndex = index
        }
        val n = s.update(ctxWord, ctxCompleted, ctxStartsSentence, ctxSentence)
        if (n == 0) {
            setShown(NONE)
            return
        }
        var items: ArrayList<EmojiItem>? = null
        for (k in 0 until n) {
            val e = d.list.entries.getOrNull(s.picks[k]) ?: continue
            if (!d.isSupported(e)) continue
            if (items == null) items = ArrayList(2)
            shownSlots[items.size] = k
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
        // only the chip with the word's own emoji finishes a beginning ("birthd" to "birthday"), not a topic's beside it
        if (!host.insertSuggestedEmoji(item.display, suggester?.completion(shownSlots[index]))) return
        if (host.mayRemember()) {
            store.addRecent(item.display)
            cachedSections = null
        }
        suggester?.chosen()
        setShown(NONE)
    }

    /** Starts reading the emoji data in the background (no effect once it is loaded). Cheap enough to call when the toolbar is shown. */
    fun preload() {
        if (data != null || loadFailed || preloading) return
        preloading = true
        repo.ensureLoaded(host.layoutId()) {
            preloading = false
            invalidate()
        }
    }

    private var preloading = false

    fun openPanel() {
        setShown(NONE)
        repo.clearFailure() // the user asks for it: one new try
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
        stickerSearch = false
        clearNotice()
        cachedResults = null
        host.changed()
        evaluate()
    }

    fun openSearch(stickers: Boolean = false) {
        if (mode == Mode.CLOSED) return
        setShown(NONE)
        mode = Mode.SEARCH
        stickerSearch = stickers && stickersShown()
        clearNotice()
        query = ""
        cachedResults = null
        warmSearch()
        host.changed()
    }

    private var searchWarming = false

    /** Builds the search index on the loading thread, so the first query does not make the main thread do it. */
    private fun warmSearch() {
        val d = data ?: return
        if (searchWarming || d.searchIfReady() != null) return
        searchWarming = true
        repo.prepareSearch(d) {
            searchWarming = false
            cachedResults = null
            if (mode == Mode.SEARCH) host.changed()
        }
    }

    /** Leaves the search and shows the panel again. */
    fun closeSearch() {
        if (mode != Mode.SEARCH) return
        mode = Mode.PANEL
        stickerSearch = false
        query = ""
        cachedResults = null
        host.changed()
    }

    /** The layout language changed (the word index and the names of the other language no longer apply). */
    fun languageChanged() {
        suggester?.reset()
        suggester = null
        suggesterIndex = null
        loadRequested = false
        preloading = false
        repo.clearFailure()
        invalidate(notify = false)
        setShown(NONE)
        if (mode != Mode.CLOSED) repo.ensureLoaded(host.layoutId()) { invalidate() }
        host.changed()
        evaluate()
    }

    /** A new field starts: everything closes. */
    fun reset() {
        repo.clearFailure()
        suggester?.reset()
        suggestions = NONE
        ctxWord = ""
        ctxSentence = NO_WORDS
        mode = Mode.CLOSED
        query = ""
        stickerSearch = false
        unsent = null
        sendFailed = false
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
        stickers = StickerCatalog.EMPTY
        loadRequested = false
        preloading = false
        searchWarming = false
        cachedSections = null
        cachedResults = null
    }

    // ---- the panel ----

    /** The sections of the panel: recent emoji (when there are any), then the categories. Empty while the data is loading. */
    fun sections(): List<EmojiSection> {
        // the Stickers tab follows the field (none in a password or incognito one) and the setting, read each time
        val withStickers = stickersShown()
        cachedSections?.let { if (cachedWithStickers == withStickers) return it }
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
        if (kaomojiTab) {
            // one tab for all the kaomoji, a title for each feeling; nothing about them is remembered
            for ((g, group) in d.kaomoji.withIndex()) {
                out += EmojiSection(
                    EmojiSection.KAOMOJI_KEY + g, host.kaomojiTitle(group.id), if (g == 0) d.kaomojiTab else "",
                    group.items.map { EmojiItem(it, null) }, span = KAOMOJI_SPAN, isText = true, tabTitle = host.kaomojiTabTitle,
                )
            }
        }
        if (withStickers) addStickers(d, out)
        cachedWithStickers = withStickers
        cachedSections = out
        return out
    }

    /**
     * The Stickers tab, last: the recent stickers, the user's own, then the pack's by the emoji categories (its order is the
     * emoji list's). Every section shares one tab, whose picture is the pack's first sticker (or the user's newest).
     */
    private fun addStickers(d: EmojiData, out: ArrayList<EmojiSection>) {
        val cat = stickers
        val icon = cat.pack.firstOrNull() ?: cat.own.firstOrNull()
        var key = EmojiSection.STICKERS_KEY
        fun add(title: String, list: List<Sticker>, recents: Boolean = false) {
            if (list.isEmpty()) return
            val first = key == EmojiSection.STICKERS_KEY
            out += EmojiSection(
                key++, title, if (first) STICKER_TAB else "", list.map { stickerItem(d, it) }, isRecents = recents, span = STICKER_SPAN,
                tabTitle = host.stickersTitle, isSticker = true, rowScale = STICKER_ROWS, tabSticker = icon,
            )
        }
        add(host.recentStickersTitle, recentStickers(), recents = true)
        add(host.ownStickersTitle, cat.own)
        val byCategory = cat.pack.groupBy { s -> s.emoji?.let { d.list.find(it)?.category } }
        for (c in EmojiCategory.entries) add(host.categoryTitle(c), byCategory[c].orEmpty())
    }

    private fun stickerItem(d: EmojiData?, s: Sticker) = EmojiItem(s.emoji.orEmpty(), s.emoji?.let { d?.list?.find(it) }, sticker = s)

    private fun recentStickers(): List<Sticker> = stickerStore?.recents()?.mapNotNull(stickers::byId).orEmpty()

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
        item.sticker?.let { return chooseSticker(it) }
        clearNotice()
        if (!host.insertEmoji(item.display)) return
        // a kaomoji (no emoji entry) is typed and not remembered: the recents are emoji
        if (host.mayRemember() && item.entry != null) store.addRecent(item.display)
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
        val s = item.sticker
        if (s != null) stickerStore?.removeRecent(s.id) else store.removeRecent(item.display)
        invalidate()
    }

    /**
     * Sends [s] to the field: in when the app takes it (and it counts in the recent stickers); where the app takes no pictures
     * nothing is inserted, and the panel says so and offers to share it instead ([unsent]).
     */
    fun chooseSticker(s: Sticker) {
        clearNotice()
        when (host.insertSticker(s)) {
            // remembered as the emoji are: the panel is not rearranged under the finger, the recents show it next time
            StickerSend.SENT -> if (host.mayRemember()) stickerStore?.addRecent(s.id)
            StickerSend.NOT_ACCEPTED -> unsent = s
            StickerSend.FAILED -> sendFailed = true
        }
        if (unsent == null && !sendFailed) return
        // the panel says what happened (a search goes back to it, so the words are seen)
        if (mode == Mode.SEARCH) {
            mode = Mode.PANEL
            query = ""
            stickerSearch = false
            cachedResults = null
        }
        host.changed()
    }

    /** The panel's message about the last sticker was dismissed (or acted on). */
    fun clearNotice() {
        if (unsent == null && !sendFailed) return
        unsent = null
        sendFailed = false
        if (mode != Mode.CLOSED) host.changed()
    }

    // ---- search ----

    fun typeSearch(text: String) {
        if (mode != Mode.SEARCH || text.isEmpty()) return
        if (query.length + text.length > MAX_QUERY) return
        // Korean names (from its emoji download): the keys compose syllables as in the field, so "ㄱㅏ" searches "가"
        query = if (composesHangul() && text.length == 1 && Hangul.isJamo(text[0])) Hangul.type(query, text) else query + text
        cachedResults = null
        host.changed()
    }

    /** Backspace in the search field. */
    fun deleteSearch() {
        if (mode != Mode.SEARCH || query.isEmpty()) return
        query = if (composesHangul() && Hangul.composes(query)) Hangul.backspace(query) else query.substring(0, query.offsetByCodePoints(query.length, -1))
        cachedResults = null
        host.changed()
    }

    /** The search is over Korean names: its keys compose Hangul syllables (without them, the jamo are typed as they are, as before). */
    private fun composesHangul(): Boolean = data?.nameLanguage == EmojiRepository.KOREAN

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
        if (stickerSearch) {
            // the stickers of the emoji the query finds (their names and keywords, in the keyboard's language too)
            if (query.isBlank()) {
                for (s in (recentStickers() + stickers.own).distinct()) out += stickerItem(d, s)
            } else {
                val search = d?.searchIfReady()
                if (search == null) {
                    warmSearch()
                    return out
                }
                val cat = stickers
                for (e in search.search(query, accept = { cat.hasEmoji(it.text) })) cat.forEmoji(e.text)?.let { out += stickerItem(d, it) }
            }
            cachedResults = out
            return out
        }
        if (d != null) {
            if (query.isBlank()) {
                out += recentItems(d)
            } else {
                val search = d.searchIfReady()
                if (search == null) {
                    // not built yet: the loading thread is on it and asks for a redraw when it is done
                    warmSearch()
                    return out
                }
                for (e in search.search(query, accept = d::isSupported)) out += itemFor(d, e, if (e.tones != null) store.tone(e.text) else -1)
            }
        }
        cachedResults = out
        return out
    }

    /** What the strip shows while searching. */
    fun searchState(): StripSearch {
        val r = results()
        if (stickerSearch) {
            return StripSearch(
                query, r.map { it.display }, r.map { it.entry?.name?.ifEmpty { null } ?: host.ownStickersTitle }, host.stickerSearchHint,
                host.searchEmpty, stickers = r.mapNotNull { it.sticker },
            )
        }
        return StripSearch(query, r.map { it.display }, r.map { it.entry?.name?.ifEmpty { null } ?: it.display }, host.searchHint, host.searchEmpty)
    }

    /** The user tapped result [index] of the strip. */
    fun chooseResult(index: Int) {
        val item = results().getOrNull(index) ?: return
        choose(item)
    }

    companion object {
        const val RECENTS_TAB = "🕒"

        /** The kaomoji tab's label (where the fonts have its "‿", see [Kaomoji.tabLabel]), and how many emoji columns a kaomoji takes. */
        const val KAOMOJI_TAB = Kaomoji.TAB
        const val KAOMOJI_SPAN = 3

        /** The Stickers tab's label (drawn as its first sticker's picture), how many emoji columns and rows a sticker takes. */
        const val STICKER_TAB = "⭐"
        const val STICKER_SPAN = 2
        const val STICKER_ROWS = 1.8f
        const val MAX_QUERY = 40
        private val NONE: List<EmojiItem> = emptyList()
        private val NO_WORDS: List<String> = emptyList()
    }
}
