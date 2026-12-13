cmake_minimum_required(VERSION 3.22.1)
project(kaontranslate LANGUAGES C CXX)

# The offline translation engine: Mozilla's Bergamot translator (the inference/ folder of the mozilla/translations
# git submodule, pinned to a commit: Marian, SentencePiece, the sentence splitter and the int8 matrix code) compiled
# with the JNI glue into one shared library, libkaontranslate.so, per ABI. CPU only, no threads of its own beyond the
# caller's, no network code. The same file builds a host library for the JVM tests (KAON_HOST_JNI, see
# tools/translate/build_host_engine.sh). Debug builds of the app get the optimised engine too.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

get_filename_component(KAON_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
set(INFERENCE_DIR "${KAON_ROOT}/third_party/translations/inference")
set(PCRE2_DIR "${KAON_ROOT}/third_party/pcre2")
if(NOT EXISTS "${INFERENCE_DIR}/marian-fork/src/3rd_party/sentencepiece/CMakeLists.txt" OR NOT EXISTS "${PCRE2_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "The translation engine's sources are missing. Run: tools/translate/checkout_engine.sh")
endif()
# Marian's build depends on <its git dir>/logs/HEAD and finds that dir through the .git file of the checkout, taking a
# relative path in it from the wrong folder; checkout_engine.sh writes an absolute one. Say so here rather than fail later
# with "No rule to make target .../logs/HEAD".
set(TRANSLATIONS_GIT "${KAON_ROOT}/third_party/translations/.git")
if(NOT IS_DIRECTORY "${TRANSLATIONS_GIT}")
    file(READ "${TRANSLATIONS_GIT}" TRANSLATIONS_GITDIR)
    string(REGEX REPLACE "gitdir: (.*)\n" "\\1" TRANSLATIONS_GITDIR "${TRANSLATIONS_GITDIR}")
    if(NOT IS_ABSOLUTE "${TRANSLATIONS_GITDIR}" OR NOT EXISTS "${TRANSLATIONS_GITDIR}/logs/HEAD")
        message(FATAL_ERROR "third_party/translations is not checked out the way the build needs. Run: tools/translate/checkout_engine.sh")
    endif()
endif()

# No path of the build machine in the library: every file name the compiler records (Marian's messages name their source file)
# is written relative to the checkout, so that tools/translate/build_engine.sh gives the same bytes on any machine. Set as a
# directory option, before the subprojects are added: some of them replace CMAKE_CXX_FLAGS with their own.
add_compile_options("-ffile-prefix-map=${KAON_ROOT}/=./")
# The NDK's own place too (/opt/android-sdk here, /usr/local/lib/android/sdk on CI runners): the toolchain compiles with -g,
# the debug information names the NDK's headers, and the linker's build id is a hash of the whole file before it is stripped,
# so the NDK's path would change the build id of the stripped library.
if(ANDROID_NDK)
    add_compile_options("-ffile-prefix-map=${ANDROID_NDK}/=/android-ndk/")
endif()

# ---- PCRE2 (the sentence splitter's regular expressions): static, 8-bit only, no JIT (no executable memory) ----
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_STATIC_LIBS ON CACHE BOOL "" FORCE)
set(PCRE2_BUILD_PCRE2_8 ON CACHE BOOL "" FORCE)
set(PCRE2_BUILD_PCRE2_16 OFF CACHE BOOL "" FORCE)
set(PCRE2_BUILD_PCRE2_32 OFF CACHE BOOL "" FORCE)
set(PCRE2_SUPPORT_JIT OFF CACHE BOOL "" FORCE)
set(PCRE2_BUILD_PCRE2GREP OFF CACHE BOOL "" FORCE)
set(PCRE2_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(PCRE2_SUPPORT_LIBBZ2 OFF CACHE BOOL "" FORCE)
set(PCRE2_SUPPORT_LIBZ OFF CACHE BOOL "" FORCE)
set(PCRE2_SUPPORT_LIBEDIT OFF CACHE BOOL "" FORCE)
set(PCRE2_SUPPORT_LIBREADLINE OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_subdirectory("${PCRE2_DIR}" pcre2 EXCLUDE_FROM_ALL)
# the sentence splitter looks for PCRE2 with find_library/find_path: these cache entries answer it with the target above
set(SSPLIT_USE_INTERNAL_PCRE2 OFF CACHE BOOL "" FORCE)
set(PCRE2_LIBRARIES pcre2-8-static CACHE STRING "" FORCE)
set(PCRE2_INCLUDE_DIRS "${CMAKE_CURRENT_BINARY_DIR}/pcre2" CACHE PATH "" FORCE)

# Eigen (under onnxjs, x86_64's float products) turns Fortran on when a test project with the build machine's own compilers
# finds one (gfortran on CI runners), then fails to use it with the NDK's flags. Nothing here is Fortran: make that test fail.
set(ENV{FC} "${CMAKE_CURRENT_BINARY_DIR}/no-fortran-compiler")
# Only Eigen's MPL-2.0 code (assets/translate/NOTICE.txt): a header under another licence fails the build.
add_compile_definitions(EIGEN_MPL2_ONLY)

# ---- Bergamot: the library only, the browser-compatible sources (no MKL, no FBGEMM, no exceptions-only paths) ----
set(USE_WASM_COMPATIBLE_SOURCE ON CACHE BOOL "" FORCE)
set(COMPILE_UNIT_TESTS OFF CACHE BOOL "" FORCE)
set(COMPILE_TESTS OFF CACHE BOOL "" FORCE)
set(COMPILE_CUDA OFF CACHE BOOL "" FORCE)
set(COMPILE_LIBRARY_ONLY ON CACHE BOOL "" FORCE)
set(USE_MKL OFF CACHE BOOL "" FORCE)
set(USE_FBGEMM OFF CACHE BOOL "" FORCE)
set(USE_SENTENCEPIECE ON CACHE BOOL "" FORCE)
set(USE_STATIC_LIBS ON CACHE BOOL "" FORCE)
set(USE_DOXYGEN OFF CACHE BOOL "" FORCE)
set(SSPLIT_COMPILE_LIBRARY_ONLY ON CACHE BOOL "" FORCE)
set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)
set(GIT_SUBMODULE OFF CACHE BOOL "" FORCE) # tools/translate/checkout_engine.sh checks out exactly what is built
set(COMPILE_WITHOUT_EXCEPTIONS OFF CACHE BOOL "" FORCE)
# never tune for the build machine: the instruction sets every phone of the ABI has (x86_64 picks AVX2/AVX512 at run time)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(BUILD_ARCH "armv8-a" CACHE STRING "" FORCE)
    set(USE_ONNX_SGEMM OFF CACHE BOOL "" FORCE) # ARM: Ruy for both the int8 and the float products
elseif(ANDROID_ABI STREQUAL "x86_64" OR NOT ANDROID)
    set(BUILD_ARCH "x86-64" CACHE STRING "" FORCE)
else()
    message(FATAL_ERROR "No translation engine for ${ANDROID_ABI}")
endif()
add_subdirectory("${INFERENCE_DIR}" bergamot EXCLUDE_FROM_ALL)
add_dependencies(ssplit pcre2-8-static)
# Marian compiles the CMake cache (the build machine's paths: the NDK, the checkout) into the text of its --build-info option,
# which nothing here uses. It is written empty, so that the library is the same file on any machine
# (tools/translate/build_engine.sh, the reproducible build of the engine the app downloads).
get_directory_property(MARIAN_BINARY_DIR DIRECTORY "${INFERENCE_DIR}/marian-fork" BINARY_DIR)
file(WRITE "${MARIAN_BINARY_DIR}/src/common/build_info.cpp"
    "#include \"common/build_info.h\"\n"
    "std::string marian::cmakeBuildOptions() { return \"\"; }\n"
    "std::string marian::cmakeBuildOptionsAdvanced() { return \"\"; }\n")

add_library(kaontranslate SHARED kaon_translate_jni.cpp)
target_compile_features(kaontranslate PRIVATE cxx_std_17)
# the glue includes Marian's headers: it is compiled with the same definitions as Marian itself (ARM, the GEMM backend)
# (so is Bergamot's own source folder, which upstream builds for ARM only through the browser's WebAssembly)
get_directory_property(MARIAN_DEFINITIONS DIRECTORY "${INFERENCE_DIR}/marian-fork" COMPILE_DEFINITIONS)
foreach(target kaontranslate bergamot-translator-source)
    target_compile_definitions(${target} PRIVATE ${MARIAN_DEFINITIONS})
    if(ANDROID_ABI STREQUAL "arm64-v8a")
        target_compile_options(${target} PRIVATE -flax-vector-conversions)
    endif()
endforeach()
target_compile_options(kaontranslate PRIVATE -O3 -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_libraries(kaontranslate PRIVATE bergamot-translator-source)
if(ANDROID)
    target_link_options(kaontranslate PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
    find_library(LOG_LIB log)
    target_link_libraries(kaontranslate PRIVATE ${LOG_LIB})
else()
    find_package(JNI REQUIRED)
    target_include_directories(kaontranslate PRIVATE ${JNI_INCLUDE_DIRS})
    target_compile_definitions(kaontranslate PRIVATE KAON_HOST_JNI)
    target_link_options(kaontranslate PRIVATE -Wl,--gc-sections)
endif()
