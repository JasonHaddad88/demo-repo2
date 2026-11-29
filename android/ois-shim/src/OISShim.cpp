// Android implementation of the OIS shim: devices are fed by OIS::Android::inject*() and
// deliver queued events to their listeners on capture(), like buffered desktop OIS devices.
#include "OISAndroid.h"

#include <algorithm>
#include <cstring>
#include <deque>
#include <memory>
#include <mutex>

namespace OIS {

int JoyStick::getNumberOfComponents(ComponentType type) const
{
    switch (type) {
    case OIS_Button:  return (int)mState.mButtons.size();
    case OIS_Axis:    return (int)mState.mAxes.size();
    case OIS_Slider:  return mSliders;
    case OIS_POV:     return mPOVs;
    case OIS_Vector3: return (int)mState.mVectors.size();
    default:          return 0;
    }
}

namespace {

std::mutex g_mutex;   // inject*() may run on the Android UI thread, capture() on the game thread

struct KeyMsg { KeyCode key; bool down; unsigned int text; };
struct MouseMsg { enum Kind { Move, Button, Wheel } kind; int a, b; };
struct PadMsg { enum Kind { Axis, Button, Pov } kind; int index, value; };

class AndroidKeyboard : public Keyboard {
public:
    AndroidKeyboard(InputManager* creator, bool buffered)
        : Keyboard("Android keyboard", buffered, 0, creator) { std::memset(mKeys, 0, sizeof(mKeys)); }

    bool isKeyDown(KeyCode key) const override { const int k = (int)key; return k >= 0 && k < 256 && mKeys[k]; }

    const std::string& getAsString(KeyCode key) override
    {
        mName = "Key" + std::to_string((int)key);
        return mName;
    }

    void copyKeyStates(char keys[256]) const override
    {
        for (int i = 0; i < 256; ++i) keys[i] = mKeys[i] ? 1 : 0;
    }

    void push(const KeyMsg& m) { std::lock_guard<std::mutex> l(g_mutex); mQueue.push_back(m); }

    void capture() override
    {
        std::deque<KeyMsg> q;
        { std::lock_guard<std::mutex> l(g_mutex); q.swap(mQueue); }
        for (const KeyMsg& m : q) {
            if (m.key != KC_UNASSIGNED) {
                mKeys[m.key] = m.down;
                updateModifier(m.key, m.down);
            }
            if (!mListener) continue;
            KeyEvent ev(this, m.key, mTextMode == Off ? 0 : m.text);
            if (m.down) mListener->keyPressed(ev); else mListener->keyReleased(ev);
        }
    }

private:
    void updateModifier(KeyCode k, bool down)
    {
        unsigned int bit = 0;
        if (k == KC_LSHIFT || k == KC_RSHIFT) bit = Shift;
        else if (k == KC_LCONTROL || k == KC_RCONTROL) bit = Ctrl;
        else if (k == KC_LMENU || k == KC_RMENU) bit = Alt;
        if (down) mModifiers |= bit; else mModifiers &= ~bit;
    }

    bool mKeys[256];
    std::string mName;
    std::deque<KeyMsg> mQueue;
};

class AndroidMouse : public Mouse {
public:
    AndroidMouse(InputManager* creator, bool buffered) : Mouse("Android touch pointer", buffered, 0, creator) {}

    void push(const MouseMsg& m) { std::lock_guard<std::mutex> l(g_mutex); mQueue.push_back(m); }
    MouseState& state() { return mState; }

    void capture() override
    {
        std::deque<MouseMsg> q;
        { std::lock_guard<std::mutex> l(g_mutex); q.swap(mQueue); }
        mState.X.rel = mState.Y.rel = mState.Z.rel = 0;
        for (const MouseMsg& m : q) {
            switch (m.kind) {
            case MouseMsg::Move: {
                int x = std::max(0, std::min(m.a, mState.width)), y = std::max(0, std::min(m.b, mState.height));
                mState.X.rel = x - mState.X.abs; mState.Y.rel = y - mState.Y.abs; mState.Z.rel = 0;
                mState.X.abs = x; mState.Y.abs = y;
                if (mListener) mListener->mouseMoved(MouseEvent(this, mState));
                break;
            }
            case MouseMsg::Wheel:
                mState.X.rel = mState.Y.rel = 0; mState.Z.rel = m.a; mState.Z.abs += m.a;
                if (mListener) mListener->mouseMoved(MouseEvent(this, mState));
                break;
            case MouseMsg::Button: {
                MouseButtonID id = (MouseButtonID)m.a;
                if (m.b) mState.buttons |= (1 << id); else mState.buttons &= ~(1 << id);
                if (mListener) {
                    MouseEvent ev(this, mState);
                    if (m.b) mListener->mousePressed(ev, id); else mListener->mouseReleased(ev, id);
                }
                break;
            }
            }
        }
    }

private:
    std::deque<MouseMsg> mQueue;
};

class AndroidGamepad : public JoyStick {
public:
    AndroidGamepad(InputManager* creator, bool buffered, int id, const std::string& name, int axes, int buttons)
        : JoyStick(name, buffered, id, creator)
    {
        mState.mAxes.resize(axes);
        mState.mButtons.resize(buttons, false);
        mPOVs = 1;   // d-pad
    }

    void push(const PadMsg& m) { std::lock_guard<std::mutex> l(g_mutex); mQueue.push_back(m); }

    void capture() override
    {
        std::deque<PadMsg> q;
        { std::lock_guard<std::mutex> l(g_mutex); q.swap(mQueue); }
        for (const PadMsg& m : q) {
            JoyStickEvent ev(this, mState);
            switch (m.kind) {
            case PadMsg::Axis:
                if (m.index < 0 || m.index >= (int)mState.mAxes.size()) break;
                mState.mAxes[m.index].abs = std::max(MIN_AXIS, std::min(MAX_AXIS, m.value));
                if (mListener) mListener->axisMoved(ev, m.index);
                break;
            case PadMsg::Button:
                if (m.index < 0 || m.index >= (int)mState.mButtons.size()) break;
                mState.mButtons[m.index] = m.value != 0;
                if (mListener) { if (m.value) mListener->buttonPressed(ev, m.index); else mListener->buttonReleased(ev, m.index); }
                break;
            case PadMsg::Pov:
                if (m.index < 0 || m.index >= 4) break;
                mState.mPOV[m.index].direction = m.value;
                if (mListener) mListener->povMoved(ev, m.index);
                break;
            }
        }
    }

private:
    std::deque<PadMsg> mQueue;
};

struct PadInfo { std::string name; int axes, buttons; };

struct Registry {
    int width = 1280, height = 720;
    std::vector<PadInfo> pads;
    AndroidKeyboard* keyboard = nullptr;
    AndroidMouse* mouse = nullptr;
    std::vector<AndroidGamepad*> gamepads;   // index = pad id; null until RoR creates it
};

Registry& reg() { static Registry r; return r; }

} // namespace

// ---------------------------------------------------------------- InputManager

class AndroidInputManager : public InputManager {};

InputManager* InputManager::createInputSystem(ParamList&) { return new AndroidInputManager(); }

void InputManager::destroyInputSystem(InputManager* manager) { delete manager; }

InputManager::~InputManager()
{
    for (Object* o : mCreated) {
        Registry& r = reg();
        if (o == r.keyboard) r.keyboard = nullptr;
        if (o == r.mouse) r.mouse = nullptr;
        for (auto& g : r.gamepads) if (o == g) g = nullptr;
        delete o;
    }
}

int InputManager::getNumberOfDevices(Type type) const
{
    switch (type) {
    case OISKeyboard: case OISMouse: return 1;
    case OISJoyStick: return (int)reg().pads.size();
    default: return 0;
    }
}

DeviceList InputManager::listFreeDevices()
{
    DeviceList list;
    Registry& r = reg();
    if (!r.keyboard) list.insert({OISKeyboard, "Android keyboard"});
    if (!r.mouse) list.insert({OISMouse, "Android touch pointer"});
    for (size_t i = 0; i < r.pads.size(); ++i)
        if (i >= r.gamepads.size() || !r.gamepads[i]) list.insert({OISJoyStick, r.pads[i].name});
    return list;
}

Object* InputManager::createInputObject(Type type, bool buffered, const std::string& vendor)
{
    Registry& r = reg();
    Object* obj = nullptr;
    switch (type) {
    case OISKeyboard:
        if (r.keyboard) throw Exception("Keyboard already created");
        r.keyboard = new AndroidKeyboard(this, buffered); obj = r.keyboard;
        break;
    case OISMouse:
        if (r.mouse) throw Exception("Mouse already created");
        r.mouse = new AndroidMouse(this, buffered);
        r.mouse->state().width = r.width; r.mouse->state().height = r.height;
        obj = r.mouse;
        break;
    case OISJoyStick: {
        r.gamepads.resize(r.pads.size(), nullptr);
        for (size_t i = 0; i < r.pads.size(); ++i) {
            if (r.gamepads[i] || (!vendor.empty() && vendor != r.pads[i].name)) continue;
            r.gamepads[i] = new AndroidGamepad(this, buffered, (int)i, r.pads[i].name, r.pads[i].axes, r.pads[i].buttons);
            obj = r.gamepads[i];
            break;
        }
        if (!obj) throw Exception("No free gamepad");
        break;
    }
    default:
        throw Exception("Device type not supported on Android");
    }
    mCreated.push_back(obj);
    return obj;
}

void InputManager::destroyInputObject(Object* obj)
{
    auto it = std::find(mCreated.begin(), mCreated.end(), obj);
    if (it == mCreated.end()) return;
    mCreated.erase(it);
    Registry& r = reg();
    if (obj == r.keyboard) r.keyboard = nullptr;
    if (obj == r.mouse) r.mouse = nullptr;
    for (auto& g : r.gamepads) if (obj == g) g = nullptr;
    delete obj;
}

// ---------------------------------------------------------------- injection API

namespace Android {

void setScreenSize(int width, int height)
{
    Registry& r = reg();
    r.width = width; r.height = height;
    if (r.mouse) { r.mouse->state().width = width; r.mouse->state().height = height; }
}

void injectKey(KeyCode key, bool down, unsigned int utf32)
{
    if (AndroidKeyboard* k = reg().keyboard) k->push({key, down, utf32});
}

void injectText(unsigned int utf32)
{
    if (AndroidKeyboard* k = reg().keyboard) { k->push({KC_UNASSIGNED, true, utf32}); k->push({KC_UNASSIGNED, false, 0}); }
}

void injectPointerMove(int x, int y) { if (AndroidMouse* m = reg().mouse) m->push({MouseMsg::Move, x, y}); }
void injectPointerButton(MouseButtonID b, bool down) { if (AndroidMouse* m = reg().mouse) m->push({MouseMsg::Button, (int)b, down ? 1 : 0}); }
void injectWheel(int delta) { if (AndroidMouse* m = reg().mouse) m->push({MouseMsg::Wheel, delta, 0}); }

int addGamepad(const std::string& name, int axes, int buttons)
{
    reg().pads.push_back({name, axes, buttons});
    return (int)reg().pads.size() - 1;
}

static AndroidGamepad* pad(int i)
{
    Registry& r = reg();
    return (i >= 0 && i < (int)r.gamepads.size()) ? r.gamepads[i] : nullptr;
}

void injectGamepadAxis(int p, int axis, int value) { if (AndroidGamepad* g = pad(p)) g->push({PadMsg::Axis, axis, value}); }
void injectGamepadButton(int p, int button, bool down) { if (AndroidGamepad* g = pad(p)) g->push({PadMsg::Button, button, down ? 1 : 0}); }
void injectGamepadPov(int p, int pov, int direction) { if (AndroidGamepad* g = pad(p)) g->push({PadMsg::Pov, pov, direction}); }

KeyCode keyCodeFromAndroid(int ak)
{
    // AKEYCODE_* values from <android/keycodes.h>; kept numeric so this file builds off-device.
    if (ak >= 29 && ak <= 54) {   // A..Z
        static const KeyCode letters[26] = {KC_A, KC_B, KC_C, KC_D, KC_E, KC_F, KC_G, KC_H, KC_I, KC_J, KC_K, KC_L, KC_M,
                                            KC_N, KC_O, KC_P, KC_Q, KC_R, KC_S, KC_T, KC_U, KC_V, KC_W, KC_X, KC_Y, KC_Z};
        return letters[ak - 29];
    }
    if (ak >= 7 && ak <= 16) {    // 0..9
        static const KeyCode digits[10] = {KC_0, KC_1, KC_2, KC_3, KC_4, KC_5, KC_6, KC_7, KC_8, KC_9};
        return digits[ak - 7];
    }
    if (ak >= 131 && ak <= 142) { // F1..F12
        static const KeyCode fkeys[12] = {KC_F1, KC_F2, KC_F3, KC_F4, KC_F5, KC_F6, KC_F7, KC_F8, KC_F9, KC_F10, KC_F11, KC_F12};
        return fkeys[ak - 131];
    }
    if (ak >= 144 && ak <= 153) { // NUMPAD_0..9
        static const KeyCode pad[10] = {KC_NUMPAD0, KC_NUMPAD1, KC_NUMPAD2, KC_NUMPAD3, KC_NUMPAD4,
                                        KC_NUMPAD5, KC_NUMPAD6, KC_NUMPAD7, KC_NUMPAD8, KC_NUMPAD9};
        return pad[ak - 144];
    }
    switch (ak) {
    case 4:   return KC_ESCAPE;      // BACK: RoR's menu/escape key
    case 19:  return KC_UP;          case 20:  return KC_DOWN;
    case 21:  return KC_LEFT;        case 22:  return KC_RIGHT;
    case 24:  return KC_VOLUMEUP;    case 25:  return KC_VOLUMEDOWN;
    case 55:  return KC_COMMA;       case 56:  return KC_PERIOD;
    case 57:  return KC_LMENU;       case 58:  return KC_RMENU;
    case 59:  return KC_LSHIFT;      case 60:  return KC_RSHIFT;
    case 61:  return KC_TAB;         case 62:  return KC_SPACE;
    case 66:  return KC_RETURN;      case 67:  return KC_BACK;
    case 68:  return KC_GRAVE;       case 69:  return KC_MINUS;
    case 70:  return KC_EQUALS;      case 71:  return KC_LBRACKET;
    case 72:  return KC_RBRACKET;    case 73:  return KC_BACKSLASH;
    case 74:  return KC_SEMICOLON;   case 75:  return KC_APOSTROPHE;
    case 76:  return KC_SLASH;       case 82:  return KC_APPS;
    case 85:  return KC_PLAYPAUSE;   case 86:  return KC_MEDIASTOP;
    case 87:  return KC_NEXTTRACK;   case 88:  return KC_PREVTRACK;
    case 92:  return KC_PGUP;        case 93:  return KC_PGDOWN;
    case 111: return KC_ESCAPE;      case 112: return KC_DELETE;
    case 113: return KC_LCONTROL;    case 114: return KC_RCONTROL;
    case 115: return KC_CAPITAL;     case 116: return KC_SCROLL;
    case 117: return KC_LWIN;        case 118: return KC_RWIN;
    case 120: return KC_SYSRQ;       case 121: return KC_PAUSE;
    case 122: return KC_HOME;        case 123: return KC_END;
    case 124: return KC_INSERT;      case 143: return KC_NUMLOCK;
    case 154: return KC_DIVIDE;      case 155: return KC_MULTIPLY;
    case 156: return KC_SUBTRACT;    case 157: return KC_ADD;
    case 158: return KC_DECIMAL;     case 160: return KC_NUMPADENTER;
    case 164: return KC_MUTE;
    default:  return KC_UNASSIGNED;
    }
}

void reset()
{
    Registry& r = reg();
    r.pads.clear();
    // Devices are owned by their InputManager; just forget them here.
    r.keyboard = nullptr; r.mouse = nullptr; r.gamepads.clear();
}

} // namespace Android
} // namespace OIS
