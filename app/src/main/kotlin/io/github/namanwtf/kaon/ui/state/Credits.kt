package io.github.namanwtf.kaon.ui.state

/** One entry of the credits and open-source licences screens. Texts live in code: they are names, licences and links. */
data class Credit(
    val name: String,
    val licence: String,
    val url: String,
    /** What Kaon uses it for, as a short English sentence. */
    val usedFor: String,
)

object Credits {
    const val APP_LICENCE = "GPL-3.0"
    const val APP_LICENCE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"
    const val SOURCE_URL = "https://github.com/namanwtf/kaon"

    val all: List<Credit> = listOf(
        Credit(
            name = "CleverKeys",
            licence = "GPL-3.0",
            url = "https://github.com/tribixbite/CleverKeys",
            usedFor = "The neural swipe-typing approach and its trained encoder.",
        ),
        Credit(
            name = "ONNX Runtime",
            licence = "MIT",
            url = "https://github.com/microsoft/onnxruntime",
            usedFor = "Runs the swipe-typing model on your phone.",
        ),
        Credit(
            name = "llama.cpp",
            licence = "MIT",
            url = "https://github.com/ggml-org/llama.cpp",
            usedFor = "Runs the optional writing help model on your phone (downloaded with it).",
        ),
        Credit(
            name = "SmolLM2 135M Instruct",
            licence = "Apache-2.0",
            url = "https://huggingface.co/HuggingFaceTB/SmolLM2-135M-Instruct",
            usedFor = "The small writing help model: proofreads and rewrites on your phone (a download).",
        ),
        Credit(
            name = "IBM Granite 4.0 350M",
            licence = "Apache-2.0",
            url = "https://huggingface.co/ibm-granite/granite-4.0-350m",
            usedFor = "The larger writing help model: proofreads and rewrites on your phone (a download).",
        ),
        Credit(
            name = "Fluent Emoji (Microsoft)",
            licence = "MIT",
            url = "https://github.com/microsoft/fluentui-emoji",
            usedFor = "The optional sticker pack: its 3D emoji pictures, made smaller (a download).",
        ),
        Credit(
            name = "whisper.cpp",
            licence = "MIT",
            url = "https://github.com/ggml-org/whisper.cpp",
            usedFor = "Used by the optional Kaon Voice add-on: offline speech recognition.",
        ),
        Credit(
            name = "Silero VAD",
            licence = "MIT",
            url = "https://github.com/snakers4/silero-vad",
            usedFor = "Used by the optional Kaon Voice add-on: detects when you start and stop speaking.",
        ),
        // offline translation (docs/TRANSLATE.md): the engine's components, each with its licence text in assets/translate/NOTICE.txt
        Credit(
            name = "Firefox Translations (Bergamot)",
            licence = "MPL-2.0",
            url = "https://github.com/mozilla/translations/tree/69c16b73f5e907466799d79e14b8df2241479c41/inference",
            usedFor = "The offline translation engine, built unchanged from the folder inference/ of mozilla/translations at the " +
                "commit linked here (in Kaon's source as the submodule third_party/translations).",
        ),
        Credit(
            name = "Firefox Translations models",
            licence = "MPL-2.0",
            url = "https://github.com/mozilla/translations",
            usedFor = "The translation models you can download in Settings, Translation (Mozilla's files, unchanged).",
        ),
        Credit(
            name = "Marian",
            licence = "MIT",
            url = "https://github.com/marian-nmt/marian-dev",
            usedFor = "The translation decoder inside the engine (the fork in mozilla/translations, inference/marian-fork).",
        ),
        Credit(
            name = "SentencePiece",
            licence = "Apache-2.0",
            url = "https://github.com/google/sentencepiece",
            usedFor = "Splits text into the translation models' word pieces.",
        ),
        Credit(
            name = "ssplit-cpp",
            licence = "Apache-2.0",
            url = "https://github.com/browsermt/ssplit-cpp",
            usedFor = "Splits the text to translate into sentences.",
        ),
        Credit(
            name = "PCRE2",
            licence = "BSD-3-Clause",
            url = "https://github.com/PCRE2Project/pcre2",
            usedFor = "The regular expressions of the sentence splitter.",
        ),
        Credit(
            name = "intgemm",
            licence = "MIT",
            url = "https://github.com/kpu/intgemm",
            usedFor = "Fast 8-bit maths of the translation engine on x86_64.",
        ),
        Credit(
            name = "ruy",
            licence = "Apache-2.0",
            url = "https://github.com/google/ruy",
            usedFor = "Fast maths of the translation engine on ARM phones.",
        ),
        Credit(
            name = "cpuinfo",
            licence = "BSD-2-Clause",
            url = "https://github.com/pytorch/cpuinfo",
            usedFor = "Tells the translation engine which instructions the phone's processor has.",
        ),
        Credit(
            name = "simd_utils",
            licence = "BSD-2-Clause",
            url = "https://github.com/JishinMaster/simd_utils",
            usedFor = "Vector maths of the translation engine on ARM.",
        ),
        Credit(
            name = "Eigen",
            licence = "MPL-2.0",
            url = "https://gitlab.com/libeigen/eigen",
            usedFor = "Matrix code of the translation engine on x86_64 (through ONNX.js, MIT). The smaller parts of the engine, " +
                "with their licences, are in the translation engine's notices below.",
        ),
        Credit(
            name = "wordfreq",
            licence = "CC BY-SA 4.0",
            url = "https://github.com/rspeer/wordfreq",
            usedFor = "Word-frequency data behind the dictionaries and the swipe test lexicon.",
        ),
        Credit(
            name = "Dakshina dataset",
            licence = "CC BY-SA 4.0",
            url = "https://github.com/google-research-datasets/dakshina",
            usedFor = "How native speakers write Hindi and other Indian languages in English letters, which shaped the spellings " +
                "of the Hinglish dictionary and of voice typing on the Hinglish keyboard, and the words the Latin-letters " +
                "layouts of Hindi, Bengali, Marathi, Tamil, Telugu, Gujarati, Kannada, Malayalam and Punjabi write; and its " +
                "Wikipedia text, behind the Marathi, Telugu, Gujarati, Kannada, Malayalam and Punjabi dictionaries and the " +
                "next-word suggestions of the Indian languages and Urdu in the language packs.",
        ),
        Credit(
            name = "Mozilla Common Voice",
            licence = "CC0 1.0",
            url = "https://github.com/common-voice/common-voice",
            usedFor = "Sentences behind the next-word suggestions of most languages, and the words of the Azerbaijani, " +
                "Welsh, Basque, Galician, Swahili, Uzbek, Georgian and Armenian dictionaries.",
        ),
        Credit(
            name = "Universal Dependencies",
            licence = "CC BY-SA 4.0",
            url = "https://universaldependencies.org",
            usedFor = "Sentences of treebanks behind the next-word suggestions of languages with little other text.",
        ),
        Credit(
            name = "Hinglish-TOP",
            licence = "Apache-2.0",
            url = "https://github.com/google-research-datasets/Hinglish-TOP-Dataset",
            usedFor = "Hinglish requests behind part of the Hinglish next-word suggestions.",
        ),
        Credit(
            name = "LDNOOBW",
            licence = "CC BY 4.0",
            url = "https://github.com/LDNOOBW/List-of-Dirty-Naughty-Obscene-and-Otherwise-Bad-Words",
            usedFor = "The lists that mark offensive words so they are never suggested.",
        ),
        Credit(
            name = "SymSpell and symspellpy",
            licence = "MIT",
            url = "https://github.com/mammothb/symspellpy",
            usedFor = "Next-word data derived from Google Books Ngrams, and the filter for typo-like dictionary entries.",
        ),
        Credit(
            name = "Unicode emoji data and CLDR",
            licence = "Unicode License v3",
            url = "https://github.com/unicode-org/cldr",
            usedFor = "The emoji, their names and the search keywords of the emoji panel (in every layout language) and the emoji suggestions.",
        ),
        Credit(
            name = "Jetpack Compose and AndroidX",
            licence = "Apache-2.0",
            url = "https://developer.android.com/jetpack",
            usedFor = "The settings screens, and the look of the autofill chips on the suggestion bar (androidx.autofill).",
        ),
    )
}
