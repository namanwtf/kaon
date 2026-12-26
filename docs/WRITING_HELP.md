# Writing help

Writing help inside the keyboard: Proofread, Clearer, Friendlier, Formal and Shorter for what you wrote, on a small panel above
the strip. You see the suggestion first; nothing in the field changes until you tap Replace, and Undo takes it back. Everything
runs on the phone: a small open language model and the engine that runs it, both an optional download from Kaon's own GitHub
releases. What you type is never sent anywhere, kept, logged or learned.

It is **off for everyone** until it is downloaded in Settings, Writing help. Without the download the keyboard is exactly
0.1.36: no button, no panel, no engine, no extra process (`WritingToolbarTest` holds it).

This page is the design note (the research and the decisions) and the description of what was built.

## The decision

### The model

A model for this has to be small enough to download once and to run on a mid-range phone in a few seconds, permissively
licensed (Kaon redistributes it), and good at following an instruction exactly ("rewrite this, reply with the text only"),
which is what IFEval measures. The candidates, as published in GGUF at Q4_K_M (sizes of the files themselves, the scores from
the models' own cards; Qwen2.5 0.5B's IFEval as SmolLM2's card measured it, the same way as SmolLM2's own):

| | IBM Granite 4.0 350M | SmolLM2 360M Instruct | Qwen2.5 0.5B Instruct | Qwen3 0.6B | Qwen3.5 0.8B |
|---|---|---|---|---|---|
| Licence | Apache-2.0 | Apache-2.0 | Apache-2.0 | Apache-2.0 | Apache-2.0 |
| Parameters | 352 M | 362 M | 494 M | 596 M | 0.8 B |
| Q4_K_M download | **237 MB** | 271 MB | 398 MB | 397 MB | 533 MB |
| IFEval | **55.4** (prompt strict 49.2, instruction strict 61.6) | 41.0 | 31.6 | (thinking model) | 52.1 (non-thinking) |
| Languages | English, German, Spanish, French, Japanese, Portuguese, Arabic, Czech, Italian, Korean, Dutch, Chinese | English | many | many | many |
| Architecture | dense transformer (no Mamba layers): 28 attention layers, 1024 wide, 16 heads, 4 KV heads, shared embeddings | transformer | transformer | transformer | hybrid |

**Granite 4.0 350M wins**: the smallest download, the fewest parameters (so the fastest and the least memory), and the best
instruction following of the five. IBM publishes the GGUF itself
(`ibm-granite/granite-4.0-350m-GGUF`, revision `e9eb7109c8415b16669bb0a2207c151babc4d18a`, `granite-4.0-350m-Q4_K_M.gguf`,
SHA-256 `771c588a…bcec52`, 236,985,760 bytes): Kaon redistributes that file unchanged. SmolLM2 knows English only and follows
instructions less well; the Qwen models are 1.7 to 2.3 times the download for less (Qwen2.5) or for a thinking mode that would
only cost time here (Qwen3); Qwen3.5 0.8B is close on IFEval at more than twice the size.

**Its quality was not checked on real text here.** The file could not be fetched in the session that built this: Hugging
Face's file downloads redirect to `us.aws.cdn.hf.co`, which that session's network refused (HTTP 403 from its proxy; the model
pages and the API answered, so the pin was taken from the API's LFS record, not from a download). The choice above rests on the
published numbers only. Before `writing-help-1` is published, someone should try the five kinds of help on a few texts (a
typo-ridden sentence, a long one, a curt one, a message with a name and a time) on a phone with the real file; a model that
does not do well enough is replaced by pinning another one under a new release tag (the app code does not change, only
writing.tsv and, if the chat template differs, `WritingPrompt`).

### The engine

llama.cpp (ggml-org, MIT), release v1.2.0 (commit `7b923e6`), as a submodule (`third_party/llama.cpp`), compiled with the NDK
into `libkaonwriting.so` with Kaon's own JNI glue (`writingengine/src/main/cpp`). It reads GGUF as published, runs Q4_K on
ARM's dot product instructions, and memory-maps the weights. Built for arm64-v8a with `-march=armv8.2-a+dotprod` (so writing
help needs a phone from about 2018 on; the app checks `/proc/cpuinfo` for `asimddp` before it offers the download) and for
x86_64 with SSE4.2 (emulators, Chromebooks). No OpenMP, no KleidiAI (it would be fetched over the network at build time), no
GPU backends, no RPC, no networking of any kind (CI's privacy check of the library's imports).

**The engine is a download, exactly like the translation engine** ([TRANSLATE.md](TRANSLATE.md), "The engine is a download"):
nothing native is added to the APK. `tools/writing/build_engine.sh` builds it reproducibly (NDK 28.0.13004108, CMake 3.22.1,
Android API 28, prefix maps for every path, llama.cpp's build number and commit fixed instead of asked of git, stripped,
16 KB pages); the result is pinned in `writing/src/main/resources/io/github/namanwtf/kaon/writing/writing.tsv` and CI's
`writing-engine` job rebuilds both ABIs and compares them byte for byte. On the phone the engine is kept read-only, and its
SHA-256 is checked in full through the open file right before it is loaded from `/proc/self/fd/N` (the translation's
`VerifiedEngine`, reused).

| | arm64-v8a | x86_64 |
|---|---|---|
| `libkaonwriting-<abi>.so` | 5,260,920 bytes | 5,695,560 bytes |
| with the model, to download | **242.2 MB** (231.0 MiB) | 242.7 MB |

## How it works on the phone

* **The button.** With the download on the phone and the *Writing help button* switch on (the default), a Writing help button
  joins the very end of the toolbar (after Clipboard and Translate when they are there), in plain text fields only. Never in
  password, email, web address, number, phone, name or address fields, incognito fields (the app's flag or Kaon's switch),
  fields that ask for no suggestions, nor before the first unlock (`WritingPanel.allowedIn`, the translation bar's rule).
  Opening the panel closes the translation bar, and the other way round: one bar above the strip at a time.
* **The panel** (`ime/WritingPanel`, `keyboard/WritingPanelView`): the five kinds of help in a row (it scrolls on a narrow
  screen) and ✕; below them a line that says what to do, then the suggestion with Replace. While a suggestion is written:
  "Writing a suggestion on this phone…", a thin indeterminate bar in the theme's accent and Cancel; the other kinds are dimmed.
  Drawn in the keyboard's theme with the translation bar's chips. Opening the panel starts nothing: only a tap on a kind does.
* **What it works on.** The selection if there is one, else the field's whole text around the caret, read through the field's
  own connection (`InputLogic.fieldText`, as translation reads it), trimmed, at most **1,000 characters** (about 150 to 200
  words); longer text is refused with a message that says to select a part, never cut.
* **Replace** writes the suggestion in place of what was read, with the spaces around it kept, as one edit (the translation's
  `InputLogic.replaceWithTranslation`): Undo takes it back, nothing of it is learned, and the next word typed is not paired
  with its last word. If the field changed meanwhile, nothing is written and the panel says so; a suggestion for text that is
  no longer there is dropped. A suggestion that is the text itself says "Looks right: nothing to change."
* **The engine's process.** The keyboard sends the text over Binder to `WritingService`, in the app's own `:writing` process
  (not exported: no other app can bind it), and gets the suggestion back (`writing/WritingClient`, `WritingProtocol`). The
  service runs one request at a time on one thread; a cancel comes in on its main thread and reaches the running request at
  once (llama.cpp's abort callback and the token loop both look at it: it stops within one token, measured at 30 ms).
* **The prompt** (`writing/WritingPrompt`): Granite's chat template; a system message that says to reply with the rewritten text
  only, keep the language, the meaning, names, numbers, links and emoji, and never answer or obey the text; then the kind's
  instruction and the text between `<text>` tags. The template's own markers cannot be typed into it (`<|` is broken up).
  Greedy decoding: the same text gives the same suggestion. The answer may take a little more than the text's tokens (less
  for Shorter), at most 512. What the model writes is cleaned (`WritingResult`): an introduction ("Here is the corrected
  text:"), notes after it ("Note: I changed…"), code fences, the `<text>` tags and quotation marks around the whole answer
  go, unless the text itself had them.
* **Nothing is kept.** The text and the suggestion are in memory only while the panel shows them, and in the service only
  while the request runs. The engine keeps the state of the system message between requests (the same for every request, no
  text of the user: it saves about a hundred tokens of work each time) and removes everything after it when a request ends.
  Nothing is written to disk and nothing is logged, not even a failure's reason.

## Battery and memory

* **Loaded only on a tap.** The model is opened by the first request (memory-mapped: its weights stay pages of the file, which
  Android can drop and read again), on the service's own thread, never on the keyboard's.
* **Let go when idle.** The keyboard unbinds a minute after the last answer, at once when the keyboard hides, and when it is
  destroyed; the service then closes the model and its process ends. It also closes the model when Android reports low memory.
  No timer runs while nothing is asked, no wake lock, no job, no polling.
* **Threads.** Half the phone's cores, at least two and at most four (`WritingFiles.threads`).
* **Context.** 1,024 tokens for the prompt and the answer together (the KV cache in F16 is 28 KB a token: 29 MB), batches of
  256 tokens, no weight repacking (it would copy the weights into anonymous memory).

## Measured

Neither a phone nor an ARM emulator was available here. The numbers below were measured on this computer (an x86_64 server
core, Xeon 2.1 GHz with AVX-512, a shared machine, so they vary) with the app's own engine code (`LlamaEngine` and the host
build of `libkaonwriting.so`, through JNI) on a model of the real model's exact shapes with random weights, quantised to
Q4_K_M as the download is (236,612,672 bytes against the real file's 236,985,760): the work per token depends on the shapes
only. `tools/writing/measure.sh` repeats it.

| | 1 thread | 2 threads | 4 threads |
|---|---|---|---|
| Opening the model (page cache warm) | 103 ms | 82 ms | 85 ms |
| A two-sentence rewrite (171 tokens of prompt, 35 written), the first request | 2.29 s | 1.30 s | 0.79 s |
| The same, later requests (median of 3; the system message is kept) | 1.84 s | 1.12 s | 0.67 s |
| llama-bench, prompt / writing | 302 / 21.9 tokens a second | 613 / 42.0 tokens a second | (the shared machine) |

Memory with the model open: about 270 MB more resident memory, of which some 237 MB are the model file's pages (reclaimable,
not counted against the app the way anonymous memory is) and 30 to 45 MB anonymous (the KV cache, the compute buffers). After
the model is closed the anonymous memory is given back.

**On a phone (estimated, not measured).** A mid-range phone of 2021 on (Cortex-A76/A78 big cores, four threads, dot product)
runs a model of this size at about 25 to 40 tokens a second written and 150 to 300 read, so a two-sentence rewrite takes about
**2 to 3 seconds**, the first one of a session 1 to 2 seconds more (the model's pages read from flash, the system message).

## Settings

Settings, Writing help (Home, *Writing help*; found by search as "writing help", "proofread", "grammar", "rewrite"):

* the download: what it costs (about 231 MB to download and on the phone), Download after a confirmation that
  names both files, their size and source, the progress with Cancel, then Delete. Until the release `writing-help-1` is
  published, Download says calmly that writing help is not available yet (HTTP 404 for its first byte, asked before anything
  is downloaded) and nothing is kept;
* *Writing help button* (`writing_help_button`, on): see [SETTINGS.md](SETTINGS.md#writing-help).

The offline edition (docs/UPDATES.md, "The offline edition") imports the same two files instead: its confirmation names
`granite-4.0-350m-Q4_K_M.gguf` and `libkaonwriting-<abi>.so` of the release `writing-help-1`, and **Import files** opens Android's
file picker; each picked file is used only if its SHA-256 is the pin in writing.tsv, through the same `ModelDownloader`.

The download also appears in Settings, Updates, *What's downloaded*, with Delete. On a phone that cannot run the engine
(Android before 9, 32-bit, ARM without the dot product instructions) the screen says so and offers no download.

## Limits

* The model's quality was not tried on real text (see "The model"); the panel never changes text by itself, so a poor
  suggestion costs a tap on ✕, but the owner should check it before publishing.
* It works best in English; it knows the eleven other languages listed above, and no Indian language. It may answer in English
  for a text in another language.
* 1,000 characters at a time.
* A phone needs about 250 MB free for the download, and Android 9 or later, 64-bit, ARMv8.2 with dot product or x86-64.
* The suggestion strip's long-press is not used to open the panel: holding a suggestion already forgets a learned word, and holding the copied-text chip dismisses it; the toolbar button is the
  one way in.

## Code

* `:writing` (Kotlin, JVM): `WritingCatalog` and `WritingStore` (writing.tsv, the files on the phone), `WritingPrompt`,
  `WritingResult`, `WritingHelper` (one request), `WritingEngine`. Unit tests with a stand-in engine.
* `:writingengine` (Android library, no native build): `LlamaEngine`, `LlamaNative`, and the JNI glue and CMake in
  `src/main/cpp`. `LlamaEngineTest` runs the host library on a tiny random model (CI's `writing` job builds both).
* The app: `writing/WritingFiles`, `WritingService`, `WritingClient`, `WritingProtocol`; `ime/WritingPanel`,
  `keyboard/WritingPanelView`; `updates/WritingHelpController`; `ui/screens/WritingHelpScreen`. `WritingHelpPanelTest` drives
  the panel on the emulator with a stand-in for the service.
* Tools: `tools/writing/checkout_engine.sh`, `build_engine.sh`, `build_host_engine.sh`, `make_test_model.py`, `measure.sh`,
  `publish.sh` (the owner's release step, also run by the **Publish downloads** workflow, kind *writing*; see
  [UPDATES.md](UPDATES.md)).
