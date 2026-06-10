cmake_minimum_required(VERSION 3.22.1)

project(ssrr_nativebridge)

add_library(hev-jni SHARED hev_jni.c)

target_link_libraries(hev-jni dl log)
