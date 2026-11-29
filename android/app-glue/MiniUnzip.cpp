// See MiniUnzip.h. Zip layout per PKWARE APPNOTE: end-of-central-directory record -> central
// directory entries -> local file headers followed by the entry data.
#include "MiniUnzip.h"
#include "AssetManifest.h"   // IsSafeAssetPath

#include <zlib.h>

#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <sys/stat.h>
#include <vector>

namespace RoRAndroid {
namespace {

constexpr uint32_t kEocdSig = 0x06054b50, kCentralSig = 0x02014b50, kLocalSig = 0x04034b50;

uint16_t Le16(const unsigned char* p) { return (uint16_t)(p[0] | (p[1] << 8)); }
uint32_t Le32(const unsigned char* p) { return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24); }

struct FileCloser { void operator()(FILE* f) const { if (f) std::fclose(f); } };
using File = std::unique_ptr<FILE, FileCloser>;

bool ReadAt(FILE* f, off_t pos, void* buf, size_t len)
{
    return fseeko(f, pos, SEEK_SET) == 0 && std::fread(buf, 1, len, f) == len;
}

bool MakeDirs(const std::string& path)   // mkdir -p
{
    for (size_t i = 1; i <= path.size(); ++i) {
        if (i != path.size() && path[i] != '/') continue;
        const std::string dir = path.substr(0, i);
        if (mkdir(dir.c_str(), 0700) != 0 && errno != EEXIST) return false;
    }
    return true;
}

/// Copy or inflate one entry's data from `in` (positioned at the data) into `out`, checking size and CRC.
bool WriteEntry(FILE* in, FILE* out, uint16_t method, uint64_t comp_size, uint64_t size, uint32_t crc,
                std::string& error)
{
    std::vector<unsigned char> inbuf(64 * 1024), outbuf(256 * 1024);
    uint32_t actual_crc = crc32(0L, Z_NULL, 0);
    uint64_t remaining = comp_size, written = 0;

    if (method == 0) {   // stored
        while (remaining > 0) {
            const size_t n = (size_t)std::min<uint64_t>(remaining, inbuf.size());
            if (std::fread(inbuf.data(), 1, n, in) != n) { error = "truncated entry"; return false; }
            if (std::fwrite(inbuf.data(), 1, n, out) != n) { error = "write failed"; return false; }
            actual_crc = crc32(actual_crc, inbuf.data(), (uInt)n);
            remaining -= n; written += n;
        }
    } else if (method == 8) {   // deflate (raw, no zlib header)
        z_stream zs{};
        if (inflateInit2(&zs, -MAX_WBITS) != Z_OK) { error = "inflateInit2 failed"; return false; }
        int rc = Z_OK;
        while (rc != Z_STREAM_END) {
            if (zs.avail_in == 0) {
                if (remaining == 0) { inflateEnd(&zs); error = "truncated deflate stream"; return false; }
                const size_t n = (size_t)std::min<uint64_t>(remaining, inbuf.size());
                if (std::fread(inbuf.data(), 1, n, in) != n) { inflateEnd(&zs); error = "truncated entry"; return false; }
                remaining -= n;
                zs.next_in = inbuf.data(); zs.avail_in = (uInt)n;
            }
            zs.next_out = outbuf.data(); zs.avail_out = (uInt)outbuf.size();
            rc = inflate(&zs, Z_NO_FLUSH);
            if (rc != Z_OK && rc != Z_STREAM_END) { inflateEnd(&zs); error = "corrupt deflate data"; return false; }
            const size_t produced = outbuf.size() - zs.avail_out;
            if (std::fwrite(outbuf.data(), 1, produced, out) != produced) { inflateEnd(&zs); error = "write failed"; return false; }
            actual_crc = crc32(actual_crc, outbuf.data(), (uInt)produced);
            written += produced;
        }
        inflateEnd(&zs);
    } else {
        error = "unsupported compression method " + std::to_string(method);
        return false;
    }
    if (written != size) { error = "size mismatch"; return false; }
    if (actual_crc != crc) { error = "CRC mismatch (corrupt download?)"; return false; }
    return true;
}

} // namespace

bool ExtractZip(const std::string& zip_path, const std::string& dest_dir, std::string& error, size_t* files_extracted)
{
    if (files_extracted) *files_extracted = 0;
    File f(std::fopen(zip_path.c_str(), "rb"));
    if (!f) { error = "cannot open " + zip_path; return false; }
    if (fseeko(f.get(), 0, SEEK_END) != 0) { error = "seek failed"; return false; }
    const off_t file_size = ftello(f.get());

    // The end-of-central-directory record is the last 22 bytes plus an optional comment (<= 64 KiB).
    const off_t tail = std::min<off_t>(file_size, 22 + 0xFFFF);
    std::vector<unsigned char> buf((size_t)tail);
    if (tail < 22 || !ReadAt(f.get(), file_size - tail, buf.data(), buf.size())) { error = "not a zip file"; return false; }
    off_t eocd = -1;
    for (off_t i = tail - 22; i >= 0; --i)
        if (Le32(&buf[(size_t)i]) == kEocdSig) { eocd = i; break; }
    if (eocd < 0) { error = "no end-of-central-directory record"; return false; }
    const unsigned char* e = &buf[(size_t)eocd];
    const uint16_t count = Le16(e + 10);
    const uint32_t cd_size = Le32(e + 12), cd_offset = Le32(e + 16);
    if (count == 0xFFFF || cd_size == 0xFFFFFFFF || cd_offset == 0xFFFFFFFF) { error = "ZIP64 archives are not supported"; return false; }
    if ((off_t)cd_offset + cd_size > file_size) { error = "central directory out of range"; return false; }

    std::vector<unsigned char> cd(cd_size);
    if (!ReadAt(f.get(), cd_offset, cd.data(), cd.size())) { error = "cannot read central directory"; return false; }
    if (!MakeDirs(dest_dir)) { error = "cannot create " + dest_dir; return false; }

    size_t pos = 0;
    for (uint16_t n = 0; n < count; ++n) {
        if (pos + 46 > cd.size() || Le32(&cd[pos]) != kCentralSig) { error = "corrupt central directory"; return false; }
        const unsigned char* c = &cd[pos];
        const uint16_t flags = Le16(c + 8), method = Le16(c + 10);
        const uint32_t crc = Le32(c + 16), comp_size = Le32(c + 20), size = Le32(c + 24);
        const uint16_t name_len = Le16(c + 28), extra_len = Le16(c + 30), comment_len = Le16(c + 32);
        const uint32_t local_offset = Le32(c + 42);
        if (pos + 46 + name_len > cd.size()) { error = "corrupt central directory"; return false; }
        const std::string name(reinterpret_cast<const char*>(c + 46), name_len);
        pos += 46 + name_len + extra_len + comment_len;

        if (!name.empty() && name.back() == '/') continue;   // directory entry
        if (flags & 0x1) { error = "encrypted entry: " + name; return false; }
        if (!IsSafeAssetPath(name)) { error = "unsafe path in zip: " + name; return false; }

        unsigned char lh[30];
        if (!ReadAt(f.get(), local_offset, lh, sizeof(lh)) || Le32(lh) != kLocalSig) { error = "bad local header: " + name; return false; }
        const off_t data = (off_t)local_offset + 30 + Le16(lh + 26) + Le16(lh + 28);
        if (data + (off_t)comp_size > file_size || fseeko(f.get(), data, SEEK_SET) != 0) { error = "entry out of range: " + name; return false; }

        const std::string out_path = dest_dir + "/" + name;
        const size_t slash = out_path.rfind('/');
        if (!MakeDirs(out_path.substr(0, slash))) { error = "cannot create folder for " + name; return false; }
        File out(std::fopen(out_path.c_str(), "wb"));
        if (!out) { error = "cannot write " + out_path; return false; }
        if (!WriteEntry(f.get(), out.get(), method, comp_size, size, crc, error)) { error = name + ": " + error; return false; }
        if (std::fclose(out.release()) != 0) { error = "write failed: " + name; return false; }
        if (files_extracted) ++*files_extracted;
    }
    return true;
}

} // namespace RoRAndroid
