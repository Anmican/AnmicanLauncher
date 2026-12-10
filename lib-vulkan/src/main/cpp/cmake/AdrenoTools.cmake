# Gradle stages the pinned sources from the Anmican fork.
find_package(lib-linkernsbypass REQUIRED CONFIG)

set(adrenotools_source_dir "${ADRENOTOOLS_ROOT}/libadrenotools")
if (NOT EXISTS "${adrenotools_source_dir}/src/driver.cpp")
    message(FATAL_ERROR "adrenotools sources are missing: ${adrenotools_source_dir}")
endif ()
set(adrenotools_hook_dir "${adrenotools_source_dir}/src/hook")

target_sources(anmican-vulkan PRIVATE "${adrenotools_source_dir}/src/driver.cpp")
target_include_directories(anmican-vulkan PRIVATE "${adrenotools_source_dir}/include")
target_link_libraries(anmican-vulkan PRIVATE android lib-linkernsbypass::linkernsbypass)

add_library(hook_impl SHARED "${adrenotools_hook_dir}/hook_impl.cpp")
target_include_directories(hook_impl PRIVATE "${adrenotools_source_dir}/include")
target_compile_options(hook_impl PRIVATE -Wall -Wextra)
target_link_libraries(hook_impl PRIVATE lib-linkernsbypass::linkernsbypass ${log-lib})
set_target_properties(hook_impl PROPERTIES CXX_VISIBILITY_PRESET hidden)

# The loader resolves these exports only after hook_impl is loaded and initialized.
add_library(main_hook SHARED "${adrenotools_hook_dir}/main_hook.c")
target_compile_options(main_hook PRIVATE -Wall -Wextra)
target_link_options(main_hook PRIVATE "LINKER:-z,global")
target_link_libraries(main_hook PRIVATE hook_impl)
