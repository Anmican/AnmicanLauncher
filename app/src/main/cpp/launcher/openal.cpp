#include <android/dlext.h>
#include <dlfcn.h>
#include <jni.h>

namespace {
struct ALCcontext;
struct ALCdevice;

bool updateAudio(void* library, bool paused) {
    auto current = reinterpret_cast<ALCcontext* (*)()>(dlsym(library, "alcGetCurrentContext"));
    auto device = reinterpret_cast<ALCdevice* (*)(ALCcontext*)>(dlsym(library, "alcGetContextsDevice"));
    auto pause = reinterpret_cast<void (*)(ALCdevice*)>(dlsym(library, "alcDevicePauseSOFT"));
    auto resume = reinterpret_cast<void (*)(ALCdevice*)>(dlsym(library, "alcDeviceResumeSOFT"));
    if (!current || !device || !pause || !resume) return false;

    // Minecraft can replace the device when the audio settings change.
    auto context = current();
    auto output = context ? device(context) : nullptr;
    if (!output) return false;
    (paused ? pause : resume)(output);
    return true;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_anmican_launcher_game_GameNativeRuntime_nativeSetAudioPaused(
        JNIEnv*, jclass, jlong ns, jboolean paused) {
    android_dlextinfo info{};
    info.flags = ANDROID_DLEXT_USE_NAMESPACE;
    info.library_namespace = reinterpret_cast<android_namespace_t*>(ns);
    // Only use the instance already loaded by LWJGL in the game namespace.
    void* library = android_dlopen_ext("libopenal.so", RTLD_NOW | RTLD_NOLOAD, &info);
    if (!library) return false;
    bool updated = updateAudio(library, paused);
    dlclose(library);
    return updated;
}
