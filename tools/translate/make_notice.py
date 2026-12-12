#!/usr/bin/env python3
"""Writes the licence notices of the offline translation engine, app/src/main/assets/translate/NOTICE.txt.

The engine (libkaontranslate.so, docs/TRANSLATE.md) is compiled from the submodules third_party/translations
(mozilla/translations: Bergamot, Marian and what they bundle) and third_party/pcre2. Every component whose code is compiled
into the library on one of the two ABIs (arm64-v8a, x86_64) is listed here with its licence text, taken from the checked-out
sources, so the notice cannot drift from what is built. The settings show the file (Open-source licences, Translation engine).
The list was checked against every file the compiler reads for the library on both ABIs (its -M dependency output, the
library's own sources and every header they include). The submodule commits are the ones HEAD pins (git ls-tree), and the
checked-out sources must be at them.

Usage:
  tools/translate/checkout_engine.sh            # the sources
  tools/translate/make_notice.py                # writes the notice
  tools/translate/make_notice.py --check        # fails when the committed notice differs from the sources
"""
import argparse
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "app/src/main/assets/translate/NOTICE.txt")
T = "third_party/translations"
INF = T + "/inference"
M3 = INF + "/marian-fork/src/3rd_party"


def pinned_commits():
    """The submodule commits this checkout of Kaon pins (git ls-tree HEAD), so a bump makes --check fail until rewritten."""
    out = subprocess.run(["git", "-C", ROOT, "ls-tree", "HEAD", "third_party/translations", "third_party/pcre2"],
                         capture_output=True, text=True, check=True).stdout
    pins = {}
    for line in out.splitlines():
        meta, path = line.split("\t", 1)
        mode, kind, sha = meta.split()
        if kind == "commit":
            pins[path] = sha
    if set(pins) != {"third_party/translations", "third_party/pcre2"}:
        sys.exit("error: third_party/translations and third_party/pcre2 must be submodules of HEAD")
    return pins


def checked_out(path):
    """The commit the submodule's sources are at (the licence texts are read from them)."""
    return subprocess.run(["git", "-C", os.path.join(ROOT, path), "rev-parse", "HEAD"],
                          capture_output=True, text=True, check=True).stdout.strip()


PINS = pinned_commits()
TRANSLATIONS_COMMIT = PINS["third_party/translations"]
PCRE2_COMMIT = PINS["third_party/pcre2"]

APACHE = "Apache-2.0"
MPL = "MPL-2.0"

# (name, licence, where it comes from, what of it is in the library, licence file or (file, first line regex, last line regex))
COMPONENTS = [
    ("Bergamot translator (Firefox Translations, mozilla/translations)", MPL,
     f"https://github.com/mozilla/translations, commit {TRANSLATIONS_COMMIT}, folder inference/",
     "The translation engine: its source is the folder inference/ of that commit, unchanged (Kaon's repository has it as "
     "the submodule third_party/translations).", None),
    ("Marian (the Bergamot fork, inference/marian-fork)", "MIT",
     "https://github.com/mozilla/translations/tree/main/inference/marian-fork (upstream https://github.com/marian-nmt/marian-dev)",
     "The neural translation decoder.", INF + "/marian-fork/LICENSE.md"),
    ("SentencePiece", APACHE, "https://github.com/google/sentencepiece",
     "Splits text into the models' word pieces.", None),
    ("Protocol Buffers (lite, bundled with SentencePiece)", "BSD-3-Clause", "https://github.com/protocolbuffers/protobuf",
     "Reads SentencePiece's vocabulary files.", M3 + "/sentencepiece/third_party/protobuf-lite/LICENSE"),
    ("Abseil (parts bundled with SentencePiece)", APACHE, "https://github.com/abseil/abseil-cpp",
     "String and flag helpers of SentencePiece.", None),
    ("darts-clone (bundled with SentencePiece)", "BSD-2-Clause", "https://github.com/s-yata/darts-clone",
     "SentencePiece's dictionary lookups.", M3 + "/sentencepiece/third_party/darts_clone/LICENSE"),
    ("esaxx (bundled with SentencePiece)", "MIT", "https://github.com/hillbig/esaxx",
     "Suffix arrays (headers SentencePiece includes).", M3 + "/sentencepiece/third_party/esaxx/LICENSE"),
    ("ssplit-cpp", APACHE, "https://github.com/browsermt/ssplit-cpp",
     "Splits text into sentences (its code only; its LGPL prefix lists are not shipped).",
     INF + "/3rd_party/ssplit-cpp/LICENSE.md"),
    ("PCRE2", "BSD-3-Clause (with the PCRE2 exception)", f"https://github.com/PCRE2Project/pcre2, commit {PCRE2_COMMIT}",
     "The regular expressions of the sentence splitter.", "third_party/pcre2/LICENCE"),
    ("intgemm", "MIT", "https://github.com/kpu/intgemm", "8-bit matrix products on x86_64.", M3 + "/intgemm/LICENSE"),
    ("ruy", APACHE, "https://github.com/google/ruy", "Matrix products on ARM.", None),
    ("cpuinfo", "BSD-2-Clause", "https://github.com/pytorch/cpuinfo", "Detects the processor's features on ARM (with ruy).",
     M3 + "/ruy/third_party/cpuinfo/LICENSE"),
    ("clog (bundled with cpuinfo)", "BSD-2-Clause", "https://github.com/pytorch/cpuinfo/tree/main/deps/clog",
     "cpuinfo's logging.", M3 + "/ruy/third_party/cpuinfo/deps/clog/LICENSE"),
    ("simd_utils", "BSD-2-Clause", "https://github.com/JishinMaster/simd_utils", "Vector maths on ARM.", M3 + "/simd_utils/LICENSE"),
    ("ONNX.js (its WebAssembly matrix code)", "MIT", "https://github.com/microsoft/onnxjs", "Float matrix products on x86_64.",
     M3 + "/onnxjs/LICENSE"),
    ("Eigen", MPL, "https://gitlab.com/libeigen/eigen (bundled with ONNX.js in the Marian sources above)",
     "Used by ONNX.js's matrix code on x86_64; built with EIGEN_MPL2_ONLY, so only its MPL-2.0 code. Its source is in "
     "inference/marian-fork/src/3rd_party/onnxjs/deps/eigen of the commit above.", None),
    ("yaml-cpp", "MIT", "https://github.com/jbeder/yaml-cpp", "Reads the engine's configuration.", M3 + "/yaml-cpp/LICENSE"),
    ("pathie-cpp", "BSD-2-Clause", "https://github.com/Quintus/pathie-cpp", "File paths.", M3 + "/pathie-cpp/LICENSE"),
    ("CLI11", "BSD-3-Clause", "https://github.com/CLIUtils/CLI11", "Marian's options.", M3 + "/CLI/LICENSE"),
    ("spdlog", "MIT", "https://github.com/gabime/spdlog", "Marian's logging (Kaon logs nothing of the text).",
     M3 + "/spdlog/LICENSE"),
    ("fmt (C++ Format, bundled with spdlog)", "BSD-2-Clause", "https://github.com/fmtlib/fmt", "spdlog's formatting.",
     (M3 + "/spdlog/details/format.h", r"^Formatting library for C\+\+", r"SOFTWARE, EVEN IF ADVISED")),
    ("cnpy", "MIT", "https://github.com/rogersce/cnpy", "Reads NumPy arrays in Marian's model loader.", M3 + "/cnpy/LICENSE"),
    ("mio", "MIT", "https://github.com/mandreyel/mio", "Memory-mapped files in Marian.", M3 + "/mio/LICENSE"),
    ("ThreadPool", "Zlib", "https://github.com/progschj/ThreadPool (as modified in Marian)", "Marian's thread pool.",
     (M3 + "/threadpool.h", r"^Copyright \(c\) 2012 Jakob Progsch", r"^This source code has been modified")),
    ("ExceptionWithCallStack (from Microsoft's CNTK)", "MIT", "https://github.com/microsoft/CNTK",
     "Marian's error messages. Its licence is Marian's MIT licence above (the file says: \"Licensed under the MIT "
     "license. See LICENSE.md file in the project root\").",
     (M3 + "/ExceptionWithCallStack.h", r"^// Copyright \(c\) Microsoft", r"^// Licensed under the MIT license")),
    ("PHF", "MIT", "https://github.com/wahern/phf", "Perfect hashing in Marian.", M3 + "/phf/LICENSE"),
    ("half_float", "BSD-3-Clause", "https://github.com/acgessler/half_float", "16-bit floats in Marian.",
     (M3 + "/half_float/umHalf.h", r"^Copyright \(c\) 2006-2008", r"OF THIS SOFTWARE, EVEN IF ADVISED")),
    ("sse_mathfun", "Zlib", "http://gruntthepeon.free.fr/ssemath/", "Vector maths in Marian on x86_64.",
     (M3 + "/sse_mathfun.h", r"^/\* Copyright \(C\) 2007", r"\(this is the zlib license\)")),
    ("The Firefox Translations models", MPL,
     "https://github.com/mozilla/translations (models: Mozilla's registry; Kaon's release translate-models-1)",
     "Downloaded only when you tap Download in Settings, Translation, unchanged.", None),
]

FULL_TEXTS = [
    (MPL, T + "/LICENSE"),
    (APACHE, M3 + "/sentencepiece/LICENSE"),
]


def read(rel):
    with open(os.path.join(ROOT, rel), encoding="utf-8") as f:
        return f.read().replace("\r\n", "\n")


def extract(rel, first, last):
    lines = read(rel).split("\n")
    start = next(i for i, l in enumerate(lines) if re.search(first, l))
    end = next(i for i in range(start, len(lines)) if re.search(last, lines[i]))
    block = [l.rstrip() for l in lines[start:end + 1]]
    block[0] = re.sub(r"^\s*/\*\s*", "", block[0])
    return "\n".join(l for l in block if l.strip() not in ("/*", "*/")).strip()


def licence_text(source):
    if source is None:
        return None
    if isinstance(source, tuple):
        return extract(*source)
    return read(source).strip()


def build():
    out = [
        "Licence notices of Kaon's offline translation engine",
        "",
        "The translation engine in Kaon (libkaontranslate.so) is built from the following components, unchanged. Each is",
        "listed with its licence, where its source is, and its copyright and licence text. The full texts of the Mozilla",
        "Public License 2.0 and of the Apache License 2.0 are at the end. The source of every MPL-2.0 component is at the",
        "address given for it.",
        "",
    ]
    for name, licence, where, what, source in COMPONENTS:
        out.append("=" * 100)
        out.append(name)
        out.append(f"Licence: {licence}")
        out.append(f"Source: {where}")
        out.append(what)
        text = licence_text(source)
        if text:
            out.append("")
            out.append(text)
        elif licence in (MPL, APACHE):
            out.append(f"Licence text: {licence}, in full at the end of this file.")
        out.append("")
    for licence, rel in FULL_TEXTS:
        out.append("=" * 100)
        out.append(f"Full text: {licence}")
        out.append("")
        out.append(read(rel).strip())
        out.append("")
    return "\n".join(out).rstrip() + "\n"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="fail when the committed notice differs from the sources")
    a = ap.parse_args()
    if not os.path.isfile(os.path.join(ROOT, M3, "sentencepiece/LICENSE")):
        sys.exit("error: the engine's sources are not checked out: run tools/translate/checkout_engine.sh")
    for path, sha in PINS.items():
        if checked_out(path) != sha:
            sys.exit(f"error: {path} is not checked out at the pinned {sha[:12]}: run tools/translate/checkout_engine.sh")
    text = build()
    if a.check:
        with open(OUT, encoding="utf-8") as f:
            if f.read() != text:
                sys.exit(f"error: {os.path.relpath(OUT, ROOT)} is out of date: run tools/translate/make_notice.py")
        print("translation notice up to date")
        return
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(text)
    print(f"wrote {os.path.relpath(OUT, ROOT)} ({len(text.encode())} bytes, {len(COMPONENTS)} components)")


if __name__ == "__main__":
    main()
