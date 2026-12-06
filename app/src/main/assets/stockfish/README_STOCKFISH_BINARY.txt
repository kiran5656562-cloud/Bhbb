GENUINE STOCKFISH ARM64 BINARY REQUIRED HERE

Place the genuine compiled Stockfish ARM64 Android executable at:
  app/src/main/assets/stockfish/stockfish

(Optionally, for Android 10+ devices enforcing W^X SELinux policies on /data/data execution,
you may ALSO place it as a native library named libstockfish.so at:
  app/src/main/jniLibs/arm64-v8a/libstockfish.so)

StockfishBinaryManager checks:
1. app/src/main/assets/stockfish/stockfish -> copied to context.filesDir/bin/stockfish (chmod 0755)
2. Native library fallback: applicationInfo.nativeLibraryDir/libstockfish.so

No dummy or simulated Stockfish binary is included in this repository.
