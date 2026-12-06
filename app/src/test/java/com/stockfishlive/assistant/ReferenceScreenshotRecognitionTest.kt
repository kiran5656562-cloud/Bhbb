package com.stockfishlive.assistant

import com.google.common.truth.Truth.assertThat
import com.stockfishlive.assistant.model.BoardOrientation
import com.stockfishlive.assistant.recognition.BoardRecognitionPipeline
import com.stockfishlive.assistant.recognition.PixelFrame
import org.junit.Test
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * End-to-end JVM recognition tests running against the two uploaded reference screenshots:
 * 1) light_white_bottom_start.jpg (light blue board, White at bottom, starting position)
 * 2) wood_black_bottom_puzzle.jpg (textured wooden board, Black at bottom, yellow move highlights, hint dot)
 */
class ReferenceScreenshotRecognitionTest {

    private val pipeline = BoardRecognitionPipeline()

    @Test
    fun recognizesLightBlueWhiteAtBottomStartingBoard() {
        val frame = loadFixture("fixtures/light_white_bottom_start.jpg")
        val result = pipeline.recognize(frame)

        assertThat(result).isNotNull()
        val recognized = result!!
        assertThat(recognized.bounds.width).isGreaterThan(500)
        assertThat(recognized.orientation).isEqualTo(BoardOrientation.WHITE_AT_BOTTOM)
        assertThat(recognized.overallConfidence).isAtLeast(0.70f)
        assertThat(recognized.placementFen)
            .isEqualTo("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR")
    }

    @Test
    fun recognizesTexturedWoodBlackAtBottomPuzzleWithHighlightsAndHintDot() {
        val frame = loadFixture("fixtures/wood_black_bottom_puzzle.jpg")
        val result = pipeline.recognize(frame)

        assertThat(result).isNotNull()
        val recognized = result!!
        assertThat(recognized.bounds.width).isGreaterThan(500)
        assertThat(recognized.orientation).isEqualTo(BoardOrientation.BLACK_AT_BOTTOM)
        assertThat(recognized.overallConfidence).isAtLeast(0.68f)
        assertThat(recognized.placementFen)
            .isEqualTo("5R2/pp6/2p3k1/2R1p2n/8/1BP5/Pr4PP/7K")
    }

    private fun loadFixture(resourcePath: String): PixelFrame {
        val stream = javaClass.classLoader!!.getResourceAsStream(resourcePath)
            ?: error("Missing test fixture resource: $resourcePath")
        val buffered: BufferedImage = stream.use { ImageIO.read(it) }
        val w = buffered.width
        val h = buffered.height
        val pixels = IntArray(w * h)
        buffered.getRGB(0, 0, w, h, pixels, 0, w)
        return PixelFrame(w, h, pixels)
    }
}
