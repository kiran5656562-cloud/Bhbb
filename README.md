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
- `app/src/test/java/com/stockfishlive/assistant/` — Unit tests for coordinate mapping, orientation detection, 12-class piece recognition, FEN generation/validation, position tracking, UCI parsing, floating state, and reference screenshot recognition (`app/src/test/resources/fixtures/`).

## Adding the Genuine Stockfish ARM64 Binary

Because binary archives cannot be embedded automatically in this workspace, you must supply the genuine compiled Stockfish ARM64 Android executable before running live engine analysis on a device:

1. Place the ARM64 Stockfish executable at:
   ```
   app/src/main/assets/stockfish/stockfish
   ```
   *(Optional fallback for Android 10+ devices with strict `/data/data` W^X SELinux enforcement: also place a copy at `app/src/main/jniLibs/arm64-v8a/libstockfish.so`.)*
2. Open the project root in **Android Studio** (AGP 8.7+, JDK 17, Android SDK 35).
3. Run unit tests:
   ```bash
   ./gradlew testDebugUnitTest
   ```
4. Build and install on an ARM64 Android device (API 26+):
   ```bash
   ./gradlew assembleDebug
   ```
5. Grant **Display over other apps** and **Screen capture (MediaProjection)** permissions in the app when prompted.

## Current Environment Status

This AI Studio container provides Node.js/Vite for web preview and does not include JDK, Gradle, or Android SDK build tools, so Android APK compilation, Gradle unit test execution, and physical ARM64 device execution of Stockfish must be run locally in Android Studio / on an Android device.
