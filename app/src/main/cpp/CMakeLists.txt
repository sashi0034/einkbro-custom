cmake_minimum_required(VERSION 3.22)
project(einkbro_pin C)

# Share one verified source archive across ABIs and build types.
set(version "3.6.8")
set(cache_dir "${CMAKE_CURRENT_SOURCE_DIR}/../../../../build")
set(archive "${cache_dir}/mbedtls-${version}.tar.bz2")
set(source "${CMAKE_CURRENT_BINARY_DIR}/mbedtls-${version}")
file(MAKE_DIRECTORY "${cache_dir}")
file(LOCK "${archive}.lock" GUARD FILE)
file(DOWNLOAD
    "https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-${version}/mbedtls-${version}.tar.bz2"
    "${archive}"
    EXPECTED_HASH SHA256=bc54b818e87f49c0b3281dd85d24adaede0e63b4e822e3fbd49c005a38b9595b
    TLS_VERIFY ON)
if(NOT EXISTS "${source}/.ready")
    file(ARCHIVE_EXTRACT INPUT "${archive}" DESTINATION "${CMAKE_CURRENT_BINARY_DIR}"
        PATTERNS "mbedtls-${version}/include/*" "mbedtls-${version}/library/*")
    file(TOUCH "${source}/.ready")
endif()

add_library(einkbro_pin SHARED pin.c
    ${source}/library/pkcs5.c
    ${source}/library/md.c
    ${source}/library/platform_util.c
    ${source}/library/sha256.c)
target_include_directories(einkbro_pin PRIVATE . ${source}/include)
target_compile_definitions(einkbro_pin PRIVATE MBEDTLS_CONFIG_FILE="pin_config.h")
target_compile_options(einkbro_pin PRIVATE -fvisibility=hidden)
