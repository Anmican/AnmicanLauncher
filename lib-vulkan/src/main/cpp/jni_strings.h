#pragma once

#include <jni.h>

class JniUtfChars {
public:
    JniUtfChars(JNIEnv *env, jstring value)
            : env_(env), value_(value),
              chars_(value ? env->GetStringUTFChars(value, nullptr) : nullptr) {}

    ~JniUtfChars() {
        if (chars_) env_->ReleaseStringUTFChars(value_, chars_);
    }

    JniUtfChars(const JniUtfChars &) = delete;

    JniUtfChars &operator=(const JniUtfChars &) = delete;

    const char *get() const { return chars_; }

private:
    JNIEnv *env_;
    jstring value_;
    const char *chars_;
};

inline void throw_native_out_of_memory(JNIEnv *env) {
    if (env->ExceptionCheck()) return;
    if (auto error = env->FindClass("java/lang/OutOfMemoryError")) {
        env->ThrowNew(error, "Vulkan native allocation failed");
    }
}
