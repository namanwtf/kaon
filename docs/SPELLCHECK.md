# Kaon as Android's spell checker

Apps that use Android's spell checker (the red underline under a misspelled word in a text field, and the suggestions shown
when you tap it) can use Kaon's: its dictionaries, your learned words and its auto-correct engine, on the phone, offline.
Turn it on in Android's settings: **Settings, System, Languages and input, Spell checker** (the path differs a little between
phones), choose **Kaon**, and pick a language or leave *Use system language*. Android decides whether the spell checker is
used at all; Kaon has no switch of its own for it. The spell checker's settings entry opens Kaon's settings.

## What it does

- **Marks typos, with suggestions.** A word that is not in the language's dictionary, not learned and not one of your own
  words is marked as a typo (`RESULT_ATTR_LOOKS_LIKE_TYPO`) with up to five suggestions from the same engine that fills the
  suggestion bar: edits weighed by how near the keys are on the language's layout, word frequency, and the word before it in
  the sentence. When auto-correct would replace the word while typing ("teh" -> "the"), the first suggestion is flagged as
  recommended (`RESULT_ATTR_HAS_RECOMMENDED_SUGGESTIONS`); an app may show it first. Suggestions keep the case the word was
  typed in ("Recieve" -> "Receive"). With *Learn from your corrections* on, your own corrections come first, as on the bar.
- **Leaves words alone.** A word in the dictionary (in any case), a word you taught Kaon (learned words), one of *Your words*
  (Settings, Typing, Your words and shortcuts), or a word of another switched-on language of the same alphabet is reported as
  known (`RESULT_ATTR_IN_THE_DICTIONARY`), which also removes an old underline. French, Italian and Catalan elision
  ("l'homme", "dell'arte") and English possessives ("John's") are words when their word is.
- **Never checks** links (`https://...`, `www.`, `example.com`), email addresses, @mentions, #tags, paths and code-like text,
  numbers and words with a digit (`2nd`, `mp3`), single letters, acronyms and other words in capitals (`NASA`), and words
  with a capital after a small letter (`iPhone`, `McDonald`): they are reported as neither typo nor word.
- **Sentences.** Android's sentence-level call (`onGetSentenceSuggestionsMultiple`) is answered by Kaon itself, not by Android's
  default word splitter, so the rules above see a link or an address whole, and every answer carries the word's exact place
  (offset and length) in the text and the app's cookie and sequence. The word-level calls (`onGetSuggestions`,
  `onGetSuggestionsMultiple`) are answered too; with sequential words, each is read after the one before.

## Languages

The 33 languages Kaon has a layout and a dictionary for, the same as the keyboard's: Arabic, Bulgarian, Catalan, Czech,
Danish, Dutch, English, Finnish, Filipino, French, German, Greek, Hebrew, Hindi (Devanagari), Hinglish (Hindi in Latin
letters), Hungarian, Icelandic, Indonesian, Italian, Latvian, Lithuanian, Malay, Norwegian Bokmål, Polish, Portuguese,
Romanian, Russian, Slovak, Slovenian, Spanish, Swedish, Turkish, Ukrainian. `res/xml/spellchecker.xml` declares one subtype
each; Hinglish is `hi_ZZ` (language tag `hi-Latn`) so that it is not taken for Hindi in Devanagari.

How a word finds its dictionary (`spell/SpellLanguages.kt`):

- Android gives each session a locale: the language picked in its settings, or the system language. It becomes a Kaon
  dictionary language (`en_US` -> `en`, `iw_IL` -> `he`, `nb_NO` -> `nb`, `hi_ZZ` / `hi-Latn` -> `hi-latn`).
- **Only the languages switched on in Kaon are checked** (Settings, Languages). A word in the session language's alphabet is
  checked in that language if it is switched on; if it is not, the word is not checked at all (German text checked against
  English words would be red all over).
- A word in another alphabet (a Russian word in an English text), or any word when Android gives no locale, is checked in
  the first switched-on language of its alphabet, and is not checked when there is none.
- Up to two other switched-on languages of the same alphabet count a word as known, as when typing in two languages: with
  English and Hinglish on, "kya haal hai" in an English text is not a typo.

## Privacy

A spell checker is sent text from other apps, so it is held to more than the keyboard:

- **Nothing is learned, stored or logged.** The text is looked at word by word, in memory, for the one call, and dropped with
  the answer. The learned words and your own words are only read (`UserDictionary` reads; no learning, saving or forgetting
  call exists in `spell/`): checking a word a hundred times teaches Kaon nothing (`KaonSpellCheckerTest`). Nothing of the text
  goes to the log, a file or the network: the spell checker has no network code and Kaon asks for no new permission
  (`tools/privacy_check.py` and `BackgroundFactsTest` hold the permission list and the components).
- **Incognito and password fields get no answer at all.** Android does not tell a spell checker what kind of field a text
  comes from, so Kaon's keyboard tells it, in memory: when the field it was last started in is one where nothing may be
  learned (a password or PIN field, an app that asks for no personalised learning such as an incognito tab, or Kaon's own
  incognito switch), every answer is empty until the next field starts (`SpellCheckGate`). This works while Kaon is the
  keyboard; with another keyboard, Kaon cannot know the field. Android's own text boxes never ask a spell checker about a
  password field.
- **Before the first unlock after a restart** the spell checker does not run: it is not direct boot aware (only the keyboard
  service is, and `tools/privacy_check.py` fails the build otherwise), so Android binds it only after the unlock. Should a
  session ever be asked anyway, it reads nothing and answers nothing while `AppStorage.isUnlocked` is false.

## Memory, battery and speed

- **Nothing at rest.** No dictionary is read when an app opens a session, only on its first request.
- **Shared with the keyboard.** A dictionary the keyboard holds (the language being typed, or one of the other switched-on
  languages it keeps next to it) is used as it is: with Kaon as the keyboard, checking the language you type in costs no extra
  memory. Any other dictionary is read for the spell checker alone (`KdicDictionaries.readUnkept`), never into the keyboard's
  slots, so the keyboard keeps its dictionary and types exactly as before; at most three such copies (0.2 to 0.7 MB of file
  each, about 1 MB of heap with its objects) are held, and a copy is dropped as soon as the keyboard holds the same language.
  Learned words come from the keyboard's own store; while the keyboard service runs, it decides when they leave memory.
- **Let go when idle.** A minute after the last request, ten seconds after the last session closes, or as soon as Android
  asks for memory, the spell checker drops its dictionary copies and engines (and, with another keyboard in use, the learned
  words it read). That is one delayed message on the main thread, replaced at each request: no polling, no alarm, no wake
  lock, nothing that runs while no app is checking.
- **Off the main thread, capped.** Android calls the spell checker on its binder threads; dictionaries are read there. One
  call looks at most at 400 words and 4,000 characters per text, gives suggestions to at most 40 typos (later ones are still
  marked), stops giving suggestions after 250 ms and stops looking after 500 ms, and stops at once when Android cancels.
- **Measured.** On a desktop JVM (`KaonSpellCheckerTest.whatItCostsOnTheJvm`, under Robolectric): the first check, which reads
  the English dictionary, took about 90 ms and left about 1.5 MB more heap in use (the dictionary, its engine and the
  learned words of the test); after that a sentence with three or four typos took about 2 ms, a sentence without typos far
  less (a known word is one lookup per dictionary, a typo is a search of the dictionary for suggestions). The E2E job measures
  the same on its Android 14 emulator (`SpellCheckerDeviceTest`: the first answer with the service bound and the dictionary
  read, then warm answers) and prints the numbers under "spell checker answers on the emulator".

## Safety

The keyboard runs in the same process, so nothing in the spell checker may take it down: every session call catches every
failure and answers nothing instead (`KaonSpellSession.guard`). The keyboard's own code changed in three lines only: it tells
`SpellCheckGate` when it is made, when it ends, and whether the field it starts in is private.

## Limits

- Android's system personal dictionary (Settings, Languages and input, Personal dictionary) is not read: Kaon's keyboard does
  not use it either. Words you add in Kaon (Your words and shortcuts) and words it learned count.
- Incognito fields are recognised only while Kaon is the keyboard (see Privacy).
- A capitalised word in the middle of a sentence that no dictionary has (most names) is marked, as other spell checkers do;
  teach it to Kaon (type it a few times, or add it to Your words) and it is not.
- No grammar checking (`RESULT_ATTR_LOOKS_LIKE_GRAMMAR_ERROR` is never set), and words are judged alone apart from the word
  before them for ranking.
- A language picked in Android's spell checker settings that is not switched on in Kaon gets no underlines.

## Code

- `spell/KaonSpellCheckerService.kt`: the service and `KaonSpellSession`, Android's types in and out.
- `spell/SpellChecker.kt`: `KaonSpellChecker` (the rules, the caps) and `SpellLexicon` (one language's words over
  `PredictionEngine`).
- `spell/SpellText.kt`: words and their places, and what is never checked. `spell/SpellLanguages.kt`: locales and alphabets.
- `spell/SpellResources.kt`: dictionaries shared with the keyboard or read alone, the idle release.
- `spell/SpellCheckGate.kt`: what the keyboard tells the spell checker.
- Tests: `SpellTextTest`, `KaonSpellCheckerTest`, `SpellCheckGateServiceTest` (unit, Robolectric), `SpellCheckerDeviceTest`
  (emulator, through `TextServicesManager`), `tools/test_privacy_check.py`.
