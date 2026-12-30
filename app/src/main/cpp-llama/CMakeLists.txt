cmake_minimum_required(VERSION 3.18)
project(nova_llama C CXX)

# Builds libnova_llama.so: the JNI shim plus llama.cpp and ggml, statically linked into one library.
# llama.cpp source is never committed; the build script clones it at the pinned commit and passes LLAMA_DIR.
# Kept in its own directory so it never shares a CMake project with the whisper library.
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_C_STANDARD 11)
if(NOT LLAMA_DIR)
    set(LLAMA_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp)
endif()

set(CMAKE_C_FLAGS_DEBUG "-O3")
set(CMAKE_CXX_FLAGS_DEBUG "-O3")
set(CMAKE_C_FLAGS_RELEASE "-O3")
set(CMAKE_CXX_FLAGS_RELEASE "-O3")
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON   ON  CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL           OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL        OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP          OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE          OFF CACHE BOOL "" FORCE)

add_subdirectory(${LLAMA_DIR} ${CMAKE_BINARY_DIR}/llama EXCLUDE_FROM_ALL)

add_library(nova_llama SHARED llama_jni.c llama_chat_jinja.cpp)
target_include_directories(nova_llama PRIVATE
    ${LLAMA_DIR}/include
    ${LLAMA_DIR}/ggml/include
    ${LLAMA_DIR}/common)
# Hide ggml/llama symbols so this library can never clash with the ggml copy inside libnova_whisper.so.
target_link_libraries(nova_llama llama llama-common log android -Wl,--exclude-libs,ALL)
# Android 15 devices with 16 KB pages refuse a .so whose LOAD segments are 4 KB aligned.
target_link_options(nova_llama PRIVATE "-Wl,-z,max-page-size=16384")
