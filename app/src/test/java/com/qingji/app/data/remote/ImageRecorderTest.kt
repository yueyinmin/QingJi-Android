package com.qingji.app.data.remote

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * 审计 P1-5：聊天发图/重试/视觉测试必须复用压缩链路——
 * 长边 1024、JPEG 重编码剥掉 EXIF（含 GPS），而不是原图全量直传。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ImageRecorderTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `EXIF方向全部映射为像素变换`() {
        assertEquals(
            ImageRecorder.OrientationTransform(0, false),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_NORMAL)
        )
        assertEquals(
            ImageRecorder.OrientationTransform(0, true),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        )
        assertEquals(
            ImageRecorder.OrientationTransform(180, false),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_ROTATE_180)
        )
        assertEquals(
            ImageRecorder.OrientationTransform(180, true),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_FLIP_VERTICAL)
        )
        assertEquals(
            ImageRecorder.OrientationTransform(270, true),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_TRANSPOSE)
        )
        assertEquals(
            ImageRecorder.OrientationTransform(90, false),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_ROTATE_90)
        )
        assertEquals(
            ImageRecorder.OrientationTransform(90, true),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_TRANSVERSE)
        )
        assertEquals(
            ImageRecorder.OrientationTransform(270, false),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_ROTATE_270)
        )
        // 未知/缺失方向按正常处理，不崩溃也不乱转
        assertEquals(
            ImageRecorder.OrientationTransform(0, false),
            ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_UNDEFINED)
        )
        assertTrue(ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_ROTATE_90).swapsDimensions)
        assertFalse(ImageRecorder.orientationTransform(ExifInterface.ORIENTATION_ROTATE_180).swapsDimensions)
    }

    /** 造一张带 EXIF APP1 段（含 GPS 字样标记）的 2000×1000 JPEG。 */
    private fun jpegWithExifMarker(): ByteArray {
        val bitmap = Bitmap.createBitmap(2000, 1000, Bitmap.Config.ARGB_8888)
        val jpeg = ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            out.toByteArray()
        }
        bitmap.recycle()
        assertTrue(jpeg.size > 2)
        assertEquals(0xFF.toByte(), jpeg[0])
        assertEquals(0xD8.toByte(), jpeg[1])
        val payload = "Exif\u0000\u0000GPSLatitude-31.2304-GPSLongitude-121.4737"
            .toByteArray(Charsets.US_ASCII)
        val segmentLength = payload.size + 2
        val withExif = ByteArrayOutputStream().apply {
            write(jpeg, 0, 2) // SOI
            write(0xFF); write(0xE1) // APP1
            write(segmentLength shr 8); write(segmentLength and 0xFF)
            write(payload)
            write(jpeg, 2, jpeg.size - 2)
        }.toByteArray()
        assertTrue(String(withExif, Charsets.US_ASCII).contains("GPSLatitude"))
        return withExif
    }

    @Test
    fun `压缩重编码剥掉EXIF且长边封顶1024`() = runBlocking {
        val source = File.createTempFile("chat-src", ".jpg").apply {
            writeBytes(jpegWithExifMarker())
            deleteOnExit()
        }

        val result = ImageRecorder.compressFileToBase64(app, source, archive = false)

        val image = result.getOrThrow()
        assertEquals(1024, image.width)
        assertEquals(512, image.height)
        // archive=false 不另存 food_ 图，路径为空
        assertEquals("", image.path)
        val bytes = Base64.decode(image.base64, Base64.NO_WRAP)
        assertEquals(bytes.size, image.bytes)
        val asText = String(bytes, Charsets.US_ASCII)
        assertFalse("重编码产物不得带 EXIF/GPS", asText.contains("Exif"))
        assertFalse("重编码产物不得带 EXIF/GPS", asText.contains("GPSLatitude"))
        // 产物是能正常解码的 JPEG，尺寸确实封顶
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        assertEquals(1024, bounds.outWidth)
        assertEquals(512, bounds.outHeight)
    }

    @Test
    fun `文件头签名白名单`() {
        assertTrue(ImageRecorder.hasSupportedImageSignature(
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertTrue(ImageRecorder.hasSupportedImageSignature(
            byteArrayOf(0x89.toByte()) + "PNG".toByteArray()))
        assertTrue(ImageRecorder.hasSupportedImageSignature("GIF89a".toByteArray()))
        assertTrue(ImageRecorder.hasSupportedImageSignature(
            "RIFF".toByteArray() + ByteArray(4) + "WEBP".toByteArray()))
        assertTrue(ImageRecorder.hasSupportedImageSignature(
            ByteArray(4) + "ftypheic".toByteArray()))
        assertFalse(ImageRecorder.hasSupportedImageSignature("not an image".toByteArray()))
        assertFalse(ImageRecorder.hasSupportedImageSignature(ByteArray(0)))
        assertFalse(ImageRecorder.hasSupportedImageSignature(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }

    @Test
    fun `非图片文件压缩失败而不是崩溃或直传原字节`() = runBlocking {
        val source = File.createTempFile("chat-bad", ".jpg").apply {
            writeBytes("not an image".toByteArray())
            deleteOnExit()
        }
        val result = ImageRecorder.compressFileToBase64(app, source, archive = false)
        assertTrue(result.isFailure)
    }
}
