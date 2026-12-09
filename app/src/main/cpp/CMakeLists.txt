cmake_minimum_required(VERSION 3.22.1)
project(wubi_jni CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(CORE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../core)
file(GLOB WUBI_ENGINE_SRC ${CORE_DIR}/engine/src/*.cpp)

add_library(wubi_jni SHARED wubi_jni.cpp ${WUBI_ENGINE_SRC})
target_include_directories(wubi_jni PRIVATE ${CORE_DIR}/engine/include ${CORE_DIR}/engine/src)
target_compile_options(wubi_jni PRIVATE -Wall -O2 -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(wubi_jni PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
target_link_libraries(wubi_jni PRIVATE log)
