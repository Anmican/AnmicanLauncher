#include "bridge.h"
#include <atomic>
#include <mutex>
#include <vector>

namespace {
    std::atomic<bool> bound{false};
    std::mutex screen_mutex;
    // Only native UTF-16 data crosses runtimes. JNI references stay in their own VM.
    std::vector<jchar> pending;

    jstring read_screen(JNIEnv *env) {
        std::vector<jchar> snapshot;
        {
            std::lock_guard lock(screen_mutex);
            snapshot.swap(pending);
        }
        if (snapshot.empty()) return nullptr;
        return env->NewString(snapshot.data(), static_cast<jsize>(snapshot.size()));
    }
}

extern "C" JNIEXPORT ReadScreen anmican_bind_bridge() {
    bound.store(true);
    return read_screen;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_anmican_bridge_GameBridge_isBound(JNIEnv *, jclass) {
    return bound.load() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_org_anmican_bridge_screen_ScreenObserver_publish(JNIEnv *env, jclass, jstring state) {
    const jsize length = env->GetStringLength(state);
    std::vector<jchar> snapshot(length);
    env->GetStringRegion(state, 0, length, snapshot.data());
    if (env->ExceptionCheck()) return;
    std::lock_guard lock(screen_mutex);
    pending.swap(snapshot);
}
