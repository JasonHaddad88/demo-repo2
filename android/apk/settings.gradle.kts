// Android packaging for the Rigs of Rods port. Native code is built elsewhere (android/ci);
// this project only wraps libRoR.so and the game files into an APK.
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "RigsOfRodsAndroid"
include(":app")
