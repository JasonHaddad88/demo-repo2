// Event injection API for the OIS shim: the Android app shell (NativeActivity input callbacks,
// on-screen touch controls) calls these; RoR's InputEngine then receives the events on its next
// capture() exactly as it would from desktop OIS.
#pragma once

#include "OISShim.h"

namespace OIS {
namespace Android {

/// Surface size in pixels; absolute pointer coordinates are clamped to it.
void setScreenSize(int width, int height);

/// Keyboard (hardware keyboards, or a soft keyboard via keyCodeFromAndroid).
void injectKey(KeyCode key, bool down, unsigned int utf32 = 0);
/// A typed character with no physical key (soft keyboard / IME commit).
void injectText(unsigned int utf32);

/// Pointer: the primary touch drives the mouse cursor; buttons map taps / long-presses.
void injectPointerMove(int x, int y);
void injectPointerButton(MouseButtonID button, bool down);
void injectWheel(int delta);

/// Gamepads. Register before RoR creates its input system so it enumerates them.
/// Returns the joystick index RoR will see (JoyStickEvent::device->getID()).
int addGamepad(const std::string& name, int axes, int buttons);
void injectGamepadAxis(int pad, int axis, int value);   ///< value in [JoyStick::MIN_AXIS, MAX_AXIS]
void injectGamepadButton(int pad, int button, bool down);
void injectGamepadPov(int pad, int pov, int direction); ///< direction: Pov::Direction bits

/// Map an Android AKEYCODE_* value to the scan code RoR's key bindings use. KC_UNASSIGNED if none.
KeyCode keyCodeFromAndroid(int androidKeyCode);

/// Drop all devices and queued events (used by tests and on app teardown).
void reset();

} // namespace Android
} // namespace OIS
