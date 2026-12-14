#include <jni.h>
#include <android_linker_ns.h>

namespace {
    jlong fail(JNIEnv *env, const char *message) {
        if (auto error = env->FindClass("java/lang/IllegalStateException")) {
            env->ThrowNew(error, message);
        }
        return 0;
    }
}

extern "C" JNIEXPORT jlong JNICALL
Java_org_anmican_launcher_linkernsbypass_NamespaceNative_nativeCreate(
        JNIEnv *env, jobject, jstring name, jint type, jstring search_paths,
        jboolean link_default_libraries) {
    if (!linkernsbypass_load_status()) {
        return fail(env, "Cannot create linker namespace: linkernsbypass unavailable");
    }

    const char *namespace_name = env->GetStringUTFChars(name, nullptr);
    if (!namespace_name) return 0;

    const char *search = env->GetStringUTFChars(search_paths, nullptr);
    if (!search) {
        env->ReleaseStringUTFChars(name, namespace_name);
        return 0;
    }

    const char *paths = search[0] ? search : nullptr;
    auto *space = android_create_namespace(
            namespace_name, paths, paths, type, nullptr, nullptr);

    env->ReleaseStringUTFChars(search_paths, search);
    env->ReleaseStringUTFChars(name, namespace_name);
    if (!space) return fail(env, "Cannot create linker namespace");

    // TODO: 验证是否可以通过更换 shared type 来取代这个雷霆 linkernsbypass_link_namespace_to_default_all_libs
    if (link_default_libraries && !linkernsbypass_link_namespace_to_default_all_libs(space)) {
        return fail(env, "Cannot link dependencies from default namespace");
    }

    return reinterpret_cast<jlong>(space);
}
