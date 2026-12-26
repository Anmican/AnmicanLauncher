#include <SDL3/SDL.h>
#include <dlfcn.h>

namespace {
    // "user command that must be greater or equal to 0x8000."
    // (from the description of `command` parameter in `SDL_SendAndroidMessage`)
    constexpr Uint32 text_input_changed = 0xA101;
}

// Minecraft 26.3 uses the plain start/stop pair. Other SDL symbols
// resolve from this library's SDL3 dependency in the game namespace.
// SDL3.4 的实现中，`SDL_StartTextInput()`就是`SDL_StartTextInputWithProperties(window, 0)`
extern "C" bool SDL_StartTextInput(SDL_Window *window) {
    if (!SDL_StartTextInputWithProperties(window, 0)) return false;
    SDL_SendAndroidMessage(text_input_changed, 1);
    return true;
}

extern "C" bool SDL_StopTextInput(SDL_Window *window) {
    // SDL was already loaded globally before LWJGL opened this handle.
    static void *sdl = dlopen("libSDL3.so", RTLD_NOW | RTLD_NOLOAD);
    static auto stop = sdl ? reinterpret_cast<decltype(&SDL_StopTextInput)>(
            dlsym(sdl, "SDL_StopTextInput")) : nullptr;
    if (!stop) return SDL_SetError("Could not resolve SDL_StopTextInput");
    if (!stop(window)) return false;
    SDL_SendAndroidMessage(text_input_changed, 0);
    return true;
}
