package com.qingji.app.domain.ai.persona

import kotlin.math.max
import kotlin.math.min

/**
 * v1.5.6 B3 自定义人物头像裁切的纯几何逻辑（无 Android 依赖，可单测）。
 *
 * 坐标模型：圆形取景框是边长 [viewport] 的正方形（显示像素）。
 * 图片按 [Transform.scale]（显示像素 / 源像素）缩放，图片中心相对
 * 取景框中心偏移 (offsetX, offsetY)（显示像素）。约束恒为：
 * 图片必须完全盖住取景框，圆形里看到的正方形区域就是最终头像，
 * 首页 / AI 页 / 设置预览共用裁出的同一文件，不再各裁各的。
 */
object PersonaImageCrop {

    /** 最大放大倍数（相对刚好盖满取景框的倍率），防糊到看不清还继续放大。 */
    const val MAX_ZOOM = 4f

    /** 裁出头像的边长上限（源图更小就不放大硬撑）。 */
    const val OUTPUT_MAX_EDGE = 512

    data class Transform(val scale: Float, val offsetX: Float, val offsetY: Float)

    /** 源图坐标系里的正方形裁切区（像素）。 */
    data class CropRect(val left: Int, val top: Int, val size: Int)

    /** 刚好盖满取景框的最小倍率（cover）。 */
    fun coverScale(imageWidth: Int, imageHeight: Int, viewport: Float): Float {
        if (imageWidth <= 0 || imageHeight <= 0 || viewport <= 0f) return 1f
        return max(viewport / imageWidth, viewport / imageHeight)
    }

    /** 初始状态：盖满取景框、居中。 */
    fun initial(imageWidth: Int, imageHeight: Int, viewport: Float): Transform =
        Transform(coverScale(imageWidth, imageHeight, viewport), 0f, 0f)

    /**
     * 把任意手势结果夹回合法范围：倍率在 [cover, cover×MAX_ZOOM]，
     * 偏移不许把图片边缘拖进取景框内（露白边）。
     */
    fun clamp(
        imageWidth: Int, imageHeight: Int, viewport: Float, transform: Transform
    ): Transform {
        if (imageWidth <= 0 || imageHeight <= 0 || viewport <= 0f) return transform
        val cover = coverScale(imageWidth, imageHeight, viewport)
        val scale = transform.scale.coerceIn(cover, cover * MAX_ZOOM)
        val maxOffsetX = max(0f, (imageWidth * scale - viewport) / 2f)
        val maxOffsetY = max(0f, (imageHeight * scale - viewport) / 2f)
        return Transform(
            scale = scale,
            offsetX = transform.offsetX.coerceIn(-maxOffsetX, maxOffsetX),
            offsetY = transform.offsetY.coerceIn(-maxOffsetY, maxOffsetY)
        )
    }

    /** 当前变换下取景框对应的源图正方形区域，恒在源图内。 */
    fun sourceRect(
        imageWidth: Int, imageHeight: Int, viewport: Float, transform: Transform
    ): CropRect {
        val t = clamp(imageWidth, imageHeight, viewport, transform)
        val size = min(
            min(imageWidth, imageHeight),
            max(1, (viewport / t.scale).toInt())
        )
        // 取景框左上角在源图中的位置：图片中心对齐取景框中心 + 偏移
        val left = (imageWidth / 2f - (viewport / 2f + t.offsetX) / t.scale)
            .toInt().coerceIn(0, max(0, imageWidth - size))
        val top = (imageHeight / 2f - (viewport / 2f + t.offsetY) / t.scale)
            .toInt().coerceIn(0, max(0, imageHeight - size))
        return CropRect(left, top, size)
    }

    /** 输出边长：裁切区边长封顶 [OUTPUT_MAX_EDGE]，小图不放大。 */
    fun outputEdge(cropSize: Int): Int = min(max(1, cropSize), OUTPUT_MAX_EDGE)
}
