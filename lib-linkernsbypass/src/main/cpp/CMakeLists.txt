cmake_minimum_required(VERSION 3.18)
project(anmican_linkernsbypass LANGUAGES CXX)

# The pinned upstream CMake target is explicitly STATIC.
set(linkernsbypass_sources "${LINKERNSBYPASS_ROOT}/linkernsbypass")

add_library(linkernsbypass SHARED
        "${linkernsbypass_sources}/android_linker_ns.cpp"
        "${linkernsbypass_sources}/elf_soname_patcher.cpp"
        namespace_jni.cpp)

target_include_directories(linkernsbypass PRIVATE "${linkernsbypass_sources}")
target_compile_options(linkernsbypass PRIVATE -Wall -Wextra)
target_link_libraries(linkernsbypass PRIVATE android dl)
