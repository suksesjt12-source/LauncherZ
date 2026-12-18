cmake_minimum_required(VERSION 3.22.1)
project(launcherz_vulkan_probe LANGUAGES C CXX)

add_library(launcherz_vulkan_probe SHARED vulkan_probe.cpp)
target_compile_features(launcherz_vulkan_probe PRIVATE cxx_std_17)
target_compile_options(launcherz_vulkan_probe PRIVATE -Wall -Wextra -Werror=return-type)
target_link_libraries(launcherz_vulkan_probe PRIVATE vulkan android log dl)
