package eu.kanade.tachiyomi.ui

// KMK -->
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tachiyomi.core.common.util.system.ImageUtil
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReaderPerformanceJourneyTest {

    @Test(timeout = 300_000)
    fun repeatedHighResolutionDoublePageMergeAndDecode() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val initialPssKb = Debug.getPss()
        var peakPssKb = initialPssKb
        val initialNativeHeapBytes = Debug.getNativeHeapAllocatedSize()
        var peakNativeHeapBytes = initialNativeHeapBytes
        val mergeDurationsMs = JSONArray()
        val encodedPageBytes = JSONArray()
        val pageWidth = PAGE_WIDTH
        val pageHeight = PAGE_HEIGHT

        repeat(MERGE_REPETITIONS) { index ->
            var left: Bitmap? = null
            var right: Bitmap? = null
            var decoded: Bitmap? = null
            try {
                left = solidPage(Color.rgb(220, 35, 45))
                right = solidPage(Color.rgb(35, 65, 220))
                peakPssKb = maxOf(peakPssKb, Debug.getPss())
                peakNativeHeapBytes = maxOf(peakNativeHeapBytes, Debug.getNativeHeapAllocatedSize())

                val startedAt = SystemClock.elapsedRealtimeNanos()
                val encoded = ImageUtil.mergeBitmaps(
                    imageBitmap = left,
                    imageBitmap2 = right,
                    isLTR = true,
                    centerMargin = CENTER_MARGIN,
                    background = Color.WHITE,
                ).use { it.readByteArray() }
                mergeDurationsMs.put((SystemClock.elapsedRealtimeNanos() - startedAt) / 1_000_000.0)
                encodedPageBytes.put(encoded.size)
                peakPssKb = maxOf(peakPssKb, Debug.getPss())
                peakNativeHeapBytes = maxOf(peakNativeHeapBytes, Debug.getNativeHeapAllocatedSize())

                decoded = requireNotNull(BitmapFactory.decodeByteArray(encoded, 0, encoded.size)) {
                    "Merged page did not decode for iteration $index"
                }
                assertEquals(pageWidth * 2 + CENTER_MARGIN, decoded.width)
                assertEquals(pageHeight, decoded.height)
                assertPageColor(decoded, pageWidth / 2, pageHeight / 2, expectedRed = true)
                assertPageColor(
                    decoded,
                    pageWidth + CENTER_MARGIN + pageWidth / 2,
                    pageHeight / 2,
                    expectedRed = false,
                )
                peakPssKb = maxOf(peakPssKb, Debug.getPss())
                peakNativeHeapBytes = maxOf(peakNativeHeapBytes, Debug.getNativeHeapAllocatedSize())
            } finally {
                if (left?.isRecycled == false) left?.recycle()
                if (right?.isRecycled == false) right?.recycle()
                decoded?.recycle()
            }
        }

        val result = JSONObject()
            .put("scenario", "repeated_high_resolution_double_page_merge_and_decode")
            .put("repetitions", MERGE_REPETITIONS)
            .put("page_width_px", pageWidth)
            .put("page_height_px", pageHeight)
            .put("center_margin_px", CENTER_MARGIN)
            .put("merged_width_px", pageWidth * 2 + CENTER_MARGIN)
            .put("merged_height_px", pageHeight)
            .put("merge_durations_ms", mergeDurationsMs)
            .put("encoded_page_bytes", encodedPageBytes)
            .put("process_pss_initial_kb", initialPssKb)
            .put("process_pss_peak_observed_kb", peakPssKb)
            .put("process_pss_peak_observed_delta_kb", peakPssKb - initialPssKb)
            .put("native_heap_initial_bytes", initialNativeHeapBytes)
            .put("native_heap_peak_observed_bytes", peakNativeHeapBytes)
            .put("native_heap_peak_observed_delta_bytes", peakNativeHeapBytes - initialNativeHeapBytes)
            .put("image_quality", "decoded dimensions and solid color regions verified after JPEG encoding")
        val outputDirectory = File(context.getExternalFilesDir(null) ?: context.cacheDir, "r8-performance")
            .apply { mkdirs() }
        File(outputDirectory, "reader-merge.json").writeText(result.toString(2))
        android.util.Log.i("R8PerformanceJourney", "R8_READER_RESULT:$result")
    }

    private fun solidPage(color: Int): Bitmap =
        Bitmap.createBitmap(PAGE_WIDTH, PAGE_HEIGHT, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawColor(color)
        }

    private fun assertPageColor(bitmap: Bitmap, x: Int, y: Int, expectedRed: Boolean) {
        val color = bitmap.getPixel(x, y)
        if (expectedRed) {
            assertTrue("Left page lost its red color after JPEG encoding", Color.red(color) > 170)
            assertTrue("Left page color shifted unexpectedly", Color.blue(color) < 90)
        } else {
            assertTrue("Right page lost its blue color after JPEG encoding", Color.blue(color) > 170)
            assertTrue("Right page color shifted unexpectedly", Color.red(color) < 90)
        }
    }

    private companion object {
        const val PAGE_WIDTH = 1_600
        const val PAGE_HEIGHT = 2_400
        const val CENTER_MARGIN = 24
        const val MERGE_REPETITIONS = 3
    }
}
// KMK <--
