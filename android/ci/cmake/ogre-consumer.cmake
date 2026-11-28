# Included right after project() (via CMAKE_PROJECT_INCLUDE) in anything that links our OGRE build.
# OGRE 1.11's exported OgreTargets.cmake references the ZLIB::ZLIB and Freetype::Freetype imported
# targets but its OGREConfig.cmake never calls find_dependency() for them, so consumers must.
find_package(ZLIB REQUIRED)   # provided by the NDK sysroot
if(DEFINED OGRE_DEPS_DIR AND NOT TARGET Freetype::Freetype)
  file(GLOB _ror_ft "${OGRE_DEPS_DIR}/freetype/lib/libfreetype*.a")
  set(FREETYPE_INCLUDE_DIR_ft2build "${OGRE_DEPS_DIR}/freetype/include/freetype2" CACHE PATH "")
  set(FREETYPE_INCLUDE_DIR_freetype2 "${OGRE_DEPS_DIR}/freetype/include/freetype2" CACHE PATH "")
  set(FREETYPE_LIBRARY "${_ror_ft}" CACHE FILEPATH "")
  find_package(Freetype REQUIRED)
endif()
