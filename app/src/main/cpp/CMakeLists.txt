cmake_minimum_required(VERSION 3.22.1)
project(floatpick_qnn CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(floatpick_qnn SHARED qnn_ocr_jni.cpp)
target_include_directories(floatpick_qnn PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/qnn_include)

# QNN runtime libraries are shipped by the com.qualcomm.qti:qnn-runtime AAR and
# loaded at runtime with dlopen(), so there is nothing to link here.
find_library(log-lib log)
target_link_libraries(floatpick_qnn jnigraphics ${log-lib} dl)
