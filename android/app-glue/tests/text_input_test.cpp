// Host test for the soft-keyboard text queue (TextInput.h).
#include "TextInput.h"

#include <cstdio>
#include <thread>

using RoRAndroid::TextInputQueue;

static int g_failures = 0;
#define CHECK(cond) do { if (!(cond)) { std::printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond); ++g_failures; } } while (0)

int main()
{
    {   // ASCII, BMP, surrogate pair, backspaces, in order
        TextInputQueue q;
        const uint16_t abc[] = {'a', 'B', 0x00E9 /* é */, 0x20AC /* € */};
        q.PushUtf16(abc, 4);
        q.PushBackspaces(2);
        const uint16_t emoji[] = {0xD83D, 0xDE97};   // U+1F697 (automobile)
        q.PushUtf16(emoji, 2);
        const std::vector<uint32_t> got = q.Drain();
        const std::vector<uint32_t> want = {'a', 'B', 0xE9, 0x20AC, TextInputQueue::kBackspace,
                                            TextInputQueue::kBackspace, 0x1F697};
        CHECK(got == want);
        CHECK(q.Drain().empty());
    }
    {   // unpaired surrogates -> U+FFFD
        TextInputQueue q;
        const uint16_t bad[] = {0xD83D, 'x', 0xDE97, 0xD800};
        q.PushUtf16(bad, 4);
        const std::vector<uint32_t> want = {0xFFFD, 'x', 0xFFFD, 0xFFFD};
        CHECK(q.Drain() == want);
    }
    {   // negative / zero counts are no-ops; the queue is bounded
        TextInputQueue q;
        q.PushBackspaces(-3);
        q.PushBackspaces(0);
        CHECK(q.Drain().empty());
        q.PushBackspaces(1 << 30);
        CHECK(q.Drain().size() == TextInputQueue::kMaxQueued);
        std::vector<uint16_t> many(TextInputQueue::kMaxQueued + 10, 'z');
        many.back() = 'y';
        q.PushUtf16(many.data(), many.size());
        const std::vector<uint32_t> got = q.Drain();
        CHECK(got.size() == TextInputQueue::kMaxQueued && got.back() == 'y');
    }
    {   // UI thread pushes while RoR's thread drains: nothing lost, order kept
        TextInputQueue q;
        std::vector<uint32_t> seen;
        std::thread producer([&] {
            for (uint16_t c = 'A'; c <= 'Z'; ++c)
                for (int i = 0; i < 100; ++i) q.PushUtf16(&c, 1);
        });
        while (seen.size() < 2600) { auto d = q.Drain(); seen.insert(seen.end(), d.begin(), d.end()); }
        producer.join();
        bool ordered = seen.size() == 2600;
        for (size_t i = 1; ordered && i < seen.size(); ++i) ordered = seen[i] >= seen[i - 1];
        CHECK(ordered);
    }
    std::printf(g_failures ? "%d failure(s)\n" : "text input queue: all tests passed\n", g_failures);
    return g_failures ? 1 : 0;
}
