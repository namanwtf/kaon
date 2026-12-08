#!/usr/bin/env python3
"""Collects the head-to-head keyboard bench (.github/workflows/bench-keyboards.yml) into one JSON and one markdown table.

    python3 -I tools/bench/h2h_collect.py <results dir> <out.json> <out.md> [run id] [kaon sha]

<results dir> holds one directory per keyboard run with meta.txt and h2h.txt (tools/bench/h2h_run.sh). Keyboards the
workflow did not run are listed with the reason (NOT_RUN below). Written for Kaon (CC0).
"""
import datetime
import json
import os
import sys

NOT_RUN = {
    "FUTO Keyboard": "not run: no official release APK with a published checksum that CI can pin and verify; its licence "
                     "(FUTO Source First 1.1) was not what stopped it",
    "Unexpected Keyboard": "not run: no word suggestions or auto-correct to measure",
    "Thumb-Key": "not run: no word suggestions or auto-correct to measure",
}

ROWS = [
    ("clean.false_corr", "clean typing: right words changed", "%"),
    ("n1.wer_before", "n1: WER before correction (taps as typed)", "%"),
    ("n1.wer_after", "n1: committed WER", "%"),
    ("n1.false_corr", "n1: false-correction rate", "%"),
    ("n2.wer_before", "n2: WER before correction", "%"),
    ("n2.wer_after", "n2: committed WER", "%"),
    ("n2.false_corr", "n2: false-correction rate", "%"),
    ("n3.wer_before", "n3: WER before correction", "%"),
    ("n3.wer_after", "n3: committed WER", "%"),
    ("n3.false_corr", "n3: false-correction rate", "%"),
    ("strip.nextword_top3", "next word in the strip (top-3, 20 sentences)", "%"),
    ("strip.complete_k1_top3", "completion in the strip after 1 letter", "%"),
    ("strip.complete_k2_top3", "completion in the strip after 2 letters", "%"),
    ("strip.complete_k3_top3", "completion in the strip after 3 letters", "%"),
    ("ksr", "keystroke savings (ideal user, 20 sentences)", "%"),
    ("swipe.top1", "swipe top-1 (60 words)", "%"),
    ("latency.tap_to_text_ms_p50", "tap to text, p50", "ms"),
    ("latency.tap_to_text_ms_p95", "tap to text, p95", "ms"),
    ("calibration.letters", "letter keys found by calibration", ""),
]


def read_pairs(path):
    out = {}
    if not os.path.isfile(path):
        return out
    for line in open(path, encoding="utf-8", errors="replace"):
        parts = line.strip().split(None, 2 if line.startswith("KaonH2H") else 1)
        if line.startswith("KaonH2H"):
            if len(parts) == 3:
                out[parts[1]] = parts[2]
        elif len(parts) == 2:
            out[parts[0]] = parts[1]
    return out


def main():
    root, out_json, out_md = sys.argv[1], sys.argv[2], sys.argv[3]
    run_id = sys.argv[4] if len(sys.argv) > 4 else ""
    sha = sys.argv[5] if len(sys.argv) > 5 else ""
    boards = []
    for d in sorted(os.listdir(root)):
        p = os.path.join(root, d)
        if not os.path.isdir(p):
            continue
        meta = read_pairs(os.path.join(p, "meta.txt"))
        res = read_pairs(os.path.join(p, "h2h.txt"))
        if not meta:
            continue
        errors = sorted(k[len("error."):] for k in res if k.startswith("error."))
        if errors:
            status = "partial: " + ", ".join(errors) + " stopped with an error"
        elif res.get("done") == "1" or (meta.get("mode") == "swipe" and "swipe.top1" in res):
            status = "complete"
        elif res.get("calibration") == "failed":
            status = "partial: the harness could not find the letter keys"
        elif res:
            status = "partial: the run stopped before the end"
        else:
            status = "partial: no result (see the job's instrument.txt)"
        boards.append({"id": d, "meta": meta, "results": res, "status": status})
    date = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%d")
    doc = {"date": date, "run_id": run_id, "kaon_sha": sha, "keyboards": boards, "not_run": NOT_RUN}
    with open(out_json, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=1, sort_keys=True)

    cols = [b for b in boards if b["meta"].get("mode") != "swipe"]
    swipes = [b for b in boards if b["meta"].get("mode") == "swipe"]
    lines = [f"Run {run_id} on {date}, Kaon at `{sha[:12]}`; Android 14 (API 34) x86_64 emulator, Pixel 6 profile.", ""]
    lines.append("| metric | " + " | ".join(f"{b['meta'].get('name')} {b['meta'].get('version')}" for b in cols) + " |")
    lines.append("|---|" + "---|" * len(cols))
    for key, title, unit in ROWS:
        if key.startswith("swipe."):
            continue
        cells = []
        for b in cols:
            r = b["results"]
            if key.startswith("strip.") and r.get("strip") == "not_measurable":
                cells.append("not measurable")
            elif key == "ksr" and r.get("ksr") == "not_measurable":
                cells.append("not measurable")
            elif key in r:
                cells.append(f"{r[key]} {unit}".strip())
            else:
                cells.append("-")
        lines.append(f"| {title} | " + " | ".join(cells) + " |")
    lines.append("| status | " + " | ".join(b["status"] for b in cols) + " |")
    lines.append("")
    if swipes:
        for b in swipes:
            r = b["results"]
            lines.append(f"Swipe, {b['meta'].get('name')} {b['meta'].get('version')}: top-1 {r.get('swipe.top1', '-')} % "
                         f"of {r.get('swipe.words', '-')} words ({b['status']}).")
        lines.append("")
    lines.append("Packages and checksums: " + "; ".join(
        f"{b['meta'].get('name')} `{b['meta'].get('package')}` {b['meta'].get('version')} (code {b['meta'].get('version_code')})"
        + (f", APK sha256 `{b['meta']['apk_sha256']}`" if "apk_sha256" in b["meta"] else ", preinstalled or built from the branch")
        for b in boards) + ".")
    lines.append("")
    for k, v in NOT_RUN.items():
        lines.append(f"* {k}: {v}.")
    with open(out_md, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


if __name__ == "__main__":
    main()
