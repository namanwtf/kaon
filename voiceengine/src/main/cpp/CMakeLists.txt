cmake_minimum_required(VERSION 3.22.1)
project(kaonwhisper LANGUAGES C CXX)

# whisper.cpp (git submodule, pinned to a release tag) is compiled straight into libkaonwhisper.so together
# with the JNI glue: one small shared library per ABI, CPU only, no OpenMP, no GPU backends, no network code.
# Debug builds of the app also get a fully optimised model runtime, otherwise dictation would be unusably slow.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

set(WHISPER_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp")
if(NOT EXISTS "${WHISPER_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "whisper.cpp is missing. Run: git submodule update --init --depth 1 third_party/whisper.cpp")
endif()

# No path of the build machine in the library (a reproducible build, docs/UPDATES.md "Reproducible builds"): the file names the
# compiler records (ggml's assertions name their source file; the debug information, which the linker's build id hashes before
# Gradle strips it, names every source, the build folder and the NDK's headers) are written relative to the checkout, so the
# same sources give the same bytes in any folder on any machine (F-Droid builds elsewhere than GitHub's runners). Set before
# the subprojects are added, as translateengine/src/main/cpp/CMakeLists.txt does.
get_filename_component(KAON_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
add_compile_options("-ffile-prefix-map=${KAON_ROOT}/=./" "-ffile-prefix-map=${CMAKE_BINARY_DIR}/=./build/")
if(ANDROID_NDK)
    add_compile_options("-ffile-prefix-map=${ANDROID_NDK}/=/android-ndk/")
endif()

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2 OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)      # threads are plain pthreads, count chosen by the caller
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)      # never tune for the build machine
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

add_subdirectory("${WHISPER_DIR}" whisper EXCLUDE_FROM_ALL)

add_library(kaonwhisper SHARED kaon_whisper_jni.cpp)
target_compile_features(kaonwhisper PRIVATE cxx_std_17)
target_include_directories(kaonwhisper PRIVATE "${WHISPER_DIR}/include" "${WHISPER_DIR}/ggml/include")
target_compile_options(kaonwhisper PRIVATE -O3 -fvisibility=hidden -ffunction-sections -fdata-sections)
# --pack-dyn-relocs=android: the relocation table in Android's packed form (Android 6+, below our minSdk 26), which only
# changes how the loader is told what to fix up, not the code: 64 KB smaller on arm64, in the keyboard and in the add-on.
target_link_options(kaonwhisper PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,--pack-dyn-relocs=android)
find_library(LOG_LIB log)
target_link_libraries(kaonwhisper PRIVATE whisper ${LOG_LIB} android)
