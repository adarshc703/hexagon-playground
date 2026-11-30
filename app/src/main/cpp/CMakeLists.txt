cmake_minimum_required(VERSION 3.22.1)
project(hexagon_playground)

# llama.cpp is checked out by the Android workflow at a pinned upstream tag.
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# Snapdragon 6 Gen 1 (Cortex-A78/A55) supports ARMv8.2 dot-product instructions.
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_RPC OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_OPENCL OFF CACHE BOOL "" FORCE)

if(NOT EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp source missing. Run the workflow checkout step or clone llama.cpp into app/src/main/cpp/llama.cpp.")
endif()

add_subdirectory(llama.cpp)
add_library(hexagon_native SHARED native-lib.cpp)
find_library(log-lib log)
target_include_directories(hexagon_native PRIVATE llama.cpp/include)
target_link_libraries(hexagon_native PRIVATE llama ${log-lib})
