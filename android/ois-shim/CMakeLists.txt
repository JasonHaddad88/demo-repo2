# Android stand-in for OIS (see include/OISShim.h). Builds a static library named OIS so RoR links it
# exactly like desktop OIS.
cmake_minimum_required(VERSION 3.16)
project(OISShim CXX)
set(CMAKE_CXX_STANDARD 17)
add_library(OIS STATIC src/OISShim.cpp)
target_include_directories(OIS PUBLIC $<BUILD_INTERFACE:${CMAKE_CURRENT_SOURCE_DIR}/include> $<INSTALL_INTERFACE:include/ois>)
install(TARGETS OIS ARCHIVE DESTINATION lib)
install(DIRECTORY include/ DESTINATION include/ois)

option(OIS_SHIM_TESTS "Build host tests" OFF)
if(OIS_SHIM_TESTS)
  add_executable(ois_shim_test tests/shim_test.cpp)
  target_link_libraries(ois_shim_test OIS)
endif()
