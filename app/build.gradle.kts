import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 64-bit and 32-bit ARM phones and x86_64 emulators. The release build is split per ABI (plus a universal APK)
// with -Pkaon.splitAbis=true, so a phone only downloads the native libraries it can use.
val kaonAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
val splitAbis = project.findProperty("kaon.splitAbis")?.toString() == "true"

// Dictionaries (assets/dicts/<language>.kdic) are packaged only for the languages that have a letter layout
// (assets/layouts/<language>_*.layout): a dictionary without a layout could never be used, and the 35 files together are
// 10.5 MB. Adding a layout brings its dictionary in automatically; -Pkaon.allDictionaries=true packages every dictionary.
val shipAllDictionaries = project.findProperty("kaon.allDictionaries")?.toString() == "true"
// A layout of a language in Latin letters (hi_latn_qwerty, Hinglish) uses the dictionary "hi-latn", not the one of its script's "hi".
// The same rule as KdicDictionaries.languageOf (a test compares the two): the second part of the name is "latn".
// Croatian, Bosnian and Serbian in Latin letters are typed with one dictionary, "sh" (KdicDictionaries.ALIASES, which a test
// compares with this map).
val dictionaryAliases = mapOf("hr" to "sh", "bs" to "sh", "sr-latn" to "sh")
val layoutLanguages = file("src/main/assets/layouts").listFiles().orEmpty().map {
    val parts = it.name.split('_', '-')
    if (parts.size >= 2 && parts[1].equals("latn", ignoreCase = true)) "${parts[0].lowercase()}-latn" else it.name.substringBefore('_')
}.map { dictionaryAliases[it] ?: it }.toSet()
val unusedDictionaries = file("src/main/assets/dicts").listFiles().orEmpty()
    .filter { it.name.endsWith(".kdic") && it.name.removeSuffix(".kdic") !in layoutLanguages }
    .map { it.name }.sorted()

// The language packs (docs/MULTILANGUAGE.md, "Language packs"): the dictionaries, Latin-letters tables and emoji names of the
// languages added after 0.1.30 are downloaded on a tap, not shipped. They stay in src/main/assets (the dictionary
// tools write and CI checks them there; tools/dicts/language_packs.py pins them in assets/langpacks.tsv), and every file the
// catalog names is left out of the APK here. Their layouts stay in the APK, so the languages are listed in Settings.
val languagePackFiles: List<String> = file("src/main/assets/langpacks.tsv").readLines()
    .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("release\t") && !it.startsWith("fallback\t") && !it.startsWith("older\t") }
    .map { it.split('\t').last().substringAfterLast('/') }
    .distinct().sorted()

// "Emoji in your languages" (docs/EMOJI.md): the phrase and topic emoji of the languages other than English (and Korean's emoji
// names) are downloaded on a tap, not shipped; tools/emoji/emoji_packs.py pins them in assets/emojipacks.tsv, and every file it
// names is left out of the APK here, so the APK suggests and searches emoji exactly as 0.1.37.
val emojiPackFiles: List<String> = file("src/main/assets/emojipacks.tsv").readLines()
    .filter { it.isNotBlank() && !it.startsWith("#") && !it.startsWith("release\t") }
    .map { it.split('\t').last().substringAfterLast('/') }
    .distinct().sorted()

// -Pkaon.edition=offline builds the offline edition (docs/UPDATES.md, "The offline edition"): the same app, package name and
// signing key, without the INTERNET and REQUEST_INSTALL_PACKAGES permissions (app/src/offline/AndroidManifest.xml removes them),
// without the update check, and with every download (voice typing's model, translation, language and prediction packs)
// imported from a file the user picks instead, checked against the same pins. Its sources are app/src/offline; the standard
// edition's (unset, or -Pkaon.edition=standard) are app/src/standard. The same task names build either, so nothing else changes
// for the standard edition. Anything else is an error, like kaon.qaSwipeDefault below.
val offlineEdition: Boolean = when (val v = project.findProperty("kaon.edition")?.toString()) {
    null, "standard" -> false
    "offline" -> true
    else -> throw GradleException("-Pkaon.edition must be exactly 'standard' or 'offline', not '$v'")
}
val editionDir = if (offlineEdition) "offline" else "standard"

// -Pkaon.qaSwipeDefault=true|false: whether the qa build type has swipe typing on by default (see the qa build type below). Anything
// else is an error: the value goes straight into the generated BuildConfig, where a typo would not fail the build but would
// silently build with another default (or not compile at all).
val qaSwipeDefault: String = when (val v = project.findProperty("kaon.qaSwipeDefault")?.toString()) {
    null -> "true"
    "true", "false" -> v
    else -> throw GradleException("-Pkaon.qaSwipeDefault must be exactly 'true' or 'false', not '$v'")
}

// The SHA-256 pins of the two speech model files the keyboard downloads on the first use of voice typing (Settings, Voice typing),
// compiled into the app from tools/voice/models.sha256, the same pins the add-on build checks its bundled copies against. A file
// whose hash is not exactly this is deleted and never loaded. A pin that is still UNPINNED (or missing) becomes "", and the app
// then refuses to download that file at all.
val voiceModelPins: Map<String, String> = rootProject.file("tools/voice/models.sha256").readLines()
    .map { it.substringBefore('#').trim() }
    .filter { it.isNotEmpty() }
    .mapNotNull { line ->
        val parts = line.split(Regex("\\s+"), limit = 2)
        if (parts.size == 2 && Regex("[0-9a-f]{64}").matches(parts[0])) parts[1].trim() to parts[0] else null
    }.toMap()

/**
 * The optional, more accurate speech model ("More accurate voice", docs/VOICE.md): app/voicemodels.tsv names the release it is
 * on (`release<TAB>voice-models-N`) and pins the file (name, SHA-256, bytes). Compiled into the app as four BuildConfig fields; a
 * malformed or missing line becomes "" and 0, and the app then offers no download. tools/downloads/downloads.py (kind "voice")
 * checks the catalog against the release's committed manifest.
 */
val accurateVoice: Triple<String, List<String>, Long> = rootProject.file("app/voicemodels.tsv").readLines()
    .map { it.substringBefore('#').trim() }
    .filter { it.isNotEmpty() }
    .map { it.split('\t') }
    .let { rows ->
        val tag = rows.firstOrNull { it.size == 2 && it[0] == "release" }?.get(1)?.takeIf { Regex("voice-models-[1-9][0-9]{0,3}").matches(it) }.orEmpty()
        val file = rows.firstOrNull { it.size == 3 && Regex("[0-9a-f]{64}").matches(it[1]) && it[2].toLongOrNull() != null }
        Triple(tag, if (file == null) listOf("", "") else listOf(file[0], file[1]), file?.get(2)?.toLong() ?: 0L)
    }

/**
 * A real speech recording for the emulator tests only (VoiceModelOnDeviceTest, "Hear quieter speech"): `samples/jfk.wav` of the
 * whisper.cpp submodule (MIT; the recording is a public domain speech of 1961), copied into the assets of the androidTest APK.
 * It is never in the app's APK. The sparse checkout of tools/voice/checkout_whisper.sh keeps the file's blob but not the file,
 * so it is read with `git show` when it is not on disk; without the submodule the folder stays empty and the test says so.
 */
abstract class SpeechSampleTask : DefaultTask() {
    @get:Input abstract val submodule: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun extract() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val sub = File(submodule.get())
        val target = File(out, "jfk.wav")
        val onDisk = File(sub, "samples/jfk.wav")
        if (onDisk.isFile) {
            onDisk.copyTo(target)
            return
        }
        if (!File(sub, ".git").exists()) {
            logger.warn("$sub is not checked out (tools/voice/checkout_whisper.sh): no speech sample for the emulator tests")
            return
        }
        val p = ProcessBuilder("git", "-C", sub.path, "show", "HEAD:samples/jfk.wav").redirectOutput(target).start()
        if (p.waitFor() != 0) {
            target.delete()
            logger.warn("could not read samples/jfk.wav from $sub: no speech sample for the emulator tests")
        }
    }
}

val speechSample = tasks.register<SpeechSampleTask>("speechSampleForDeviceTests") {
    submodule.set(rootProject.file("third_party/whisper.cpp").absolutePath)
    outputDir.set(layout.buildDirectory.dir("generated/speechSample"))
    outputs.upToDateWhen { File(outputDir.get().asFile, "jfk.wav").isFile }
}

/**
 * The translation engine as the app downloads it, for the emulator tests only (TranslationEngineDeviceTest): the x86_64
 * `libkaontranslate.so` that tools/translate/build_engine.sh built (E2E's engine job builds it and checks it against the pin),
 * and the English to Hindi model of tools/translate/fetch_test_model.sh when it could be fetched, copied into the assets of the
 * androidTest APK. Never in the app's APK. Without them the folder stays empty and the test says so (and fails in E2E, which
 * passes kaonEngine=true).
 */
abstract class TranslateDeviceFilesTask : DefaultTask() {
    @get:Input abstract val engine: Property<String>
    @get:Input abstract val models: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val lib = File(engine.get())
        if (lib.isFile) lib.copyTo(File(out, "translate-engine/libkaontranslate-x86_64.so"))
        else logger.warn("no $lib (tools/translate/build_engine.sh x86_64): no translation engine for the emulator tests")
        val enHi = File(models.get(), "en-hi")
        if (enHi.isDirectory) enHi.copyRecursively(File(out, "translate-models/en-hi"))
    }
}

val translateDeviceFiles = tasks.register<TranslateDeviceFilesTask>("translateFilesForDeviceTests") {
    engine.set(rootProject.file("build/translate-engine/x86_64/libkaontranslate.so").absolutePath)
    models.set(rootProject.file("build/translate-test-models").absolutePath)
    outputDir.set(layout.buildDirectory.dir("generated/translateDeviceFiles"))
    outputs.upToDateWhen { false }
}

/**
 * Kaon's ONNX Runtime (docs/DECISIONS.md, "The APK's size"): `libonnxruntime.so` with the swipe model's operators only, built
 * by tools/onnxruntime/build.sh from ONNX Runtime 1.23.0's sources, 7.6 to 11.3 MB smaller per ABI than the library of Maven
 * Central's onnxruntime-android, whose Java API and JNI library the app keeps (the two export the same C API). Each ABI's file
 * is pinned (SHA-256 and size) in tools/onnxruntime/onnxruntime.tsv, which also names the release that carries them
 * (`release<TAB>onnxruntime-N`, published once by the owner, never changed).
 *
 * This task puts the pinned library of each ABI into a generated jniLibs folder, which packaging takes in place of the AAR's
 * (pickFirsts below; the check after merging native libraries makes sure it did). The file comes from, in this order:
 *  - -Pkaon.ortDir=DIR: DIR/<abi>/libonnxruntime.so (the build/onnxruntime folder of tools/onnxruntime/build.sh: built from
 *    source, for F-Droid or before the release is published) or DIR/libonnxruntime-<abi>.so (the release's files);
 *  - Gradle's cache, ~/.gradle/caches/kaon-onnxruntime/<tag>/ (a file fetched once);
 *  - the release on github.com, fetched once into that cache.
 * Wherever it comes from, a file that is not exactly the pinned one fails the build, and so does a fetch that fails (no
 * network and nothing cached, or a release not published yet). Nothing else is ever put in its place.
 */
abstract class OnnxRuntimeLibsTask : DefaultTask() {
    /** abi<TAB>file name<TAB>sha256<TAB>bytes, one per ABI the APK has. */
    @get:Input abstract val pins: ListProperty<String>
    @get:Input abstract val tag: Property<String>
    @get:Input abstract val repo: Property<String>
    @get:Input @get:Optional abstract val localDir: Property<String>
    @get:Internal abstract val cacheDir: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun isPinned(f: File, sha: String, bytes: Long) = f.isFile && f.length() == bytes && sha256(f) == sha

    private fun fetch(url: String, target: File) {
        val client = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .proxy(ProxySelector.getDefault())
            .connectTimeout(Duration.ofSeconds(30))
            .build()
        val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofMinutes(10)).build()
        var last = ""
        for (attempt in 0 until 3) {
            if (attempt > 0) Thread.sleep(2000L shl attempt)
            val part = File(target.path + ".part")
            try {
                val response = client.send(request, HttpResponse.BodyHandlers.ofFile(part.toPath()))
                if (response.statusCode() == 200) {
                    Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    return
                }
                last = "HTTP ${response.statusCode()}"
                if (response.statusCode() == 404) break // not published (yet): trying again changes nothing
            } catch (e: java.io.IOException) {
                last = e.toString()
            } finally {
                part.delete()
            }
        }
        throw GradleException(
            "Kaon's ONNX Runtime: could not fetch $url ($last). The APK needs the pinned library of " +
                "tools/onnxruntime/onnxruntime.tsv: with no network, build once with it (it is kept in ${cacheDir.get()}), or " +
                "build the library from source (tools/onnxruntime/checkout.sh, tools/onnxruntime/build.sh) and pass " +
                "-Pkaon.ortDir=build/onnxruntime. Until the release ${tag.get()} is published, only the latter works.",
        )
    }

    @TaskAction
    fun run() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        val cache = File(cacheDir.get(), tag.get())
        for (line in pins.get()) {
            val (abi, name, sha, bytesText) = line.split('\t')
            val bytes = bytesText.toLong()
            val target = File(out, "$abi/libonnxruntime.so")
            target.parentFile.mkdirs()
            val local = localDir.orNull
            val source: File = if (local != null) {
                listOf(File(local, "$abi/libonnxruntime.so"), File(local, name)).firstOrNull { it.isFile }
                    ?: throw GradleException("-Pkaon.ortDir=$local has neither $abi/libonnxruntime.so nor $name")
            } else {
                val cached = File(cache, name)
                if (!isPinned(cached, sha, bytes)) {
                    cache.mkdirs()
                    cached.delete()
                    val url = "https://github.com/${repo.get()}/releases/download/${tag.get()}/$name"
                    logger.lifecycle("Kaon's ONNX Runtime: fetching $url")
                    fetch(url, cached)
                }
                cached
            }
            if (!isPinned(source, sha, bytes)) {
                val what = if (local != null) "$source (from -Pkaon.ortDir)" else "$source (fetched from the release ${tag.get()})"
                if (local == null) source.delete()
                throw GradleException(
                    "Kaon's ONNX Runtime: $what is not the pinned library ($name: SHA-256 $sha, $bytes bytes, " +
                        "tools/onnxruntime/onnxruntime.tsv). Nothing else is put in the APK in its place.",
                )
            }
            source.copyTo(target, overwrite = true)
        }
    }
}

// the pins of tools/onnxruntime/onnxruntime.tsv: its release line and one line per ABI the APK has, each checked here
val onnxRuntimeCatalog: Pair<String, List<String>> = rootProject.file("tools/onnxruntime/onnxruntime.tsv").readLines()
    .filter { it.isNotBlank() && !it.startsWith("#") }
    .map { it.split('\t') }
    .let { rows ->
        val tag = rows.singleOrNull { it.size == 2 && it[0] == "release" }?.get(1)
            ?.takeIf { Regex("onnxruntime-[1-9][0-9]{0,3}").matches(it) }
            ?: throw GradleException("tools/onnxruntime/onnxruntime.tsv needs exactly one line release<TAB>onnxruntime-N")
        val libs = kaonAbis.map { abi ->
            val row = rows.singleOrNull { it.size == 4 && it[0] == abi }
                ?: throw GradleException("tools/onnxruntime/onnxruntime.tsv pins no library for $abi")
            require(row[1] == "libonnxruntime-$abi.so" && Regex("[0-9a-f]{64}").matches(row[2]) && row[3].toLongOrNull() != null) {
                "tools/onnxruntime/onnxruntime.tsv: malformed line for $abi"
            }
            row.joinToString("\t")
        }
        tag to libs
    }
val onnxRuntimeShaByAbi: Map<String, String> = onnxRuntimeCatalog.second.associate { it.split('\t').let { r -> r[0] to r[2] } }

val onnxRuntimeLibs = tasks.register<OnnxRuntimeLibsTask>("onnxRuntimeLibs") {
    pins.set(onnxRuntimeCatalog.second)
    tag.set(onnxRuntimeCatalog.first)
    repo.set("namanwtf/kaon")
    project.findProperty("kaon.ortDir")?.toString()?.let { localDir.set(rootProject.file(it).absolutePath) }
    cacheDir.set(File(gradle.gradleUserHomeDir, "caches/kaon-onnxruntime").absolutePath)
    outputDir.set(layout.buildDirectory.dir("generated/onnxruntime/jniLibs"))
}

// After the native libraries of a variant are merged: each ABI's libonnxruntime.so must be the pinned one (Kaon's), never the
// AAR's. Packaging keeps it as it is (keepDebugSymbols below: it is stripped already), so the APK carries the pinned bytes.
tasks.matching { it.name.startsWith("merge") && it.name.endsWith("NativeLibs") && !it.name.contains("AndroidTest") && !it.name.contains("UnitTest") }
    .configureEach {
        val pinned = onnxRuntimeShaByAbi
        val excludedAbis = setOf("x86", "mips", "mips64", "riscv64")
        doLast {
            // the AAR's x86 library is merged too and left out when packaging (packaging.jniLibs.excludes): only the APK's ABIs
            val found = outputs.files.asFileTree.matching { include("**/libonnxruntime.so") }.files.filter { it.parentFile.name !in excludedAbis }
            check(found.map { it.parentFile.name }.toSet() == pinned.keys) {
                "$name: libonnxruntime.so for ${found.map { it.parentFile.name }.sorted()}, pinned for ${pinned.keys.sorted()}"
            }
            for (f in found) {
                val abi = f.parentFile.name
                val md = MessageDigest.getInstance("SHA-256")
                val sha = md.digest(f.readBytes()).joinToString("") { "%02x".format(it) }
                check(pinned[abi] == sha) {
                    "$name: lib/$abi/libonnxruntime.so is not Kaon's pinned ONNX Runtime (tools/onnxruntime/onnxruntime.tsv)"
                }
            }
        }
    }

/**
 * The files of "Voice packs" for the emulator test only (VoicePackOnDeviceTest): what tools/voice/fetch_device_test_packs.sh put
 * into build/tinyasr-device (the x86_64 engine, both voice detectors and the packs, each checked against its pin), copied into
 * the assets of the androidTest APK under speech-pack/ (each name with ".asset" added). Never in the app's APK. Without them the folder stays empty and the
 * test fails when E2E asks for it (kaonVoicePack=true).
 */
abstract class SpeechPackDeviceFilesTask : DefaultTask() {
    @get:Input abstract val source: Property<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.deleteRecursively()
        out.mkdirs()
        val dir = File(source.get())
        val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()
        if (files.isEmpty()) logger.warn("no $dir (tools/voice/fetch_device_test_packs.sh): no voice pack for the emulator tests")
        // under a name of their own: the packaging does not keep an asset that ends in .gz under its name
        for (f in files) f.copyTo(File(out, "speech-pack/${f.name}.asset"))
    }
}

val speechPackDeviceFiles = tasks.register<SpeechPackDeviceFilesTask>("speechPackFilesForDeviceTests") {
    source.set(rootProject.file("build/tinyasr-device").absolutePath)
    outputDir.set(layout.buildDirectory.dir("generated/speechPackDeviceFiles"))
    outputs.upToDateWhen { false }
}

androidComponents {
    // the offline edition's manifest (it removes the network permissions) and its words (strings that say "import" where the
    // standard edition says "download"), over the main ones in every build type
    if (offlineEdition) {
        onVariants { variant ->
            variant.sources.manifests.addStaticManifestFile("src/offline/AndroidManifest.xml")
            variant.sources.res?.addStaticSourceDirectory("src/offline/res")
        }
    }
    // the QA build type is built and installed, not unit tested (the debug and release variants already are)
    beforeVariants(selector().withBuildType("qa")) { variant ->
        (variant as? com.android.build.api.variant.HasUnitTestBuilder)?.enableUnitTest = false
        (variant as? com.android.build.api.variant.HasAndroidTestBuilder)?.androidTest?.enable = false
    }
    // the speech sample, the translation engine, the swipe model's reference outputs (OnnxRuntimeReferenceDeviceTest) and the
    // voice packs go into the androidTest APK's assets, never into the app's
    onVariants(selector().withBuildType("debug")) { variant ->
        (variant as? com.android.build.api.variant.HasDeviceTests)?.deviceTests?.values?.forEach { test ->
            test.sources.assets?.addGeneratedSourceDirectory(speechSample, SpeechSampleTask::outputDir)
            test.sources.assets?.addGeneratedSourceDirectory(translateDeviceFiles, TranslateDeviceFilesTask::outputDir)
            test.sources.assets?.addStaticSourceDirectory(rootProject.file("swipe/src/test/resources/swipe/ort").path)
            test.sources.assets?.addGeneratedSourceDirectory(speechPackDeviceFiles, SpeechPackDeviceFilesTask::outputDir)
        }
    }
    // Kaon's ONNX Runtime in every variant, in place of the AAR's library (see OnnxRuntimeLibsTask)
    onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(onnxRuntimeLibs, OnnxRuntimeLibsTask::outputDir)
    }
}

android {
    namespace = "io.github.namanwtf.kaon"
    // No "dependency metadata" block in the APK's signature (docs/UPDATES.md, "F-Droid"): it is a blob encrypted with a key of
    // Google Play's, which F-Droid's scanner refuses and nobody else can read. The APK's contents and behaviour are the same.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    compileSdk = 37
    // voice typing's native library comes from :voiceengine; the NDK is named so that packaging can strip its debug symbols
    ndkVersion = "28.0.13004108"

    splits {
        abi {
            isEnable = splitAbis
            reset()
            include(*kaonAbis.toTypedArray())
            isUniversalApk = true
        }
    }

    defaultConfig {
        applicationId = "io.github.namanwtf.kaon"
        minSdk = 26
        targetSdk = 37
        versionCode = 138
        versionName = "0.1.38"
        if (!splitAbis) {
            ndk { abiFilters += kaonAbis }
        }
        // Swipe typing is OFF by default in the shipped builds (release and debug): its neural model is the only native code
        // the keyboard runs, and a crash on one real phone could not be reproduced. The qa build type turns it on so that CI
        // still runs the model under R8 (see tools/ci/minified_smoke.sh). KaonPrefs.Defaults reads this.
        buildConfigField("boolean", "SWIPE_TYPING_DEFAULT", "false")
        // voice typing's speech model files and their pins (see voiceModelPins above)
        buildConfigField("String", "VOICE_SPEECH_SHA256", "\"${voiceModelPins["ggml-base-q5_1.bin"].orEmpty()}\"")
        buildConfigField("String", "VOICE_VAD_SHA256", "\"${voiceModelPins["ggml-silero-v6.2.0.bin"].orEmpty()}\"")
        // the optional more accurate speech model and its pin (see accurateVoice above)
        buildConfigField("String", "VOICE_ACCURATE_TAG", "\"${accurateVoice.first}\"")
        buildConfigField("String", "VOICE_ACCURATE_FILE", "\"${accurateVoice.second[0]}\"")
        buildConfigField("String", "VOICE_ACCURATE_SHA256", "\"${accurateVoice.second[1]}\"")
        buildConfigField("long", "VOICE_ACCURATE_BYTES", "${accurateVoice.third}L")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // no emulator test may hang the job: the runner fails a test that takes longer than this
        testInstrumentationRunnerArguments["timeout_msec"] = "180000"
    }

    // Release signing: the CI release job writes the keystore to the runner's temp dir and passes
    // its location and passwords through these environment variables. Nothing is stored in the repo.
    signingConfigs {
        val ksFile = System.getenv("KAON_RELEASE_KEYSTORE_FILE")
        if (!ksFile.isNullOrEmpty()) {
            create("kaonRelease") {
                storeFile = file(ksFile)
                storePassword = System.getenv("KAON_RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KAON_RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("KAON_RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("kaonRelease")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        // QA: exactly the release configuration (R8 minification, resource shrinking, the same proguard files), signed with the
        // debug key, with its own application id so it installs next to anything else, and carrying the debug-only
        // EditorTestActivity. It exists so the emulator can run the code that ships (see tools/ci/minified_smoke.sh and the
        // "minified" job in e2e.yml); it is never published. Keep it in step with `release`: it must not diverge in shrinking.
        create("qa") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".qa"
            versionNameSuffix = "-qa"
            matchingFallbacks += "release"
            isDebuggable = false
            // the one deliberate difference from release: CI exercises the neural swipe model in the minified build
            // (-Pkaon.qaSwipeDefault=false builds the qa type with the shipped default, for the CI leg that runs it)
            buildConfigField("boolean", "SWIPE_TYPING_DEFAULT", qaSwipeDefault)
        }
    }

    sourceSets {
        // the edition's own classes: Edition (OFFLINE) and the downloads' transport (see offlineEdition above)
        getByName("main") {
            kotlin.directories.add("src/$editionDir/kotlin")
        }
        // the test screen the emulator can type into (a bare EditText); a debug-only source set otherwise
        getByName("qa") {
            kotlin.directories.add("src/debug/kotlin")
            manifest.srcFile("src/debug/AndroidManifest.xml")
        }
    }

    packaging {
        // The universal APK of a split build would otherwise carry every ABI any dependency ships, including 32-bit x86
        // (ONNX Runtime does). Kaon supports exactly kaonAbis.
        jniLibs {
            excludes += setOf("lib/x86/**", "lib/mips/**", "lib/mips64/**", "lib/riscv64/**")
            // Kaon's ONNX Runtime (the generated jniLibs of onnxRuntimeLibs, which come first) over the AAR's library of the
            // same name; the check after merging fails unless it was Kaon's. Already stripped: packaged as it is, so the APK
            // has exactly the pinned bytes.
            pickFirsts += kaonAbis.map { "lib/$it/libonnxruntime.so" } // these only: a wildcard would bring x86 back
            keepDebugSymbols += "**/libonnxruntime.so"
        }
        // Files the libraries carry for build tools only, which nothing in the app reads: the AndroidX version stamps (for
        // Android Studio's inspectors), Kotlin's builtins tables (for kotlin-reflect, which Kaon does not use) and the coroutines
        // debug agent's probes (for kotlinx-coroutines-debug). About 25 KB of the APK, nothing that runs changes.
        resources {
            excludes += setOf("/META-INF/*.version", "/kotlin/**.kotlin_builtins", "/DebugProbesKt.bin")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // The dictionaries (assets/dicts/*.kdic) are compressed in the APK like the other assets: they are read in one go into one
    // array on the loading thread (KdicDictionaries, never mapped from the APK), so storing them uncompressed saved nothing but
    // the inflating, about 4 ms for English's 0.6 MB on a desktop, and cost 4.3 MB of every APK (they deflate to 66 %).
    androidResources {
        // AGP's default ignore list, plus the dictionaries nothing can use, plus the files of the language and emoji packs
        val leftOut = (if (shipAllDictionaries) emptyList() else unusedDictionaries) + languagePackFiles + emojiPackFiles
        if (leftOut.isNotEmpty()) {
            ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:.*:<dir>_*:!CVS:!thumbs.db:!picasa.ini:!*~:" +
                leftOut.distinct().joinToString(":")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        checkReleaseBuilds = true
        // Lint reads the main sources only; analysing test sources would resolve the large test-only
        // runtime jars on every lint run for no benefit (test code is not shipped).
        ignoreTestSources = true
    }
}

dependencies {
    implementation(project(":prediction"))
    implementation(project(":swipe"))
    implementation(project(":gestures"))
    implementation(project(":voicecleanup"))
    implementation(project(":voiceclient")) // the client of the older Kaon Voice add-on: no permissions, only <queries> for it
    implementation(project(":voiceengine")) // voice typing built in: whisper.cpp (JNI), voice detector, microphone, session
    implementation(project(":translate"))       // offline translation: model catalog and pins, model store, text preparation
    // and its engine's Kotlin side (Bergamot through JNI), run in the app's own :translate process. The native library is not in
    // the APK: it is downloaded with the first translation language (tools/translate/build_engine.sh, docs/TRANSLATE.md)
    implementation(project(":translateengine"))
    // writing help (docs/WRITING_HELP.md): prompts, catalog and pins (:writing) and llama.cpp's Kotlin side (:writingengine),
    // run in the app's own :writing process. Its native library is not in the APK either: it is downloaded with the model
    implementation(project(":writing"))
    implementation(project(":writingengine"))
    implementation(project(":updater"))     // the user-tapped update check: the only network code (reached from the settings screens only)

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.customview:customview:1.1.0") // ExploreByTouchHelper: TalkBack access to the canvas-drawn keys
    // the style of the autofill chips on the bar (InlineSuggestionUi, UiVersions; Android 11+). Apache-2.0, as all of AndroidX
    implementation("androidx.autofill:autofill:1.3.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material:material-icons-core")
    // Runtime for the swipe engine's neural encoder (the :swipe module compiles against the desktop artifact of the same
    // ai.onnxruntime API and version): its Java API and JNI library (libonnxruntime4j_jni.so). Its libonnxruntime.so is replaced
    // by Kaon's, built from the same version's sources with the swipe model's operators only (onnxRuntimeLibs above,
    // tools/onnxruntime). 1.23.0 has minSdk 24 (below ours) and ships 16 KB page aligned native libraries; 1.20.0 did not, and
    // on 16 KB devices its JNI shim failed to load. Keep the versions in step (tools/onnxruntime/checkout.sh builds v1.23.0).
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Emulator tests (see docs/TESTING.md): they drive the real keyboard through the accessibility layer.
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")

    testImplementation("org.jetbrains.kotlin:kotlin-test-junit:2.4.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1") // view tests: the keyboard view is drawn and touched on a canvas
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("androidx.compose.ui:ui-test-junit4")
}

// Kaon Bench (docs/BENCHMARK.md): `./gradlew kaonBench` runs the :prediction and :swipe parts, then this module's unit tests
// of the package io.github.namanwtf.kaon.bench only, with the system property that switches the bench on (the ordinary test
// tasks skip it). `-Pkaon.benchBaseline=update` makes the new numbers the baseline of the regression check.
val kaonBenchRequested = gradle.startParameter.taskNames.any { it == "kaonBench" || it.endsWith(":kaonBench") }
tasks.withType<Test>().configureEach {
    // the Robolectric tests load several Android versions into one worker; 512 MB (Gradle's default) ran out in CI
    maxHeapSize = "2g"
    // a test that fails on CI shows its message, causes and stack in the job log (the reports are not always at hand)
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    // the "Better suggestions" downloads on the bench's text (PredictionPackBench), only when asked: -Pkaon.benchPacks=run
    for (p in listOf("kaon.benchPacks", "kaon.benchPacksSplit", "kaon.benchPacksLangs", "kaon.benchPacksGrid", "kaon.benchPacksDir",
            "kaon.benchNext", "kaon.benchNextSplit", "kaon.benchNextLangs")) {
        project.findProperty(p)?.let { systemProperty(p, it.toString()) }
    }
    // and the next words of a person who typed before (NextWordBench): -Pkaon.benchNext=run
    if (project.findProperty("kaon.benchPacks") == "run" || project.findProperty("kaon.benchNext") == "run") {
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
    }
    if (name == "testDebugUnitTest" && kaonBenchRequested) {
        filter.includeTestsMatching("io.github.namanwtf.kaon.bench.*")
        systemProperty("kaon.bench", "run")
        systemProperty("kaon.benchOut", rootProject.layout.buildDirectory.dir("kaon-bench").get().asFile.absolutePath)
        systemProperty("kaon.benchBaseline", (project.findProperty("kaon.benchBaseline") ?: "").toString())
        systemProperty("kaon.benchDebug", (project.findProperty("kaon.benchDebug") ?: "").toString())
        systemProperty("kaon.benchLanguages", (project.findProperty("kaon.benchLanguages") ?: "").toString())
        // -Pkaon.benchPackPairs=false: the language packs' dictionaries without their next-word tables (the numbers before them)
        systemProperty("kaon.benchPackPairs", (project.findProperty("kaon.benchPackPairs") ?: "").toString())
        // the commit the numbers belong to, for the report (the test itself runs no processes)
        val gitSha = providers.exec { commandLine("git", "rev-parse", "--short=12", "HEAD"); isIgnoreExitValue = true }.standardOutput.asText
        val gitStatus = providers.exec { commandLine("git", "status", "--porcelain", "--untracked-files=no"); isIgnoreExitValue = true }.standardOutput.asText
        systemProperty("kaon.benchGit", gitSha.get().trim())
        systemProperty("kaon.benchGitStatus", gitStatus.get())
        maxHeapSize = "2g"
        outputs.upToDateWhen { false }
        testLogging { showStandardStreams = true }
        mustRunAfter(":prediction:kaonBench", ":swipe:kaonBench")
    }
}
tasks.register("kaonBench") {
    description = "Kaon Bench: measures prediction, auto-correct, swipe, flick, emoji and cost (see docs/BENCHMARK.md)"
    group = "verification"
    dependsOn(":prediction:kaonBench", ":swipe:kaonBench", "testDebugUnitTest")
}
