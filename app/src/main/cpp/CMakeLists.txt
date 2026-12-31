cmake_minimum_required(VERSION 3.22.1)
project(paise_ledger_native LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(paise_ledger_privacy SHARED privacy_log.c)
add_library(paise_ledger_model SHARED model_loader.cpp)
target_include_directories(paise_ledger_model PRIVATE include)

find_library(dl-lib dl)
target_link_libraries(paise_ledger_privacy ${dl-lib})
target_link_libraries(paise_ledger_model ${dl-lib})
