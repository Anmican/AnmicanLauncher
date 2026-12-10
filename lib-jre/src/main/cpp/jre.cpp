#include <android/dlext.h>
#include <android/log.h>
#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <jni.h>
#include <csignal>
#include <string>
#include <unistd.h>
#include <vector>

namespace {
// Java UTF-16 -> standard UTF-8 (GetStringUTFChars returns modified UTF-8).
std::string utf8(JNIEnv *env, jstring value) {
    if (!value) return {};
    const jchar *chars = env->GetStringChars(value, nullptr);
    if (!chars) return {};
    const jsize n = env->GetStringLength(value);
    std::string out;
    for (jsize i = 0; i < n; ++i) {
        unsigned c = chars[i];
        if (c >= 0xd800 && c <= 0xdbff && i + 1 < n && chars[i + 1] >= 0xdc00 &&
            chars[i + 1] <= 0xdfff)
            c = 0x10000 + ((c - 0xd800) << 10) + (chars[++i] - 0xdc00);
        else if (c >= 0xd800 && c <= 0xdfff) c = 0xfffd;
        if (c < 0x80) out += static_cast<char>(c);
        else if (c < 0x800) {
            out += static_cast<char>(0xc0 | (c >> 6));
            out += static_cast<char>(0x80 | (c & 63));
        } else if (c < 0x10000) {
            out += static_cast<char>(0xe0 | (c >> 12));
            out += static_cast<char>(0x80 | ((c >> 6) & 63));
            out += static_cast<char>(0x80 | (c & 63));
        } else {
            out += static_cast<char>(0xf0 | (c >> 18));
            out += static_cast<char>(0x80 | ((c >> 12) & 63));
            out += static_cast<char>(0x80 | ((c >> 6) & 63));
            out += static_cast<char>(0x80 | (c & 63));
        }
    }
    env->ReleaseStringChars(value, chars);
    return out;
}

std::vector<std::string> strings(JNIEnv *env, jobjectArray values) {
    std::vector<std::string> result;
    if (!values) return result;
    for (jsize i = 0; i < env->GetArrayLength(values) && !env->ExceptionCheck(); ++i) {
        auto value = static_cast<jstring>(env->GetObjectArrayElement(values, i));
        result.push_back(utf8(env, value));
        env->DeleteLocalRef(value);
    }
    return result;
}

std::string linkerError() {
    const char *error = dlerror();
    return error ? error : "dynamic linker returned no detail";
}

jstring javaString(JNIEnv *env, const std::string &text) {
    std::vector<jchar> chars;
    for (size_t i = 0; i < text.size();) {
        const unsigned char first = text[i++];
        unsigned value = first;
        int remaining = 0;
        if (first >= 0xc2 && first <= 0xdf) {
            value = first & 31;
            remaining = 1;
        } else if (first >= 0xe0 && first <= 0xef) {
            value = first & 15;
            remaining = 2;
        } else if (first >= 0xf0 && first <= 0xf4) {
            value = first & 7;
            remaining = 3;
        } else if (first >= 0x80) value = 0xfffd;
        for (int j = 0; j < remaining; ++j) {
            if (i >= text.size() || (static_cast<unsigned char>(text[i]) & 0xc0) != 0x80) {
                value = 0xfffd;
                break;
            }
            value = (value << 6) | (static_cast<unsigned char>(text[i++]) & 63);
        }
        if (value > 0x10ffff || (value >= 0xd800 && value <= 0xdfff)) value = 0xfffd;
        if (value > 0xffff) {
            value -= 0x10000;
            chars.push_back(static_cast<jchar>(0xd800 + (value >> 10)));
            chars.push_back(static_cast<jchar>(0xdc00 + (value & 1023)));
        } else chars.push_back(static_cast<jchar>(value));
    }
    return env->NewString(chars.data(), static_cast<jsize>(chars.size()));
}

void fail(JNIEnv *env, const char *stage, int code, const std::string &detail) {
    __android_log_print(ANDROID_LOG_ERROR, "AnmicanLauncher/JRE", "[%s, %d] %s", stage, code,
                        detail.c_str());
    if (env->ExceptionCheck()) return;
    jclass type = env->FindClass("org/anmican/launcher/jre/JvmFailure");
    if (!type) return;
    jmethodID ctor = env->GetMethodID(type, "<init>",
                                      "(Ljava/lang/String;ILjava/lang/String;)V");
    if (!ctor) return;
    jstring step = env->NewStringUTF(stage);
    if (!step) return;
    jstring message = javaString(env, detail);
    if (env->ExceptionCheck()) return;
    auto error = static_cast<jthrowable>(env->NewObject(type, ctor, step, code, message));
    if (error) env->Throw(error);
}

// Only the synchronous fault signals used by HotSpot are handed off. In particular,
// preserve ART's SIGQUIT / user / realtime handlers and Android's SIGABRT crash reporting.
// Retain the existing SIGSEGV=SIG_IGN workaround pending broader device coverage.
// Call immediately before JLI_Launch, after all recoverable preparation. The host
// must terminate this process afterwards; restoring handlers after HotSpot ran is unsafe.
bool prepareLaunchSignals(JNIEnv *env) {
    const int signals[] = {SIGSEGV, SIGBUS, SIGILL, SIGFPE};
    struct sigaction previous[4]{};
    for (unsigned i = 0; i < 4; ++i) {
        struct sigaction action{};
        sigemptyset(&action.sa_mask);
        action.sa_handler = signals[i] == SIGSEGV ? SIG_IGN : SIG_DFL;
        if (sigaction(signals[i], &action, &previous[i]) != 0) {
            const int error = errno;
            for (unsigned j = 0; j < i; ++j) sigaction(signals[j], &previous[j], nullptr);
            fail(env, "signals", error, strerror(error));
            return false;
        }
    }
    return true;
}
} // namespace

// OpenJDK jli.h ABI: 14 parameters, including the platform-dependent javaw flag.
using Launch = jint (*)(int, char **, int, const char **, int, const char **,
                        const char *, const char *, const char *, const char *, jboolean, jboolean,
                        jboolean, jint);

extern "C" JNIEXPORT jint JNICALL
Java_org_anmican_launcher_jre_JvmLauncher_nativeLaunch(JNIEnv *env, jobject,
        jstring jWorking, jstring jJli, jstring jVersion, jobjectArray jArgv, jlong namespaceHandle) {
    const auto working = utf8(env, jWorking);
    const auto jliPath = utf8(env, jJli);
    const auto version = utf8(env, jVersion);
    auto arguments = strings(env, jArgv);
    if (env->ExceptionCheck()) return 0;
    auto *ns = reinterpret_cast<android_namespace_t *>(static_cast<uintptr_t>(namespaceHandle));
    if (!ns || working.empty() || arguments.empty()) {
        fail(env, "arguments", -1, "Missing working directory, namespace or argv");
        return 0;
    }
    std::vector<char *> argv;
    for (auto &argument: arguments) argv.push_back(argument.data());
    const int argc = static_cast<int>(argv.size());
    argv.push_back(nullptr); // Preserve the native argc/argv contract.
    android_dlextinfo info{};
    info.flags = ANDROID_DLEXT_USE_NAMESPACE;
    info.library_namespace = ns;
    void *jli = android_dlopen_ext(jliPath.c_str(), RTLD_NOW | RTLD_GLOBAL, &info);
    if (!jli) {
        fail(env, "load-jli", -1, jliPath + ": " + linkerError());
        return 0;
    }
    auto launch = reinterpret_cast<Launch>(dlsym(jli, "JLI_Launch"));
    if (!launch) {
        fail(env, "resolve-jli", -1, linkerError());
        return 0;
    }
    if (chdir(working.c_str()) != 0) {
        fail(env, "working-directory", errno, strerror(errno));
        return 0;
    }
    if (!prepareLaunchSignals(env)) return 0;
    __android_log_print(ANDROID_LOG_INFO, "AnmicanLauncher/JRE", "[launch] JLI_Launch, argc=%d",
                        argc);
    const jint status = launch(argc, argv.data(), 0, nullptr, 0, nullptr, version.c_str(), "",
                  argv[0], argv[0], JNI_FALSE, JNI_TRUE, JNI_FALSE, 0);
    std::fflush(stderr);
    return status;
}
