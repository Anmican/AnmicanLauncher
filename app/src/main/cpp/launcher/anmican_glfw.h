#pragma once
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

struct ANativeWindow;
typedef void (*AnmProc)(void);
typedef struct {
    // Optional full GL resolver. NULL uses the EGL provider and client library.
    AnmProc (*getProcAddress)(const char* name);
    void (*cursorMode)(int mode);
    void (*textInput)(int focused, int active, int x, int y, int width, int height);
    void (*resetPreedit)(void);
} AnmHost;

enum AnmEventType {
    ANM_KEY = 1,   // a = GLFW key, b = scancode, c = GLFW action
    ANM_CHAR,      // a = Unicode scalar
    ANM_BUTTON,    // a = GLFW button, b = GLFW action
    ANM_CURSOR,    // x, y in framebuffer pixels (absolute)
    ANM_SCROLL,    // x, y in GLFW scroll units
    ANM_FOCUS,     // a = boolean
    ANM_CLOSE,
    ANM_IME_STATUS // a = boolean
};

typedef struct {
    int type, a, b, c, mods;
    double x, y;
} AnmEvent;

#define ANM_API __attribute__((visibility("default")))
// Call on the GLFW thread before initialization. The callback table is copied.
ANM_API void anmSetHost(const AnmHost* host);
// Pause presentation without releasing the window or EGL surface.
ANM_API void anmSetPaused(int paused);
// Thread safe. Pass NULL on detach. GLFW takes its own window reference.
ANM_API void anmSetSurface(struct ANativeWindow* surface, int width, int height, int hz);
// Thread safe. Returns zero for invalid input, no live window or a full queue.
ANM_API int anmPostEvent(const AnmEvent* event);
ANM_API int anmPostPreedit(const uint32_t* text, int count, int caret);

#ifdef __cplusplus
}
#endif
