cmake_minimum_required(VERSION 3.22.1)

project(VELAEngine)

set(PPSSPP_ROOT
    "/home/jellex/Development/ppsspp"
)

if(NOT EXISTS "${PPSSPP_ROOT}/CMakeLists.txt")
    message(FATAL_ERROR "PPSSPP source folder not found!")
endif()

message(STATUS "VELA found PPSSPP at: ${PPSSPP_ROOT}")
