$ErrorActionPreference="Stop"
Set-Location $PSScriptRoot
. ./toolchain.ps1
if (!(Test-Path llama)) { git clone --depth 1 --branch b8850 https://github.com/ggml-org/llama.cpp.git llama; if ($LASTEXITCODE) { throw "llama.cpp clone failed" } }
if ((git -C llama rev-parse HEAD) -ne "4eac5b45095a4e8a1ff1cce4f6d030e0872fb4ad") { throw "Expected llama.cpp b8850" }
cmake -S . -B nativeX -G Ninja "-DCMAKE_TOOLCHAIN_FILE=$sdk/ndk/28.2.13676358/build/cmake/android.toolchain.cmake" -DANDROID_ABI=x86_64 -DANDROID_PLATFORM=android-30 -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF -DLLAMA_BUILD_COMMON=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=OFF -DGGML_AVX=OFF -DGGML_AVX2=OFF -DGGML_FMA=OFF -DGGML_BMI2=OFF -DGGML_F16C=OFF
if ($LASTEXITCODE) {throw "configure"}
cmake --build nativeX --target probe -j 8
if ($LASTEXITCODE) {throw "nativeX"}



