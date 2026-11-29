// Host test for the on-screen driving controls (TouchControls.h).
#include "TouchControls.h"

#include <OISShim.h>

#include <cstdio>
#include <string>
#include <vector>

using RoRAndroid::TouchControls;

static int g_failures = 0;
#define CHECK(cond) do { if (!(cond)) { std::printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond); ++g_failures; } } while (0)

struct Ev { int key; bool down; bool operator==(const Ev& o) const { return key == o.key && down == o.down; } };

int main()
{
    std::vector<Ev> ev;
    TouchControls tc([&](int k, bool d) { ev.push_back({k, d}); });
    const float LEFT_X = 0.08f, RIGHT_X = 0.22f, PEDAL_Y = 0.8f, GAS_X = 0.9f, BRAKE_X = 0.75f;

    // Hidden (menus): nothing is a control, no keys, no buttons to draw.
    CHECK(!tc.PointerDown(1, LEFT_X, PEDAL_Y));
    CHECK(tc.ButtonCount() == 0 && ev.empty());
    CHECK(!tc.PointerUp(1));

    // Driving: gas + steering with two fingers; a touch elsewhere stays a mouse touch.
    tc.SetMode(TouchControls::DRIVING);
    CHECK(tc.ButtonCount() == 6);
    CHECK(tc.PointerDown(1, GAS_X, PEDAL_Y));
    CHECK(tc.PointerDown(2, LEFT_X, PEDAL_Y));
    CHECK(!tc.PointerDown(3, 0.5f, 0.3f));
    CHECK((ev == std::vector<Ev>{{OIS::KC_UP, true}, {OIS::KC_LEFT, true}}));
    CHECK(std::string(tc.GetLabel(3)) == "GAS" && tc.IsPressed(3));
    ev.clear();

    // Slide steering finger left -> right; slide off all buttons; back on.
    CHECK(tc.PointerMove(2, RIGHT_X, PEDAL_Y));
    CHECK((ev == std::vector<Ev>{{OIS::KC_LEFT, false}, {OIS::KC_RIGHT, true}}));
    ev.clear();
    CHECK(tc.PointerMove(2, 0.5f, 0.5f));       // still owned (doesn't become a mouse touch)
    CHECK((ev == std::vector<Ev>{{OIS::KC_RIGHT, false}}));
    ev.clear();
    CHECK(!tc.PointerMove(3, 0.1f, 0.8f));      // a mouse touch never presses buttons
    CHECK(ev.empty());
    CHECK(tc.PointerMove(2, BRAKE_X, PEDAL_Y));
    CHECK((ev == std::vector<Ev>{{OIS::KC_DOWN, true}}));
    ev.clear();

    // Two fingers on one button: the key is released when the last one lifts.
    CHECK(tc.PointerDown(4, BRAKE_X, 0.9f));
    CHECK(ev.empty());
    CHECK(tc.PointerUp(2));
    CHECK(ev.empty());
    CHECK(tc.PointerUp(4));
    CHECK((ev == std::vector<Ev>{{OIS::KC_DOWN, false}}));
    ev.clear();

    // Leaving the vehicle mid-press: the vehicle key is released, then walking keys apply.
    tc.SetMode(TouchControls::ON_FOOT);
    CHECK((ev == std::vector<Ev>{{OIS::KC_UP, false}}));
    ev.clear();
    CHECK(tc.PointerMove(1, GAS_X, 0.85f));     // finger 1 still owned; re-entering presses WALK
    CHECK((ev == std::vector<Ev>{{OIS::KC_W, true}}));
    CHECK(std::string(tc.GetLabel(3)) == "WALK");
    ev.clear();

    // Pausing hides the controls and releases keys; cancel clears everything.
    tc.SetMode(TouchControls::HIDDEN);
    CHECK((ev == std::vector<Ev>{{OIS::KC_W, false}}));
    CHECK(tc.ButtonCount() == 0);
    ev.clear();
    CHECK(tc.PointerMove(1, GAS_X, PEDAL_Y));   // hidden: owned but presses nothing
    CHECK(ev.empty());
    tc.SetMode(TouchControls::DRIVING);
    CHECK(tc.PointerDown(5, 0.92f, 0.3f));      // CAM
    tc.CancelAll();
    CHECK((ev == std::vector<Ev>{{OIS::KC_C, true}, {OIS::KC_C, false}}));
    CHECK(!tc.PointerUp(1) && !tc.PointerUp(5));
    for (size_t i = 0; i < tc.ButtonCount(); ++i) CHECK(!tc.IsPressed(i));

    // Layout sanity: buttons inside the screen and not overlapping.
    const auto layout = TouchControls::DefaultLayout();
    for (size_t i = 0; i < layout.size(); ++i)
    {
        const auto& a = layout[i];
        CHECK(a.x0 >= 0 && a.y0 >= 0 && a.x1 <= 1 && a.y1 <= 1 && a.x0 < a.x1 && a.y0 < a.y1);
        for (size_t j = i + 1; j < layout.size(); ++j)
        {
            const auto& b = layout[j];
            CHECK(a.x1 < b.x0 || b.x1 < a.x0 || a.y1 < b.y0 || b.y1 < a.y0);
        }
    }

    std::printf(g_failures ? "%d failure(s)\n" : "touch controls: all tests passed\n", g_failures);
    return g_failures ? 1 : 0;
}
