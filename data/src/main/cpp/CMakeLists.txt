cmake_minimum_required(VERSION 3.22.1)

project(kizzy_discord_bridge CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(discord_partner_sdk REQUIRED CONFIG)

add_library(kizzy_discord SHARED discord_bridge.cpp)
target_link_libraries(kizzy_discord PRIVATE discord_partner_sdk::discord_partner_sdk log)
