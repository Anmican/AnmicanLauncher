cmake_minimum_required(VERSION 3.18)
project(anmican_jre_bridges C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# 日志：NDK 自带的 android/log.h
find_library(log-lib log)

add_library(anmican_jre SHARED
        jre.cpp)

target_compile_options(anmican_jre PRIVATE -Wall -Wextra)
target_link_libraries(anmican_jre PRIVATE ${log-lib} dl)
