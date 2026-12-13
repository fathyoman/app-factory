cmake_minimum_required(VERSION 3.22.1)
project(nova_llama C CXX)

# Builds libnova_llama.so: the JNI shim plus llama.cpp and ggml, linked into one library.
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
# Android 15 devices can use 16 KB pages; a library built for 4 KB is rejected there.
set(CMAKE_EXE_LINKER_FLAGS "${CMAKE_EXE_LINKER_FLAGS} -Wl,-z,max-page-size=16384")
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384")

# GGML_BACKEND_DL (below) refuses to configure against static libraries: the CPU variants and
# the Vulkan backend have to be loadable modules, so everything is built shared.
set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)

set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL           OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL        OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP          OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE          OFF CACHE BOOL "" FORCE)

# GPU offload. Vulkan is 64-bit only here: the shader generator and the backend modules are not
# built for armeabi-v7a, so that ABI stays a plain CPU build. -DNOVA_VULKAN=OFF gives the old
# CPU-only library back without touching anything else.
option(NOVA_VULKAN "Build the Vulkan GPU backend" ON)
if(ANDROID_ABI STREQUAL "arm64-v8a" AND NOVA_VULKAN)
    # Backends as separate .so modules, loaded at runtime by llama_jni.c: the fastest Arm CPU
    # generation this phone supports, and Vulkan only when the app allows the GPU.
    set(GGML_BACKEND_DL ON CACHE BOOL "Load backends at runtime" FORCE)
    set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "Build every Arm CPU variant" FORCE)
    set(GGML_VULKAN ON CACHE BOOL "Enable the Vulkan GPU backend" FORCE)
else()
    set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
    set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
    set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
endif()

if(GGML_VULKAN)
    # Vulkan headers pinned by SHA256 through FetchContent, the same set PrivateLM builds with
    # (MIT, see third_party/cross-platform-llm-client). The NDK ships vulkan.h but neither
    # vulkan.hpp nor the SPIR-V headers, and the C++ headers have to match vulkan.h exactly.
    include(FetchContent)
    # Plain HTTPS archives, not git: a git URL rewritten to SSH hangs a non-interactive build
    # waiting for a key passphrase.
    FetchContent_Declare(vulkan_headers
        URL https://github.com/KhronosGroup/Vulkan-Headers/archive/refs/tags/v1.4.363.tar.gz
        URL_HASH SHA256=cbaf687d3c59b9666fe080e7f8396b6b4f4d344a768ee6b337c59852f4526b68)
    FetchContent_Declare(spirv_headers
        URL https://github.com/KhronosGroup/SPIRV-Headers/archive/refs/tags/vulkan-sdk-1.4.363.0.tar.gz
        URL_HASH SHA256=5b3a0d099f5c7649e29c0938476c462e71d66ad89a0bde42fa1ba3eb476956c9)
    FetchContent_GetProperties(vulkan_headers)
    if(NOT vulkan_headers_POPULATED)
        FetchContent_Populate(vulkan_headers)
    endif()
    FetchContent_GetProperties(spirv_headers)
    if(NOT spirv_headers_POPULATED)
        FetchContent_Populate(spirv_headers)
    endif()
    set(Vulkan_INCLUDE_DIR "${vulkan_headers_SOURCE_DIR}/include" CACHE PATH "" FORCE)
    include_directories(BEFORE SYSTEM "${spirv_headers_SOURCE_DIR}/include")
    # ggml-vulkan calls find_package(SPIRV-Headers CONFIG); CMake 3.22 cannot point find_package
    # at a FetchContent tree, so hand it a minimal config file for the headers fetched above.
    set(_spirv_cfg_dir "${CMAKE_BINARY_DIR}/spirv-headers-config")
    file(WRITE "${_spirv_cfg_dir}/SPIRV-HeadersConfig.cmake"
"if(NOT TARGET SPIRV-Headers::SPIRV-Headers)
  add_library(SPIRV-Headers::SPIRV-Headers INTERFACE IMPORTED)
  set_target_properties(SPIRV-Headers::SPIRV-Headers PROPERTIES
    INTERFACE_INCLUDE_DIRECTORIES \"${spirv_headers_SOURCE_DIR}/include\")
endif()
")
    set(SPIRV-Headers_DIR "${_spirv_cfg_dir}" CACHE PATH "" FORCE)

    # vulkan-shaders-gen is a host-side CMake build started as an ExternalProject. It inherits
    # the Ninja generator but not its path, so give it a host toolchain that names the same
    # ninja and the host compilers. System compilers only: the NDK's clang targets Android.
    find_program(_host_cc  NAMES clang gcc cc
        PATHS /usr/bin /usr/local/bin NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
    find_program(_host_cxx NAMES clang++ g++ c++
        PATHS /usr/bin /usr/local/bin NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
    set(_vk_host_tc "${CMAKE_BINARY_DIR}/vk-shaders-gen-host-toolchain.cmake")
    file(WRITE "${_vk_host_tc}"
"set(CMAKE_BUILD_TYPE Release)
set(CMAKE_C_FLAGS -O2)
set(CMAKE_CXX_FLAGS -O2)
set(CMAKE_FIND_ROOT_PATH_MODE_PROGRAM NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_LIBRARY NEVER)
set(CMAKE_FIND_ROOT_PATH_MODE_INCLUDE NEVER)
set(CMAKE_C_COMPILER \"${_host_cc}\")
set(CMAKE_CXX_COMPILER \"${_host_cxx}\")
set(CMAKE_MAKE_PROGRAM \"${CMAKE_MAKE_PROGRAM}\" CACHE FILEPATH \"\")
")
    set(GGML_VULKAN_SHADERS_GEN_TOOLCHAIN "${_vk_host_tc}" CACHE FILEPATH "" FORCE)

    # Shaders are compiled with glslc. The NDK's copy (shaderc 2022.x) cannot compile the
    # cooperative-matrix shaders ggml-vulkan ships now, so prefer a modern one: macOS
    # `brew install shaderc`, Debian/Ubuntu `apt install glslc`.
    if(CMAKE_HOST_SYSTEM_NAME STREQUAL "Darwin")
        set(_ndk_host darwin-x86_64)
    elseif(CMAKE_HOST_SYSTEM_NAME STREQUAL "Windows")
        set(_ndk_host windows-x86_64)
    else()
        set(_ndk_host linux-x86_64)
    endif()
    find_program(Vulkan_GLSLC_EXECUTABLE glslc
        PATHS /opt/homebrew/bin /usr/local/bin ENV VULKAN_SDK
        PATH_SUFFIXES bin
        NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
    if(NOT Vulkan_GLSLC_EXECUTABLE)
        message(WARNING "No modern glslc found; falling back to the NDK's, which cannot compile "
                        "every Vulkan shader. Install one: brew install shaderc / apt install glslc")
        find_program(Vulkan_GLSLC_EXECUTABLE glslc
            HINTS "${ANDROID_NDK}/shader-tools/${_ndk_host}" NO_DEFAULT_PATH)
    endif()
    message(STATUS "glslc: ${Vulkan_GLSLC_EXECUTABLE}")
endif()

add_subdirectory(${LLAMA_DIR} ${CMAKE_BINARY_DIR}/llama EXCLUDE_FROM_ALL)

add_library(nova_llama SHARED llama_jni.c)
target_include_directories(nova_llama PRIVATE
    ${LLAMA_DIR}/include
    ${LLAMA_DIR}/ggml/include)
# Hide ggml/llama symbols so this library can never clash with the ggml copy inside libnova_whisper.so.
target_link_libraries(nova_llama llama ggml log android dl -Wl,--exclude-libs,ALL)

if(GGML_BACKEND_DL)
    # llama_jni.c loads the backend modules itself; see the comment there.
    target_compile_definitions(nova_llama PRIVATE NOVA_BACKEND_DL=1)
endif()
