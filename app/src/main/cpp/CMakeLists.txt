cmake_minimum_required(VERSION 3.22)
project(androidflow_llm LANGUAGES C CXX)

# libandroidflow_llm.so = llama.cpp (pinned, static) + llm_jni.cpp.
#
# Host testing: the same file builds on Linux (see tools/llm-host-test/run.sh). Pass
# -DFETCHCONTENT_SOURCE_DIR_LLAMA_CPP=<local clone> to avoid the network fetch.

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_C_STANDARD 11)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Always optimise llama.cpp/ggml, even for debug APKs: unoptimised inference is unusably slow.
if(NOT CMAKE_BUILD_TYPE OR CMAKE_BUILD_TYPE STREQUAL "Debug")
    set(CMAKE_BUILD_TYPE Release CACHE STRING "" FORCE)
endif()
set(CMAKE_C_FLAGS_DEBUG   "-O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "-O3 -DNDEBUG")
set(CMAKE_C_FLAGS_RELEASE   "-O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_RELEASE "-O3 -DNDEBUG")

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_MTMD OFF CACHE BOOL "" FORCE)
set(LLAMA_ALL_WARNINGS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)   # ggml has its own thread pool; avoids libomp in the APK
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)

# ARM CPU baseline. A single static CPU backend compiled for armv8.2-a + dotprod + fp16 runs on
# every arm64 phone from ~2019 on (Cortex-A55/A75 and newer: Pixel 4+, Snapdragon 855+, Exynos 9820+)
# and gets the int8 dot-product kernels (Q4_0/Q8_0 matmul) that dominate small-model speed.
# i8mm is deliberately NOT enabled: it would crash (SIGILL) on A76/A77-era cores, which lack it.
# Skipping GGML_CPU_ALL_VARIANTS (runtime-picked .so backends) keeps the packaging to one library.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()

include(FetchContent)
FetchContent_Declare(llama_cpp
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp
    GIT_TAG d3178706c44cca43ac5f4c37b60715f9aa254938
    GIT_SHALLOW OFF)
FetchContent_MakeAvailable(llama_cpp)

add_library(androidflow_llm SHARED llm_jni.cpp)
target_compile_options(androidflow_llm PRIVATE -Wno-deprecated-declarations)
target_link_libraries(androidflow_llm PRIVATE llama ggml)

if(ANDROID)
    find_library(log-lib log)
    target_link_libraries(androidflow_llm PRIVATE ${log-lib})
    # Keep the exported surface to JNI entry points only.
    target_link_options(androidflow_llm PRIVATE -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
else()
    find_package(JNI REQUIRED)
    target_include_directories(androidflow_llm PRIVATE ${JNI_INCLUDE_DIRS})
endif()
