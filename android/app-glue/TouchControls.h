// On-screen driving controls for Rigs of Rods on Android.
//
// A finger that lands on a button "owns" it and holds that button's key until it lifts (sliding onto
// another button switches keys, e.g. left -> right steering). Other fingers keep driving RoR's mouse.
// Which keys the buttons send depends on the mode RoR reports each frame (RoR patch 0011): walking
// (RoR's character keys) or driving (vehicle keys); hidden in menus, while paused and while typing.
// Coordinates are normalized to the screen: (0,0) top-left, (1,1) bottom-right.
#pragma once

#include <cstddef>
#include <functional>
#include <map>
#include <vector>

namespace RoRAndroid {

class TouchControls
{
public:
    enum Mode { HIDDEN = 0, ON_FOOT = 1, DRIVING = 2, NUM_MODES };

    struct Button
    {
        float x0, y0, x1, y1;
        const char* label[NUM_MODES];
        int key[NUM_MODES];   ///< OIS::KeyCode per mode (index HIDDEN unused)
    };

    using KeyFn = std::function<void(int key, bool down)>;

    /// Uses the default layout (DefaultLayout()).
    explicit TouchControls(KeyFn key_fn);
    TouchControls(KeyFn key_fn, std::vector<Button> layout);

    static std::vector<Button> DefaultLayout();

    /// Switching modes (including to HIDDEN) releases every held key; fingers stay owned until lifted.
    void SetMode(int mode);
    int GetMode() const { return m_mode; }

    /// Each returns true if the pointer belongs to the controls (so it must not move the mouse).
    bool PointerDown(int pointer_id, float x, float y);
    bool PointerMove(int pointer_id, float x, float y);
    bool PointerUp(int pointer_id);
    void CancelAll();   ///< gesture cancelled: release everything

    size_t ButtonCount() const { return m_mode == HIDDEN ? 0 : m_buttons.size(); }
    const Button& GetButton(size_t i) const { return m_buttons[i]; }
    const char* GetLabel(size_t i) const { return m_buttons[i].label[m_mode]; }
    bool IsPressed(size_t i) const { return m_held[i] > 0; }

private:
    int HitTest(float x, float y) const;
    void Press(int button);
    void Release(int button);

    KeyFn m_key_fn;
    std::vector<Button> m_buttons;
    std::vector<int> m_held;            ///< fingers on each button
    std::map<int, int> m_pointers;      ///< owned pointer id -> button index, or -1 (slid off)
    int m_mode = HIDDEN;
};

} // namespace RoRAndroid
