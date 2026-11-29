// Android input shim for Rigs of Rods.
//
// OIS (the desktop input library RoR uses) has no Android backend. This is an independent,
// minimal implementation of the subset of the OIS interface that RoR's code uses, so RoR compiles
// unchanged. On Android, devices are fed by the app shell through OISAndroid.h (touch -> mouse,
// hardware/soft keyboard -> keyboard, gamepads -> joysticks) instead of being polled from the OS.
//
// Licensed under GPLv3 as part of the Rigs of Rods Android port.
#pragma once

#include <map>
#include <string>
#include <vector>

namespace OIS {

class InputManager;
class Interface;

// ---------------------------------------------------------------- basic types

enum Type { OISUnknown = 0, OISKeyboard = 1, OISMouse = 2, OISJoyStick = 3, OISTablet = 4, OISMultiTouch = 5 };

enum ComponentType { OIS_Unknown = 0, OIS_Button = 1, OIS_Axis = 2, OIS_Slider = 3, OIS_POV = 4, OIS_Vector3 = 5 };

using ParamList = std::multimap<std::string, std::string>;
using DeviceList = std::multimap<Type, std::string>;

class Exception : public std::exception {
public:
    Exception(const char* text) : eText(text) {}
    const char* what() const noexcept override { return eText; }
    const char* eText;
};

/// Optional per-device capabilities (only force feedback exists).
class Interface {
public:
    enum IType { ForceFeedback = 0, Reserved = 1 };
    virtual ~Interface() = default;
};

/// Base class of every input device.
class Object {
public:
    virtual ~Object() = default;
    Type type() const { return mType; }
    const std::string& vendor() const { return mVendor; }
    virtual bool buffered() const { return mBuffered; }
    virtual void setBuffered(bool buffered) { mBuffered = buffered; }
    InputManager* getCreator() const { return mCreator; }
    /// Process queued events and notify the listener (called once per frame by RoR).
    virtual void capture() = 0;
    virtual int getID() const { return mDevID; }
    virtual Interface* queryInterface(Interface::IType) { return nullptr; }

protected:
    Object(const std::string& vendor, Type type, bool buffered, int devID, InputManager* creator)
        : mVendor(vendor), mType(type), mBuffered(buffered), mDevID(devID), mCreator(creator) {}

    std::string mVendor;
    Type mType;
    bool mBuffered;
    int mDevID;
    InputManager* mCreator;
};

struct EventArg {
    explicit EventArg(Object* obj) : device(obj) {}
    virtual ~EventArg() = default;
    const Object* device;
};

struct Component {
    explicit Component(ComponentType type = OIS_Unknown) : cType(type) {}
    ComponentType cType;
};

struct Axis : Component {
    Axis() : Component(OIS_Axis) {}
    int abs = 0, rel = 0;
    bool absOnly = false;
    void clear() { abs = rel = 0; }
};

struct Vector3 : Component {
    Vector3() : Component(OIS_Vector3) {}
    float x = 0, y = 0, z = 0;
    void clear() { x = y = z = 0; }
};

// ---------------------------------------------------------------- keyboard

/// Key codes: values are the standard PC (DirectInput set-1) scan codes.
enum KeyCode {
    KC_UNASSIGNED = 0x00, KC_ESCAPE = 0x01,
    KC_1 = 0x02, KC_2 = 0x03, KC_3 = 0x04, KC_4 = 0x05, KC_5 = 0x06,
    KC_6 = 0x07, KC_7 = 0x08, KC_8 = 0x09, KC_9 = 0x0A, KC_0 = 0x0B,
    KC_MINUS = 0x0C, KC_EQUALS = 0x0D, KC_BACK = 0x0E, KC_TAB = 0x0F,
    KC_Q = 0x10, KC_W = 0x11, KC_E = 0x12, KC_R = 0x13, KC_T = 0x14,
    KC_Y = 0x15, KC_U = 0x16, KC_I = 0x17, KC_O = 0x18, KC_P = 0x19,
    KC_LBRACKET = 0x1A, KC_RBRACKET = 0x1B, KC_RETURN = 0x1C, KC_LCONTROL = 0x1D,
    KC_A = 0x1E, KC_S = 0x1F, KC_D = 0x20, KC_F = 0x21, KC_G = 0x22,
    KC_H = 0x23, KC_J = 0x24, KC_K = 0x25, KC_L = 0x26,
    KC_SEMICOLON = 0x27, KC_APOSTROPHE = 0x28, KC_GRAVE = 0x29, KC_LSHIFT = 0x2A, KC_BACKSLASH = 0x2B,
    KC_Z = 0x2C, KC_X = 0x2D, KC_C = 0x2E, KC_V = 0x2F, KC_B = 0x30, KC_N = 0x31, KC_M = 0x32,
    KC_COMMA = 0x33, KC_PERIOD = 0x34, KC_SLASH = 0x35, KC_RSHIFT = 0x36, KC_MULTIPLY = 0x37,
    KC_LMENU = 0x38, KC_SPACE = 0x39, KC_CAPITAL = 0x3A,
    KC_F1 = 0x3B, KC_F2 = 0x3C, KC_F3 = 0x3D, KC_F4 = 0x3E, KC_F5 = 0x3F,
    KC_F6 = 0x40, KC_F7 = 0x41, KC_F8 = 0x42, KC_F9 = 0x43, KC_F10 = 0x44,
    KC_NUMLOCK = 0x45, KC_SCROLL = 0x46,
    KC_NUMPAD7 = 0x47, KC_NUMPAD8 = 0x48, KC_NUMPAD9 = 0x49, KC_SUBTRACT = 0x4A,
    KC_NUMPAD4 = 0x4B, KC_NUMPAD5 = 0x4C, KC_NUMPAD6 = 0x4D, KC_ADD = 0x4E,
    KC_NUMPAD1 = 0x4F, KC_NUMPAD2 = 0x50, KC_NUMPAD3 = 0x51, KC_NUMPAD0 = 0x52, KC_DECIMAL = 0x53,
    KC_OEM_102 = 0x56, KC_F11 = 0x57, KC_F12 = 0x58,
    KC_F13 = 0x64, KC_F14 = 0x65, KC_F15 = 0x66,
    KC_KANA = 0x70, KC_ABNT_C1 = 0x73, KC_CONVERT = 0x79, KC_NOCONVERT = 0x7B, KC_YEN = 0x7D,
    KC_ABNT_C2 = 0x7E, KC_NUMPADEQUALS = 0x8D, KC_PREVTRACK = 0x90, KC_AT = 0x91, KC_COLON = 0x92,
    KC_UNDERLINE = 0x93, KC_KANJI = 0x94, KC_STOP = 0x95, KC_AX = 0x96, KC_UNLABELED = 0x97,
    KC_NEXTTRACK = 0x99, KC_NUMPADENTER = 0x9C, KC_RCONTROL = 0x9D, KC_MUTE = 0xA0,
    KC_CALCULATOR = 0xA1, KC_PLAYPAUSE = 0xA2, KC_MEDIASTOP = 0xA4, KC_VOLUMEDOWN = 0xAE,
    KC_VOLUMEUP = 0xB0, KC_WEBHOME = 0xB2, KC_NUMPADCOMMA = 0xB3, KC_DIVIDE = 0xB5, KC_SYSRQ = 0xB7,
    KC_RMENU = 0xB8, KC_PAUSE = 0xC5, KC_HOME = 0xC7, KC_UP = 0xC8, KC_PGUP = 0xC9,
    KC_LEFT = 0xCB, KC_RIGHT = 0xCD, KC_END = 0xCF, KC_DOWN = 0xD0, KC_PGDOWN = 0xD1,
    KC_INSERT = 0xD2, KC_DELETE = 0xD3, KC_LWIN = 0xDB, KC_RWIN = 0xDC, KC_APPS = 0xDD,
    KC_POWER = 0xDE, KC_SLEEP = 0xDF, KC_WAKE = 0xE3, KC_WEBSEARCH = 0xE5, KC_WEBFAVORITES = 0xE6,
    KC_WEBREFRESH = 0xE7, KC_WEBSTOP = 0xE8, KC_WEBFORWARD = 0xE9, KC_WEBBACK = 0xEA,
    KC_MYCOMPUTER = 0xEB, KC_MAIL = 0xEC, KC_MEDIASELECT = 0xED
};

struct KeyEvent : EventArg {
    KeyEvent(Object* obj, KeyCode kc, unsigned int txt) : EventArg(obj), key(kc), text(txt) {}
    const KeyCode key;
    unsigned int text;   ///< UTF-32 character, 0 if none
};

class KeyListener {
public:
    virtual ~KeyListener() = default;
    virtual bool keyPressed(const KeyEvent& arg) = 0;
    virtual bool keyReleased(const KeyEvent& arg) = 0;
};

class Keyboard : public Object {
public:
    enum TextTranslationMode { Off, Unicode, Ascii };
    enum Modifier { Shift = 0x0000010, Ctrl = 0x0000020, Alt = 0x0000100 };

    virtual bool isKeyDown(KeyCode key) const = 0;
    virtual void setEventCallback(KeyListener* listener) { mListener = listener; }
    KeyListener* getEventCallback() const { return mListener; }
    virtual void setTextTranslation(TextTranslationMode mode) { mTextMode = mode; }
    TextTranslationMode getTextTranslation() const { return mTextMode; }
    bool isModifierDown(Modifier mod) const { return (mModifiers & mod) != 0; }
    virtual const std::string& getAsString(KeyCode key) = 0;
    virtual void copyKeyStates(char keys[256]) const = 0;

protected:
    Keyboard(const std::string& vendor, bool buffered, int devID, InputManager* creator)
        : Object(vendor, OISKeyboard, buffered, devID, creator) {}
    unsigned int mModifiers = 0;
    KeyListener* mListener = nullptr;
    TextTranslationMode mTextMode = Unicode;
};

// ---------------------------------------------------------------- mouse

enum MouseButtonID {
    MB_Left = 0, MB_Right, MB_Middle, MB_Button3, MB_Button4, MB_Button5, MB_Button6, MB_Button7
};

class MouseState {
public:
    /// Clamp bounds for absolute coords. mutable: RoR updates them through a const reference on resize.
    mutable int width = 50, height = 50;
    Axis X, Y, Z;                  ///< Z is the wheel
    int buttons = 0;               ///< bit per MouseButtonID
    bool buttonDown(MouseButtonID id) const { return (buttons & (1 << id)) != 0; }
    void clear() { X.clear(); Y.clear(); Z.clear(); buttons = 0; }
};

struct MouseEvent : EventArg {
    MouseEvent(Object* obj, const MouseState& ms) : EventArg(obj), state(ms) {}
    const MouseState& state;
};

class MouseListener {
public:
    virtual ~MouseListener() = default;
    virtual bool mouseMoved(const MouseEvent& arg) = 0;
    virtual bool mousePressed(const MouseEvent& arg, MouseButtonID id) = 0;
    virtual bool mouseReleased(const MouseEvent& arg, MouseButtonID id) = 0;
};

class Mouse : public Object {
public:
    virtual void setEventCallback(MouseListener* listener) { mListener = listener; }
    MouseListener* getEventCallback() const { return mListener; }
    const MouseState& getMouseState() const { return mState; }

protected:
    Mouse(const std::string& vendor, bool buffered, int devID, InputManager* creator)
        : Object(vendor, OISMouse, buffered, devID, creator) {}
    MouseState mState;
    MouseListener* mListener = nullptr;
};

// ---------------------------------------------------------------- joystick / gamepad

struct Pov : Component {
    Pov() : Component(OIS_POV) {}
    enum Direction {
        Centered = 0x00000000, North = 0x00000001, South = 0x00000010, East = 0x00000100, West = 0x00001000,
        NorthEast = 0x00000101, SouthEast = 0x00000110, NorthWest = 0x00001001, SouthWest = 0x00001010
    };
    int direction = Centered;
};

struct Slider : Component {
    Slider() : Component(OIS_Slider) {}
    int abX = 0, abY = 0;
};

class JoyStickState {
public:
    std::vector<bool> mButtons;
    std::vector<Axis> mAxes;
    Pov mPOV[4];
    Slider mSliders[4];
    std::vector<Vector3> mVectors;
    void clear() {
        for (auto&& b : mButtons) b = false;
        for (auto& a : mAxes) a.clear();
        for (auto& p : mPOV) p.direction = Pov::Centered;
        for (auto& s : mSliders) s.abX = s.abY = 0;
        for (auto& v : mVectors) v.clear();
    }
};

struct JoyStickEvent : EventArg {
    JoyStickEvent(Object* obj, const JoyStickState& st) : EventArg(obj), state(st) {}
    const JoyStickState& state;
};

class JoyStickListener {
public:
    virtual ~JoyStickListener() = default;
    virtual bool buttonPressed(const JoyStickEvent& arg, int button) = 0;
    virtual bool buttonReleased(const JoyStickEvent& arg, int button) = 0;
    virtual bool axisMoved(const JoyStickEvent& arg, int axis) = 0;
    virtual bool sliderMoved(const JoyStickEvent&, int) { return true; }
    virtual bool povMoved(const JoyStickEvent&, int) { return true; }
    virtual bool vector3Moved(const JoyStickEvent&, int) { return true; }
};

class JoyStick : public Object {
public:
    static constexpr int MIN_AXIS = -32768;
    static constexpr int MAX_AXIS = 32767;

    int getNumberOfComponents(ComponentType type) const;
    virtual void setEventCallback(JoyStickListener* listener) { mListener = listener; }
    JoyStickListener* getEventCallback() const { return mListener; }
    const JoyStickState& getJoyStickState() const { return mState; }

protected:
    JoyStick(const std::string& vendor, bool buffered, int devID, InputManager* creator)
        : Object(vendor, OISJoyStick, buffered, devID, creator) {}
    JoyStickState mState;
    int mSliders = 0, mPOVs = 0;
    JoyStickListener* mListener = nullptr;
};

// ---------------------------------------------------------------- force feedback

class ForceEffect {
public:
    virtual ~ForceEffect() = default;
};

struct Envelope : ForceEffect {
    unsigned short attackLength = 0, attackLevel = 0, fadeLength = 0, fadeLevel = 0;
};

struct ConstantEffect : ForceEffect {
    Envelope envelope;
    signed short level = 5000;
};

class Effect {
public:
    enum EForce { UnknownForce = 0, ConstantForce, RampForce, PeriodicForce, ConditionalForce, CustomForce };
    enum EType { Unknown = 0, Constant, Ramp, Square, Triangle, Sine, SawToothUp, SawToothDown, Friction, Damper, Inertia, Spring, Custom };
    enum EDirection { NorthWest, North, NorthEast, East, SouthEast, South, SouthWest, West };
    static constexpr unsigned int OIS_INFINITE = 0xFFFFFFFF;

    Effect(EForce ef, EType et) : force(ef), type(et) {
        if (ef == ConstantForce) mForce = new ConstantEffect();
    }
    ~Effect() { delete mForce; }
    Effect(const Effect&) = delete;
    Effect& operator=(const Effect&) = delete;

    ForceEffect* getForceEffect() const { return mForce; }
    void setNumAxes(short n) { mAxes = n; }
    short getNumAxes() const { return mAxes; }

    const EForce force;
    const EType type;
    EDirection direction = North;
    short trigger_button = -1;
    unsigned int trigger_interval = 0;
    unsigned int replay_length = OIS_INFINITE;
    unsigned int replay_delay = 0;
    mutable int _handle = -1;

private:
    ForceEffect* mForce = nullptr;
    short mAxes = 1;
};

/// Android has no force-feedback API for gamepads beyond simple vibration; this is a no-op device.
class ForceFeedback : public Interface {
public:
    void setMasterGain(float) {}
    void setAutoCenterMode(bool) {}
    void upload(const Effect*) {}
    void modify(const Effect*) {}
    void remove(const Effect*) {}
    short getFFAxesNumber() { return 0; }
    unsigned short getFFMemoryLoad() { return 0; }
};

// ---------------------------------------------------------------- input manager

class InputManager {
public:
    static InputManager* createInputSystem(ParamList& params);
    static void destroyInputSystem(InputManager* manager);

    virtual ~InputManager();
    /// Shim version, packed like OIS: major << 16 | minor << 8 | patch.
    unsigned int getVersionNumber() const { return (1u << 16) | (0u << 8) | 0u; }
    const std::string& getVersionName() const { static const std::string n = "RoR Android OIS shim"; return n; }
    const std::string& inputSystemName() const { return mName; }
    int getNumberOfDevices(Type type) const;
    DeviceList listFreeDevices();
    Object* createInputObject(Type type, bool buffered, const std::string& vendor = "");
    void destroyInputObject(Object* obj);

protected:
    InputManager() = default;
    std::string mName = "Android";
    std::vector<Object*> mCreated;
};

} // namespace OIS
