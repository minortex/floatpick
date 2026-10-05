cmake_minimum_required(VERSION 3.22.1)
project(floatpick_qnn CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(floatpick_qnn SHARED qnn_ocr_jni.cpp)
target_include_directories(floatpick_qnn PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/qnn_include)

add_library(QnnHtp SHARED IMPORTED)
set_target_properties(QnnHtp PROPERTIES IMPORTED_LOCATION
    ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libQnnHtp.so)
add_library(QnnSystem SHARED IMPORTED)
set_target_properties(QnnSystem PROPERTIES IMPORTED_LOCATION
    ${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libQnnSystem.so)

find_library(log-lib log)
target_link_libraries(floatpick_qnn QnnHtp QnnSystem jnigraphics ${log-lib} dl)
