// See ContentPacks.h.
#include "ContentPacks.h"
#include "MiniUnzip.h"

#include <curl/curl.h>

#include <android/log.h>

#include <cstdio>
#include <ftw.h>
#include <string>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <thread>
#include <unistd.h>

#define PACK_LOG(...) __android_log_print(ANDROID_LOG_INFO, "RigsOfRods", __VA_ARGS__)

namespace RoRAndroid {

// Same packs and URLs as RoR's installer (CMakeLists.txt, dl_contentpack). Vehicles first.
const ContentPack kOfficialContentPacks[] = {
    {"LightVehicles",  "https://github.com/CuriousMike56/ContentPacks/releases/download/2022.12/ContentPack_LightVehicles.zip",  884},
    {"HeavyEquipment", "https://github.com/CuriousMike56/ContentPacks/releases/download/2022.12/ContentPack_HeavyEquipment.zip", 892},
    {"Loads",          "https://github.com/CuriousMike56/ContentPacks/releases/download/2022.12/ContentPack_Loads.zip",          295},
    {"AirSea",         "https://github.com/CuriousMike56/ContentPacks/releases/download/2022.12/ContentPack_AirSea.zip",          89},
    {"Trains",         "https://github.com/CuriousMike56/ContentPacks/releases/download/2022.12/ContentPack_Trains.zip",          44},
    {"Terrains",       "https://github.com/CuriousMike56/ContentPacks/releases/download/2022.12/ContentPack_Terrains.zip",       727},
};
const size_t kNumOfficialContentPacks = sizeof(kOfficialContentPacks) / sizeof(kOfficialContentPacks[0]);

namespace {

const char* kCompleteMarker = ".ror-pack-complete";

bool FileExists(const std::string& p) { struct stat st; return stat(p.c_str(), &st) == 0; }

void RemoveTree(const std::string& path)
{
    if (!FileExists(path)) return;
    nftw(path.c_str(), [](const char* p, const struct stat*, int, struct FTW*) { return remove(p); },
         16, FTW_DEPTH | FTW_PHYS);
}

double FreeMb(const std::string& dir)
{
    struct statvfs vfs;
    if (statvfs(dir.c_str(), &vfs) != 0) return 0;
    return (double)vfs.f_bavail * vfs.f_frsize / (1024.0 * 1024.0);
}

struct Progress { const char* name; int last_logged_pct; };

int OnProgress(void* user, curl_off_t total, curl_off_t now, curl_off_t, curl_off_t)
{
    Progress* p = static_cast<Progress*>(user);
    if (total > 0) {
        const int pct = (int)(now * 100 / total);
        if (pct >= p->last_logged_pct + 10) {
            p->last_logged_pct = pct - pct % 10;
            PACK_LOG("content pack %s: %d%%", p->name, p->last_logged_pct);
        }
    }
    return 0;
}

bool Download(const ContentPack& pack, const std::string& dest, const std::string& ca_bundle)
{
    FILE* f = std::fopen(dest.c_str(), "wb");
    if (!f) { PACK_LOG("content pack %s: cannot write %s", pack.name, dest.c_str()); return false; }
    CURL* curl = curl_easy_init();
    Progress progress{pack.name, -10};
    curl_easy_setopt(curl, CURLOPT_URL, pack.url);
    curl_easy_setopt(curl, CURLOPT_FOLLOWLOCATION, 1L);      // GitHub release downloads redirect
    curl_easy_setopt(curl, CURLOPT_FAILONERROR, 1L);
    curl_easy_setopt(curl, CURLOPT_CAINFO, ca_bundle.c_str());
    curl_easy_setopt(curl, CURLOPT_WRITEDATA, f);           // default write callback = fwrite
    curl_easy_setopt(curl, CURLOPT_LOW_SPEED_LIMIT, 1024L); // give up if < 1 KiB/s for a minute
    curl_easy_setopt(curl, CURLOPT_LOW_SPEED_TIME, 60L);
    curl_easy_setopt(curl, CURLOPT_NOPROGRESS, 0L);
    curl_easy_setopt(curl, CURLOPT_XFERINFOFUNCTION, OnProgress);
    curl_easy_setopt(curl, CURLOPT_XFERINFODATA, &progress);
    curl_easy_setopt(curl, CURLOPT_USERAGENT, "RigsOfRods-Android-content-pack-download");
    const CURLcode rc = curl_easy_perform(curl);
    curl_easy_cleanup(curl);
    const bool closed = std::fclose(f) == 0;
    if (rc != CURLE_OK || !closed) {
        PACK_LOG("content pack %s: download failed: %s", pack.name, curl_easy_strerror(rc));
        return false;
    }
    return true;
}

void InstallPacks(std::string game_dir, std::string user_dir)
{
    // Opt-in: by default players pick individual vehicles and terrains in RoR's in-game repository
    // browser. Creating this file downloads all six official packs (about 2.9 GB) instead.
    if (!FileExists(user_dir + "/.rigsofrods/download-official-packs")) {
        PACK_LOG("official content packs: not requested (create .rigsofrods/download-official-packs to get all six)");
        return;
    }
    const std::string content = game_dir + "/content";
    const std::string staging = game_dir + "/.content-staging";   // not scanned by RoR
    const std::string ca_bundle = game_dir + "/cacert.pem";
    mkdir(content.c_str(), 0700);

    for (size_t i = 0; i < kNumOfficialContentPacks; ++i) {
        const ContentPack& pack = kOfficialContentPacks[i];
        const std::string installed = content + "/" + pack.name;
        if (FileExists(installed + "/" + kCompleteMarker)) continue;

        // The zip and its unpacked copy coexist briefly, plus some headroom.
        const double need_mb = pack.size_mb * 2.2;
        if (FreeMb(game_dir) < need_mb) {
            PACK_LOG("content pack %s: needs %.0f MB free, only %.0f MB available; skipped",
                     pack.name, need_mb, FreeMb(game_dir));
            continue;
        }

        RemoveTree(staging);
        mkdir(staging.c_str(), 0700);
        const std::string zip = staging + "/" + pack.name + ".zip";
        const std::string unpacked = staging + "/" + pack.name;
        PACK_LOG("content pack %s: downloading %u MB", pack.name, pack.size_mb);
        if (!Download(pack, zip, ca_bundle)) continue;   // retried next launch

        std::string error;
        size_t files = 0;
        if (!ExtractZip(zip, unpacked, error, &files)) {
            PACK_LOG("content pack %s: extraction failed: %s", pack.name, error.c_str());
            continue;
        }
        if (FILE* m = std::fopen((unpacked + "/" + kCompleteMarker).c_str(), "wb")) std::fclose(m);
        RemoveTree(installed);   // leftovers of an older, incomplete install
        if (rename(unpacked.c_str(), installed.c_str()) != 0) {
            PACK_LOG("content pack %s: could not move into content/", pack.name);
            continue;
        }
        PACK_LOG("content pack %s: installed %zu mods; they appear after RoR restarts", pack.name, files);
    }
    RemoveTree(staging);
}

} // namespace

void StartContentPackDownloads(const std::string& game_dir, const std::string& user_dir)
{
    // Must precede any other curl use from this thread; RoR's own later curl_global_init() is
    // reference-counted.
    curl_global_init(CURL_GLOBAL_ALL);
    std::thread(InstallPacks, game_dir, user_dir).detach();
}

} // namespace RoRAndroid
