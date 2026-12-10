#pragma once

#include <jni.h>

void fail_linker(JNIEnv *env, const char *message, const char *detail = nullptr);

// The caller retains a process-lifetime reference to the returned library.
void *open_library(JNIEnv *env, jlong namespace_handle, jstring path, int flags,
                   const char *error_message);
