# Typing in more than one language: design and first step

Status: design written for 0.1.6; one safe first step is built (see "What is built"). Everything else here is a plan.

## The problem

Many people write in two or three languages and switch between them in one sentence. Kaon holds the dictionary of the
layout in use (one language at a time). Typing a German word on the English layout therefore looks like a typo and may be
"corrected" into an English word. The reverse is just as bad.

## Principles

1. Never make typing in one language worse to help another. A person with one language switched on gets exactly what they
   had before.
2. Nothing is guessed silently: when two languages are close, the keyboard shows both on the strip and corrects neither.
3. Private and light: no network, no new background work; memory and start-up cost are bounded and stated below.
4. Anything that changes results is off by default and can be turned on or off: "Careful auto-correct" in Settings > Typing is
   off until the user switches it on, so an update never changes what an existing user gets; with it off no other-language
   dictionary is even read.

## Design (the whole plan)

**A union of lexicons.** The words of the user's enabled languages that share a writing system (Latin with Latin, Cyrillic
with Cyrillic; a Russian dictionary says nothing about words typed on an English layout) form one lookup. The current layout's
language is the primary one.

**Per-word language, with memory.** Each finished word gets a language: the primary one unless the word is known only to
another enabled language. The language of the previous word is remembered for the next few words, so after a German word the
next ambiguous word leans German. Short, shared words ("a", "in", "die" ...) do not move the memory.

**Do not correct a word that is valid in any active language, unless the correction is clearly better.** A typed word that one of
the enabled languages knows is left alone, as a word of the primary language is, unless the primary language offers a word that is
more frequent by more than 0.5 on the Zipf scale (so "teh" still becomes "the" although "teh" means tea in Indonesian). An
apostrophe-only contraction ("im" -> "I'm", "dont" -> "don't") is an English rule and is not stopped by another language's word.
This is the rule that makes mixing safe, and it is the part that is built.

**Comparable ranks.** The dictionaries rank words by frequency on a Zipf-like scale (`freq / 32`) that is computed per
language from different corpora, so a score of 4.0 in one is not exactly a 4.0 in another. Before suggestions are merged
across languages the scores must be put on one scale (for example by the language's own median of its 5 000 most frequent
words), and a later-language penalty (already 0.25 per position in the engine) keeps the primary language first. Until that
is measured, other languages are never searched for suggestions; they only answer "is this a word".

**Close calls are not corrected.** If the best correction of one language and the best of another are within the usual margin,
nothing is applied and both go on the strip.

**Learned words stay per language** (as now: `userdict_<lang>.txt`); a learned word is valid in every layout of that language.

**Cost.** One dictionary is about 1 MB of heap (English: 0.57 MB file + 4 bytes per word) and loads in 3 to 5 ms. Up to
3 other dictionaries are held, loaded on the dictionary thread right after the main one (which the keyboard already loads in
the background), freed when the keyboard is released. Looking a word up costs a few microseconds per extra language; nothing is
searched. Nothing runs when the keyboard is not showing.

**Settings.** Which languages count is the user's list under Languages and layouts (the layouts switched on). There is no
separate switch: a person who wants one language switches the others off. "Careful auto-correct" turns the whole thing off.

## What is built (0.1.6)

* `SuggestionProvider.onEnabledLanguages(layoutIds)`; the typing logic passes the enabled layouts when input starts.
* `KdicDictionaries.getOther(language)`: up to 3 extra dictionaries, same script only, loaded in the background with the main
  one, freed by `release()`.
* `PredictionEngine(otherLanguages = ...)`: those dictionaries only answer whether a typed word is a word. A typed word that is
  valid there is not auto-corrected unless the correction is more frequent than it by more than 0.5 Zipf points
  (`PredictionConfig.otherLanguageMargin`), and a contraction from `CONTRACTION_FORMS` is not stopped by it. Suggestions,
  completions and ranking are unchanged (the other dictionaries are not searched).
* The English "cant -> can't" rules still apply when English is the primary language.
* Memory: a dictionary is never held twice. `KdicDictionaries.getOthers` reuses the main dictionary and ones already held (the
  language just left stays available for a switch back), drops the ones no longer wanted, and holds at most 1 + 3 = 4 at once
  (`heldCount()`, tested with three languages and every switch). They are only read while Careful auto-correct is on.

Tests: `OtherLanguagesTest` (prediction), `PredictFeaturesTest` (app): German words that English would rewrite are left alone
once German is enabled and English offers nothing clearly more frequent; im, teh, dont, thats, youre, nad, cant are still fixed with de, id, fil, nl or fr enabled; English suggestions and corrections are identical with and without other languages; only same-script
languages are loaded; at most 3; the current language is never loaded twice; everything is freed on release; with the setting off,
0.1.5 behaviour and no other dictionary read (a counting source proves it).

## Not built, and why

* Searching other languages for suggestions and corrections (needs the rank calibration above and an accuracy table per
  language pair, which does not exist).
* Per-word language inference with memory (depends on the above; only useful once suggestions are merged).
* Contractions of other languages: the French, Italian and Catalan dictionaries contain no elided forms ("c'est", "j'ai"), so
  typed without the apostrophe they are left to the strip. A curated list per language with its own provenance is needed first.
* Mixed-script typing (switching layouts inside a word).

## Known limits of the first step

* A word that exists in another enabled language but is a typo in the primary one is not corrected when it is about as frequent
  as the correction, by design. With English and Swedish, "adress" stays (a Swedish word); with English and Turkish, "paralel".
  Measured: at most 1 of 412 fixes is lost per other language (see `prediction/docs/prediction.md`).
* A frequent word of the other language is still rewritten when English offers a word more than 0.5 Zipf more frequent (for
  German 31 of the 141 frequent German words English would rewrite). Raising `otherLanguageMargin` protects more and loses more
  fixes; 0.5 was chosen as the point where the typo rows stay fixed.
* The undone-correction memory and the recent-word boost have no per-language logic: they follow the language being typed.
* Turning "Careful auto-correct" on or off takes effect for the next field (the other dictionaries are loaded or freed then).

Switching the other language off, or turning "Careful auto-correct" off, restores 0.1.5 behaviour.

## Next-word data of every language

Until 0.1.15 only English and Hinglish had a table of word pairs, so the other languages offered next words only from what the
user had typed before. Every shipped language with enough openly licensed text now has one (all but Malay and Filipino):
counted in Mozilla Common Voice sentences (CC0) and, where those are few, Universal Dependencies treebanks (CC BY-SA 4.0), with
the same rules as English (no offensive, sexual or identity word is ever offered unprompted) and more: no word of violence,
death or weapons, and no name of a person, party or ethnic group (a hand-written list for every language and, where the
text has capitals, any word it mostly capitalises, and after a first name any word it capitalises half the time), is offered
as a next word or sentence start; they still complete when typed. Words of religion, ethnic group or party get no next
words either, words of death, injury, weapons, crime, courts and the intimate body follow only one another, and a pair seen only in Wikipedia, parliament, news or scripture text is offered
only when its next word is one of the language's most frequent (`tools/dicts/curated/sensitive_langs.txt`). How they are built, their
sources and sizes: `tools/dicts/README.md` (step 7b) and `tools/dicts/ngrams/README.md`; what they do on held-out text:
docs/BENCHMARK.md ("Every language" and "Next-word data per language"). This is data only: the engine reads these tables
exactly as it reads the English one. With nothing typed, the flick-up keys of these languages show the followers of the previous word
(or the sentence starters) that make up at least 2 % of what follows it first and the language's most frequent words on the keys the table leaves empty, so they are
never empty after a word the table does not know. *Next-word suggestions from the new language data* (Settings, Typing, on
by default) off makes these languages read no pairs at all: the strip after a space, the ranking of suggestions and the flick-up
keys are exactly those of 0.1.15 (the engine is built on the dictionary without its pair section, `KdicDictionary.withoutPairs`;
`NextWordDataSettingTest`, `FlickFollowPreviousTest`). Hinglish had pairs before and the new data changed them: off, it reads
its pairs of 0.1.16 (`assets/dicts/older/hi-latn.kdp`, `KdicDictionaries.olderPairs`, less seven violent pairs). English uses its
pairs either way.
