package com.stockfishlive.assistant.engine

import android.content.Context
import android.os.Build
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

sealed interface ElfInspectionResult {
    data class Valid(val machineAbi: String, val is64Bit: Boolean) : ElfInspectionResult
    data class Invalid(val reason: String) : ElfInspectionResult
}

/**
 * Pure-Kotlin ELF header validator so mismatched architectures (e.g., x86_64 desktop binaries),
 * ZIP archives, or text placeholders are rejected with a clear diagnostic before execve().
 */
object ElfBinaryInspector {
    private const val ELF_CLASS_32 = 1
    private const val ELF_CLASS_64 = 2
    private const val ELF_DATA_LSB = 1
    private const val ELF_TYPE_EXEC = 2
    private const val ELF_TYPE_DYN = 3 // Includes Position-Independent Executables (PIE)
    private const val EM_ARM = 40
    private const val EM_X86_64 = 62
    private const val EM_AARCH64 = 183

    fun inspectHeader(headerBytes: ByteArray, supportedAbis: List<String>): ElfInspectionResult {
        if (headerBytes.size < 20) {
            return ElfInspectionResult.Invalid("File is truncated (${headerBytes.size} bytes); expected >= 20-byte ELF header.")
        }
        if (headerBytes[0] != 0x7F.toByte() ||
            headerBytes[1] != 'E'.code.toByte() ||
            headerBytes[2] != 'L'.code.toByte() ||
            headerBytes[3] != 'F'.code.toByte()
        ) {
            return ElfInspectionResult.Invalid("File is not a valid Linux/Android ELF executable.")
        }
        val elfClass = headerBytes[4].toInt() and 0xFF
        val elfData = headerBytes[5].toInt() and 0xFF
        if (elfData != ELF_DATA_LSB) {
            return ElfInspectionResult.Invalid("Unsupported ELF endianness ($elfData); Android ARM requires little-endian.")
        }
        val eType = (headerBytes[16].toInt() and 0xFF) or ((headerBytes[17].toInt() and 0xFF) shl 8)
        if (eType != ELF_TYPE_EXEC && eType != ELF_TYPE_DYN) {
            return ElfInspectionResult.Invalid("Unexpected ELF object type ($eType); expected executable or PIE ELF.")
        }
        val eMachine = (headerBytes[18].toInt() and 0xFF) or ((headerBytes[19].toInt() and 0xFF) shl 8)
        val abi = when {
            eMachine == EM_AARCH64 && elfClass == ELF_CLASS_64 -> "arm64-v8a"
            eMachine == EM_ARM && elfClass == ELF_CLASS_32 -> "armeabi-v7a"
            eMachine == EM_X86_64 -> "x86_64"
            else -> "unknown(e_machine=$eMachine,class=$elfClass)"
        }
        if (supportedAbis.isNotEmpty() && abi !in supportedAbis) {
            return ElfInspectionResult.Invalid(
                "Incompatible Stockfish ABI '$abi'; device supports ${supportedAbis.joinToString()}."
            )
        }
        if (abi != "arm64-v8a" && abi != "armeabi-v7a" && supportedAbis.isEmpty()) {
            return ElfInspectionResult.Invalid("Expected Android ARM executable (arm64-v8a / armeabi-v7a), found '$abi'.")
        }
        return ElfInspectionResult.Valid(machineAbi = abi, is64Bit = elfClass == ELF_CLASS_64)
    }
}

/**
 * Manages extraction, ELF/ABI validation, and executable permissions for the genuine ARM64 Stockfish binary.
 * Expected asset location: app/src/main/assets/stockfish/stockfish
 *
 * Android 10+ (API 29+) SELinux W^X note:
 * Executing binaries copied into context.filesDir (/data/data/...) is blocked by SELinux on Android 10+
 * apps with targetSdk >= 29. To run on Android 10+ devices, package the exact same standalone Android NDK
 * ARM64 PIE ELF executable (with main() entry point, NOT a shared library lacking main()) under:
 *   app/src/main/jniLibs/arm64-v8a/libstockfish.so
 * With android.packaging.jniLibs.useLegacyPackaging = true, Android PackageManager extracts libstockfish.so
 * directly into nativeLibraryDir with 0755 execute permissions and an executable SELinux context.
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
        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()

        // Prefer nativeLibraryDir/libstockfish.so first when packaged because Android 10+ allows execve() there
        // without hitting SELinux W^X restrictions on app_data_file.
        val nativeLibDir = context.applicationInfo.nativeLibraryDir
        val nativeLib = if (!nativeLibDir.isNullOrBlank()) File(nativeLibDir, NATIVE_LIB_NAME) else null
        if (nativeLib != null && nativeLib.exists()) {
            val header = readHeader(nativeLib)
            val elfResult = header?.let { ElfBinaryInspector.inspectHeader(it, supportedAbis) }
            when {
                !nativeLib.canExecute() ->
                    lastInvalidMessage = "Found $NATIVE_LIB_NAME in nativeLibraryDir but it is not executable."
                elfResult is ElfInspectionResult.Valid ->
                    candidates += StockfishBinaryStatus.Available(
                        executableFile = nativeLib,
                        sourceDescription = "Loaded ${elfResult.machineAbi} executable from nativeLibraryDir/$NATIVE_LIB_NAME"
                    )
                elfResult is ElfInspectionResult.Invalid ->
                    lastInvalidMessage = "Invalid $NATIVE_LIB_NAME: ${elfResult.reason}"
                else ->
                    lastInvalidMessage = "Unable to read header of $NATIVE_LIB_NAME."
            }
        }

        if (assetExists(ASSET_PATH)) {
            when (val extracted = extractFromAssets(supportedAbis)) {
                is StockfishBinaryStatus.Available -> candidates += extracted
                is StockfishBinaryStatus.Invalid -> if (lastInvalidMessage == null) lastInvalidMessage = extracted.message
                is StockfishBinaryStatus.Missing -> Unit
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
            message = "Genuine Stockfish ARM64 executable not found at app/src/main/assets/$ASSET_PATH " +
                "(or app/src/main/jniLibs/arm64-v8a/$NATIVE_LIB_NAME for Android 10+). " +
                "Add the compiled ARM64 binary before running local analysis."
        )
    }

    private fun extractFromAssets(supportedAbis: List<String>): StockfishBinaryStatus {
        val binDir = File(context.filesDir, BIN_DIR).apply {
            if (!exists()) mkdirs()
        }
        val targetFile = File(binDir, EXECUTABLE_NAME)
        val tempFile = File(binDir, "$EXECUTABLE_NAME.tmp")

        return try {
            context.assets.open(ASSET_PATH).use { input ->
                val header = ByteArray(20)
                val readHeader = input.read(header)
                val inspection = ElfBinaryInspector.inspectHeader(
                    if (readHeader > 0) header.copyOf(readHeader) else ByteArray(0),
                    supportedAbis
                )
                if (inspection is ElfInspectionResult.Invalid) {
                    return StockfishBinaryStatus.Invalid("Asset $ASSET_PATH invalid: ${inspection.reason}")
                }

                tempFile.outputStream().use { output ->
                    output.write(header, 0, readHeader)
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            }

            if (targetFile.exists() && !targetFile.delete()) {
                tempFile.delete()
                return StockfishBinaryStatus.Invalid("Cannot overwrite previous binary at ${targetFile.absolutePath}")
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.delete()
                return StockfishBinaryStatus.Invalid("Failed to finalize Stockfish binary at ${targetFile.absolutePath}")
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
            tempFile.delete()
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

    private fun readHeader(file: File): ByteArray? {
        return try {
            file.inputStream().use { stream ->
                val header = ByteArray(20)
                val read = stream.read(header)
                if (read > 0) header.copyOf(read) else ByteArray(0)
            }
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        const val ASSET_PATH = "stockfish/stockfish"
        private const val BIN_DIR = "bin"
        private const val EXECUTABLE_NAME = "stockfish"
        private const val NATIVE_LIB_NAME = "libstockfish.so"
    }
}
