// Host tests for AssetManifest.h. With a file argument, also validates a generated manifest.
#include "../AssetManifest.h"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <sstream>

using RoRAndroid::AssetManifest;
using RoRAndroid::IsSafeAssetPath;
using RoRAndroid::ParseAssetManifest;

int main(int argc, char** argv)
{
    // Path safety: nothing may escape the destination folder.
    assert(IsSafeAssetPath("resources/materials/a.material"));
    assert(IsSafeAssetPath("languages/de/ror.mo"));
    for (const char* bad : {"", "/etc/passwd", "../x", "a/../../x", "a/./b", "a//b", "a/", "a\\b", ".", ".."})
        assert(!IsSafeAssetPath(bad));

    AssetManifest m;
    std::string err;
    assert(ParseAssetManifest("# generated\r\nversion abc123\r\n\r\nresources/a.zip\r\nb/c.txt\n", m, err));
    assert(m.version == "abc123" && m.files.size() == 2 && m.files[0] == "resources/a.zip" && m.files[1] == "b/c.txt");

    assert(!ParseAssetManifest("resources/a.zip\n", m, err) && err.find("version") != std::string::npos);
    assert(!ParseAssetManifest("version \n", m, err));
    assert(!ParseAssetManifest("# only a comment\n", m, err));
    assert(!ParseAssetManifest("version 1\n../../evil\n", m, err) && err.find("unsafe") != std::string::npos);

    if (argc > 1) {
        std::ifstream in(argv[1], std::ios::binary);
        std::stringstream ss;
        ss << in.rdbuf();
        if (!ParseAssetManifest(ss.str(), m, err)) { std::fprintf(stderr, "%s: %s\n", argv[1], err.c_str()); return 1; }
        std::printf("%s: version %s, %zu files, all paths safe\n", argv[1], m.version.c_str(), m.files.size());
        if (m.files.empty()) return 1;
    }
    std::puts("asset manifest: all checks passed");
    return 0;
}
