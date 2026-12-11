cmake_minimum_required(VERSION 3.22)
project(androidflow_llm LANGUAGES C CXX)
# Placeholder. The llm work builds llama.cpp (pinned) and llm_jni.cpp into libandroidflow_llm.so.
add_library(androidflow_llm SHARED llm_jni.cpp)
