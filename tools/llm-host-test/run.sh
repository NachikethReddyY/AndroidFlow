#!/usr/bin/env bash
# Host (linux x86_64) test of app/src/main/cpp/llm_jni.cpp through the same JNI symbols as the app.
# Usage: run.sh [models_dir] [llama_cpp_src_dir]
#   models_dir must hold s1.gguf, qwen06.gguf, gemma270.gguf. Without llama_cpp_src_dir, llama.cpp is fetched.
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../.." && pwd)
MODELS=${1:-${MODELS_DIR:?models dir required}}
SRC=${2:-${LLAMA_CPP_SRC:-}}
BUILD=${BUILD_DIR:-$HERE/build}
export JAVA_HOME=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(which javac)")")")}

ARGS=(-S "$ROOT/app/src/main/cpp" -B "$BUILD/native" -DCMAKE_BUILD_TYPE=Release)
[ -n "$SRC" ] && ARGS+=(-DFETCHCONTENT_SOURCE_DIR_LLAMA_CPP="$SRC")
cmake "${ARGS[@]}" >/dev/null
cmake --build "$BUILD/native" -j3 --target androidflow_llm
mkdir -p "$BUILD/classes"
"$JAVA_HOME/bin/javac" -d "$BUILD/classes" "$HERE/app/androidflow/engine/LlamaModel.java" "$HERE/HostTest.java"
"$JAVA_HOME/bin/java" -Dstdout.encoding=UTF-8 -cp "$BUILD/classes" HostTest "$BUILD/native/libandroidflow_llm.so" "$MODELS"
