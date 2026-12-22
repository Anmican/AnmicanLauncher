#pragma once

#include <jni.h>

using ReadScreen = jstring (*)(JNIEnv *);
extern "C" JNIEXPORT ReadScreen anmican_bind_bridge();
