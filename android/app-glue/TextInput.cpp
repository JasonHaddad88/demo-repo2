// See TextInput.h.
#include "TextInput.h"

namespace RoRAndroid {

void TextInputQueue::PushLocked(uint32_t entry)
{
    if (m_queue.size() >= kMaxQueued)
        m_queue.erase(m_queue.begin());
    m_queue.push_back(entry);
}

void TextInputQueue::PushUtf16(const uint16_t* text, size_t length)
{
    std::lock_guard<std::mutex> lock(m_mutex);
    for (size_t i = 0; i < length; ++i)
    {
        const uint32_t c = text[i];
        if (c >= 0xD800 && c <= 0xDBFF && i + 1 < length && text[i + 1] >= 0xDC00 && text[i + 1] <= 0xDFFF)
        {
            PushLocked(0x10000 + ((c - 0xD800) << 10) + (text[i + 1] - 0xDC00u));
            ++i;
        }
        else if (c >= 0xD800 && c <= 0xDFFF)
        {
            PushLocked(0xFFFD);
        }
        else
        {
            PushLocked(c);
        }
    }
}

void TextInputQueue::PushBackspaces(int count)
{
    std::lock_guard<std::mutex> lock(m_mutex);
    for (int i = 0; i < count && i < (int)kMaxQueued; ++i)
        PushLocked(kBackspace);
}

std::vector<uint32_t> TextInputQueue::Drain()
{
    std::lock_guard<std::mutex> lock(m_mutex);
    std::vector<uint32_t> out;
    out.swap(m_queue);
    return out;
}

} // namespace RoRAndroid
