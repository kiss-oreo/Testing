cmake_minimum_required(VERSION 3.22.1)
project(paise_ledger_privacy LANGUAGES C)

add_library(paise_ledger_privacy SHARED privacy_log.c)
find_library(dl-lib dl)
target_link_libraries(paise_ledger_privacy ${dl-lib})
