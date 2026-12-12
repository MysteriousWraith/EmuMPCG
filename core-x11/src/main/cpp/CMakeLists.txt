cmake_minimum_required(VERSION 3.22.1)
project("emumpcg_core")

add_library(
    emumpcg_core
    SHARED
    emumpcg_native.cpp
)

find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(
    emumpcg_core
    ${log-lib}
    ${android-lib}
    dl
)
