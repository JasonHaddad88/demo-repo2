// See TouchControls.h.
#include "TouchControls.h"

#include <OISShim.h>

namespace RoRAndroid {

std::vector<TouchControls::Button> TouchControls::DefaultLayout()
{
    // Keys follow RoR's default input.map: arrows steer/accelerate/brake a vehicle; on foot LEFT/RIGHT
    // turn and W/S walk; RETURN enters/leaves the nearest vehicle; C changes the camera.
    using namespace OIS;
    return {
        //  x0     y0     x1     y1      labels: -, on foot, driving       keys: -, on foot, driving
        {0.02f, 0.66f, 0.14f, 0.96f, {"", "<", "<"},         {0, KC_LEFT, KC_LEFT}},
        {0.16f, 0.66f, 0.28f, 0.96f, {"", ">", ">"},         {0, KC_RIGHT, KC_RIGHT}},
        {0.70f, 0.70f, 0.83f, 0.96f, {"", "BACK", "BRAKE"},  {0, KC_S, KC_DOWN}},
        {0.85f, 0.58f, 0.98f, 0.96f, {"", "WALK", "GAS"},    {0, KC_W, KC_UP}},
        {0.86f, 0.40f, 0.98f, 0.53f, {"", "ENTER", "EXIT"},  {0, KC_RETURN, KC_RETURN}},
        {0.86f, 0.25f, 0.98f, 0.36f, {"", "CAM", "CAM"},     {0, KC_C, KC_C}},
    };
}

TouchControls::TouchControls(KeyFn key_fn): TouchControls(std::move(key_fn), DefaultLayout()) {}

TouchControls::TouchControls(KeyFn key_fn, std::vector<Button> layout)
    : m_key_fn(std::move(key_fn)), m_buttons(std::move(layout)), m_held(m_buttons.size(), 0)
{
}

int TouchControls::HitTest(float x, float y) const
{
    if (m_mode == HIDDEN) return -1;
    for (size_t i = 0; i < m_buttons.size(); ++i)
    {
        const Button& b = m_buttons[i];
        if (x >= b.x0 && x <= b.x1 && y >= b.y0 && y <= b.y1) return (int)i;
    }
    return -1;
}

void TouchControls::Press(int button)
{
    if (m_held[button]++ == 0 && m_key_fn) m_key_fn(m_buttons[button].key[m_mode], true);
}

void TouchControls::Release(int button)
{
    if (m_held[button] > 0 && --m_held[button] == 0 && m_key_fn) m_key_fn(m_buttons[button].key[m_mode], false);
}

void TouchControls::SetMode(int mode)
{
    if (mode < HIDDEN || mode >= NUM_MODES) mode = HIDDEN;
    if (mode == m_mode) return;
    for (auto& p: m_pointers)
    {
        if (p.second >= 0) Release(p.second);   // with the old mode's key
        p.second = -1;
    }
    m_mode = mode;
}

bool TouchControls::PointerDown(int pointer_id, float x, float y)
{
    const int b = HitTest(x, y);
    if (b < 0) return false;
    auto it = m_pointers.find(pointer_id);
    if (it != m_pointers.end() && it->second >= 0) Release(it->second);   // stale id: replace
    m_pointers[pointer_id] = b;
    Press(b);
    return true;
}

bool TouchControls::PointerMove(int pointer_id, float x, float y)
{
    auto it = m_pointers.find(pointer_id);
    if (it == m_pointers.end()) return false;
    const int b = HitTest(x, y);
    if (b != it->second)
    {
        if (it->second >= 0) Release(it->second);
        if (b >= 0) Press(b);
        it->second = b;
    }
    return true;
}

bool TouchControls::PointerUp(int pointer_id)
{
    auto it = m_pointers.find(pointer_id);
    if (it == m_pointers.end()) return false;
    if (it->second >= 0) Release(it->second);
    m_pointers.erase(it);
    return true;
}

void TouchControls::CancelAll()
{
    for (auto& p: m_pointers)
        if (p.second >= 0) Release(p.second);
    m_pointers.clear();
}

} // namespace RoRAndroid
