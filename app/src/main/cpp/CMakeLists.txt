cmake_minimum_required(VERSION 3.22.1)
project(minicpm_v_demo LANGUAGES C CXX)
set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Android 15+ / Play 要求：所有 arm64 ELF LOAD 段支持 16KB page size。
# 必须在 add_subdirectory(llama.cpp) 前设置，才能覆盖 ggml/llama/mtmd 全部共享库。
add_link_options(
    "-Wl,-z,max-page-size=16384"
    "-Wl,-z,common-page-size=16384"
)

set(GGML_SYSTEM_ARCH ARM)
set(GGML_CPU_KLEIDIAI ON)
set(GGML_OPENMP ON)
set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)

set(LLAMA_SRC ${CMAKE_CURRENT_LIST_DIR}/../../../../third_party/llama.cpp-omni)
get_filename_component(LLAMA_SRC ${LLAMA_SRC} ABSOLUTE)
if(NOT EXISTS ${LLAMA_SRC}/CMakeLists.txt)
    message(FATAL_ERROR "llama.cpp-omni missing at ${LLAMA_SRC}")
endif()
add_subdirectory(${LLAMA_SRC} ${CMAKE_BINARY_DIR}/build-llama)
if(NOT DEFINED LLAMA_INSTALL_VERSION)
    set(LLAMA_INSTALL_VERSION "0.0.0")
endif()
# 仅引入多模态库，避免把 benchmark / quantize / omni 工具库打入 APK。
add_subdirectory(${LLAMA_SRC}/tools/mtmd ${CMAKE_BINARY_DIR}/build-mtmd)

add_library(minicpm_v_demo SHARED llama_jni.cpp)
target_compile_definitions(minicpm_v_demo PRIVATE
    GGML_SYSTEM_ARCH=ARM
    GGML_CPU_KLEIDIAI=1
    GGML_OPENMP=1)
target_include_directories(minicpm_v_demo PRIVATE
    ${LLAMA_SRC}
    ${LLAMA_SRC}/common
    ${LLAMA_SRC}/include
    ${LLAMA_SRC}/ggml/include
    ${LLAMA_SRC}/ggml/src
    ${LLAMA_SRC}/tools/mtmd
    ${LLAMA_SRC}/vendor)
target_link_libraries(minicpm_v_demo llama llama-common mtmd android log)
