package com.qingji.app.ui.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        // 回归：已拍 2 张时长说明把托盘右侧开始识别挤没；说明只留张数并占剩余宽。
        assertTrue(screen.contains("s(\"已拍 \") + photos.size + s(\" 张\")"))
        assertTrue(!screen.contains("还可拍"))
        assertTrue(!screen.contains("多角度或每道菜一张都行"))
        assertTrue(screen.contains("modifier = Modifier.weight(1f)"))
        assertTrue(screen.contains("vm.submitImageTask("))
        val builder = read("src/main/java/com/qingji/app/domain/RecognitionRequestBuilder.kt")
        assertTrue(builder.contains("不要把同一道菜在不同照片里重复计数"))
        assertTrue(builder.contains("eaten_grams"))
        assertTrue(builder.contains("每道菜一张特写"))
        assertTrue(builder.contains("source_image_index"))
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

    @Test
    fun `条码帧亮度按旋转角转正`() {
        // 2x3 横躺帧转 90 度应成 3x2，内容逐点对应。
        val data = byteArrayOf(1, 2, 3, 4, 5, 6)
        val (out90, w90, h90) = InAppCameraRules.rotateLuminance(data, 3, 2, 90)
        assertEquals(2, w90); assertEquals(3, h90)
        assertTrue(out90.contentEquals(byteArrayOf(4, 1, 5, 2, 6, 3)))
        val (out270, w270, h270) = InAppCameraRules.rotateLuminance(data, 3, 2, 270)
        assertEquals(2, w270); assertEquals(3, h270)
        assertTrue(out270.contentEquals(byteArrayOf(3, 6, 2, 5, 1, 4)))
        val (out0, w0, h0) = InAppCameraRules.rotateLuminance(data, 3, 2, 0)
        assertEquals(3, w0); assertEquals(2, h0)
        assertTrue(out0.contentEquals(data))
    }

    @Test
    fun `相机窗口满屏去暗幕且条码本地实时解码`() {
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val screen = read("src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        // 回归：Dialog 窗口 wrap 高度被状态栏顶偏，顶部灰底、底部快门被裁。
        assertTrue(screen.contains("WindowManager.LayoutParams.MATCH_PARENT"))
        assertTrue(screen.contains("FLAG_DIM_BEHIND"))
        assertTrue(screen.contains("setDecorFitsSystemWindows(it, false)"))
        // 条码本地实时解码，不走 AI、不靠按快门拍静态图。
        assertTrue(screen.contains("barcodeMode = scanMode == ScanMode.BARCODE"))
        assertTrue(screen.contains("onBarcodeDetected"))
        val camera = read("src/main/java/com/qingji/app/ui/components/InAppCamera.kt")
        assertTrue(camera.contains("ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST"))
        assertTrue(camera.contains("decodeBarcodeFrame"))
        assertTrue(camera.contains("rotationDegrees"))
        // 静态图（相册）解码先按 EXIF 转正再喂 ZXing。
        val recorder = read("src/main/java/com/qingji/app/data/remote/ImageRecorder.kt")
        assertTrue(recorder.contains("applyExifOrientation"))
    }

    @Test
    fun `取景竞品式三段黑区圆角卡状态栏同色`() {
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val camera = read("src/main/java/com/qingji/app/ui/components/InAppCamera.kt")
        // 回归：取景铺到状态栏底下没铺满，顶部露灰/白、底部快门被裁。
        // 改竞品式：顶部黑区 + 圆角取景卡 + 底部黑区，控件落在黑区不遮取景。
        assertTrue(camera.contains("clip(RoundedCornerShape(24.dp))"))
        assertTrue(camera.contains("statusTop + 103.dp"))
        assertTrue(camera.contains("navBottom + 166.dp"))
        val screen = read("src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        // 状态栏与顶部黑区同为黑色，不再透明露底。
        assertTrue(screen.contains("it.statusBarColor = android.graphics.Color.BLACK"))
        assertTrue(screen.contains("it.navigationBarColor = android.graphics.Color.BLACK"))
        assertTrue(!screen.contains("statusBarColor = android.graphics.Color.TRANSPARENT"))
        // 真机回归：只设 MATCH_PARENT+statusBarColor 时窗口仍被状态栏顶偏，
        // 顶部露白、底部快门被裁。必须 FLAG_LAYOUT_IN_SCREEN 占满整屏，
        // 且窗口属性一次原子写入、只在进入时设一次。
        assertTrue(screen.contains("FLAG_LAYOUT_IN_SCREEN"))
        assertTrue(screen.contains("FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS"))
        assertTrue(screen.contains("FLAG_TRANSLUCENT_STATUS"))
        assertTrue(screen.contains("DisposableEffect(dialogView)"))
        assertTrue(!screen.contains("it.setLayout("))
        // 主题色只用选中态与开始识别；条码框白、快门保持白色。
        assertTrue(screen.contains("if (scanMode == mode) QingJiGreen"))
        assertTrue(screen.contains(".border(2.dp, Color.White, RoundedCornerShape(16.dp))"))
        assertTrue(screen.contains(".border(4.dp, Color.White, CircleShape)"))
        // 识别设置只留备注 + 深度识别，快捷词与重新识别共用一套组件。
        assertTrue(screen.contains("备注（可选）"))
        assertFalse(screen.contains("含盐量"))
        val meal = read("src/main/java/com/qingji/app/ui/screen/MealDetailScreen.kt")
        // 餐详情重新识别与识别设置共用同一套备注弹窗组件
        assertTrue(meal.contains("RecognitionSettingsSheet"))
        val sheet = read(
            "src/main/java/com/qingji/app/ui/components/RecognitionSettingsSheet.kt"
        )
        assertTrue(sheet.contains("备注（可选）"))
        assertFalse(sheet.contains("含盐量"))
        val params = read("src/main/java/com/qingji/app/ui/components/RecognitionParams.kt")
        assertTrue(params.contains("height(48.dp)"))
        // 待核对按预览 B：名字独占一行，估算与待核对合并成橙点小字，
        // 整行进核对、保存清标记后提示消失，右侧「修改」入口保留。
        assertTrue(meal.contains("needsVerify"))
        assertTrue(meal.contains("pressable { if (needsVerify) onVerify(log) else onEdit() }"))
        assertTrue(meal.contains("aiConfidence = null"))
        assertTrue(meal.contains("isAiEstimate && needsVerify -> s(\"AI 估算\") + \" · \" + s(\"待核对\")"))
        assertTrue(meal.contains("background(if (needsVerify) WarnOrange else TextSecondary)"))
        assertTrue(meal.contains("text = s(\"修改\")"))
        assertTrue(!meal.contains("text = s(\"估算\")"))
    }

    @Test
    fun `识别设置参数带入识别深度升档`() {
        val settings = com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings(
            note = "少放辣", deep = true, sugar = "偏高", oil = "正常", salt = "偏低",
            cooking = "炒", sauce = true, state = "熟的", noSideDishes = true, rinsed = true
        )
        val hint = settings.toHint()
        // 糖/油/盐等旧参数不再进提示词，只剩深度识别与备注
        listOf("深度识别", "备注：少放辣").forEach { assertTrue(hint.contains(it)) }
        listOf("含糖量", "含油量", "含盐量", "烹饪方式", "酱料", "食物状态")
            .forEach { assertFalse(hint.contains(it)) }
        // 全不选不进提示词；设置经补充描述进入请求文本。
        assertEquals("", com.qingji.app.domain.RecognitionRequestBuilder.RecognitionSettings().toHint())
        val text = com.qingji.app.domain.RecognitionRequestBuilder.visionText(
            com.qingji.app.domain.RecognitionRequestBuilder.Context(
                taskId = "t", date = "2026-12-15", mealType = "lunch", hint = hint
            )
        )
        assertTrue(text.contains("备注：少放辣"))
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val screen = read("src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        assertTrue(screen.contains("Icons.Filled.Settings"))
        // 阶段 1：设置快照随任务落库，执行器解码后 toHint + deep 升档
        assertTrue(screen.contains("settings = settings"))
        val executor = read("src/main/java/com/qingji/app/notify/RecognitionExecutor.kt")
        assertTrue(executor.contains("settings.toHint()"))
        assertTrue(executor.contains("deepRecognition = settings.deep"))
        // 深度识别升推理档：智谱 GLM low -> high（medium 不在官方取值内会报错），
        // MiniMax low -> medium，不是只改文案。
        val provider = read("src/main/java/com/qingji/app/data/remote/ai/OpenAiCompatibleProvider.kt")
        assertTrue(provider.contains("if (deepRecognition) \"high\" else \"low\""))
        assertTrue(provider.contains("if (deepRecognition) \"medium\" else \"low\""))
    }

    @Test
    fun `份量键盘按键无边界靠底色区分且能输多位`() {
        fun read(path: String) = listOf(File(path), File("app/$path")).first { it.exists() }.readText()
        val keypad = read("src/main/java/com/qingji/app/ui/components/NumericKeypadInput.kt")
        // 回归：按键 CardWhite 白底贴白抽屉，只剩数字浮着；无边界靠底色区分。
        assertTrue(keypad.contains("background(PageBackground, RoundedCornerShape(10.dp))"))
        // 份量抽屉形态：灰色键面保留、键高压矮、步进区不铺大青色块
        assertTrue(keypad.contains(".height(44.dp)"))
        assertTrue(!keypad.contains("background(QingJiGreenLight, RoundedCornerShape(Dimens.ItemCorner))"))
        assertTrue(!keypad.contains(".border("))
        // 回归：String 版每次重组新建 state，每位都被当全选首位替换，只能输 1-9。
        assertTrue(keypad.contains("var inner by remember"))
        assertTrue(keypad.contains("lastEmitted"))
    }

    @Test
    fun `按克多位与小数包数都能输`() {
        // 按克：160 三位连续输入不被逐位替换。
        var grams = com.qingji.app.domain.input.NumericInputState.of(100.0, 1.0, 3000.0, decimals = 1)
            .beginEdit()
        grams = grams.onDigit('1').onDigit('6').onDigit('0')
        assertEquals("160", grams.text)
        // 包数：0.5 / 0.3 这类小数能输（先 0 再小数点再 3）。
        var packs = com.qingji.app.domain.input.NumericInputState.of(1.0, 0.5, 100.0, decimals = 2)
            .beginEdit()
        packs = packs.onDigit('0').onDot().onDigit('3')
        assertEquals("0.3", packs.text)
        assertEquals(0.3, packs.value!!, 0.0001)
        // 步进能点到 0.5 包。
        val half = com.qingji.app.domain.input.NumericInputState.of(1.0, 0.5, 100.0, decimals = 2)
            .applyDelta(-0.5)
        assertEquals("0.5", half.text)
    }
}
