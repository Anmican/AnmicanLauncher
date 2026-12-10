#pragma once

#include <android/log.h>

#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, "AnmicanLauncher/Hooks", __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "AnmicanLauncher/Hooks", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "AnmicanLauncher/Hooks", __VA_ARGS__)
