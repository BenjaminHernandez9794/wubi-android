# 宿主机构建：引擎单元测试 + 命令行工具（CI 用）。安卓端的 .so 见 app/src/main/cpp/CMakeLists.txt
cmake_minimum_required(VERSION 3.16)
project(WubiCore C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
add_compile_options(-Wall -Wextra -finput-charset=UTF-8 -fexec-charset=UTF-8)

file(GLOB WUBI_ENGINE_SRC ${CMAKE_CURRENT_SOURCE_DIR}/engine/src/*.cpp)
add_library(wubi_engine STATIC ${WUBI_ENGINE_SRC})
target_include_directories(wubi_engine PUBLIC engine/include PRIVATE engine/src)

# zlib 的 puff（解 gzip；只给测试用，安卓端用 Java 的 GZIPInputStream）
add_library(puff STATIC third_party/puff/puff.c)
target_include_directories(puff PUBLIC third_party/puff)
target_compile_options(puff PRIVATE -w)

add_executable(wubi_cli tools/wubi_cli.cpp)
target_link_libraries(wubi_cli PRIVATE wubi_engine)

enable_testing()
add_executable(engine_tests tests/engine_tests.cpp)
target_link_libraries(engine_tests PRIVATE wubi_engine puff)
