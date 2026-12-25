cmake_minimum_required(VERSION 3.22.1)

project(mcandroid_native_bridge LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(
        native-bridge
        SHARED
        native_bridge.cpp
)

target_include_directories(
        native-bridge
        PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}
)

find_library(log-lib log)
find_library(android-lib android)
find_library(EGL-lib EGL)
find_library(GLESv2-lib GLESv2)

target_link_libraries(
        native-bridge
        PRIVATE
        ${log-lib}
        ${android-lib}
        ${EGL-lib}
        ${GLESv2-lib}
)
