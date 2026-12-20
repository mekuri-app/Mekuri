package eu.kanade.tachiyomi.util

// KMK -->
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.core.common.util.system.ImageUtil

@RunWith(AndroidJUnit4::class)
class DoublePageMergeMemoryTest {

    @Test
    fun mergeEncodesImageAndRecyclesAllIntermediateBitmaps() {
        val left = solidBitmap(Color.RED)
        val right = solidBitmap(Color.BLUE)

        val merged = ImageUtil.mergeBitmaps(left, right, isLTR = true, centerMargin = 0)
        val encoded = merged.readByteArray()
        val decoded = BitmapFactory.decodeByteArray(encoded, 0, encoded.size)

        try {
            assertEquals(64, decoded.width)
            assertEquals(32, decoded.height)
            assertTrue(Color.red(decoded.getPixel(16, 16)) > Color.blue(decoded.getPixel(16, 16)))
            assertTrue(Color.blue(decoded.getPixel(48, 16)) > Color.red(decoded.getPixel(48, 16)))
            assertTrue(left.isRecycled)
            assertTrue(right.isRecycled)
            assertFalse(decoded.isRecycled)
        } finally {
            decoded.recycle()
        }
    }

    @Test
    fun failedMergeStillRecyclesSourceBitmaps() {
        val left = solidBitmap(Color.RED)
        val right = solidBitmap(Color.BLUE)

        try {
            ImageUtil.mergeBitmaps(left, right, isLTR = true, centerMargin = -65)
            throw AssertionError("Expected invalid merged dimensions to fail")
        } catch (_: IllegalArgumentException) {
            assertTrue(left.isRecycled)
            assertTrue(right.isRecycled)
        }
    }

    private fun solidBitmap(color: Int): Bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).also {
        Canvas(it).drawColor(color)
    }
}
// KMK <--
