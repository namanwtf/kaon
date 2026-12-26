cmake_minimum_required(VERSION 3.22.1)
project(kaonwriting LANGUAGES C CXX)

# The writing help engine (docs/WRITING_HELP.md): llama.cpp (the git submodule third_party/llama.cpp, pinned to a release tag)
# compiled with the JNI glue into one shared library, libkaonwriting.so, per ABI. CPU only, no OpenMP (plain threads, as many
# as the caller asks), no GPU backends, no downloads during the build (KleidiAI off), no network code. The same file builds a
# host library for the JVM tests (KAON_HOST_JNI, see tools/writing/build_host_engine.sh). Debug builds of the app get the
# optimised engine too.
set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)

get_filename_component(KAON_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../.." ABSOLUTE)
set(LLAMA_DIR "${KAON_ROOT}/third_party/llama.cpp")
if(NOT EXISTS "${LLAMA_DIR}/CMakeLists.txt" OR NOT EXISTS "${LLAMA_DIR}/ggml/CMakeLists.txt")
    message(FATAL_ERROR "The writing help engine's sources are missing. Run: tools/writing/checkout_engine.sh")
endif()

# No path of the build machine in the library (see tools/writing/build_engine.sh): every file name the compiler records is
# written relative to the checkout, and the NDK's own place as /android-ndk (its headers are named in the debug information
# the toolchain's -g writes, which the build id hashes before the strip).
add_compile_options("-ffile-prefix-map=${KAON_ROOT}/=./")
if(ANDROID_NDK)
    add_compile_options("-ffile-prefix-map=${ANDROID_NDK}/=/android-ndk/")
endif()

# llama.cpp would ask git for its commit count and hash (a shallow clone counts 1, a full one thousands): fixed here, so that
# the library is the same file whatever the checkout. The commit is the submodule's, v1.2.0.
set(LLAMA_BUILD_NUMBER 0 CACHE STRING "" FORCE)
set(LLAMA_BUILD_COMMIT "7b923e6" CACHE STRING "" FORCE)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)      # threads are plain pthreads, count chosen by the caller
# never tune for the build machine; the host library of the JVM tests only is built for the computer it runs on
if(ANDROID)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
else()
    set(GGML_NATIVE ON CACHE BOOL "" FORCE)
endif()
set(GGML_CCACHE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE) # would be fetched from the network during the build
set(GGML_RPC OFF CACHE BOOL "" FORCE)          # network code: never
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)
set(GGML_BLAS OFF CACHE BOOL "" FORCE)
if(ANDROID_ABI STREQUAL "arm64-v8a")
    # ARMv8.2 with the dot product instructions: the 8-bit sums of the quantised model run about twice as fast. Phones from
    # about 2018 on have them (Cortex-A55, A75 and later); the app checks the processor (asimddp) before it offers the download.
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod" CACHE STRING "" FORCE)
elseif(ANDROID_ABI STREQUAL "x86_64")
    # what every x86_64 Android device has (SSE4.2, POPCNT): the emulators; no AVX, which not every host of an emulator has
    foreach(opt GGML_AVX GGML_AVX2 GGML_AVX_VNNI GGML_FMA GGML_F16C GGML_BMI2 GGML_AVX512)
        set(${opt} OFF CACHE BOOL "" FORCE)
    endforeach()
    set(GGML_SSE42 ON CACHE BOOL "" FORCE)
elseif(ANDROID)
    message(FATAL_ERROR "No writing help engine for ${ANDROID_ABI}")
endif()

add_subdirectory("${LLAMA_DIR}" llama EXCLUDE_FROM_ALL)

add_library(kaonwriting SHARED kaon_writing_jni.cpp)
target_compile_features(kaonwriting PRIVATE cxx_std_17)
target_compile_options(kaonwriting PRIVATE -O3 -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_libraries(kaonwriting PRIVATE llama)
if(ANDROID)
    target_link_options(kaonwriting PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL)
else()
    find_package(JNI REQUIRED)
    target_include_directories(kaonwriting PRIVATE ${JNI_INCLUDE_DIRS})
    target_compile_definitions(kaonwriting PRIVATE KAON_HOST_JNI)
    target_link_options(kaonwriting PRIVATE -Wl,--exclude-libs,ALL)
endif()
