#!/usr/bin/env python3
"""Checks that Kaon's ONNX Runtime has a kernel for every operator the swipe encoder runs: the operators of the model file and
the ones ONNX Runtime's graph optimisations put in their place (each level, basic, extended and all: the app uses all), against
tools/onnxruntime/ops.config, the list tools/onnxruntime/build.sh builds ONNX Runtime with. Also that the model's opset of
each domain is the one of the list (kernels are registered for that opset).

A model that needs an operator the list lacks would not load with Kaon's runtime (the swipe engine would fall back to its
geometric model): this says which operator to add. Then the runtime must be built again (a new pin and release tag,
tools/onnxruntime/onnxruntime.tsv) and checked (tools/onnxruntime/reference_check.sh).

Usage: check_ops.py [MODEL]   (default swipe/src/main/resources/swipe/kaon_swipe_encoder.onnx)
Needs the Python packages onnxruntime 1.23.0 (the version Kaon builds) and onnx.
"""
import os
import sys
import tempfile

import onnx
import onnxruntime as ort

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
CONFIG = os.path.join(ROOT, "tools", "onnxruntime", "ops.config")
MODEL = os.path.join(ROOT, "swipe", "src", "main", "resources", "swipe", "kaon_swipe_encoder.onnx")
VERSION = "1.23.0"


def read_config(path):
    """{domain: (opset, {operators})}"""
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            domain, opset, ops = line.split(";")
            out[domain] = (int(opset), set(ops.split(",")))
    return out


def operators(graph, found):
    for node in graph.node:
        found.add((node.domain or "ai.onnx", node.op_type))
        for attr in node.attribute:
            if attr.g is not None and attr.g.node:
                operators(attr.g, found)
            for g in attr.graphs:
                operators(g, found)
    return found


def main():
    model = sys.argv[1] if len(sys.argv) > 1 else MODEL
    if ort.__version__ != VERSION:
        sys.exit("error: onnxruntime %s, not %s (pip install onnxruntime==%s)" % (ort.__version__, VERSION, VERSION))
    config = read_config(CONFIG)
    m = onnx.load(model)
    problems = []
    for imp in m.opset_import:
        domain = imp.domain or "ai.onnx"
        if domain in config and config[domain][0] != imp.version:
            problems.append("the model's opset of %s is %d, ops.config's %d" % (domain, imp.version, config[domain][0]))
    needed = {"model": operators(m.graph, set())}
    levels = {
        "basic": ort.GraphOptimizationLevel.ORT_ENABLE_BASIC,
        "extended": ort.GraphOptimizationLevel.ORT_ENABLE_EXTENDED,
        "all": ort.GraphOptimizationLevel.ORT_ENABLE_ALL,
    }
    with tempfile.TemporaryDirectory() as tmp:
        for name, level in levels.items():
            so = ort.SessionOptions()
            so.graph_optimization_level = level
            so.intra_op_num_threads = 1
            so.inter_op_num_threads = 1
            so.optimized_model_filepath = os.path.join(tmp, name + ".onnx")
            ort.InferenceSession(model, so, providers=["CPUExecutionProvider"])
            needed[name] = operators(onnx.load(so.optimized_model_filepath).graph, set())
    listed = {(d, op) for d, (_, ops) in config.items() for op in ops}
    for name, ops in needed.items():
        for d, op in sorted(ops - listed):
            problems.append("%s: %s %s is not in ops.config" % (name, d, op))
    used = set().union(*needed.values())
    for name in ("model", "all"):
        print("%-8s %d operators: %s" % (name, len(needed[name]), ", ".join(sorted(op if d == "ai.onnx" else d + "." + op for d, op in needed[name]))))
    unused = sorted(listed - used)
    if unused:
        print("listed but not used (harmless, a few kilobytes each): " + ", ".join(d + "." + op for d, op in unused))
    if problems:
        sys.exit("error: the swipe model needs what Kaon's ONNX Runtime does not have:\n  " + "\n  ".join(problems))
    print("ops.config has every operator the swipe model runs (%d), at its opsets" % len(used))


if __name__ == "__main__":
    main()
