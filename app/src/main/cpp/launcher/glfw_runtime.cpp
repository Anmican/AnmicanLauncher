/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

#include "anmican_glfw.h"
#include "utils.h"
#include <android/native_window_jni.h>
#include <atomic>
#include <dlfcn.h>
#include <string>
#include <vector>

namespace {
// The game process owns exactly one JVM. The library and path strings live until process exit.
decltype(&anmPostEvent) postEvent;
decltype(&anmPostPreedit) postPreedit;
decltype(&anmSetPaused) setPaused;
decltype(&anmSetSurface) setSurface;
std::string eglPath, glPath;
std::atomic<bool> relative, editing;

void cursorMode(int mode) {
    relative.store(mode == 0x00034003); // GLFW_CURSOR_DISABLED
}

void textInput(int focused, int active, int, int, int, int) {
    editing.store(focused || active);
}

bool configure(JNIEnv* env, jlong ns, void* glfw, const char* symbol, jstring path, std::string& storage) {
    if (!path) return true;
    auto slot = static_cast<const char**>(dlsym(glfw, symbol));
    if (!slot) {
        fail_linker(env, "Missing GLFW library selector", symbol);
        return false;
    }
    if (!open_library(env, ns, path, RTLD_NOW | RTLD_GLOBAL, "Cannot preload game graphics library"))
        return false;
    const char* chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return false;
    storage = chars;
    env->ReleaseStringUTFChars(path, chars);
    *slot = storage.c_str();
    return true;
}
}

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GlfwRuntime_nativeLoad(
        JNIEnv* env, jobject, jlong ns, jstring path, jstring egl, jstring gl) {
    void* glfw = open_library(env, ns, path, RTLD_NOW | RTLD_GLOBAL, "Cannot load game GLFW");
    if (!glfw) return;
    auto setHost = reinterpret_cast<decltype(&anmSetHost)>(dlsym(glfw, "anmSetHost"));
    setPaused = reinterpret_cast<decltype(setPaused)>(dlsym(glfw, "anmSetPaused"));
    setSurface = reinterpret_cast<decltype(setSurface)>(dlsym(glfw, "anmSetSurface"));
    postEvent = reinterpret_cast<decltype(postEvent)>(dlsym(glfw, "anmPostEvent"));
    postPreedit = reinterpret_cast<decltype(postPreedit)>(dlsym(glfw, "anmPostPreedit"));
    if (!setHost || !setPaused || !setSurface || !postEvent || !postPreedit) {
        fail_linker(env, "Incompatible GLFW host ABI");
        return;
    }
    if (!configure(env, ns, glfw, "_glfw_egl_library", egl, eglPath) ||
        !configure(env, ns, glfw, "_glfw_opengles_library", gl, glPath)) return;
    const AnmHost host{nullptr, cursorMode, textInput, nullptr};
    setHost(&host);
}

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GlfwRuntime_nativePaused(JNIEnv*, jobject, jboolean paused) {
    setPaused(paused);
}

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GlfwRuntime_nativeSurface(
        JNIEnv* env, jobject, jobject surface, jint width, jint height, jint hz) {
    auto window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    if (surface && !window) {
        fail_linker(env, "Cannot acquire game surface");
        return;
    }
    setSurface(window, width, height, hz);
    if (window) ANativeWindow_release(window);
}

extern "C" JNIEXPORT jint JNICALL
Java_org_anmican_launcher_game_GlfwRuntime_nativeState(JNIEnv*, jobject) {
    return (relative.load() ? 1 : 0) | (editing.load() ? 2 : 0);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_anmican_launcher_game_GlfwRuntime_nativeEvent(
        JNIEnv*, jobject, jint type, jint a, jint b, jint c, jint mods, jdouble x, jdouble y) {
    const AnmEvent event{type, a, b, c, mods, x, y};
    return postEvent(&event) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_launcher_game_GlfwRuntime_nativePreedit(
        JNIEnv* env, jobject, jintArray text, jint caret) {
    const auto count = env->GetArrayLength(text);
    if (!count) {
        postPreedit(nullptr, 0, 0);
        return;
    }
    if (count > 4096) return;
    std::vector<jint> points(count);
    env->GetIntArrayRegion(text, 0, count, points.data());
    if (!env->ExceptionCheck())
        postPreedit(reinterpret_cast<const uint32_t*>(points.data()), count, caret);
}
