// Android NativeActivity glue for Rigs of Rods: see RoRAndroidGlue.h.
#include "RoRAndroidGlue.h"
#include "AssetManifest.h"
#include "ContentPacks.h"
#include "TextInput.h"
#include "TouchControls.h"

#include <OISAndroid.h>

#include <android/asset_manager.h>
#include <android/input.h>
#include <android/keycodes.h>
#include <android/log.h>
#include <android/native_window.h>
#include <android_native_app_glue.h>
#include <jni.h>

#include <algorithm>
#include <cerrno>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>
#include <sys/stat.h>

extern "C" int main(int argc, char* argv[]);   // RoR's entry point (source/main/main.cpp)

#define ROR_LOGI(...) __android_log_print(ANDROID_LOG_INFO, "RigsOfRods", __VA_ARGS__)

namespace {

android_app* g_app = nullptr;
bool g_has_window = false;
bool g_quit = false;
int g_gamepad = -1;
RoRAndroid_SurfaceLostFn g_on_surface_lost = nullptr;
RoRAndroid_SurfaceRestoredFn g_on_surface_restored = nullptr;

// Soft keyboard (see TextInput.h). JNI calls are made from android_main's thread (RoR's thread),
// which is attached to the VM for the app's lifetime.
JNIEnv* g_env = nullptr;
jmethodID g_set_text_input_active = nullptr;   // RoRActivity.setTextInputActive(boolean)
int g_text_input_active = 0;
RoRAndroid::TextInputQueue g_text_input;

void JNICALL NativeOnText(JNIEnv* env, jclass, jstring text)
{
    if (!text) return;
    const jsize len = env->GetStringLength(text);
    const jchar* chars = env->GetStringChars(text, nullptr);
    if (!chars) return;
    static_assert(sizeof(jchar) == sizeof(uint16_t), "jchar is UTF-16");
    g_text_input.PushUtf16(reinterpret_cast<const uint16_t*>(chars), (size_t)len);
    env->ReleaseStringChars(text, chars);
}

void JNICALL NativeOnDeleteBackward(JNIEnv*, jclass, jint count)
{
    g_text_input.PushBackspaces((int)count);
}

void SetUpTextInput(ANativeActivity* activity)
{
    if (activity->vm->AttachCurrentThread(&g_env, nullptr) != JNI_OK) { g_env = nullptr; return; }
    jclass cls = g_env->GetObjectClass(activity->clazz);   // RoRActivity (a NativeActivity subclass)
    static const JNINativeMethod kMethods[] = {
        {"nativeOnText", "(Ljava/lang/String;)V", reinterpret_cast<void*>(NativeOnText)},
        {"nativeOnDeleteBackward", "(I)V", reinterpret_cast<void*>(NativeOnDeleteBackward)},
    };
    const bool registered = g_env->RegisterNatives(cls, kMethods, 2) == JNI_OK;
    g_set_text_input_active = registered ? g_env->GetMethodID(cls, "setTextInputActive", "(Z)V") : nullptr;
    if (g_env->ExceptionCheck()) { g_env->ExceptionClear(); g_set_text_input_active = nullptr; }
    g_env->DeleteLocalRef(cls);
    ROR_LOGI("soft keyboard: %s", g_set_text_input_active ? "available" : "not available (activity is not RoRActivity)");
}

void InjectTypedText()
{
    for (const uint32_t c: g_text_input.Drain())
    {
        if (c == RoRAndroid::TextInputQueue::kBackspace || c == '\n' || c == '\r')
        {
            const OIS::KeyCode kc = c == RoRAndroid::TextInputQueue::kBackspace ? OIS::KC_BACK : OIS::KC_RETURN;
            OIS::Android::injectKey(kc, true);
            OIS::Android::injectKey(kc, false);
        }
        else if (c >= 0x20 && c != 0x7F)
        {
            OIS::Android::injectText(c);
        }
    }
}

int g_screen_w = 1, g_screen_h = 1;

void UpdateScreenSize()
{
    if (g_app && g_app->window)
    {
        g_screen_w = std::max(1, (int)ANativeWindow_getWidth(g_app->window));
        g_screen_h = std::max(1, (int)ANativeWindow_getHeight(g_app->window));
        OIS::Android::setScreenSize(g_screen_w, g_screen_h);
    }
}

// On-screen driving controls: their keys go to the OIS shim like a hardware keyboard's.
RoRAndroid::TouchControls g_touch_controls([](int key, bool down) {
    ROR_LOGI("touch control: key 0x%02x %s", key, down ? "down" : "up");
    OIS::Android::injectKey((OIS::KeyCode)key, down);
});

void OnAppCmd(android_app* app, int32_t cmd)
{
    switch (cmd) {
    case APP_CMD_INIT_WINDOW:
        g_has_window = app->window != nullptr;
        UpdateScreenSize();
        // The first window arrives before RoR starts (no callbacks yet); later ones follow a
        // background/foreground cycle and need OGRE's surface recreated.
        if (g_has_window && g_on_surface_restored) g_on_surface_restored(app->window, app->config);
        ROR_LOGI("window ready");
        break;
    case APP_CMD_TERM_WINDOW:
        // Release OGRE's EGL surface while the window is still valid; RoR then waits in
        // RoRAndroid_PumpEvents() until the next APP_CMD_INIT_WINDOW.
        if (g_on_surface_lost) g_on_surface_lost();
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

// Touch: fingers that land on an on-screen control belong to it (TouchControls); of the others, the
// first drives the cursor and the left button, and a second one holds the right button, which RoR uses
// to rotate the camera.
int g_mouse_pointer = -1, g_right_button_pointer = -1;

int32_t OnPointerMotion(AInputEvent* ev)
{
    const int32_t raw = AMotionEvent_getAction(ev);
    const int32_t action = raw & AMOTION_EVENT_ACTION_MASK;
    const size_t index = (size_t)((raw & AMOTION_EVENT_ACTION_POINTER_INDEX_MASK) >> AMOTION_EVENT_ACTION_POINTER_INDEX_SHIFT);
    const auto nx = [&](size_t i) { return AMotionEvent_getX(ev, i) / (float)g_screen_w; };
    const auto ny = [&](size_t i) { return AMotionEvent_getY(ev, i) / (float)g_screen_h; };
    const auto move_cursor = [&](size_t i) {
        OIS::Android::injectPointerMove((int)AMotionEvent_getX(ev, i), (int)AMotionEvent_getY(ev, i));
    };

    switch (action) {
    case AMOTION_EVENT_ACTION_DOWN:
    case AMOTION_EVENT_ACTION_POINTER_DOWN: {
        const int id = AMotionEvent_getPointerId(ev, index);
        const bool on_control = g_touch_controls.PointerDown(id, nx(index), ny(index));
        ROR_LOGI("touch: finger %d down at (%.3f, %.3f) of %dx%d -> %s", id, nx(index), ny(index),
                 g_screen_w, g_screen_h, on_control ? "on-screen control" : "mouse");
        if (on_control) break;
        if (g_mouse_pointer < 0) {
            g_mouse_pointer = id;
            move_cursor(index);
            OIS::Android::injectPointerButton(OIS::MB_Left, true);
        } else if (g_right_button_pointer < 0) {
            g_right_button_pointer = id;
            OIS::Android::injectPointerButton(OIS::MB_Right, true);
        }
        break;
    }
    case AMOTION_EVENT_ACTION_MOVE:
        for (size_t i = 0; i < AMotionEvent_getPointerCount(ev); ++i) {
            const int id = AMotionEvent_getPointerId(ev, i);
            if (g_touch_controls.PointerMove(id, nx(i), ny(i))) continue;
            if (id == g_mouse_pointer) move_cursor(i);
        }
        break;
    case AMOTION_EVENT_ACTION_POINTER_UP:
    case AMOTION_EVENT_ACTION_UP: {
        const int id = AMotionEvent_getPointerId(ev, index);
        if (g_touch_controls.PointerUp(id)) break;
        if (id == g_right_button_pointer) {
            g_right_button_pointer = -1;
            OIS::Android::injectPointerButton(OIS::MB_Right, false);
        } else if (id == g_mouse_pointer) {
            g_mouse_pointer = -1;
            move_cursor(index);
            OIS::Android::injectPointerButton(OIS::MB_Left, false);
        }
        break;
    }
    case AMOTION_EVENT_ACTION_CANCEL:
        g_touch_controls.CancelAll();
        if (g_right_button_pointer >= 0) OIS::Android::injectPointerButton(OIS::MB_Right, false);
        if (g_mouse_pointer >= 0) OIS::Android::injectPointerButton(OIS::MB_Left, false);
        g_mouse_pointer = g_right_button_pointer = -1;
        break;
    case AMOTION_EVENT_ACTION_HOVER_MOVE:   // mouse/stylus hovering
        move_cursor(0);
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

// ---------------------------------------------------------------- game files

/// mkdir -p for the parent folders of `path`.
bool MakeParentDirs(const std::string& path)
{
    for (size_t i = 1; i < path.size(); ++i) {
        if (path[i] != '/') continue;
        const std::string dir = path.substr(0, i);
        if (mkdir(dir.c_str(), 0700) != 0 && errno != EEXIST) return false;
    }
    return true;
}

bool ReadAsset(AAssetManager* mgr, const std::string& name, std::string& out)
{
    AAsset* a = AAssetManager_open(mgr, name.c_str(), AASSET_MODE_BUFFER);
    if (!a) return false;
    out.assign(static_cast<const char*>(AAsset_getBuffer(a)), (size_t)AAsset_getLength(a));
    AAsset_close(a);
    return true;
}

bool CopyAssetToFile(AAssetManager* mgr, const std::string& asset, const std::string& dest)
{
    AAsset* a = AAssetManager_open(mgr, asset.c_str(), AASSET_MODE_STREAMING);
    if (!a) return false;
    bool ok = MakeParentDirs(dest);
    FILE* f = ok ? std::fopen(dest.c_str(), "wb") : nullptr;
    ok = f != nullptr;
    char buf[64 * 1024];
    int n = 0;
    while (ok && (n = AAsset_read(a, buf, sizeof(buf))) > 0)
        ok = std::fwrite(buf, 1, (size_t)n, f) == (size_t)n;
    ok = ok && n == 0;
    if (f && std::fclose(f) != 0) ok = false;
    AAsset_close(a);
    return ok;
}

/// Copy the APK's game files (assets/game/, listed in assets/ror-manifest.txt) into `game_dir` when
/// the manifest's version differs from the one recorded by the last successful extraction.
void ExtractGameFiles(AAssetManager* mgr, const std::string& game_dir)
{
    std::string text, error;
    if (!ReadAsset(mgr, "ror-manifest.txt", text)) {
        ROR_LOGI("no ror-manifest.txt in the APK; using game files already in %s", game_dir.c_str());
        return;
    }
    RoRAndroid::AssetManifest manifest;
    if (!RoRAndroid::ParseAssetManifest(text, manifest, error)) {
        ROR_LOGI("bad ror-manifest.txt: %s", error.c_str());
        return;
    }
    const std::string stamp_path = game_dir + "/.ror-extracted-version";
    std::string installed;
    if (FILE* f = std::fopen(stamp_path.c_str(), "rb")) {
        char buf[256];
        const size_t n = std::fread(buf, 1, sizeof(buf), f);
        installed.assign(buf, n);
        std::fclose(f);
    }
    if (installed == manifest.version) return;

    ROR_LOGI("extracting %zu game files (version %s)", manifest.files.size(), manifest.version.c_str());
    for (const std::string& rel : manifest.files) {
        if (!CopyAssetToFile(mgr, "game/" + rel, game_dir + "/" + rel)) {
            // Leave the stamp unwritten so the next launch retries.
            ROR_LOGI("failed to extract %s", rel.c_str());
            return;
        }
    }
    // Written last: a crash mid-extraction means the next launch starts over.
    if (FILE* f = std::fopen(stamp_path.c_str(), "wb")) {
        std::fwrite(manifest.version.data(), 1, manifest.version.size(), f);
        std::fclose(f);
    }
    ROR_LOGI("game files extracted");
}

} // namespace

extern "C" ANativeWindow* RoRAndroid_GetNativeWindow(void) { return g_app ? g_app->window : nullptr; }

extern "C" AConfiguration* RoRAndroid_GetConfiguration(void) { return g_app ? g_app->config : nullptr; }

extern "C" void RoRAndroid_Breadcrumb(const char* step)
{
    __android_log_print(ANDROID_LOG_INFO, "RigsOfRods", "startup: %s", step ? step : "?");
}

extern "C" void RoRAndroid_SetSurfaceCallbacks(RoRAndroid_SurfaceLostFn lost, RoRAndroid_SurfaceRestoredFn restored)
{
    g_on_surface_lost = lost;
    g_on_surface_restored = restored;
}

extern "C" void RoRAndroid_SetTextInputActive(int active)
{
    active = active ? 1 : 0;
    if (active == g_text_input_active || !g_env || !g_set_text_input_active) return;
    g_text_input_active = active;
    ROR_LOGI("soft keyboard: %s (RoR text field %s)", active ? "show" : "hide", active ? "focused" : "unfocused");
    g_env->CallVoidMethod(g_app->activity->clazz, g_set_text_input_active, (jboolean)active);
    if (g_env->ExceptionCheck()) g_env->ExceptionClear();
}

extern "C" void RoRAndroid_SetTouchControlsMode(int mode)
{
    if (mode != g_touch_controls.GetMode())
        ROR_LOGI("touch controls: mode %d -> %d (0 hidden, 1 on foot, 2 driving)", g_touch_controls.GetMode(), mode);
    g_touch_controls.SetMode(mode);
}

extern "C" int RoRAndroid_GetTouchButtons(RoRAndroid_TouchButton* out, int max)
{
    int n = 0;
    for (size_t i = 0; i < g_touch_controls.ButtonCount() && n < max; ++i, ++n) {
        const RoRAndroid::TouchControls::Button& b = g_touch_controls.GetButton(i);
        out[n] = {b.x0, b.y0, b.x1, b.y1, g_touch_controls.GetLabel(i), g_touch_controls.IsPressed(i) ? 1 : 0};
    }
    return n;
}

extern "C" int RoRAndroid_PumpEvents(void)
{
    if (!g_app) return 0;
    ProcessEvents(/*block=*/false);
    InjectTypedText();
    while (!g_has_window && !g_quit)   // in the background: sleep until the window comes back
        ProcessEvents(/*block=*/true);
    return g_quit ? 1 : 0;
}

void android_main(android_app* app)
{
    g_app = app;
    app->onAppCmd = OnAppCmd;
    app->onInputEvent = OnInputEvent;

    // RoR keeps its user folder (mods/, config, logs, cache) in $HOME/.rigsofrods on Linux-like
    // platforms. Put it in the app's external files folder (Android/data/<app id>/files) so vehicles
    // and terrains can be copied into .rigsofrods/mods/ with a file manager or over USB. Game files
    // stay in internal storage.
    const std::string data_dir = app->activity->internalDataPath ? app->activity->internalDataPath : "/data/local/tmp";
    const std::string user_home = app->activity->externalDataPath ? app->activity->externalDataPath : data_dir;
    MakeParentDirs(user_home + "/");   // NativeActivity does not create the external folder itself
    setenv("HOME", user_home.c_str(), 1);
    // RoR looks for its game resources next to its executable; on Android that is the folder the APK's
    // resources are extracted to (see RoR patch 0004 for GetExecutablePath).
    const std::string game_dir = data_dir + "/game";
    setenv("ROR_PROCESS_DIR", game_dir.c_str(), 1);
    // First launch / after an update: copy the game files out of the APK (blocking for now; a
    // progress screen can come later).
    mkdir(game_dir.c_str(), 0700);
    ExtractGameFiles(app->activity->assetManager, game_dir);
    // Official vehicle/terrain packs: fetched in the background from RoR's own download URLs
    // (needs cacert.pem from the game files above). Installed packs appear on the next start.
    RoRAndroid::StartContentPackDownloads(game_dir, user_home);

    SetUpTextInput(app->activity);
    // ART aborts if a thread attached to the VM exits without detaching: detach on every return path.
    struct DetachOnExit {
        JavaVM* vm;
        ~DetachOnExit() { if (g_env) { g_env = nullptr; vm->DetachCurrentThread(); } }
    } detach_on_exit{app->activity->vm};

    // One virtual gamepad so RoR's input maps can bind controller axes and buttons.
    g_gamepad = OIS::Android::addGamepad("Android gamepad", 6, 15);

    // OGRE needs the window to create its GL surface, so wait for it before starting RoR.
    while (!g_has_window && !g_quit)
        ProcessEvents(/*block=*/true);
    if (g_quit) return;

    // Optional extra RoR command-line arguments (e.g. "-map simple2.terrn2 -truck <file> -enter"), one
    // file in the app's internal folder; debug builds can write it with `adb shell run-as`. Used by the
    // emulator test to start straight in a terrain.
    std::vector<std::string> args = {"RoR"};
    if (FILE* f = std::fopen((data_dir + "/android-args.txt").c_str(), "r")) {
        char word[512];
        while (args.size() < 32 && std::fscanf(f, "%511s", word) == 1) args.push_back(word);
        std::fclose(f);
        ROR_LOGI("android-args.txt: %zu extra argument(s)", args.size() - 1);
    }
    std::vector<char*> argv;
    for (std::string& a: args) argv.push_back(&a[0]);
    argv.push_back(nullptr);
    RoRAndroid_Breadcrumb("calling RoR main()");
    const int rc = main((int)args.size(), argv.data());
    ROR_LOGI("RoR main() returned %d", rc);

    ANativeActivity_finish(app->activity);
    while (!app->destroyRequested)
        ProcessEvents(/*block=*/true);
}
