cmake_minimum_required(VERSION 3.22.1)
project(wubi_jni CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(CORE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../core)
file(GLOB WUBI_ENGINE_SRC ${CORE_DIR}/engine/src/*.cpp)
file(GLOB ZINNIA_SRC ${CORE_DIR}/third_party/zinnia/*.cpp)

# 手写识别 Zinnia（BSD-3）：第三方源码，关掉警告
add_library(zinnia STATIC ${ZINNIA_SRC})
target_include_directories(zinnia PUBLIC ${CORE_DIR}/third_party/zinnia)
target_compile_definitions(zinnia PRIVATE HAVE_CONFIG_H)
# Zinnia 用了 std::random_shuffle（C++17 起 libc++ 已移除），按 C++14 编译
set_target_properties(zinnia PROPERTIES CXX_STANDARD 14)
target_compile_options(zinnia PRIVATE -w -O2 -fvisibility=hidden -ffunction-sections -fdata-sections)

add_library(wubi_jni SHARED wubi_jni.cpp hw_jni.cpp ${WUBI_ENGINE_SRC})
target_include_directories(wubi_jni PRIVATE ${CORE_DIR}/engine/include ${CORE_DIR}/engine/src)
target_compile_options(wubi_jni PRIVATE -Wall -O2 -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(wubi_jni PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
target_link_libraries(wubi_jni PRIVATE zinnia android log)
