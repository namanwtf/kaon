# Typing stats

Settings, **Typing stats**: a few totals about how you type, kept on this phone. This page says what is counted, what is not, and
how little it costs. Code: `app/src/main/kotlin/io/github/namanwtf/kaon/stats/`, screen:
`ui/screens/StatsScreen.kt`, tests: `app/src/test/kotlin/.../stats/` and `ui/StatsScreenTest.kt`.

## What is kept

One whole number per entry of `Counter`, in the app's own private preferences file `kaon_stats` (separate from the settings, so
"Reset all settings" does not touch it). Nothing else: no text, no word, no app, no kind of field, no time of any key press, no
per-day history. The file has `n_<name>` numbers and one `enabled` switch. There is no network code, no sharing and no export
button for it. `StatsStorageTest` checks the file's keys and value types, that typed words never reach it, that `TypingStats`
holds only numbers, and that the stats code uses no network, timer, thread, receiver, job or clipboard API.

| Total | Exactly what it counts |
|---|---|
| Words learned | not stored by the stats: the size of the learned-words store, read when the screen opens |
| Words typed | tapped + swiped + picked + flicked (worked out, not stored) |
| (tapped) | a word of at least one letter, finished by space, punctuation or Enter after its letters were tapped; an auto-corrected word counts here too. A piece that continues a word already in the text ("ing" after "work") is not a word. A word you reopen with backspace and finish again counts again |
| Words swiped | a glide committed a word |
| From suggestions | a tap on the strip inserted a word (including next-word suggestions) |
| Flicked up | a flick up on a key inserted a word |
| Share of words by swiping | swiped / words typed |
| Taps saved | an estimate, below |
| Auto-corrections | words Kaon changed when you ended them |
| Corrections undone | backspace right after a correction, which brings the typed word back; the correction stays counted as applied and the word's "typed" count is given back (it comes round again when the word is finished, so it is not counted twice) |
| Emoji picked | not wired yet: `TypingStats.record(Counter.EMOJI_PICKED)`; its card shows once the number is above zero |

Not counted: dictated words, text that has no letter ("123", symbols), and anything typed while counting is off.

### Taps saved

For a word inserted by a glide, a strip tap or a flick: `max(0, letters in the word - letters you had typed - 1)`. A glide counts
as one touch, like a tap, although it is longer. The space Kaon adds after the word is not counted (so the figure is on the low
side), and nothing is added for the mistakes and corrections a slower typist would have made (so it is also a little high for
some people). It is called an estimate on the screen. Backspace right after a swipe takes that swipe back out; swapping a
swiped word for another from the strip keeps one swiped word and follows the new length. Letters are code points.

## Where nothing is counted

The recorders are only reached through `InputLogic.counter`, which is the stats object only where `learns` (not incognito, no
"no personalised learning" flag, not "no suggestions") and the field is one where Kaon handles whole words (not email, URL,
password) and it is not a password field of any kind. The master switch **Count my typing** (on by default) turns everything
off; the totals so far stay until **Reset stats**.

## Cost

* **On the input path:** one method call per finished word (not per key): it looks at the letters of that one word, adds to an
  in-memory `LongArray` slot, sets a flag and reads the clock once. No allocation, no I/O.
* **Disk:** one `SharedPreferences.apply()` of nine numbers when the keyboard hides, a field is left or the service ends, and
  otherwise at most once per five minutes of use, only when a word was counted since the last write. Nothing is written when
  nothing changed. A process that is killed loses at most those five minutes.
* **No timers, jobs, threads or receivers.** Nothing runs while the keyboard is not in use.

## Adding a statistic

1. Add an entry to `Counter` (a new `key`; keys never change once released).
2. Call `TypingStats.record(Counter.X)` where it happens, through the `counter` gate if it is in `InputLogic`.
3. Add its card to `cards()` in `StatsScreen.kt` and its label to `strings_stats.xml`.
