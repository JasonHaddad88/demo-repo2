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

#ifdef __cplusplus
}
#endif
