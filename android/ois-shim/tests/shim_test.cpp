// Host test: drives the shim the way RoR's InputEngine/AppContext/ForceFeedback do.
#include <OIS.h>
#include <OISAndroid.h>
#include <cassert>
#include <cstdio>

struct Listener : OIS::KeyListener, OIS::MouseListener, OIS::JoyStickListener {
    int keys = 0, moves = 0, presses = 0, axes = 0, buttons = 0; unsigned lastText = 0; int lastPad = -1;
    bool mouseMoved(const OIS::MouseEvent&) override { ++moves; return true; }
    bool mousePressed(const OIS::MouseEvent& e, OIS::MouseButtonID id) override { assert(e.state.buttonDown(id)); ++presses; return true; }
    bool mouseReleased(const OIS::MouseEvent&, OIS::MouseButtonID) override { return true; }
    bool keyPressed(const OIS::KeyEvent& e) override { ++keys; lastText = e.text; return true; }
    bool keyReleased(const OIS::KeyEvent&) override { return true; }
    bool buttonPressed(const OIS::JoyStickEvent& e, int) override { ++buttons; lastPad = e.device->getID(); return true; }
    bool buttonReleased(const OIS::JoyStickEvent&, int) override { return true; }
    bool axisMoved(const OIS::JoyStickEvent& e, int axis) override { ++axes; assert(e.state.mAxes[axis].abs == OIS::JoyStick::MAX_AXIS); return true; }
    bool sliderMoved(const OIS::JoyStickEvent&, int) override { return true; }
    bool povMoved(const OIS::JoyStickEvent&, int) override { return true; }
};

int main() {
    using namespace OIS;
    Android::addGamepad("Test pad", 6, 12);

    ParamList pl;
    pl.insert(ParamList::value_type("WINDOW", "0"));
    InputManager* im = InputManager::createInputSystem(pl);
    assert((im->getVersionNumber() >> 16) == 1 && !im->getVersionName().empty());

    int pads = 0;
    DeviceList dl = im->listFreeDevices();
    for (DeviceList::iterator i = dl.begin(); i != dl.end(); ++i) if (i->first == OISJoyStick) ++pads;
    assert(pads == 1 && im->getNumberOfDevices(OISJoyStick) == 1);

    Keyboard* kb = static_cast<Keyboard*>(im->createInputObject(OISKeyboard, true));
    kb->setTextTranslation(Keyboard::Unicode);
    Mouse* mouse = static_cast<Mouse*>(im->createInputObject(OISMouse, true));
    JoyStick* js = (JoyStick*)im->createInputObject(OISJoyStick, true);
    assert(js->getNumberOfComponents(OIS_Axis) == 6 && js->getNumberOfComponents(OIS_Button) == 12);
    assert(js->getNumberOfComponents(OIS_POV) == 1 && js->queryInterface(Interface::ForceFeedback) == nullptr);
    bool threw = false;
    try { im->createInputObject(OISJoyStick, true); } catch (OIS::Exception& ex) { threw = ex.eText != nullptr; }
    assert(threw);

    Listener l;
    kb->setEventCallback(&l); mouse->setEventCallback(&l); js->setEventCallback(&l);

    Android::setScreenSize(800, 600);
    MouseState& ms = const_cast<MouseState&>(mouse->getMouseState());   // RoR does this too
    assert(ms.width == 800 && ms.height == 600);
    { const MouseState& cms = mouse->getMouseState(); cms.width = 800; cms.height = 600; }   // RoR's resize path

    Android::injectKey(Android::keyCodeFromAndroid(29 /*AKEYCODE_A*/), true, 'a');
    Android::injectKey(Android::keyCodeFromAndroid(59 /*SHIFT_LEFT*/), true);
    Android::injectPointerMove(900, 100);   // clamped to width
    Android::injectPointerButton(MB_Left, true);
    Android::injectGamepadAxis(0, 2, 99999);
    Android::injectGamepadButton(0, 3, true);
    kb->capture(); mouse->capture(); js->capture();

    assert(l.keys == 2 && l.lastText == 0 && kb->isKeyDown(KC_A) && kb->isModifierDown(Keyboard::Shift));
    assert(l.moves == 1 && l.presses == 1 && ms.X.abs == 800 && ms.X.rel == 800 && ms.buttonDown(MB_Left));
    assert(l.axes == 1 && l.buttons == 1 && l.lastPad == 0 && js->getJoyStickState().mButtons[3]);

    mouse->capture();   // no new events: relative motion resets
    assert(ms.X.rel == 0);

    Effect* fx = new Effect(Effect::ConstantForce, Effect::Constant);
    fx->direction = Effect::North; fx->replay_length = Effect::OIS_INFINITE; fx->setNumAxes(1);
    ConstantEffect* cf = dynamic_cast<ConstantEffect*>(fx->getForceEffect());
    assert(cf); cf->level = 0; cf->envelope.attackLength = 0;
    delete fx;

    assert(Android::keyCodeFromAndroid(4) == KC_ESCAPE && Android::keyCodeFromAndroid(67) == KC_BACK);
    InputManager::destroyInputSystem(im);
    std::puts("ois shim: all checks passed");
    return 0;
}
