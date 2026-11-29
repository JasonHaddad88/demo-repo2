// Host tests for MiniUnzip. Usage: unzip_test <fixtures-dir> <scratch-dir> [real.zip ...]
#include "../MiniUnzip.h"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <sstream>
#include <string>

static std::string Slurp(const std::string& p)
{
    std::ifstream in(p, std::ios::binary);
    std::stringstream ss; ss << in.rdbuf();
    return ss.str();
}
static bool Exists(const std::string& p) { std::ifstream in(p); return in.good(); }

int main(int argc, char** argv)
{
    assert(argc >= 3);
    const std::string fx = argv[1], tmp = argv[2];
    std::string err; size_t n = 0;

    assert(RoRAndroid::ExtractZip(fx + "/ok.zip", tmp + "/ok", err, &n));
    assert(n == 3);
    assert(Slurp(tmp + "/ok/dir/stored.txt") == "stored payload\n");
    const std::string big = Slurp(tmp + "/ok/dir/sub/deflated.bin");
    assert(big.size() == 256 * 4096 && (unsigned char)big[255] == 255 && (unsigned char)big[256] == 0);
    assert(Exists(tmp + "/ok/empty.txt") && Slurp(tmp + "/ok/empty.txt").empty());

    assert(RoRAndroid::ExtractZip(fx + "/pack.zip", tmp + "/pack", err, &n) && n == 2);
    assert(Exists(tmp + "/pack/CarA.zip") && Exists(tmp + "/pack/CarB.zip"));

    assert(!RoRAndroid::ExtractZip(fx + "/evil.zip", tmp + "/evil", err) && err.find("unsafe") != std::string::npos);
    assert(!Exists(tmp + "/evil.txt"));
    assert(!RoRAndroid::ExtractZip(fx + "/corrupt.zip", tmp + "/corrupt", err) && err.find("CRC") != std::string::npos);
    assert(!RoRAndroid::ExtractZip(fx + "/notazip.zip", tmp + "/nz", err));
    assert(!RoRAndroid::ExtractZip(fx + "/missing.zip", tmp + "/missing", err));

    for (int i = 3; i < argc; ++i) {   // real archives, e.g. an official content pack
        const std::string dest = tmp + "/real" + std::to_string(i);
        if (!RoRAndroid::ExtractZip(argv[i], dest, err, &n)) { std::fprintf(stderr, "%s: %s\n", argv[i], err.c_str()); return 1; }
        std::printf("%s: extracted %zu files to %s\n", argv[i], n, dest.c_str());
    }
    std::puts("mini unzip: all checks passed");
    return 0;
}
