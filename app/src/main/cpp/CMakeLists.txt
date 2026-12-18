cmake_minimum_required(VERSION 3.18)
project(ibisrust LANGUAGES CXX)

add_library(ibisrust SHARED
        raster.cpp
        ibisrust_jni.cpp)

target_compile_features(ibisrust PRIVATE cxx_std_11)
target_compile_options(ibisrust PRIVATE -O2 -fno-strict-aliasing -Wall -Wextra)

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)

target_link_libraries(ibisrust
        ${log-lib}
        ${jnigraphics-lib}
        android)
