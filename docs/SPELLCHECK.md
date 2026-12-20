# Kaon as Android's spell checker

Apps that use Android's spell checker (the red underline under a misspelled word in a text field, and the suggestions shown
when you tap it) can use Kaon's: the dictionaries shipped with Kaon and its auto-correct engine, on the phone, offline.
Turn it on in Android's settings: **Settings, System, Languages and input, Spell checker** (the path differs a little between
phones), choose **Kaon**, and pick a language or leave *Use system language*. Android decides whether the spell checker is
used at all; Kaon has no switch of its own for that. The spell checker's settings entry opens Kaon's settings, where one
setting belongs to it: *Spell checker: accept my learned words* (Settings, Privacy; see Privacy below).

## What it does

- **Marks typos, with suggestions.** A word that is not in the language's dictionary is marked as a typo
  (`RESULT_ATTR_LOOKS_LIKE_TYPO`) with up to five corrections from the same engine that fills the suggestion bar, run over
  the shipped dictionaries alone: edits weighed by how near the keys are on the language's layout, word frequency, and the
  word before it in the sentence. Only corrections are offered, never completions of what was typed (a spelling fix is not a
  guess of how the word goes on). When auto-correct would replace the word with the first suggestion while typing
  ("teh" -> "the"), it is flagged as recommended (`RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS`); an app may show it first.
  Suggestions keep the case the word was typed in ("Recieve" -> "Receive").
- **Never suggests anything of yours.** Suggestions come only from the dictionaries shipped with Kaon: never a word Kaon
  learned from you, never one of *Your words*, never a correction you taught it (*Learn from your corrections*), never
  anything from your typing habits, whatever the settings. The engine the spell checker uses is made without your learned
  data at all (`SpellLexicon` has no way to reach it), so this does not depend on filtering.
- **Leaves words alone.** A word in the dictionary (in any case) or a word of another switched-on language of the same
  alphabet is reported as known (`RESULT_ATTR_IN_THE_DICTIONARY`), which also removes an old underline. French, Italian and
  Catalan elision ("l'homme", "dell'arte") and English possessives ("John's") are words when their word is. Your learned
  words and *Your words* are marked like any other unknown word, unless you turn on *Spell checker: accept my learned words*
  (see Privacy).
- **Never checks** links (`https://...`, `www.`, `example.com`), email addresses, @mentions, #tags, paths and code-like text,
  numbers and words with a digit (`2nd`, `mp3`), single letters, acronyms and other words in capitals (`NASA`), and words
  with a capital after a small letter (`iPhone`, `McDonald`): they are reported as neither typo nor word.
- **Grammar marks (Android 12 and later).** In an English sentence, with *Light grammar fixes* on: "a" or "an" before the
  wrong sound ("a apple" -> "an", "an great" -> "a"; "an hour", "a university" are right; letters spelled out and words
  without a vowel are not judged: "a url", "a UK number", "an MRI"), a small word typed twice ("the the"
  -> "the", one mark over both words; not "on on" or "in in", which are often right: "turn it on on Monday"), "should of" -> "have" (also could, would, must, might), a small "i" before a word, and
  "alot" -> "a lot". With *Fix it's/its-like pairs by the sentence* on: the pairs the word before decides (were/we're,
  well/we'll, ill/I'll, hell/he'll, shell/she'll, id/I'd, lose/loose, then/than, affect/effect: "I think were" -> "we're",
  "better then" -> "than"; a contraction is never marked as its plain word, and the word after can say the plain word was
  meant: "think ill of me", "hell exists", "shell scripting", "id is null", "so hell yeah", "hell broke loose", and "worth"
  or a participle after a will contraction, "now well known", "well worth it", "well maintained", are not marked), and three the word after decides:
  "your" before welcome (at the end), not, so, the, a, gonna, kidding, joking, too, such -> "you're"; "their" before is, are,
  was, were -> "there" and before gonna, not, so -> "they're" (never before a hyphen compound: "their so-called experts",
  "your A-game"); "me to" as a sentence of its own ("Me to!") and "love you to" / "miss you to" at the end of a sentence ->
  "too" ("Do you want me to?", "I told you to." are right and not marked). Each is marked `RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR` with what should stand
  there as its one, recommended, suggestion. A word that is a typo stays a typo, nothing is judged across a comma or a full
  stop, and only words of the shipped English dictionary count (`SentenceCheck`, prediction module: no learned word, no word
  pair, nothing of yours is read). On Android before 12, where an app cannot show a grammar mark, and with both switches off,
  every answer is the one 0.1.30 gave (`SpellSentencesOffGoldenTest`, against outputs recorded from tag v0.1.30).
  In German and French text (after 0.1.33), with *Also das/dass, a/à and the like* on as well: the German and French pairs the
  word right before decides ("Il à dit" -> "a", "Ils son partis" -> "sont", "Quant a moi" -> "à", "Il ma dit" -> "m'a",
  "für dass Kind" -> "das", "ist seid Montag" -> "seit"; the lists are in docs/AUTOCORRECT.md, "German and French"),
  never after a word joined to the one before by a hyphen ("Dit-il à sa sœur"), nor for a word in capitals, nor across a
  comma; no grammar rule and no word after is read there (`SentenceCheck.checkPairs`). A word with an apostrophe is given
  with the curly one in text written with only curly ones ("qu’il ma" -> "m’a"). On the full test halves of
  docs/AUTOCORRECT.md (22631 German, 54712 French sentences, as written and without commas) it marks no right word, apart
  from three mistakes of the source text it puts right ("sur là mer"). Off, every answer for German and French text is the
  one 0.1.33 gave (`SpellSentencesDeFrOffGoldenTest`, against outputs recorded from tag v0.1.33).
  On the evaluation sentences of docs/AUTOCORRECT.md, the grammar marks find 22 of 22 mistakes (tune) and 23 of 24 (test:
  "on on" is no longer marked) and mark none of the right sentences (0 of 86, and 0 of the 54 right sentences added after
  the reviews) nor any of the 3479 corpus sentences; the pairs, with each pair word of the hand-written sentences swapped for
  its other word, mark 38 of 116 (tune) and 39 of 115 (test) and none of the right sentences (0 of 272, 0 of 271, corpora 0
  of 3479). Before the review they marked 62 and 63: the difference is a contraction written for well, ill, hell, shell
  or id ("She was I'll"), which is no longer marked, so that a right contraction never is. The other misses are mostly at
  the start of a sentence or after a comma, where nothing is judged.
- **Sentences.** Android's sentence-level call (`onGetSentenceSuggestionsMultiple`) is answered by Kaon itself, not by Android's
  default word splitter, so the rules above see a link or an address whole, and every answer carries the word's exact place
  (offset and length) in the text and the app's cookie and sequence. The word-level calls (`onGetSuggestions`,
  `onGetSuggestionsMultiple`) are answered too; with sequential words, each is read after the one before.

## Languages

The 54 languages Kaon has a layout and a dictionary for, the same as the keyboard's: Arabic, Armenian, Azerbaijani, Basque,
Bengali, Bosnian, Bulgarian, Catalan, Croatian, Czech, Danish, Dutch, English, Finnish, Filipino, French, Galician, Georgian,
German, Greek, Gujarati, Hebrew, Hindi (Devanagari), Hinglish (Hindi in Latin letters), Hungarian, Icelandic, Indonesian,
Italian, Kannada, Latvian, Lithuanian, Malay, Malayalam, Marathi, Norwegian Bokmål, Polish, Portuguese, Punjabi (Gurmukhi),
Romanian, Russian, Serbian (Cyrillic and Latin), Slovak, Slovenian, Spanish, Swahili, Swedish, Tamil, Telugu, Turkish,
Ukrainian, Urdu, Uzbek, Vietnamese, Welsh. Each Indian script is an alphabet of its own (`beng`, `taml`, `telu`, `gujr`,
`knda`, `mlym`, `guru`; Marathi shares Devanagari with Hindi, Urdu Arabic with Arabic and Persian), and so are Georgian
(`geor`) and Armenian (`armn`). `res/xml/spellchecker.xml` declares one subtype each; Hinglish is `hi_ZZ` (language tag
`hi-Latn`) so that it is not taken for Hindi in Devanagari, and Serbian in Latin letters is `sr_ZZ` (`sr-Latn`). Croatian,
Bosnian and Serbian in Latin letters are checked with one Serbo-Croatian dictionary (`sh`).

How a word finds its dictionary (`spell/SpellLanguages.kt`):

- Android gives each session a locale: the language picked in its settings, or the system language. It becomes a Kaon
  dictionary language (`en_US` -> `en`, `iw_IL` -> `he`, `nb_NO` -> `nb`, `hi_ZZ` / `hi-Latn` -> `hi-latn`).
- **Only the languages switched on in Kaon are checked** (Settings, Languages). A word in the session language's alphabet is
  checked in that language if it is switched on; if it is not, the word is not checked at all (German text checked against
  English words would be red all over). For a session language that is not switched on, its alphabet is the one 0.1.30
  gave it (`KdicDictionaries.legacyScriptOf`: Latin for every language that had no other alphabet then, such as Bengali,
  Tamil, Marathi, Nepali or Georgian), so a phone that does not use the languages added after 0.1.30 gets exactly the
  answers of 0.1.30 (`SpellPlanCompatibilityTest` holds a table recorded from 0.1.30: a Bengali phone with only English
  leaves Latin words unchecked, a Marathi or Nepali phone with Hindi checks Devanagari words in Hindi). Once the language is
  switched on, its own alphabet counts: Bengali words in Bengali, Latin words in the first Latin-letters language.
- A word in another alphabet (a Russian word in an English text), or any word when Android gives no locale, is checked in
  the first switched-on language of its alphabet, and is not checked when there is none.
- Up to two other switched-on languages of the same alphabet count a word as known, as when typing in two languages: with
  English and Hinglish on, "kya haal hai" in an English text is not a typo.

## Privacy

A spell checker is sent text from other apps, so it is held to more than the keyboard:

- **Nothing is learned, stored or logged.** The text is looked at word by word, in memory, for the one call, and dropped with
  the answer. No learning, saving or forgetting call exists in `spell/`: checking a word a hundred times teaches Kaon nothing
  (`KaonSpellCheckerTest`). Nothing of the text goes to the log, a file or the network: the spell checker has no network code
  and Kaon asks for no new permission (`tools/privacy_check.py` and `BackgroundFactsTest` hold the permission list and the
  components).
- **Your learned words stay yours.** Any app on the phone may open a spell checker session and ask about any word, without a
  permission. So suggestions never contain your learned words, your own words or your taught corrections (above), and by
  default a word you taught Kaon is underlined like any other unknown word: an app cannot tell from the answers which words
  you taught Kaon. *Spell checker: accept my learned words* (Settings, Privacy; `spell_accept_learned`, **off by default**)
  stops underlining them: a word Kaon learned from you or one of *Your words* is then reported as known. With it on, an app
  using the spell checker **could tell whether a word is one you've taught Kaon** (a made-up word or a rare name that is not
  underlined is one), which is why it is off unless you turn it on. Even with it on, learned words are never offered as
  suggestions. With it off, the spell checker never touches your learned words or own words at all: nothing of them is read,
  asked or kept for it. With it on, it looks only at what is in memory already: your learned words of a language only while
  Kaon's keyboard has them loaded (nothing is read from disk or kept for the spell checker, so the keyboard still frees them
  when it is hidden; with another keyboard in use, or a language not typed in lately, learned words do not count), and *Your
  words* from their small store (read once in the background, and tried again at most every 30 seconds while it cannot be
  opened).
- **Incognito and password fields get no answer at all, while Kaon is the keyboard.** Android does not tell a spell checker
  what kind of field a text comes from, so Kaon's keyboard tells it, in memory (`SpellCheckGate`): when the field it is in
  is one where nothing may be learned (a password or PIN field, an app that asks for no personalised learning such as an
  incognito tab, or Kaon's own incognito switch, including when the switch is turned on in the middle of a field), every
  answer is empty. Its limits: it works only while Kaon is the active keyboard (with another keyboard, Kaon cannot know the
  field); it is one value for the whole process, following the field the keyboard was last started in, whichever app asks;
  and it starts open, and is open again whenever Kaon's process restarts or the keyboard service ends, until the keyboard
  is next started in a field. Android's own text boxes never ask a spell checker about a password field.
- **Before the first unlock after a restart** the spell checker does not run: it is not direct boot aware (only the keyboard
  service is, and `tools/privacy_check.py` fails the build otherwise), so Android binds it only after the unlock. Should a
  session ever be asked anyway, it reads nothing and answers nothing while `AppStorage.isUnlocked` is false.

## Memory, battery and speed

- **The grammar marks cost next to nothing.** They are rules on fixed word lists over the words already split, with one
  dictionary look-up per article: a request of three sentences took 0.10 ms with them against 0.07 ms without, on a desktop JVM
  once the dictionary was loaded (`SpellGrammarTest`); nothing more is held in memory.

- **Nothing at rest.** No dictionary is read when an app opens a session, only on its first request.
- **Shared with the keyboard.** A dictionary the keyboard holds (the language being typed, or one of the other switched-on
  languages it keeps next to it) is used as it is: with Kaon as the keyboard, checking the language you type in costs no extra
  memory. Any other dictionary is read for the spell checker alone (`KdicDictionaries.readUnkept`), never into the keyboard's
  slots, so the keyboard keeps its dictionary and types exactly as before. At most three such copies (0.2 to 0.7 MB of file
  each) are held in all, counting those the spell checker's prepared engines use, and a copy is dropped as soon as the
  keyboard holds the same language. A prepared engine is reused for every word of its language: switching between more
  languages than that reads a dictionary again once per switch, never once per word (`KaonSpellCheckerTest`, six languages in
  turn). An engine that still points at a dictionary the keyboard has let go is dropped at the next request.
- **Out of the keyboard's way.** With the setting off, the spell checker never touches the keyboard's learned-words store, so
  checking shares no lock with typing on it; it shares only the keyboard's dictionary cache, looked up once per word. With
  the setting on, it asks the store whether a word is learned (a short lock, the same as one keystroke's lookup), and never
  counts as a use of it, so it never keeps the keyboard from freeing the learned words when it is hidden.
- **Let go when idle.** A minute after the last request, ten seconds after the last session closes, or as soon as Android
  asks for memory, the spell checker drops its dictionary copies and engines. That is one delayed message on the main
  thread, replaced at each request: no polling, no alarm, no wake lock, nothing that runs while no app is checking.
- **Off the main thread, capped.** Android calls the spell checker on its binder threads; dictionaries are read there. One
  call looks at most at 400 words and 4,000 characters per text, gives suggestions to at most 40 typos (later ones are still
  marked), stops giving suggestions after 150 ms and stops looking after 300 ms. Android's cancel cannot interrupt a call in
  progress: the calls of one session arrive one after the other (one-way calls on the same binder), so a cancel is only
  delivered once the call before it has been answered. Keeping each call short is what keeps an app's next request from
  waiting.
- **Measured.** On a desktop JVM (`KaonSpellCheckerTest.whatItCostsOnTheJvm`, under Robolectric): the first check, which reads
  the English dictionary, took about 65 ms; after that a sentence with three or four typos took about 2.2 ms, and CPU time
  on the calling thread was about 6.6 ms for a request of three such sentences and about 0.5 ms for a request of one word (a
  known word is one lookup per dictionary, a typo is a search of the dictionary for corrections). On the E2E job's Android 14
  emulator (`SpellCheckerDeviceTest`, through `TextServicesManager`): the first answer, with the service bound and the
  dictionary read, came after about 64 ms, later sentence requests after 6 to 7 ms; the job prints its numbers under "spell
  checker answers on the emulator".

## Safety

The keyboard runs in the same process, so nothing in the spell checker may take it down: every session call catches every
failure and answers nothing instead (`KaonSpellSession.guard`). The keyboard's own code changed only to tell `SpellCheckGate`
when it ends and whether the field it is in is private (when a field starts, and when the incognito switch changes); the
learned-words store gained one read-only call (`UserDictionaryStore.peek`) that the keyboard does not use.

## Limits

- Android's system personal dictionary (Settings, Languages and input, Personal dictionary) is not read: Kaon's keyboard does
  not use it either. Words you add in Kaon (Your words and shortcuts) and words it learned count only with *Spell checker:
  accept my learned words* on, and learned words then only while the keyboard has them in memory.
- Incognito fields are recognised only while Kaon is the keyboard, and the gate is one value for the whole process (see
  Privacy).
- A capitalised word in the middle of a sentence that no dictionary has (most names) is marked, as other spell checkers do.
- Words are corrected, never completed: a word missing its last letters ("tomorro") gets only corrections of about its own
  length.
- Grammar is only the few rules above, in English (and the pairs in German and French), on Android 12 and later; anything else (agreement, tense, commas) is not
  checked, and a word that is a typo gets no grammar mark. Apart from those rules, words are judged alone apart from the word
  before them for ranking.
- A language picked in Android's spell checker settings that is not switched on in Kaon gets no underlines.

## Code

- `spell/KaonSpellCheckerService.kt`: the service and `KaonSpellSession`, Android's types in and out.
- `spell/SpellChecker.kt`: `KaonSpellChecker` (the rules, the caps) and `SpellLexicon` (one language's words over a
  `PredictionEngine` made from the shipped dictionaries only).
- `SentenceCheck` and `ContextPairs` (prediction module, `LightGrammar.kt`, `ContextPairs.kt`): the grammar marks, rules on
  fixed word lists over the words of one sentence; `KaonSpellChecker.withSentenceChecks` asks them.
- `spell/SpellText.kt`: words and their places, and what is never checked. `spell/SpellLanguages.kt`: locales and alphabets.
- `spell/SpellResources.kt`: dictionaries shared with the keyboard or read alone, the one cap on copies, the learned-words
  question behind the setting, the idle release.
- `spell/SpellCheckGate.kt`: what the keyboard tells the spell checker.
- Tests: `SpellTextTest`, `KaonSpellCheckerTest`, `SpellCheckGateServiceTest` (unit, Robolectric), `SpellCheckerDeviceTest`
  (emulator, through `TextServicesManager`), `tools/test_privacy_check.py`.
