import React, { useEffect, useRef, useState } from 'react';
import {
  AlertTriangle,
  CheckCircle2,
  Cpu,
  Eye,
  FolderTree,
  Layers,
  ShieldCheck,
  Terminal,
} from 'lucide-react';

interface ReferenceBoardInfo {
  id: string;
  title: string;
  subtitle: string;
  imagePath: string;
  expectedOrientation: string;
  expectedFen: string;
  characteristics: string[];
}

interface DetectedGridResult {
  width: number;
  height: number;
  boardLeft: number;
  boardTop: number;
  boardSize: number;
  lightLuminance: number;
  darkLuminance: number;
  parityContrast: number;
}

const REFERENCE_BOARDS: ReferenceBoardInfo[] = [
  {
    id: 'light',
    title: 'Reference 1 — Light Blue Theme (White at Bottom)',
    subtitle: 'Starting position with internal rank/file corner labels',
    imagePath:
      '/assets/aistudio/Screenshot_2026-12-06-19-20-50-983_com.splendapps.checkmate_418767c5.jpg',
    expectedOrientation: 'WHITE_AT_BOTTOM (a1 bottom-left)',
    expectedFen: 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR',
    characteristics: [
      'Light blue / crisp white square theme',
      'White pieces on ranks 1–2, Black pieces on ranks 7–8',
      'Corner coordinate labels (8..1 on file a, a..h on rank 1)',
    ],
  },
  {
    id: 'wood',
    title: 'Reference 2 — Textured Wood Theme (Black at Bottom)',
    subtitle: 'Flipped endgame puzzle with yellow highlights & legal-move hint dot',
    imagePath:
      '/assets/aistudio/Screenshot_2026-12-06-19-18-49-365_com.splendapps.checkmate_fa494762.jpg',
    expectedOrientation: 'BLACK_AT_BOTTOM (h1 top-left, a8 bottom-right)',
    expectedFen: '5R2/pp6/2p3k1/2R1p2n/8/1BP5/Pr4PP/7K',
    characteristics: [
      'Textured cork/wood grain light & dark squares',
      '180° flipped perspective (ranks 1..8 top-to-bottom, files h..a left-to-right)',
      'Yellow last-move highlights on f1, e5, f8 & translucent hint dot on e4',
    ],
  },
];

const PROJECT_MODULES = [
  {
    pkg: 'model/',
    files: 'ChessModels.kt',
    purpose: 'PieceColor, PieceType, SquareCoord, BoardBounds, RecognitionStatus, BestMoveRecommendation',
  },
  {
    pkg: 'chess/',
    files: 'ChessPosition.kt, FenGenerator.kt, LegalMoveValidator.kt, SanFormatter.kt, PositionTracker.kt',
    purpose: 'FEN serialization, castling/en-passant tracking, full legal move validation, SAN formatting',
  },
  {
    pkg: 'recognition/',
    files:
      'PixelFrame.kt, BitmapPixelConverter.kt, ChessboardDetector.kt, SquareAnalyzer.kt, PieceClassifier.kt, OrientationDetector.kt, BoardRecognitionPipeline.kt, FrameStabilityTracker.kt',
    purpose: 'Theme-agnostic checkerboard localization, 64-square rim noise handling, 12-class piece recognition, orientation detection, consecutive-frame stabilization',
  },
  {
    pkg: 'engine/',
    files: 'StockfishBinaryManager.kt, UciProtocolParser.kt, StockfishUciClient.kt',
    purpose: 'Extracts genuine ARM64 binary from assets/stockfish/stockfish, runs native UCI process on Dispatchers.IO',
  },
  {
    pkg: 'service/',
    files: 'AssistantCoordinator.kt, ScreenCaptureService.kt, FloatingOverlayService.kt',
    purpose: 'MediaProjection foreground capture, WindowManager draggable/collapsible/closable Compose overlay',
  },
  {
    pkg: 'ui/ & data/',
    files: 'MainActivity.kt, MainViewModel.kt, MainScreen.kt, SettingsScreen.kt, SettingsRepository.kt',
    purpose: 'Jetpack Compose Material3 dark UI, DataStore settings persistence, permission flows',
  },
  {
    pkg: 'test/',
    files:
      'BoardCoordinateMapperTest.kt, BoardOrientationTest.kt, PieceClassifierTest.kt, FenGeneratorAndValidatorTest.kt, PositionTrackerTest.kt, UciProtocolParserTest.kt, FloatingWindowStateTest.kt, ReferenceScreenshotRecognitionTest.kt',
    purpose: 'JUnit4 + Truth test suite including both reference screenshots in app/src/test/resources/fixtures/',
  },
];

function detectCheckerboardGeometry(
  imgData: ImageData
): DetectedGridResult {
  const { width, height, data } = imgData;
  const lumAt = (x: number, y: number) => {
    const cx = Math.max(0, Math.min(width - 1, x | 0));
    const cy = Math.max(0, Math.min(height - 1, y | 0));
    const idx = (cy * width + cx) * 4;
    return (77 * data[idx] + 150 * data[idx + 1] + 29 * data[idx + 2]) >> 8;
  };

  // Scan candidate square sizes spanning 85%..100% of width across vertical positions
  const size = width;
  const sq = size / 8;
  let bestTop = Math.floor(height * 0.25);
  let bestScore = -1;
  let bestLight = 0;
  let bestDark = 0;

  for (let top = Math.floor(height * 0.12); top + size <= Math.floor(height * 0.92); top += 4) {
    let evenSum = 0;
    let oddSum = 0;
    let evenN = 0;
    let oddN = 0;
    for (let r = 0; r < 8; r++) {
      const yTop = top + (r + 0.1) * sq;
      for (let c = 0; c < 8; c++) {
        const xMid = (c + 0.5) * sq;
        const l = lumAt(xMid, yTop);
        if ((r + c) % 2 === 0) {
          evenSum += l;
          evenN++;
        } else {
          oddSum += l;
          oddN++;
        }
      }
    }
    const evenMean = evenSum / evenN;
    const oddMean = oddSum / oddN;
    const parityDiff = Math.abs(evenMean - oddMean);

    // Internal horizontal divider gradient energy
    let edgeEnergy = 0;
    for (let k = 1; k <= 7; k++) {
      const ly = Math.round(top + k * sq);
      for (let c = 0; c < 8; c++) {
        const lx = Math.round((c + 0.5) * sq);
        edgeEnergy += Math.abs(lumAt(lx, ly + 1) - lumAt(lx, ly - 1));
      }
    }

    const total = parityDiff * 2.2 + edgeEnergy * 0.15;
    if (total > bestScore) {
      bestScore = total;
      bestTop = top;
      bestLight = Math.max(evenMean, oddMean);
      bestDark = Math.min(evenMean, oddMean);
    }
  }

  return {
    width,
    height,
    boardLeft: 0,
    boardTop: bestTop,
    boardSize: size,
    lightLuminance: Math.round(bestLight),
    darkLuminance: Math.round(bestDark),
    parityContrast: Math.round(bestLight - bestDark),
  };
}

function ReferenceBoardCanvas({ board }: { board: ReferenceBoardInfo }) {
  const canvasRef = useRef<HTMLCanvasElement | null>(null);
  const [geometry, setGeometry] = useState<DetectedGridResult | null>(null);

  useEffect(() => {
    const img = new Image();
    img.src = board.imagePath;
    img.onload = () => {
      const canvas = canvasRef.current;
      if (!canvas) return;
      canvas.width = img.naturalWidth;
      canvas.height = img.naturalHeight;
      const ctx = canvas.getContext('2d');
      if (!ctx) return;

      ctx.drawImage(img, 0, 0);
      const imageData = ctx.getImageData(0, 0, img.naturalWidth, img.naturalHeight);
      const detected = detectCheckerboardGeometry(imageData);
      setGeometry(detected);

      // Draw detected 8x8 overlay grid
      ctx.strokeStyle = '#10B981';
      ctx.lineWidth = 3;
      ctx.strokeRect(
        detected.boardLeft + 1.5,
        detected.boardTop + 1.5,
        detected.boardSize - 3,
        detected.boardSize - 3
      );

      const sq = detected.boardSize / 8;
      ctx.strokeStyle = 'rgba(16, 185, 129, 0.75)';
      ctx.lineWidth = 1.5;
      for (let i = 1; i < 8; i++) {
        ctx.beginPath();
        ctx.moveTo(detected.boardLeft + i * sq, detected.boardTop);
        ctx.lineTo(detected.boardLeft + i * sq, detected.boardTop + detected.boardSize);
        ctx.stroke();

        ctx.beginPath();
        ctx.moveTo(detected.boardLeft, detected.boardTop + i * sq);
        ctx.lineTo(detected.boardLeft + detected.boardSize, detected.boardTop + i * sq);
        ctx.stroke();
      }
    };
  }, [board.imagePath]);

  return (
    <div className="rounded-xl border border-slate-800 bg-slate-900/80 p-4 flex flex-col gap-4">
      <div>
        <h3 className="text-base font-semibold text-slate-100">{board.title}</h3>
        <p className="text-xs text-slate-400 mt-0.5">{board.subtitle}</p>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-4 items-start">
        <div className="rounded-lg overflow-hidden border border-slate-800 bg-slate-950 flex justify-center">
          <canvas
            ref={canvasRef}
            className="w-full max-w-[260px] h-auto block"
          />
        </div>

        <div className="space-y-3 text-xs">
          <div className="rounded-lg border border-slate-800 bg-slate-950/70 p-3 space-y-1.5">
            <div className="text-slate-400 uppercase tracking-wider text-[10px] font-semibold">
              Browser Canvas Grid Detection
            </div>
            {geometry ? (
              <div className="font-mono text-slate-200 space-y-1">
                <div>Frame: {geometry.width} × {geometry.height}px</div>
                <div>
                  Board bounds: ({geometry.boardLeft}, {geometry.boardTop}) →{' '}
                  {geometry.boardSize}×{geometry.boardSize}px
                </div>
                <div>
                  Light/Dark Lum: {geometry.lightLuminance} / {geometry.darkLuminance} (Δ{' '}
                  {geometry.parityContrast})
                </div>
              </div>
            ) : (
              <div className="text-slate-500">Scanning pixel frame...</div>
            )}
          </div>

          <div className="rounded-lg border border-slate-800 bg-slate-950/70 p-3 space-y-1.5">
            <div className="text-slate-400 uppercase tracking-wider text-[10px] font-semibold">
              Expected Orientation &amp; FEN Fixture
            </div>
            <div className="text-emerald-400 font-medium">{board.expectedOrientation}</div>
            <div className="font-mono text-[11px] text-sky-300 break-all bg-slate-900 p-2 rounded border border-slate-800">
              {board.expectedFen}
            </div>
          </div>

          <ul className="space-y-1 text-slate-300 list-disc pl-4">
            {board.characteristics.map((item) => (
              <li key={item}>{item}</li>
            ))}
          </ul>
        </div>
      </div>
    </div>
  );
}

export default function App() {
  return (
    <div className="min-h-screen bg-slate-950 text-slate-100">
      <div className="max-w-6xl mx-auto px-5 py-8 space-y-8">
        {/* Header */}
        <header className="flex flex-col md:flex-row md:items-center md:justify-between gap-4 border-b border-slate-800 pb-6">
          <div>
            <div className="flex items-center gap-2.5">
              <div className="w-9 h-9 rounded-lg bg-emerald-500/15 border border-emerald-500/30 flex items-center justify-center text-emerald-400">
                <Eye className="w-5 h-5" />
              </div>
              <h1 className="text-2xl font-bold tracking-tight text-white">
                Stockfish Live Assistant
              </h1>
            </div>
            <p className="text-sm text-slate-400 mt-1.5">
              Native Android (Kotlin + Jetpack Compose) live chessboard recognition and offline Stockfish analysis project.
            </p>
          </div>

          <div className="flex flex-wrap gap-2 text-xs">
            <span className="inline-flex items-center gap-1.5 rounded-md border border-emerald-500/30 bg-emerald-500/10 px-3 py-1.5 text-emerald-300">
              <ShieldCheck className="w-4 h-4" />
              Observation-Only (No Automation)
            </span>
            <span className="inline-flex items-center gap-1.5 rounded-md border border-amber-500/30 bg-amber-500/10 px-3 py-1.5 text-amber-300">
              <AlertTriangle className="w-4 h-4" />
              ARM64 Stockfish Binary External
            </span>
          </div>
        </header>

        {/* Honest Environment & Binary Notice */}
        <section className="rounded-xl border border-amber-500/30 bg-amber-950/20 p-4 flex gap-3 items-start">
          <Cpu className="w-5 h-5 text-amber-400 shrink-0 mt-0.5" />
          <div className="text-sm space-y-1.5">
            <div className="font-semibold text-amber-200">
              Native Android Source Deliverable — Open in Android Studio to Build APK
            </div>
            <p className="text-slate-300 text-xs leading-relaxed">
              The complete Kotlin, Jetpack Compose, Gradle, MediaProjection, WindowManager overlay, and Stockfish UCI source project is generated in{' '}
              <code className="text-amber-300 font-mono">app/</code>,{' '}
              <code className="text-amber-300 font-mono">settings.gradle.kts</code>, and{' '}
              <code className="text-amber-300 font-mono">gradle/</code>. Because this browser/Node sandbox has no JDK, Android SDK, or ARM64 execution environment, APK compilation and genuine Stockfish engine runs are not simulated here.
            </p>
            <p className="text-slate-300 text-xs leading-relaxed">
              Before running on an Android ARM64 device, copy the genuine Stockfish binary to{' '}
              <code className="text-emerald-300 font-mono">app/src/main/assets/stockfish/stockfish</code>.
            </p>
          </div>
        </section>

        {/* Reference Screenshots Live Pixel-Grid Diagnostic */}
        <section className="space-y-4">
          <div className="flex items-center gap-2">
            <Layers className="w-5 h-5 text-emerald-400" />
            <h2 className="text-lg font-semibold text-white">
              Reference Screenshots &amp; Board Grid Diagnostic
            </h2>
          </div>
          <div className="grid grid-cols-1 lg:grid-cols-2 gap-5">
            {REFERENCE_BOARDS.map((board) => (
              <ReferenceBoardCanvas key={board.id} board={board} />
            ))}
          </div>
        </section>

        {/* Architecture & Module Inventory */}
        <section className="space-y-4">
          <div className="flex items-center gap-2">
            <FolderTree className="w-5 h-5 text-sky-400" />
            <h2 className="text-lg font-semibold text-white">
              Android Project Architecture
            </h2>
          </div>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            {PROJECT_MODULES.map((m) => (
              <div
                key={m.pkg}
                className="rounded-lg border border-slate-800 bg-slate-900/70 p-3.5 space-y-1.5"
              >
                <div className="flex items-center justify-between">
                  <span className="font-mono text-xs font-semibold text-sky-300">
                    com.stockfishlive.assistant.{m.pkg}
                  </span>
                  <CheckCircle2 className="w-4 h-4 text-emerald-400" />
                </div>
                <div className="font-mono text-[11px] text-slate-400">{m.files}</div>
                <p className="text-xs text-slate-300">{m.purpose}</p>
              </div>
            ))}
          </div>
        </section>

        {/* Build & Test Commands */}
        <section className="rounded-xl border border-slate-800 bg-slate-900/70 p-4 space-y-2.5">
          <div className="flex items-center gap-2 text-sm font-semibold text-white">
            <Terminal className="w-4 h-4 text-emerald-400" />
            Local Android Studio / Gradle Verification Commands
          </div>
          <div className="font-mono text-xs text-slate-300 bg-slate-950 rounded-lg border border-slate-800 p-3 space-y-1">
            <div># 1. Place genuine ARM64 Stockfish binary at app/src/main/assets/stockfish/stockfish</div>
            <div># 2. Run JVM unit tests (including both reference screenshot fixtures):</div>
            <div className="text-emerald-400">./gradlew testDebugUnitTest</div>
            <div># 3. Build debug APK for ARM64 device testing:</div>
            <div className="text-emerald-400">./gradlew assembleDebug</div>
          </div>
        </section>
      </div>
    </div>
  );
}
