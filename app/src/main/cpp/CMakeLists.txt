
cmake_minimum_required(VERSION 3.22.1)

project(EmanuelNative LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Configurações para Android
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CUDA OFF CACHE BOOL "" FORCE)
set(GGML_VULKAN OFF CACHE BOOL "" FORCE)
set(GGML_METAL OFF CACHE BOOL "" FORCE)

# Desativar componentes desnecessários
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)

# Compilar o mecanismo neural
add_subdirectory(llama.cpp)

# Biblioteca nativa do Emanuel
add_library(emanuel SHARED
    emanuel_jni.cpp
)

# Cabeçalhos do llama.cpp
target_include_directories(emanuel PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp/include
)

# Bibliotecas necessárias
target_link_libraries(emanuel
    PRIVATE
    llama
    android
    log
)
