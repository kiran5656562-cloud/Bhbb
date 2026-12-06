package com.stockfishlive.assistant.engine

import android.content.Context
import java.io.File
import java.io.IOException

sealed interface StockfishBinaryStatus {
    data class Available(
        val executableFile: File,
        val sourceDescription: String
    ) : StockfishBinaryStatus

    data class Missing(
        val expectedAssetPath: String,
        val message: String
    ) : StockfishBinaryStatus

    data class Invalid(
        val message: String
    ) : StockfishBinaryStatus
}

sealed interface StockfishCandidatesResult {
    data class Ready(val candidates: List<StockfishBinaryStatus.Available>) : StockfishCandidatesResult
    data class Missing(val expectedAssetPath: String, val message: String) : StockfishCandidatesResult
    data class Invalid(val message: String) : StockfishCandidatesResult
}

/**
 * Manages extraction and executable permissions for the genuine ARM64 Stockfish binary.
 * Expected asset location: app/src/main/assets/stockfish/stockfish
 *
 * Also checks nativeLibraryDir/libstockfish.so as a fallback on Android 10+ devices
 * where SELinux restricts executing binaries from app private filesDir.
 */
class StockfishBinaryManager(private val context: Context) {

    fun prepareExecutable(): StockfishBinaryStatus {
        return when (val result = prepareExecutableCandidates()) {
            is StockfishCandidatesResult.Ready -> result.candidates.first()
            is StockfishCandidatesResult.Missing -> StockfishBinaryStatus.Missing(result.expectedAssetPath, result.message)
            is StockfishCandidatesResult.Invalid -> StockfishBinaryStatus.Invalid(result.message)
        }
    }

    fun prepareExecutableCandidates(): StockfishCandidatesResult {
        val candidates = mutableListOf<StockfishBinaryStatus.Available>()
        var lastInvalidMessage: String? = null

        if (assetExists(ASSET_PATH)) {
            when (val extracted = extractFromAssets()) {
                is StockfishBinaryStatus.Available -> candidates += extracted
                is StockfishBinaryStatus.Invalid -> lastInvalidMessage = extracted.message
                is StockfishBinaryStatus.Missing -> Unit
            }
        }

        val nativeLibFallback = File(context.applicationInfo.nativeLibraryDir, NATIVE_LIB_NAME)
        if (nativeLibFallback.exists()) {
            if (!nativeLibFallback.canExecute()) {
                lastInvalidMessage = "Found $NATIVE_LIB_NAME in nativeLibraryDir but it is not executable."
            } else if (hasElfMagicHeader(nativeLibFallback)) {
                candidates += StockfishBinaryStatus.Available(
                    executableFile = nativeLibFallback,
                    sourceDescription = "Loaded from nativeLibraryDir/$NATIVE_LIB_NAME"
                )
            } else {
                lastInvalidMessage = "Found $NATIVE_LIB_NAME but it is not a valid ELF executable."
            }
        }

        if (candidates.isNotEmpty()) {
            return StockfishCandidatesResult.Ready(candidates)
        }

        if (lastInvalidMessage != null) {
            return StockfishCandidatesResult.Invalid(lastInvalidMessage)
        }

        return StockfishCandidatesResult.Missing(
            expectedAssetPath = "app/src/main/assets/$ASSET_PATH",
            message = "Genuine Stockfish ARM64 executable not found at app/src/main/assets/$ASSET_PATH. " +
                "Add the compiled ARM64 binary before running local analysis."
        )
    }

    private fun extractFromAssets(): StockfishBinaryStatus {
        val binDir = File(context.filesDir, BIN_DIR).apply {
            if (!exists()) mkdirs()
        }
        val targetFile = File(binDir, EXECUTABLE_NAME)

        return try {
            context.assets.open(ASSET_PATH).use { input ->
                val header = ByteArray(4)
                val readHeader = input.read(header)
                if (readHeader < 4 ||
                    header[0] != 0x7F.toByte() ||
                    header[1] != 'E'.code.toByte() ||
                    header[2] != 'L'.code.toByte() ||
                    header[3] != 'F'.code.toByte()
                ) {
                    return StockfishBinaryStatus.Invalid(
                        "File at assets/$ASSET_PATH is not a valid Linux/Android ELF executable."
                    )
                }

                targetFile.outputStream().use { output ->
                    output.write(header, 0, readHeader)
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            }

            val chmodOk = targetFile.setReadable(true, false) && targetFile.setExecutable(true, false)
            if (!chmodOk || !targetFile.canExecute()) {
                return StockfishBinaryStatus.Invalid(
                    "Extracted Stockfish binary to ${targetFile.absolutePath} but failed to set executable permission."
                )
            }

            StockfishBinaryStatus.Available(
                executableFile = targetFile,
                sourceDescription = "Extracted from assets/$ASSET_PATH to ${targetFile.absolutePath}"
            )
        } catch (ioe: IOException) {
            StockfishBinaryStatus.Invalid(
                "Failed to extract Stockfish binary from assets/$ASSET_PATH: ${ioe.message}"
            )
        }
    }

    private fun assetExists(path: String): Boolean {
        return try {
            val dir = path.substringBeforeLast('/', "")
            val fileName = path.substringAfterLast('/')
            val entries = context.assets.list(dir) ?: emptyArray()
            fileName in entries
        } catch (_: IOException) {
            false
        }
    }

    private fun hasElfMagicHeader(file: File): Boolean {
        return try {
            file.inputStream().use { stream ->
                val header = ByteArray(4)
                stream.read(header) == 4 &&
                    header[0] == 0x7F.toByte() &&
                    header[1] == 'E'.code.toByte() &&
                    header[2] == 'L'.code.toByte() &&
                    header[3] == 'F'.code.toByte()
            }
        } catch (_: IOException) {
            false
        }
    }

    companion object {
        const val ASSET_PATH = "stockfish/stockfish"
        private const val BIN_DIR = "bin"
        private const val EXECUTABLE_NAME = "stockfish"
        private const val NATIVE_LIB_NAME = "libstockfish.so"
    }
}
