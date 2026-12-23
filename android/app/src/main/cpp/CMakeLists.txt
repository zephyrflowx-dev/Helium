cmake_minimum_required(VERSION 3.22.1)
project(helium_jni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(LLAMA_DIR "${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp")

if(NOT EXISTS "${LLAMA_DIR}/CMakeLists.txt")
    include(FetchContent)
    FetchContent_Declare(
        llama_cpp
        GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
        GIT_TAG        master
        GIT_SHALLOW    TRUE
    )
    FetchContent_MakeAvailable(llama_cpp)
    set(LLAMA_SOURCE_DIR "${llama_cpp_SOURCE_DIR}")
else()
    add_subdirectory("${LLAMA_DIR}" llama_build EXCLUDE_FROM_ALL)
    set(LLAMA_SOURCE_DIR "${LLAMA_DIR}")
endif()

add_library(
    helium_jni
    SHARED
    helium_jni.cpp
)

target_include_directories(
    helium_jni
    PRIVATE
    "${LLAMA_SOURCE_DIR}/include"
    "${LLAMA_SOURCE_DIR}/ggml/include"
)

find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(
    helium_jni
    PRIVATE
    llama
    ${log-lib}
    ${android-lib}
)
