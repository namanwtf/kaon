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
4. Anything that changes results can be turned off: "Careful auto-correct" in Settings > Typing.

## Design (the whole plan)

**A union of lexicons.** The words of the user's enabled languages that share a writing system (Latin with Latin, Cyrillic
with Cyrillic; a Russian dictionary says nothing about words typed on an English layout) form one lookup. The current layout's
language is the primary one.

**Per-word language, with memory.** Each finished word gets a language: the primary one unless the word is known only to
another enabled language. The language of the previous word is remembered for the next few words, so after a German word the
next ambiguous word leans German. Short, shared words ("a", "in", "die" ...) do not move the memory.

**Never correct a word that is valid in any active language.** A typed word that one of the enabled languages knows is left
alone, exactly as a word of the primary language is. This is the rule that makes mixing safe, and it is the part that is built.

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
* `PredictionEngine(otherLanguages = ...)`: those dictionaries only answer whether a typed word is a word. A word that is
  valid there is treated like a word of a second dictionary: a frequent one (Zipf at least 3.4) is never auto-corrected;
  a rare one is replaced only by a word at least 3 Zipf points more frequent, as for the primary language's own rare words.
  Suggestions, completions and ranking are unchanged (the other dictionaries are not searched).
* The English "cant -> can't" rules still apply when English is the primary language.

Tests: `OtherLanguagesTest` (prediction), `PredictFeaturesTest` (app): German words that English would rewrite are left alone
once German is enabled; English suggestions and corrections are identical with and without other languages; only same-script
languages are loaded; at most 3; the current language is never loaded twice; everything is freed on release; with the setting off,
0.1.5 behaviour.

## Not built, and why

* Searching other languages for suggestions and corrections (needs the rank calibration above and an accuracy table per
  language pair, which does not exist).
* Per-word language inference with memory (depends on the above; only useful once suggestions are merged).
* Contractions of other languages: the French, Italian and Catalan dictionaries contain no elided forms ("c'est", "j'ai"), so
  typed without the apostrophe they are left to the strip. A curated list per language with its own provenance is needed first.
* Mixed-script typing (switching layouts inside a word).

## Known limit of the first step

A word that exists in another enabled language but is a typo in the primary one is not corrected, by design. For example,
with English and a language that has a short word spelled like a common English typo, that typo stays. Switching the other
language off, or turning "Careful auto-correct" off, restores 0.1.5 behaviour.
