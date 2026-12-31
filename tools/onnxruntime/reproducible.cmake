# Included by every project() of ONNX Runtime's build (CMAKE_PROJECT_INCLUDE, set by tools/onnxruntime/build.sh), so that the
# library is the same file wherever it is built:
#   - no path of the build machine in it: ONNX Runtime's messages name their source files (__FILE__), which -ffile-prefix-map
#     writes relative to the sources ("onnxruntime/..."), the build folder ("build/...") and the NDK ("/android-ndk/...");
#   - the relocation table in Android's packed form (Android 6 and later, below Kaon's minSdk 26): about 0.5 MB smaller, the
#     same relocations.
include_guard(GLOBAL)
foreach(v KAON_ORT_SRC KAON_ORT_BUILD ANDROID_NDK)
  if(NOT ${v})
    message(FATAL_ERROR "reproducible.cmake: ${v} is not set")
  endif()
endforeach()
add_compile_options(
  "-ffile-prefix-map=${KAON_ORT_SRC}=onnxruntime"
  "-ffile-prefix-map=${KAON_ORT_BUILD}=build"
  "-ffile-prefix-map=${ANDROID_NDK}=/android-ndk")
add_link_options("LINKER:--pack-dyn-relocs=android")
