cmake_minimum_required(VERSION 3.18)
project(concertodsp CXX)
add_library(concertodsp SHARED fft.cpp reverb.cpp)
target_compile_options(concertodsp PRIVATE -O3)
