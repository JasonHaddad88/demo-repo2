# Conan dependencies of Rigs of Rods that cross-compile for Android as-is (see android/PORTING.md).
# Versions match upstream RoR's conanfile.py. OGRE, MyGUI and Caelum come from our own source builds.
from conan import ConanFile


class RoRAndroidDeps(ConanFile):
    settings = "os", "compiler", "build_type", "arch"
    generators = "CMakeDeps", "CMakeToolchain"

    def requirements(self):
        self.requires("angelscript/2.38.0")
        self.requires("fmt/12.2.0")
        self.requires("libcurl/8.2.1")
        self.requires("openal-soft/1.24.3")
        self.requires("openssl/3.6.3", force=True)
        self.requires("rapidjson/cci.20211112", force=True)
        self.requires("socketw/3.11.0@anotherfoxguy/stable")
