# Builds the Android loader and probe plus the bundled adrenotools hooks.
cmake_minimum_required(VERSION 3.18)
project(anmican-vulkan LANGUAGES C CXX)

find_library(log-lib log)

add_library(anmican-vulkan SHARED
        vulkan_loader.cpp
        vulkan_caps.cpp)
target_compile_features(anmican-vulkan PRIVATE cxx_std_20)

target_link_libraries(anmican-vulkan
        PRIVATE ${log-lib}
        dl)

include(cmake/AdrenoTools.cmake)
