// On-device download of Rigs of Rods' official content packs (vehicles, loads, trains, terrains).
//
// These are the packs RoR's own installer bundles (source/main/CMakeLists.txt: dl_contentpack), fetched
// from the same URLs. Downloading them on the device instead of shipping them in the APK keeps the
// APK small and means the APK never redistributes them.
//
// Each pack is a zip of mod zips. It is downloaded and unpacked in a staging folder, then moved into
// <game>/content/<Pack>/ in one rename, where RoR finds it like an installer-bundled pack. Installed
// packs show up in RoR the next time it starts.
#pragma once

#include <cstddef>
#include <string>

namespace RoRAndroid {

struct ContentPack {
    const char* name;      ///< folder under content/, as in RoR's installer
    const char* url;
    unsigned size_mb;      ///< download size, for the free-space check
};

extern const ContentPack kOfficialContentPacks[];
extern const size_t kNumOfficialContentPacks;

/// Start a background thread that installs every official pack that is not installed yet, but only
/// if the player opted in by creating <user_dir>/.rigsofrods/download-official-packs. Otherwise
/// vehicles and terrains are downloaded individually through RoR's in-game repository browser.
/// `game_dir` is RoR's process dir (holds content/ and cacert.pem); `user_dir` is $HOME.
void StartContentPackDownloads(const std::string& game_dir, const std::string& user_dir);

} // namespace RoRAndroid
