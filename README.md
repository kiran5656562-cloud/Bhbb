# Stockfish Live Assistant (Native Android — Kotlin + Jetpack Compose)

A native, offline-first Android chessboard recognition and local Stockfish analysis assistant.

> **Strict Observation-Only Policy:** This application only observes screen frames via `MediaProjection`, reconstructs positions locally, runs the genuine Stockfish binary over UCI, and displays move recommendations in a floating `WindowManager` overlay. It never taps squares, drags pieces, uses Accessibility Services, or automates gameplay.

## Project Structure

- `app/src/main/java/com/stockfishlive/assistant/`
  - `model/` — Core domain models (`ChessPiece`, `SquareCoord`, `BoardOrientation`, `AssistantUiState`, `BestMoveRecommendation`, `AssistantSettings`)
  - `chess/` — `ChessPosition`, `FenGenerator`, `LegalMoveValidator`, `SanFormatter`, `PositionTracker`
  - `recognition/` — `PixelFrame`, `BitmapPixelConverter`, `ChessboardDetector`, `SquareAnalyzer`, `PieceClassifier`, `OrientationDetector`, `BoardCoordinateMapper`, `BoardRecognitionPipeline`, `FrameStabilityTracker`
  - `engine/` — `StockfishBinaryManager`, `UciProtocolParser`, `StockfishUciClient`
  - `data/` — `SettingsRepository` (Jetpack DataStore Preferences)
  - `service/` — `AssistantCoordinator`, `ScreenCaptureService` (`mediaProjection` FGS), `FloatingOverlayService` (`WindowManager` Compose overlay)
  - `ui/` — `MainScreen`, `SettingsScreen`, `MainViewModel`, `Theme`
- `app/src/test/java/com/stockfishlive/assistant/` — Unit tests for coordinate mapping, orientation detection, 12-class piece recognition, FEN generation/validation, position tracking, UCI parsing, floating state, and Robolectric reference screenshot recognition (`app/src/test/resources/fixtures/`).

## Automated APK Build & Offline Stockfish + NNUE (GitHub Actions)

`.github/workflows/android-build.yml` automates the complete Android build:

1. Installs JDK 17, Android SDK 35, and **Android NDK (`27.2.12479018`)**.
2. Clones `https://github.com/official-stockfish/Stockfish`, downloads the matching NNUE weights (`make net`), and compiles a standalone ARM64 Android PIE executable (`ARCH=armv8 COMP=ndk`, `-static-libstdc++ -pie`) with NNUE embedded.
3. Places the stripped executable at `app/src/main/jniLibs/arm64-v8a/libstockfish.so` and verifies `ELF64` / `AArch64` headers and size.
4. Runs `gradle --no-daemon testDebugUnitTest` (uploads unit-test reports and fails on any test failure).
5. Runs `gradle --no-daemon assembleDebug`, verifies `lib/arm64-v8a/libstockfish.so` inside `app-debug.apk`, and uploads the downloadable APK artifact (`Stockfish-Live-Assistant-APK`).

## Local Android Studio Build (Optional)

To compile locally without CI:
1. Build Stockfish for Android ARM64 (`ARCH=armv8 COMP=ndk` + `make net`) and copy the stripped binary to `app/src/main/jniLibs/arm64-v8a/libstockfish.so`.
2. Run `./gradlew testDebugUnitTest` and `./gradlew assembleDebug`.
3. Install on an ARM64 Android device (API 26+), grant **Display over other apps** and **Screen capture**, and start observation.

## Licensing

See `LICENSE_STOCKFISH_GPLv3.txt` and `THIRD_PARTY_NOTICES.md` for GPL-3.0 licensing and Stockfish upstream attribution.
