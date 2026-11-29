// Soft-keyboard text for Rigs of Rods on Android.
//
// The Java activity (RoRActivity) receives text from the input method on the UI thread and hands it
// to native code (JNI); RoR's thread drains it once per frame and injects it into the OIS shim, where
// RoR's ImGui receives it as typed characters (OIS KeyEvent::text) and backspaces.
#pragma once

#include <cstddef>
#include <cstdint>
#include <mutex>
#include <vector>

namespace RoRAndroid {

class TextInputQueue
{
public:
    static constexpr uint32_t kBackspace = 0xFFFFFFFFu;   ///< queue entry for "delete one character"
    static constexpr size_t kMaxQueued = 4096;            ///< older entries are dropped beyond this

    /// Append UTF-16 text (Java String chars). Surrogate pairs become one code point; unpaired
    /// surrogates become U+FFFD.
    void PushUtf16(const uint16_t* text, size_t length);
    void PushBackspaces(int count);
    /// Take everything queued so far: code points, and kBackspace entries, in input order.
    std::vector<uint32_t> Drain();

private:
    void PushLocked(uint32_t entry);
    std::mutex m_mutex;
    std::vector<uint32_t> m_queue;
};

} // namespace RoRAndroid
