package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.engine.ElfBinaryInspector
import com.stockfishlive.assistant.engine.ElfInspectionResult
import com.stockfishlive.assistant.engine.StockfishBinaryStatus
import com.stockfishlive.assistant.engine.StockfishClientState
import com.stockfishlive.assistant.model.EngineStatus
import org.junit.Test

class StockfishBinaryManagerTest {

    @Test
    fun acceptsValidArm64PieExecutableElfHeader() {
        val arm64PieHeader = buildElfHeader(
            elfClass = 2,   // ELFCLASS64
            elfData = 1,    // ELFDATA2LSB
            eType = 3,      // ET_DYN (PIE executable / shared object)
            eMachine = 183  // EM_AARCH64
        )
        val result = ElfBinaryInspector.inspectHeader(arm64PieHeader, listOf("arm64-v8a", "armeabi-v7a"))
        assertThat(result).isInstanceOf(ElfInspectionResult.Valid::class.java)
        val valid = result as ElfInspectionResult.Valid
        assertThat(valid.machineAbi).isEqualTo("arm64-v8a")
        assertThat(valid.is64Bit).isTrue()
    }

    @Test
    fun rejectsX86DesktopBinaryOnArm64Device() {
        val x86Header = buildElfHeader(
            elfClass = 2,
            elfData = 1,
            eType = 3,
            eMachine = 62 // EM_X86_64
        )
        val result = ElfBinaryInspector.inspectHeader(x86Header, listOf("arm64-v8a"))
        assertThat(result).isInstanceOf(ElfInspectionResult.Invalid::class.java)
        assertThat((result as ElfInspectionResult.Invalid).reason).contains("x86_64")
    }

    @Test
    fun rejectsPlaceholderTextAndZipArchives() {
        val textPlaceholder = "GENUINE STOCKFISH ARM64 BINARY REQUIRED".encodeToByteArray()
        val zipHeader = byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4) + ByteArray(20)

        assertThat(ElfBinaryInspector.inspectHeader(textPlaceholder, listOf("arm64-v8a")))
            .isInstanceOf(ElfInspectionResult.Invalid::class.java)
        assertThat(ElfBinaryInspector.inspectHeader(zipHeader, listOf("arm64-v8a")))
            .isInstanceOf(ElfInspectionResult.Invalid::class.java)
    }

    @Test
    fun missingBinaryStatusCarriesExpectedAssetPathAndClearEngineState() {
        val missing = StockfishBinaryStatus.Missing(
            expectedAssetPath = "app/src/main/assets/stockfish/stockfish",
            message = "Genuine Stockfish ARM64 executable not found at app/src/main/assets/stockfish/stockfish"
        )
        val clientState = StockfishClientState(
            status = EngineStatus.BINARY_MISSING,
            detailMessage = missing.message,
            recommendation = null
        )

        assertThat(missing.expectedAssetPath).isEqualTo("app/src/main/assets/stockfish/stockfish")
        assertThat(clientState.status).isEqualTo(EngineStatus.BINARY_MISSING)
        assertThat(clientState.recommendation).isNull()
        assertThat(clientState.detailMessage).contains("assets/stockfish/stockfish")
    }

    private fun buildElfHeader(
        elfClass: Int,
        elfData: Int,
        eType: Int,
        eMachine: Int
    ): ByteArray {
        val header = ByteArray(20)
        header[0] = 0x7F.toByte()
        header[1] = 'E'.code.toByte()
        header[2] = 'L'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = elfClass.toByte()
        header[5] = elfData.toByte()
        header[6] = 1 // EV_CURRENT
        header[16] = (eType and 0xFF).toByte()
        header[17] = ((eType ushr 8) and 0xFF).toByte()
        header[18] = (eMachine and 0xFF).toByte()
        header[19] = ((eMachine ushr 8) and 0xFF).toByte()
        return header
    }
}
