// Minimal zip extraction for the Android glue (official content packs are zips of mod zips).
// Supports stored and deflated entries in non-ZIP64 archives, which covers the content packs.
// Every entry's CRC-32 is verified and paths that could escape the destination are rejected.
// Depends only on zlib, so it is unit-tested on the build host.
#pragma once

#include <cstddef>
#include <string>

namespace RoRAndroid {

/// Extract all files of `zip_path` into `dest_dir` (created if needed). On failure returns false with
/// a reason in `error`; files already written are left in place (callers extract into a staging dir).
bool ExtractZip(const std::string& zip_path, const std::string& dest_dir, std::string& error,
                size_t* files_extracted = nullptr);

} // namespace RoRAndroid
