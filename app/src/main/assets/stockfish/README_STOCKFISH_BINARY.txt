GENUINE STOCKFISH ARM64 EXECUTABLE REQUIRED

Place the genuine compiled Stockfish ARM64 Android executable at:
  app/src/main/assets/stockfish/stockfish

ANDROID 10+ (API 29+) SELinux W^X REQUIREMENT:
On Android 10+ devices with targetSdk = 35, SELinux blocks execve() on files extracted into
context.filesDir (/data/data/...). For Android 10+ devices, ALSO place the exact same binary at:
  app/src/main/jniLibs/arm64-v8a/libstockfish.so

REQUIRED BINARY FORMAT & ABI:
- Architecture: ARM64 (aarch64 / arm64-v8a), 64-bit little-endian ELF.
- Type: Standalone Android NDK Position-Independent Executable (PIE ELF with main() entry point,
  typically linked with -pie and Android's /system/bin/linker64).
- Do NOT place a JNI/shared library (.so without main()), an x86_64 Linux binary, a Windows .exe,
  or a .zip archive here.
- PackageManager (with jniLibs.useLegacyPackaging = true) extracts lib*.so files from jniLibs
  to nativeLibraryDir with 0755 execute permissions so ProcessBuilder can launch it directly.

No dummy or simulated Stockfish binary is included in this repository.
