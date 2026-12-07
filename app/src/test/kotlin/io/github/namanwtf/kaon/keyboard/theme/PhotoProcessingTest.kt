package io.github.namanwtf.kaon.keyboard.theme

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The arithmetic of the photo theme: limits, sampling, crop, scale, blur and dim. */
class PhotoProcessingTest {
    @Test
    fun sizesOutsideTheLimitsAreRefusedBeforeAnythingIsDecoded() {
        assertEquals(PhotoProcessing.Check.UNREADABLE, PhotoProcessing.check(-1, -1)) // what a header that is not a picture gives
        assertEquals(PhotoProcessing.Check.UNREADABLE, PhotoProcessing.check(0, 400))
        assertEquals(PhotoProcessing.Check.TOO_SMALL, PhotoProcessing.check(63, 400))
        assertEquals(PhotoProcessing.Check.TOO_LARGE, PhotoProcessing.check(20_001, 400))
        assertEquals(PhotoProcessing.Check.TOO_LARGE, PhotoProcessing.check(400, 50_000))
        assertEquals(PhotoProcessing.Check.OK, PhotoProcessing.check(64, 64))
        assertEquals(PhotoProcessing.Check.OK, PhotoProcessing.check(10_000, 10_000))
        // more than 100 megapixels is refused even when each side is within the limit
        assertEquals(PhotoProcessing.Check.TOO_LARGE, PhotoProcessing.check(12_000, 9_000))
        assertEquals(PhotoProcessing.Check.TOO_LARGE, PhotoProcessing.check(20_000, 5_001))
    }

    @Test
    fun aPanoramaIsRefusedWhenWhatIsKeptOfItWouldBeASliver() {
        assertEquals(PhotoProcessing.Check.OK, PhotoProcessing.check(20_000, 64), "its header alone is fine")
        assertEquals(PhotoProcessing.Check.TOO_SMALL, PhotoProcessing.checkCrop(20_000, 64))
        assertEquals(PhotoProcessing.Check.OK, PhotoProcessing.checkCrop(20_000, 400))
        assertEquals(PhotoProcessing.Check.OK, PhotoProcessing.checkCrop(256, 256))
        assertEquals(PhotoProcessing.Check.TOO_SMALL, PhotoProcessing.checkCrop(200, 900), "a narrow portrait keeps a 200 px square")
    }

    @Test
    fun theDecodeSampleSizeFollowsTheCropAndCapsTheMemory() {
        // a long panorama keeps its full height: sampled for the crop, not for the whole width
        assertEquals(1, PhotoProcessing.decodeSampleSize(20_000, 450))
        // a 100 megapixel square is decoded at most 16 megapixels at once
        val s = PhotoProcessing.decodeSampleSize(10_000, 10_000)
        assertTrue((10_000L / s) * (10_000L / s) <= PhotoProcessing.MAX_DECODE_PIXELS, "sample $s")
    }

    @Test
    fun theSampleSizeKeepsTheLongSideAtLeastTheTarget() {
        assertEquals(1, PhotoProcessing.sampleSize(1000, 800))
        assertEquals(1, PhotoProcessing.sampleSize(2000, 1500))
        assertEquals(2, PhotoProcessing.sampleSize(4000, 3000))
        assertEquals(8, PhotoProcessing.sampleSize(12_000, 9_000))
        for (w in listOf(1200, 3000, 4032, 8000, 19_000)) {
            val s = PhotoProcessing.sampleSize(w, w / 2)
            assertTrue(w / s >= PhotoProcessing.TARGET_LONG && w / (s * 2) < PhotoProcessing.TARGET_LONG, "$w -> $s")
        }
    }

    @Test
    fun aPortraitPhotoIsCroppedToASquareInItsMiddleAndAPanoramaToTheWidestShape() {
        assertContentEquals(intArrayOf(0, 250, 1000, 1000), PhotoProcessing.cropRect(1000, 1500))
        assertContentEquals(intArrayOf(0, 0, 1600, 1000), PhotoProcessing.cropRect(1600, 1000))
        assertContentEquals(intArrayOf(800, 0, 2400, 1000), PhotoProcessing.cropRect(4000, 1000))
    }

    @Test
    fun theStoredCopyIsSmallAndNeverEnlarged() {
        assertContentEquals(intArrayOf(1080, 675), PhotoProcessing.scaledSize(1600, 1000))
        assertContentEquals(intArrayOf(1080, 1080), PhotoProcessing.scaledSize(3000, 3000))
        assertContentEquals(intArrayOf(500, 300), PhotoProcessing.scaledSize(500, 300))
    }

    @Test
    fun theBlurSoftensAnEdgeAndKeepsAFlatAreaAsItIs() {
        val w = 20
        val h = 4
        val px = IntArray(w * h) { i -> if (i % w < 10) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        PhotoProcessing.boxBlur(px, w, h, 3)
        val mid = px[9] and 0xFF
        assertTrue(mid in 60..200, "the edge is soft: $mid")
        assertEquals(0, px[0] and 0xFF)
        assertEquals(255, px[w - 1] and 0xFF)
        assertTrue(px.all { (it ushr 24) == 0xFF }, "opaque")
        val flat = IntArray(64) { 0xFF336699.toInt() }
        PhotoProcessing.boxBlur(flat, 8, 8, 2)
        assertTrue(flat.all { it == 0xFF336699.toInt() })
    }

    @Test
    fun dimmingStaysWithinWhatTheContrastChecksAssume() {
        // a bright and a dark photo: the dim is worked out from the photo (see PhotoDim), the promise follows it
        for (avg in listOf(0xFFF0F0F0.toInt(), 0xFF303030.toInt())) for (d in listOf(PhotoLimits.MIN_DIM, 40, PhotoLimits.MAX_DIM)) {
            val photo = Backdrop.Photo("/p", 1, d, PhotoBlur.LIGHT, avg)
            val px = intArrayOf(0xFFFFFFFF.toInt(), 0xFF808080.toInt(), 0xFF000000.toInt())
            PhotoProcessing.dim(px, photo.keep)
            val brightest = (px[0] shr 16) and 0xFF
            val promised = photo.samples.maxOf { (it shr 16) and 0xFF }
            assertTrue(brightest <= promised, "dim $d: $brightest > $promised")
            assertEquals(0, px[2] and 0xFFFFFF)
        }
    }

    @Test
    fun strongerBlursDrawFromASmallerPicture() {
        assertEquals(1, PhotoProcessing.blurDownscale(PhotoBlur.LIGHT))
        assertTrue(PhotoProcessing.blurDownscale(PhotoBlur.MEDIUM) < PhotoProcessing.blurDownscale(PhotoBlur.STRONG))
    }
}
