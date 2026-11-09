cmake_minimum_required(VERSION 3.22.1)
project(myime_handwriting LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

set(HANDWRITING_DIR ${CMAKE_CURRENT_SOURCE_DIR}/handwriting)
add_library(myime_handwriting SHARED
    handwriting_jni.cpp
    ${HANDWRITING_DIR}/handwriting.cpp
    ${HANDWRITING_DIR}/third_party/zinnia/character.cpp
    ${HANDWRITING_DIR}/third_party/zinnia/feature.cpp
    ${HANDWRITING_DIR}/third_party/zinnia/recognizer.cpp
    ${HANDWRITING_DIR}/third_party/zinnia/sexp.cpp
)
target_include_directories(myime_handwriting PRIVATE
    ${HANDWRITING_DIR}/include
    ${HANDWRITING_DIR}
)
target_compile_definitions(myime_handwriting PRIVATE
    HAVE_UNISTD_H HAVE_SYS_MMAN_H HAVE_MMAP
    HAVE_SYS_TYPES_H HAVE_SYS_STAT_H HAVE_FCNTL_H HAVE_STRING_H
)
target_compile_options(myime_handwriting PRIVATE -Wall -Wextra -Wno-unused-parameter)
target_link_libraries(myime_handwriting PRIVATE log)
