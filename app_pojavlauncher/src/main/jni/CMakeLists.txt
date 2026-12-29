cmake_minimum_required(VERSION 3.22.1)
project(jglauncher_native LANGUAGES C)

find_package(bytehook REQUIRED CONFIG)
find_library(ANDROID_LOG_LIB log REQUIRED)
find_library(ANDROID_LIB android REQUIRED)
find_library(DL_LIB dl REQUIRED)

add_library(pojavexec SHARED
        bigcoreaffinity.c
        egl_bridge.c
        ctxbridges/loader_dlopen.c
        ctxbridges/gl_bridge.c
        ctxbridges/osm_bridge.c
        ctxbridges/egl_loader.c
        ctxbridges/osmesa_loader.c
        ctxbridges/swap_interval_no_egl.c
        environ/environ.c
        jvm_hooks/emui_iterator_fix_hook.c
        jvm_hooks/java_exec_hooks.c
        jvm_hooks/lwjgl_dlopen_hook.c
        input_bridge_v3.c
        jre_launcher.c
        utils.c
        stdio_is.c
        driver_helper/nsbypass.c)
target_compile_features(pojavexec PRIVATE c_std_11)
target_link_libraries(pojavexec PRIVATE ${DL_LIB} ${ANDROID_LOG_LIB} ${ANDROID_LIB})
if(ANDROID_ABI STREQUAL "arm64-v8a")
    target_compile_definitions(pojavexec PRIVATE ADRENO_POSSIBLE)
endif()

add_library(exithook SHARED native_hooks/exit_hook.c native_hooks/chmod_hook.c)
target_link_libraries(exithook PRIVATE bytehook::bytehook pojavexec ${DL_LIB} ${ANDROID_LOG_LIB})

add_library(linkerhook SHARED driver_helper/hook.c)
target_link_options(linkerhook PRIVATE "-Wl,-z,global")

add_library(pojavexec_awt SHARED awt_bridge.c)

add_library(awt_headless SHARED awt_headless.c)
add_library(awt_xawt SHARED awt_xawt/xawt_fake.c)
target_include_directories(awt_xawt PRIVATE awt_xawt)
target_link_libraries(awt_xawt PRIVATE awt_headless)
