// Android NativeActivity glue for Rigs of Rods: see RoRAndroidGlue.h.
#include "RoRAndroidGlue.h"

#include <OISAndroid.h>

#include <android/input.h>
#include <android/keycodes.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android_native_app_glue.h>

#include <cmath>
#include <cstdlib>
#include <string>

extern "C" int main(int argc, char* argv[]);   // RoR's entry point (source/main/main.cpp)

#define ROR_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "RigsOfRods", __VA_ARGS__)

namespace {

android_app* g_app = nullptr;
bool g_has_window = false;
bool g_quit = false;
int g_gamepad = -1;

void UpdateScreenSize()
{
    if (g_app && g_app->window)
        OIS::Android::setScreenSize(ANativeWindow_getWidth(g_app->window), ANativeWindow_getHeight(g_app->window));
}

void OnAppCmd(android_app* app, int32_t cmd)
{
    switch (cmd) {
    case APP_CMD_INIT_WINDOW:
        g_has_window = app->window != nullptr;
        UpdateScreenSize();
        ROR_LOGI("window ready");
        break;
    case APP_CMD_TERM_WINDOW:
        // TODO(milestone 3): OGRE's EGL surface must be released here and recreated on the next
        // APP_CMD_INIT_WINDOW; until then RoR simply waits in RoRAndroid_PumpEvents().
        g_has_window = false;
        ROR_LOGI("window lost");
        break;
    case APP_CMD_WINDOW_RESIZED:
    case APP_CMD_CONFIG_CHANGED:
        UpdateScreenSize();
        break;
    case APP_CMD_DESTROY:
        g_quit = true;
        break;
    default:
        break;
    }
}

/// Character for simple hardware-keyboard typing (soft keyboard / IME input needs JNI; not here yet).
unsigned int CharForKey(int32_t code, int32_t meta)
{
    const bool shift = (meta & AMETA_SHIFT_ON) != 0;
    if (code >= AKEYCODE_A && code <= AKEYCODE_Z) return (shift ? 'A' : 'a') + (code - AKEYCODE_A);
    if (code >= AKEYCODE_0 && code <= AKEYCODE_9 && !shift) return '0' + (code - AKEYCODE_0);
    if (code == AKEYCODE_SPACE) return ' ';
    return 0;
}

int32_t OnKey(AInputEvent* ev)
{
    const int32_t action = AKeyEvent_getAction(ev);
    if (action == AKEY_EVENT_ACTION_MULTIPLE) return 0;
    const bool down = action == AKEY_EVENT_ACTION_DOWN;
    const int32_t code = AKeyEvent_getKeyCode(ev);

    // Leave volume control to the system.
    if (code == AKEYCODE_VOLUME_UP || code == AKEYCODE_VOLUME_DOWN || code == AKEYCODE_VOLUME_MUTE) return 0;

    // Gamepad face/shoulder/menu buttons arrive as key events: A=0 ... MODE=14.
    if (code >= AKEYCODE_BUTTON_A && code <= AKEYCODE_BUTTON_MODE && g_gamepad >= 0) {
        OIS::Android::injectGamepadButton(g_gamepad, code - AKEYCODE_BUTTON_A, down);
        return 1;
    }

    const OIS::KeyCode kc = OIS::Android::keyCodeFromAndroid(code);
    if (kc == OIS::KC_UNASSIGNED) return 0;
    // BACK maps to Escape (RoR's menu key); consuming it keeps Android from closing the app.
    OIS::Android::injectKey(kc, down, down ? CharForKey(code, AKeyEvent_getMetaState(ev)) : 0);
    return 1;
}

int AxisValue(float v) { return (int)std::lround(std::fmax(-1.f, std::fmin(1.f, v)) * OIS::JoyStick::MAX_AXIS); }

int32_t OnGamepadMotion(AInputEvent* ev)
{
    // Sticks and triggers, in the order RoR sees them as joystick axes 0..5.
    static const int32_t kAxes[6] = {AMOTION_EVENT_AXIS_X, AMOTION_EVENT_AXIS_Y, AMOTION_EVENT_AXIS_Z,
                                     AMOTION_EVENT_AXIS_RZ, AMOTION_EVENT_AXIS_LTRIGGER, AMOTION_EVENT_AXIS_RTRIGGER};
    for (int i = 0; i < 6; ++i)
        OIS::Android::injectGamepadAxis(g_gamepad, i, AxisValue(AMotionEvent_getAxisValue(ev, kAxes[i], 0)));

    // D-pad as POV hat.
    const float hx = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_HAT_X, 0);
    const float hy = AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_HAT_Y, 0);
    int dir = OIS::Pov::Centered;
    if (hy < -0.5f) dir |= OIS::Pov::North;
    if (hy > 0.5f) dir |= OIS::Pov::South;
    if (hx > 0.5f) dir |= OIS::Pov::East;
    if (hx < -0.5f) dir |= OIS::Pov::West;
    OIS::Android::injectGamepadPov(g_gamepad, 0, dir);
    return 1;
}

int32_t OnPointerMotion(AInputEvent* ev)
{
    // First finger drives the cursor and the left button; a second finger holds the right button,
    // which RoR uses to rotate the camera. (Dedicated on-screen driving controls come later.)
    const int32_t action = AMotionEvent_getAction(ev) & AMOTION_EVENT_ACTION_MASK;
    OIS::Android::injectPointerMove((int)AMotionEvent_getX(ev, 0), (int)AMotionEvent_getY(ev, 0));
    switch (action) {
    case AMOTION_EVENT_ACTION_DOWN:
        OIS::Android::injectPointerButton(OIS::MB_Left, true);
        break;
    case AMOTION_EVENT_ACTION_POINTER_DOWN:
        OIS::Android::injectPointerButton(OIS::MB_Right, true);
        break;
    case AMOTION_EVENT_ACTION_POINTER_UP:
        OIS::Android::injectPointerButton(OIS::MB_Right, false);
        break;
    case AMOTION_EVENT_ACTION_UP:
    case AMOTION_EVENT_ACTION_CANCEL:
        OIS::Android::injectPointerButton(OIS::MB_Right, false);
        OIS::Android::injectPointerButton(OIS::MB_Left, false);
        break;
    case AMOTION_EVENT_ACTION_SCROLL:
        OIS::Android::injectWheel((int)(AMotionEvent_getAxisValue(ev, AMOTION_EVENT_AXIS_VSCROLL, 0) * 120));
        break;
    default:
        break;
    }
    return 1;
}

int32_t OnInputEvent(android_app*, AInputEvent* ev)
{
    switch (AInputEvent_getType(ev)) {
    case AINPUT_EVENT_TYPE_KEY:
        return OnKey(ev);
    case AINPUT_EVENT_TYPE_MOTION:
        if ((AInputEvent_getSource(ev) & AINPUT_SOURCE_JOYSTICK) == AINPUT_SOURCE_JOYSTICK && g_gamepad >= 0)
            return OnGamepadMotion(ev);
        return OnPointerMotion(ev);
    default:
        return 0;
    }
}

/// Process queued Android events; if block is true, wait for at least one.
void ProcessEvents(bool block)
{
    for (;;) {
        int events = 0;
        android_poll_source* source = nullptr;
        const int id = ALooper_pollOnce(block ? -1 : 0, nullptr, &events, reinterpret_cast<void**>(&source));
        if (id < 0 && id != ALOOPER_POLL_CALLBACK) return;   // timeout / wake / error: nothing left
        if (source) source->process(g_app, source);
        if (g_app->destroyRequested) g_quit = true;
        if (block) return;
    }
}

} // namespace

extern "C" ANativeWindow* RoRAndroid_GetNativeWindow(void) { return g_app ? g_app->window : nullptr; }

extern "C" AConfiguration* RoRAndroid_GetConfiguration(void) { return g_app ? g_app->config : nullptr; }

extern "C" int RoRAndroid_PumpEvents(void)
{
    if (!g_app) return 0;
    ProcessEvents(/*block=*/false);
    while (!g_has_window && !g_quit)   // in the background: sleep until the window comes back
        ProcessEvents(/*block=*/true);
    return g_quit ? 1 : 0;
}

void android_main(android_app* app)
{
    g_app = app;
    app->onAppCmd = OnAppCmd;
    app->onInputEvent = OnInputEvent;

    // RoR keeps its user folder in $HOME/.rigsofrods on Linux-like platforms: use app-private storage.
    const std::string data_dir = app->activity->internalDataPath ? app->activity->internalDataPath : "/data/local/tmp";
    setenv("HOME", data_dir.c_str(), 1);
    // RoR looks for its game resources next to its executable; on Android that is the folder the APK's
    // resources are extracted to (see RoR patch 0004 for GetExecutablePath).
    setenv("ROR_PROCESS_DIR", (data_dir + "/game").c_str(), 1);

    // One virtual gamepad so RoR's input maps can bind controller axes and buttons.
    g_gamepad = OIS::Android::addGamepad("Android gamepad", 6, 15);

    // OGRE needs the window to create its GL surface, so wait for it before starting RoR.
    while (!g_has_window && !g_quit)
        ProcessEvents(/*block=*/true);
    if (g_quit) return;

    char arg0[] = "RoR";
    char* argv[] = {arg0, nullptr};
    const int rc = main(1, argv);
    ROR_LOGI("RoR main() returned %d", rc);

    ANativeActivity_finish(app->activity);
    while (!app->destroyRequested)
        ProcessEvents(/*block=*/true);
}
