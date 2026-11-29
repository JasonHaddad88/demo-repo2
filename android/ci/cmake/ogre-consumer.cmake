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

# OGRE's exported targets also name its internal static helper libraries (e.g. OgreGLSupportStatic,
# linked into the GLES2 render system) by bare name. Resolve them to files in our OGRE install by
# defining global imported targets with those names; keep OGRE's lib dirs as a fallback search path.
if(DEFINED OGRE_DEPS_DIR)
  get_filename_component(_ror_ogre_prefix "${OGRE_DEPS_DIR}" DIRECTORY)
  link_directories("${_ror_ogre_prefix}/lib" "${_ror_ogre_prefix}/lib/OGRE")
  foreach(_ror_lib OgreGLSupportStatic)
    if(NOT TARGET ${_ror_lib})
      find_library(_ror_path_${_ror_lib} NAMES ${_ror_lib}
        HINTS "${_ror_ogre_prefix}/lib" "${_ror_ogre_prefix}/lib/OGRE" NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
      if(_ror_path_${_ror_lib})
        add_library(${_ror_lib} STATIC IMPORTED GLOBAL)
        set_target_properties(${_ror_lib} PROPERTIES IMPORTED_LOCATION "${_ror_path_${_ror_lib}}")
        message(STATUS "OGRE helper library ${_ror_lib}: ${_ror_path_${_ror_lib}}")
      else()
        message(WARNING "OGRE helper library ${_ror_lib} not found under ${_ror_ogre_prefix}")
      endif()
    endif()
  endforeach()
endif()

# With zip archives enabled, OgreMain (static) calls into zziplib, but OGRE's exported targets don't
# carry it. Link the Conan-built zziplib shipped in OGRE_DEPS_DIR into every target defined from here on
# (lld resolves static archives regardless of order).
if(DEFINED OGRE_DEPS_DIR)
  file(GLOB _ror_zz "${OGRE_DEPS_DIR}/zziplib/lib/libzzip*.a")
  if(_ror_zz)
    message(STATUS "zziplib for OGRE zip archives: ${_ror_zz}")
    link_libraries(${_ror_zz} ZLIB::ZLIB)
  else()
    message(WARNING "zziplib not found under ${OGRE_DEPS_DIR}/zziplib/lib")
  endif()
endif()
