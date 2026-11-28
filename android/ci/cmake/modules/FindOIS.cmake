# Android stand-in for RoR's FindOIS. OIS has no Android backend; until RoR's input layer is ported
# (milestone 2), provide an empty target so RoR configures and the compile shows every OIS use.
if(NOT TARGET OIS::OIS)
  add_library(OIS::OIS INTERFACE IMPORTED)
  add_library(ois::ois ALIAS OIS::OIS)
endif()
set(OIS_FOUND TRUE)
