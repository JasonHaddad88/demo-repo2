# Android replacement for RoR's FindOIS: OIS has no Android backend, so RoR links our OIS shim
# (android/ois-shim), a minimal implementation of the OIS interface fed by Android input events.
# Pass -DOIS_SHIM_PREFIX=<install prefix of the shim>.
find_path(OIS_INCLUDE_DIR OIS.h HINTS "${OIS_SHIM_PREFIX}/include/ois" NO_CMAKE_FIND_ROOT_PATH)
find_library(OIS_LIBRARY OIS HINTS "${OIS_SHIM_PREFIX}/lib" NO_CMAKE_FIND_ROOT_PATH)
include(FindPackageHandleStandardArgs)
find_package_handle_standard_args(OIS REQUIRED_VARS OIS_INCLUDE_DIR OIS_LIBRARY)
if(OIS_FOUND AND NOT TARGET OIS::OIS)
  add_library(OIS::OIS STATIC IMPORTED)
  set_target_properties(OIS::OIS PROPERTIES IMPORTED_LOCATION "${OIS_LIBRARY}" INTERFACE_INCLUDE_DIRECTORIES "${OIS_INCLUDE_DIR}")
  add_library(ois::ois ALIAS OIS::OIS)
endif()
