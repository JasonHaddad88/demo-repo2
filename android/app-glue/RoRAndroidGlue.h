// Android NativeActivity glue for Rigs of Rods.
//
// On Android, RoR is built as a shared library. The NDK's android_native_app_glue calls android_main()
// (RoRAndroidGlue.cpp), which waits for the window, prepares the environment and then calls RoR's
// regular main(). RoR's code reaches back into the glue only through these functions.
#pragma once

struct ANativeWindow;
struct AConfiguration;

#ifdef __cplusplus
extern "C" {
#endif

/// The NativeActivity's window; OGRE renders into it (miscParams "externalWindowHandle").
ANativeWindow* RoRAndroid_GetNativeWindow(void);

/// Device configuration; OGRE's GLES2 render system needs it (miscParams "androidConfig").
AConfiguration* RoRAndroid_GetConfiguration(void);

/// Process pending Android events (lifecycle, touch, keys, gamepads) and forward input to the OIS shim.
/// Call once per frame from RoR's main loop. While the app has no window (in the background) this
/// blocks until it returns. Returns non-zero when the app is being destroyed and RoR should shut down.
int RoRAndroid_PumpEvents(void);

/// Log a startup checkpoint to logcat (tag RigsOfRods). RoR's main() calls it before each startup
/// step on Android (patch 0008), so a crash shows which step it happened in, even before RoR.log exists.
void RoRAndroid_Breadcrumb(const char* step);

/// Android destroys the native window when the app goes to the background and creates a new one when
/// it returns. RoR registers these once its render window exists so OGRE can release and recreate its
/// EGL surface (Ogre::RenderWindow::_notifySurfaceDestroyed / _notifySurfaceCreated).
typedef void (*RoRAndroid_SurfaceLostFn)(void);
typedef void (*RoRAndroid_SurfaceRestoredFn)(ANativeWindow* window, AConfiguration* config);
void RoRAndroid_SetSurfaceCallbacks(RoRAndroid_SurfaceLostFn lost, RoRAndroid_SurfaceRestoredFn restored);

/// Show (non-zero) or hide (0) the Android soft keyboard. RoR calls it every frame with whether its
/// UI has a text field focused (ImGui's io.WantTextInput, patch 0010); the glue only acts on changes.
/// Typed text arrives as OIS key events (text characters, Backspace, Return).
void RoRAndroid_SetTextInputActive(int active);

/// On-screen driving controls (TouchControls.h). RoR reports each frame what the player is doing:
/// 0 = no controls (menus, paused, typing), 1 = on foot, 2 = driving a vehicle (patch 0011).
void RoRAndroid_SetTouchControlsMode(int mode);

/// A control button to draw, in normalized screen coordinates ((0,0) top-left, (1,1) bottom-right).
typedef struct RoRAndroid_TouchButton
{
    float x0, y0, x1, y1;
    const char* label;
    int pressed;
} RoRAndroid_TouchButton;

/// Fills up to max buttons for the current mode; returns how many (0 when the controls are hidden).
int RoRAndroid_GetTouchButtons(RoRAndroid_TouchButton* out, int max);

#ifdef __cplusplus
}
#endif
