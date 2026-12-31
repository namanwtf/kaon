// SPDX-License-Identifier: GPL-3.0-only
//
// Runs the swipe encoder with an ONNX Runtime library, the way the app runs it (one thread, every graph optimisation), on the
// inputs of the stored reference (swipe/src/test/resources/swipe/ort/encoder_reference.bin, written with the full ONNX
// Runtime by OnnxRuntimeReferenceTest), and compares the emissions with the reference: the proof that Kaon's ONNX Runtime,
// built with the swipe model's operators only (tools/onnxruntime/build.sh), computes what the full one computes. Built with
// the NDK for each ABI and run on Android's own C library (tools/onnxruntime/reference_check.sh: natively on x86_64, under
// qemu on ARM), against Kaon's library and against Maven Central's full one.
//
// Usage: reference_check LIBONNXRUNTIME MODEL REFERENCE TOLERANCE [OUT]
// Prints the largest difference of each case; exits 0 when every case is within TOLERANCE, 1 when one is not or the model
// does not load (an operator missing from the library), 2 on a usage or file error. With OUT it also writes its own outputs
// there, as a reference file of the same inputs (to compare two libraries with each other exactly: tolerance 0).
#include <dlfcn.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "onnxruntime_c_api.h"

#define T 64       // features: [1, 2, T]
#define KEYS 64    // layout_keys: [1, KEYS, 2], layout_mask: [1, KEYS]
#define WIDTH 65   // log_emissions: [1, frames, KEYS + 1], the blank last

static const OrtApi* ort;

static void check(OrtStatus* s, const char* what) {
  if (s == NULL) return;
  fprintf(stderr, "error: %s: %s\n", what, ort->GetErrorMessage(s));
  ort->ReleaseStatus(s);
  exit(1);
}

static uint8_t* read_file(const char* path, size_t* size) {
  FILE* f = fopen(path, "rb");
  if (!f) { fprintf(stderr, "error: cannot open %s\n", path); exit(2); }
  fseek(f, 0, SEEK_END);
  long n = ftell(f);
  fseek(f, 0, SEEK_SET);
  uint8_t* b = malloc((size_t)n);
  if (!b || fread(b, 1, (size_t)n, f) != (size_t)n) { fprintf(stderr, "error: cannot read %s\n", path); exit(2); }
  fclose(f);
  *size = (size_t)n;
  return b;
}

// little endian, as written by OnnxRuntimeReferenceTest (every ABI Kaon is built for is little endian)
static const uint8_t* p;
static const uint8_t* end;
static void take(void* out, size_t n) {
  if ((size_t)(end - p) < n) { fprintf(stderr, "error: the reference file is truncated\n"); exit(2); }
  memcpy(out, p, n);
  p += n;
}
static uint32_t u32(void) { uint32_t v; take(&v, 4); return v; }

int main(int argc, char** argv) {
  if (argc != 5 && argc != 6) {
    fprintf(stderr, "usage: %s LIBONNXRUNTIME MODEL REFERENCE TOLERANCE [OUT]\n", argv[0]);
    return 2;
  }
  const float tolerance = strtof(argv[4], NULL);
  void* lib = dlopen(argv[1], RTLD_NOW | RTLD_LOCAL);
  if (!lib) { fprintf(stderr, "error: dlopen %s: %s\n", argv[1], dlerror()); return 1; }
  const OrtApiBase* (*get_base)(void) = (const OrtApiBase* (*)(void))dlsym(lib, "OrtGetApiBase");
  if (!get_base) { fprintf(stderr, "error: %s has no OrtGetApiBase\n", argv[1]); return 1; }
  ort = get_base()->GetApi(ORT_API_VERSION);
  if (!ort) { fprintf(stderr, "error: %s has no API version %d\n", argv[1], ORT_API_VERSION); return 1; }
  printf("ONNX Runtime %s, %s\n", get_base()->GetVersionString(), argv[1]);

  OrtEnv* env;
  check(ort->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "kaon", &env), "CreateEnv");
  OrtSessionOptions* opts;
  check(ort->CreateSessionOptions(&opts), "CreateSessionOptions");
  // as OnnxEmissionModel: one thread each, every graph optimisation (the optimised graph is what needs the kernels)
  check(ort->SetIntraOpNumThreads(opts, 1), "SetIntraOpNumThreads");
  check(ort->SetInterOpNumThreads(opts, 1), "SetInterOpNumThreads");
  check(ort->SetSessionGraphOptimizationLevel(opts, ORT_ENABLE_ALL), "SetSessionGraphOptimizationLevel");
  OrtSession* session;
  check(ort->CreateSession(env, argv[2], opts, &session), "CreateSession (the model does not load)");
  OrtMemoryInfo* cpu;
  check(ort->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &cpu), "CreateCpuMemoryInfo");

  size_t size;
  uint8_t* file = read_file(argv[3], &size);
  p = file;
  end = file + size;
  char magic[8];
  take(magic, 8);
  if (memcmp(magic, "KAONORT1", 8) != 0) { fprintf(stderr, "error: %s is not a reference file\n", argv[3]); return 2; }
  uint32_t cases = u32();
  int failed = 0;
  float worst = 0;
  for (uint32_t c = 0; c < cases; c++) {
    char name[256];
    uint32_t len = u32();
    if (len >= sizeof(name)) { fprintf(stderr, "error: a case name is too long\n"); return 2; }
    take(name, len);
    name[len] = 0;
    uint32_t k = u32(), frames = u32(), width = u32();
    if (width != k + 1 || k < 1 || k > KEYS) { fprintf(stderr, "error: %s: %u letters, width %u\n", name, k, width); return 2; }
    float features[2 * T], keys[KEYS * 2];
    uint8_t mask[KEYS];
    take(features, sizeof(features));
    take(keys, sizeof(keys));
    take(mask, sizeof(mask));
    float* want = malloc(sizeof(float) * frames * width);
    take(want, sizeof(float) * frames * width);

    const int64_t fshape[] = {1, 2, T}, kshape[] = {1, KEYS, 2}, mshape[] = {1, KEYS};
    OrtValue* in[3] = {NULL, NULL, NULL};
    check(ort->CreateTensorWithDataAsOrtValue(cpu, features, sizeof(features), fshape, 3, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in[0]), "features");
    check(ort->CreateTensorWithDataAsOrtValue(cpu, keys, sizeof(keys), kshape, 3, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in[1]), "layout_keys");
    check(ort->CreateTensorWithDataAsOrtValue(cpu, mask, sizeof(mask), mshape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_BOOL, &in[2]), "layout_mask");
    const char* in_names[] = {"features", "layout_keys", "layout_mask"};
    const char* out_names[] = {"log_emissions"};
    OrtValue* out = NULL;
    check(ort->Run(session, NULL, in_names, (const OrtValue* const*)in, 3, out_names, 1, &out), name);

    OrtTensorTypeAndShapeInfo* info;
    check(ort->GetTensorTypeAndShape(out, &info), "GetTensorTypeAndShape");
    int64_t shape[3] = {0, 0, 0};
    size_t dims;
    check(ort->GetDimensionsCount(info, &dims), "GetDimensionsCount");
    if (dims == 3) check(ort->GetDimensions(info, shape, 3), "GetDimensions");
    ort->ReleaseTensorTypeAndShapeInfo(info);
    if (dims != 3 || shape[0] != 1 || shape[1] != (int64_t)frames || shape[2] != WIDTH) {
      fprintf(stderr, "error: %s: log_emissions has the wrong shape\n", name);
      return 1;
    }
    float* got;
    check(ort->GetTensorMutableData(out, (void**)&got), "GetTensorMutableData");
    // the app's slice (Emissions.sliceFromHead): the K letter columns, then the blank (column KEYS)
    float diff = 0;
    for (uint32_t t = 0; t < frames; t++) {
      for (uint32_t j = 0; j < width; j++) {
        float g = got[t * WIDTH + (j < k ? j : KEYS)];
        float w = want[t * width + j];
        float d = (isnan(g) || isnan(w)) ? INFINITY : fabsf(g - w);
        if (d > diff) diff = d;
        want[t * width + j] = g;  // what OUT gets
      }
    }
    // OUT: the file as read, with this library's emissions in place of the reference's (the same place: the last bytes read)
    memcpy(file + (size_t)(p - file) - sizeof(float) * frames * width, want, sizeof(float) * frames * width);
    int ok = diff <= tolerance;
    printf("%-24s %2u keys  max difference %.3g%s\n", name, k, diff, ok ? "" : "  (more than the tolerance)");
    if (!ok) failed++;
    if (diff > worst) worst = diff;
    ort->ReleaseValue(out);
    for (int i = 0; i < 3; i++) ort->ReleaseValue(in[i]);
    free(want);
  }
  if (p != end) { fprintf(stderr, "error: trailing bytes in the reference file\n"); return 2; }
  if (argc == 6) {
    FILE* o = fopen(argv[5], "wb");
    if (!o || fwrite(file, 1, size, o) != size || fclose(o) != 0) { fprintf(stderr, "error: cannot write %s\n", argv[5]); return 2; }
  }
  printf("%u cases, largest difference %.3g, tolerance %g: %s\n", cases, worst, tolerance, failed ? "FAILED" : "ok");
  ort->ReleaseMemoryInfo(cpu);
  ort->ReleaseSession(session);
  ort->ReleaseSessionOptions(opts);
  ort->ReleaseEnv(env);
  free(file);
  return failed ? 1 : 0;
}
