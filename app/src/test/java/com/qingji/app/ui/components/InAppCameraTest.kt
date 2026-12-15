package com.qingji.app.ui.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import com.qingji.app.data.remote.ImageRecorder
import java.io.File

class InAppCameraTest {
    @Test
    fun `闪光灯两档切换`() {
        assertEquals(
            ImageCapture.FLASH_MODE_ON,
            InAppCameraRules.nextFlashMode(ImageCapture.FLASH_MODE_OFF)
        )
        assertEquals(
            ImageCapture.FLASH_MODE_OFF,
            InAppCameraRules.nextFlashMode(ImageCapture.FLASH_MODE_ON)
        )
    }

    @Test
    fun `翻转镜头目标不存在时保持当前`() {
        assertEquals(
            CameraSelector.LENS_FACING_FRONT,
            InAppCameraRules.toggledLens(CameraSelector.LENS_FACING_BACK, hasFront = true, hasBack = true)
        )
        assertEquals(
            CameraSelector.LENS_FACING_BACK,
            InAppCameraRules.toggledLens(CameraSelector.LENS_FACING_BACK, hasFront = false, hasBack = true)
        )
        assertEquals(
            CameraSelector.LENS_FACING_FRONT,
            InAppCameraRules.toggledLens(CameraSelector.LENS_FACING_FRONT, hasFront = true, hasBack = false)
        )
    }

    @Test
    fun `拍照识别走应用内相机不跳系统相机且权限按需`() {
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val screen = read("src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        // 回归：曾用 TakePicture 跳系统相机，用户明确要求应用内拍照。
        assertTrue(!screen.contains("ActivityResultContracts.TakePicture"))
        assertTrue(screen.contains("InAppCamera("))
        // 权限按需：先说明用途再申请，不授权有相册降级。
        assertTrue(screen.contains("PermissionRationaleDialog("))
        assertTrue(screen.contains("android.Manifest.permission.CAMERA"))
        assertTrue(screen.contains("pickImage.launch"))
        val manifest = read("src/main/AndroidManifest.xml")
        assertTrue(manifest.contains("android.permission.CAMERA"))
        assertTrue(manifest.contains("android.hardware.camera\" android:required=\"false\""))
    }

    @Test
    fun `相机图直接走文件不等绕行且等落盘完整`() {
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val screen = read("src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        // 回归：相机文件绕 FileProvider Uri 复制后报「打不开这张图片」，预览却能显示。
        assertTrue(screen.contains("handleFile(file)"))
        assertTrue(!screen.contains("handleUri(ImageRecorder.uriFor"))
        assertTrue(screen.contains("awaitStableFile"))
        val recorder = read("src/main/java/com/qingji/app/data/remote/ImageRecorder.kt")
        // BitmapFactory 解不了的 HEIF/Ultra HDR 走 ImageDecoder 兜底，相册同类一并覆盖。
        assertTrue(recorder.contains("decodeViaImageDecoder"))
    }

    @Test
    fun `扫描最多三张饭前饭后两张`() {
        assertTrue(InAppCameraRules.canAddPhoto(2, beforeAfter = false))
        assertTrue(!InAppCameraRules.canAddPhoto(3, beforeAfter = false))
        assertTrue(InAppCameraRules.canAddPhoto(1, beforeAfter = true))
        assertTrue(!InAppCameraRules.canAddPhoto(2, beforeAfter = true))
    }

    @Test
    fun `扫描直进全屏相机且模式齐全`() {
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val screen = read("src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        // 直进相机、顶部餐次、底部三模式、缩略图可删、开始识别走多图。
        assertTrue(screen.contains("mutableStateOf(initiallyGranted)"))
        assertTrue(screen.contains("MealRules.ALL.forEach"))
        assertTrue(screen.contains("ScanMode.BEFORE_AFTER"))
        assertTrue(screen.contains("ScanMode.BARCODE"))
        assertTrue(screen.contains("photos.removeAt(index)"))
        assertTrue(screen.contains("vm.recognize(images"))
        val builder = read("src/main/java/com/qingji/app/domain/RecognitionRequestBuilder.kt")
        assertTrue(builder.contains("不要把同一道菜在不同照片里重复计数"))
        assertTrue(builder.contains("只估算实际吃掉的差量"))
    }

    @Test
    fun `相机沉浸状态栏图标按钮空托盘隐藏有历史`() {
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val screen = read("src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        // 状态栏透明白字、全屏 Dialog 盖住 Scaffold 内边距
        assertTrue(screen.contains("decorFitsSystemWindows = false"))
        assertTrue(screen.contains("isAppearanceLightStatusBars = false"))
        // 相机按钮用图标不用文字
        assertTrue(screen.contains("Icons.Filled.Close"))
        assertTrue(screen.contains("Icons.Filled.History"))
        assertTrue(screen.contains("Icons.Filled.FlashOn"))
        assertTrue(screen.contains("Icons.Filled.PhotoLibrary"))
        assertTrue(!screen.contains("ScanRoundButton"))
        // 没照片不摆空框托盘；历史抽屉只选已保存餐食照片
        assertTrue(screen.contains("photos.isNotEmpty() || pendingPhotos > 0"))
        assertTrue(screen.contains("vm.historyPhotos()"))
        assertTrue(screen.contains("添加到本次"))
    }

    @Test
    fun `等文件落盘完整才放行`() = runBlocking {
        val f = File.createTempFile("camera", ".jpg")
        try {
            f.writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(ImageRecorder.awaitStableFile(f, timeoutMs = 1000))
            val empty = File.createTempFile("camera_empty", ".jpg")
            try {
                assertTrue(!ImageRecorder.awaitStableFile(empty, timeoutMs = 300))
            } finally { empty.delete() }
        } finally { f.delete() }
    }
}
