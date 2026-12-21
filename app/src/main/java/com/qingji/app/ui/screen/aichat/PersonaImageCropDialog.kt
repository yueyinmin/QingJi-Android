package com.qingji.app.ui.screen.aichat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.domain.ai.persona.PersonaImageCrop
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.SurfaceDialog
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.theme.pressable
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * v1.5.6 B3 自定义人物头像裁切：圆形取景、拖动平移、双指缩放。
 *
 * 源图已由页面走 ImageRecorder 压缩链路（长边 1024、JPEG 重编码去
 * EXIF、方向烘焙进像素），这里只做几何裁切，不引裁切库——手势用
 * Compose foundation 的 detectTransformGestures，几何约束在
 * PersonaImageCrop（纯逻辑单测）。确认产出正方形 JPEG 字节，
 * 首页 / AI 页 / 设置预览共用这同一份裁切结果；取消不改原图。
 * 弹窗实心（SurfaceDialog），不吃毛玻璃开关。
 */
@Composable
fun PersonaImageCropDialog(
    sourcePath: String,
    onConfirm: (jpegBytes: ByteArray) -> Unit,
    onCancel: () -> Unit
) {
    val bitmap = remember(sourcePath) {
        runCatching { BitmapFactory.decodeFile(sourcePath) }.getOrNull()
    }
    var error by remember { mutableStateOf<String?>(null) }
    val viewportDp = 280.dp
    val viewportPx = with(LocalDensity.current) { viewportDp.toPx() }
    var transform by remember(sourcePath, bitmap) {
        mutableStateOf(
            if (bitmap != null) {
                PersonaImageCrop.initial(bitmap.width, bitmap.height, viewportPx)
            } else {
                PersonaImageCrop.Transform(1f, 0f, 0f)
            }
        )
    }

    AlertDialog(
        containerColor = SurfaceDialog,
        onDismissRequest = onCancel,
        title = { Text(s("裁切人物图片")) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (bitmap == null) {
                    Text(
                        s("这张图片打不开，换一张试试"),
                        fontSize = 13.sp, color = DangerRed
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(viewportDp)
                            .clip(CircleShape)
                            .background(QingJiGreenLight)
                            .pointerInput(bitmap) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    transform = PersonaImageCrop.clamp(
                                        bitmap.width, bitmap.height, viewportPx,
                                        PersonaImageCrop.Transform(
                                            scale = transform.scale * zoom,
                                            offsetX = transform.offsetX + pan.x,
                                            offsetY = transform.offsetY + pan.y
                                        )
                                    )
                                }
                            }
                    ) {
                        Canvas(modifier = Modifier.size(viewportDp)) {
                            val rect = PersonaImageCrop.sourceRect(
                                bitmap.width, bitmap.height, viewportPx, transform
                            )
                            drawImage(
                                image = bitmap.asImageBitmap(),
                                srcOffset = IntOffset(rect.left, rect.top),
                                srcSize = IntSize(rect.size, rect.size),
                                dstSize = IntSize(
                                    viewportPx.toInt(), viewportPx.toInt()
                                )
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        s("拖动调整位置，双指缩放；圆里看到的就是头像样子"),
                        fontSize = 12.sp, color = TextSecondary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        s("重置"),
                        fontSize = 12.sp, color = QingJiGreenDark,
                        modifier = Modifier
                            .pressable {
                                transform = PersonaImageCrop.initial(
                                    bitmap.width, bitmap.height, viewportPx
                                )
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                error?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, fontSize = 12.sp, color = DangerRed)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = bitmap != null,
                onClick = {
                    val source = bitmap ?: return@TextButton
                    runCatching {
                        cropToJpeg(source, viewportPx, transform)
                    }.onSuccess { bytes ->
                        if (bytes.isEmpty()) {
                            error = sNow("裁切失败，换一张图片试试")
                        } else {
                            onConfirm(bytes)
                        }
                    }.onFailure { e ->
                        com.qingji.app.util.AppErrorLog.record(
                            "AI管家/人物图片裁切", e.message, e
                        )
                        error = sNow("裁切失败，换一张图片试试")
                    }
                }
            ) { Text(s("用这张")) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(s("取消")) }
        }
    )
}

/**
 * 按当前变换裁正方形并编码 JPEG。源图已去 EXIF，裁切重编码同样
 * 不带 EXIF；边长封顶 PersonaImageCrop.OUTPUT_MAX_EDGE，小图不放大。
 */
private fun cropToJpeg(
    source: Bitmap,
    viewportPx: Float,
    transform: PersonaImageCrop.Transform
): ByteArray {
    val rect = PersonaImageCrop.sourceRect(
        source.width, source.height, viewportPx, transform
    )
    val cropped = Bitmap.createBitmap(source, rect.left, rect.top, rect.size, rect.size)
    val edge = PersonaImageCrop.outputEdge(rect.size)
    val scaled = if (edge == rect.size) {
        cropped
    } else {
        Bitmap.createScaledBitmap(cropped, edge, edge, true)
    }
    return try {
        ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    } finally {
        if (scaled !== cropped) scaled.recycle()
        cropped.recycle()
    }
}

/** 裁切源图/预览图都是 cache 里的临时文件，用完删，不留孤儿。 */
internal fun deletePersonaTempFile(path: String) {
    if (path.isBlank()) return
    runCatching { File(path).takeIf { it.exists() }?.delete() }
}
