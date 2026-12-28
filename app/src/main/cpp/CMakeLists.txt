cmake_minimum_required(VERSION 3.18)
project(gearmarket CXX)

add_library(vrapi SHARED IMPORTED)
set_target_properties(vrapi PROPERTIES IMPORTED_LOCATION
    ${OVR_SDK}/VrApi/Libs/Android/${ANDROID_ABI}/Release/libvrapi.so)

add_library(gearmarket SHARED vr.cpp)
target_include_directories(gearmarket PRIVATE ${OVR_SDK}/VrApi/Include)
target_link_libraries(gearmarket vrapi android EGL GLESv3 log)
