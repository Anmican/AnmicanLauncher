cmake_minimum_required(VERSION 3.18)
project(anmican_game_runtime LANGUAGES CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_library(log-lib log)
add_library(anmican_game SHARED
        launcher/game_bridge.cpp
        launcher/openal.cpp
        launcher/utils.cpp
        launcher/sdl_runtime.cpp
        launcher/glfw_runtime.cpp
        launcher/vulkan_binding.cpp
        launcher/load_hooks.cpp)
target_link_libraries(anmican_game PRIVATE android dl ${log-lib} c++_shared)

add_library(anmican_bridge SHARED bridge/bridge.cpp)
target_link_libraries(anmican_bridge PRIVATE c++_shared)

add_library(anmican_game_hooks SHARED
        hooks/library_hooks.cpp
        hooks/vulkan_dispatch.cpp)
target_link_libraries(anmican_game_hooks PRIVATE dl ${log-lib})
target_link_options(anmican_game_hooks PRIVATE "LINKER:-z,global")

find_package(SDL3 REQUIRED CONFIG)

# LWJGL resolves SDL symbols through this library and its libSDL3 dependency.
add_library(anmican_sdl SHARED sdl/sdl_input.cpp)
target_link_libraries(anmican_sdl PRIVATE SDL3::SDL3-shared dl)
