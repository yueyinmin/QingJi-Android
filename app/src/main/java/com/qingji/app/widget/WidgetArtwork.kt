package com.qingji.app.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.LinearGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * V2.3：Glance 无 Canvas API，用 Android Canvas 在 App 进程生成 Bitmap，
 * 再经 ImageProvider(bitmap) 注入 RemoteViews。算法与 App 内 MiniBmiGauge / WaterCup 一致：
 * - BMI：四段半圆弧（15/18.5/24/28/35）+ 随 BMI 转动的指针 + 圆心点
 * - 水杯：直筒杯身 + 单圈椭圆杯口 + 左壁刻度 + 百分比胶囊
 * 均为静态帧（Glance 无动画框架），但形态/配色/角度连续，不是离散资源档。
 */
internal object WidgetArtwork {

    /** BMI 半圆仪表盘。size 单位 px；颜色为各主题 palette 的 ARGB Int。 */
    fun bmiGauge(
        bmi: Double,
        widthPx: Int,
        heightPx: Int,
        green: Int,
        warn: Int,
        danger: Int,
        needle: Int,
        track: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val hasData = bmi > 0.0
        val sweep = if (hasData) ((bmi.coerceIn(15.0, 35.0) - 15.0) / 20.0).toFloat() else 0f

        val stroke = (widthPx * 0.065f).coerceAtLeast(3f)       // ≈8dp @120dp
        val inset = stroke / 2f
        val arc = RectF(inset, inset, widthPx - inset, (heightPx - inset) * 2 - stroke)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.BUTT
        }

        // 四段：15~18.5 淡绿(30%) / 18.5~24 绿 / 24~28 橙 / 28~35 红
        val thin = Color.argb((Color.alpha(green) * 0.30f).toInt(), Color.red(green), Color.green(green), Color.blue(green))
        val parts = listOf(3.5f / 20f to thin, 5.5f / 20f to green, 4f / 20f to warn, 7f / 20f to danger)
        var start = 180f
        parts.forEach { (portion, color) ->
            paint.color = color
            canvas.drawArc(arc, start, 180f * portion, false, paint)
            start += 180f * portion
        }
        if (!hasData) {
            paint.color = track
            canvas.drawArc(arc, 180f, 180f, false, paint)
        }

        val cx = widthPx / 2f
        val cy = heightPx - inset
        val radius = arc.width() / 2 - stroke / 2
        if (hasData) {
            val angle = Math.toRadians((180f + 180f * sweep).toDouble())
            paint.color = needle
            paint.strokeWidth = (widthPx * 0.017f).coerceAtLeast(1.5f) // ≈2dp
            canvas.drawLine(cx, cy, (cx + radius * cos(angle)).toFloat(), (cy + radius * sin(angle)).toFloat(), paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = needle
        canvas.drawCircle(cx, cy, (widthPx * 0.025f).coerceAtLeast(2f), paint)
        return bmp
    }

    /**
     * 小组件水杯几何（纯数学，可单测）：预览改版口径——
     * 杯身比 Bitmap 窄、左右留边，刻度在杯外左侧；胶囊预留整颗头顶空间，
     * 满水时胶囊+尖角整颗在杯口上方不裁、不扎进水里；低水位胶囊浮在水面上方。
     */
    internal data class WaterCupGeometry(
        val stroke: Float,
        val mouth: Float,
        val top: Float,
        val bottom: Float,
        val centerX: Float,
        val half: Float,
        val bottomHalf: Float,
        val radius: Float,
        val inset: Float,
        val innerHalf: Float,
        val innerBottom: Float,
        val waterTop: Float,
        val capsuleWidth: Float,
        val capsuleHeight: Float,
        val capsuleCenterY: Float,
        val pointer: Float,
        val tickStartX: Float,
        val tickEndX: Float
    ) {
        val mouthTop: Float get() = top - mouth / 2f
        val capsuleTop: Float get() = capsuleCenterY - capsuleHeight / 2f
        val capsuleBottom: Float get() = capsuleCenterY + capsuleHeight / 2f
        val pointerTipY: Float get() = capsuleBottom + pointer
        fun halfAt(y: Float): Float {
            val t = ((y - top) / (bottom - top).coerceAtLeast(1f)).coerceIn(0f, 1f)
            return half + (bottomHalf - half) * t
        }
    }

    internal fun waterCupGeometry(
        widthPx: Int,
        heightPx: Int,
        level: Float,
        percentTextWidthPx: Float,
        style: com.qingji.app.ui.components.WaterCupStyle =
            com.qingji.app.ui.components.WaterCupStyle.TRAPEZOID
    ): WaterCupGeometry {
        val w = widthPx.toFloat()
        val safe = level.coerceIn(0f, 1f)
        val stroke = (w * 0.017f).coerceAtLeast(2.2f)
        val mouth = w * 0.17f
        val capsuleHeight = w * 0.29f
        val pointer = w * 0.05f
        // 胶囊整颗 + 尖角 + 间隙都预留在杯口上方，满水不裁也不压杯口
        val headroom = capsuleHeight + pointer + w * 0.035f
        val top = headroom + mouth / 2f + stroke
        val bottom = heightPx - stroke * 1.5f
        val centerX = w / 2f
        // 杯身收窄：左右留边给杯外刻度和描边，不再是一整块贴边蓝矩形
        val half = w * 0.405f
        val bottomHalf = if (style == com.qingji.app.ui.components.WaterCupStyle.TRAPEZOID) half * 0.68f else half
        val radius = w * 0.14f
        val inset = w * 0.045f
        val innerHalf = half - inset
        val innerBottom = bottom - inset * 1.1f
        // 满水水面停在杯口椭圆下沿附近，椭圆杯口仍看得见，不被水体盖住
        val waterTop = maxOf(bottom - (bottom - top) * safe, top + mouth * 0.18f)
            .coerceAtMost(innerBottom)
        val capsuleWidth = (percentTextWidthPx + w * 0.20f).coerceAtMost(w * 0.92f)
        // 尖角指向水面；接近满水时平滑抬到杯口上方，尖角贴杯口而不是扎进水里
        val mouthTop = top - mouth / 2f
        val blend = ((safe - 0.85f) / 0.15f).coerceIn(0f, 1f)
        val smooth = blend * blend * (3f - 2f * blend)
        val pointerTip = (waterTop - w * 0.015f) * (1f - smooth) + mouthTop * smooth
        val capsuleCenterY = (pointerTip - pointer - capsuleHeight / 2f)
            .coerceIn(capsuleHeight / 2f + stroke * 0.5f, bottom - capsuleHeight / 2f - pointer)
        return WaterCupGeometry(
            stroke = stroke, mouth = mouth, top = top, bottom = bottom,
            centerX = centerX, half = half, bottomHalf = bottomHalf, radius = radius, inset = inset,
            innerHalf = innerHalf, innerBottom = innerBottom, waterTop = waterTop,
            capsuleWidth = capsuleWidth, capsuleHeight = capsuleHeight,
            capsuleCenterY = capsuleCenterY, pointer = pointer,
            tickStartX = centerX - half - w * 0.075f,
            tickEndX = centerX - half - w * 0.025f
        )
    }

    /**
     * 直筒水杯（静态帧，与首页竞品式 WaterCup 同形态）。
     * outline/fill/surface 为颜色 Int（App MultiColor 固定语义色，不随主题）。
     * level 0..1（>1 时百分比照实显示、水位钳制）；杯壁竖直、单圈椭圆杯口、
     * 水体内缩留玻璃白边、纵向渐变+静态水面线、杯外左刻度、百分比胶囊。
     * Glance 无连续动画，故无气泡、无波浪动画，只留静态水面与收窄反光条。
     */
    fun waterCup(
        widthPx: Int,
        heightPx: Int,
        level: Float,
        outline: Int,
        fill: Int,
        surface: Int,
        cupStyle: com.qingji.app.ui.components.WaterCupStyle =
            com.qingji.app.ui.components.WaterCupStyle.TRAPEZOID
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val safe = level.coerceIn(0f, 1f)
        val percentText = "${(level.coerceAtLeast(0f) * 100f).toInt()}%"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            // 百分比文字用 fill 压深一档，与首页水蓝同系但在白胶囊上可读
            color = Color.rgb(
                (Color.red(fill) * 0.62f).toInt(),
                (Color.green(fill) * 0.72f).toInt(),
                (Color.blue(fill) * 0.82f).toInt()
            )
            textSize = widthPx * 0.175f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val g = waterCupGeometry(widthPx, heightPx, level, textPaint.measureText(percentText), cupStyle)
        val cx = g.centerX
        val innerRadius = (g.radius - g.inset * 0.5f).coerceAtLeast(2f)

        fun cupPath(hTop: Float, hBottom: Float, b: Float, r: Float) = Path().apply {
            moveTo(cx - hTop, g.top)
            lineTo(cx + hTop, g.top)
            lineTo(cx + hBottom, b - r)
            quadTo(cx + hBottom, b, cx + hBottom - r, b)
            lineTo(cx - hBottom + r, b)
            quadTo(cx - hBottom, b, cx - hBottom, b - r)
            close()
        }

        canvas.save()
        canvas.clipPath(cupPath(g.innerHalf, g.bottomHalf - g.inset, g.innerBottom, innerRadius))
        if (safe > 0.02f) {
            // 静态水面：一条轻微正弦线（不动画），水体纵向渐变与首页一致（面浅底深）
            fun wavePath(yTop: Float, amplitude: Float, phase: Float): Path {
                val path = Path()
                val wavelength = widthPx * 0.72f
                val steps = 24
                val halfAtSurface = (g.halfAt(yTop) - g.inset).coerceAtLeast(1f)
                for (i in 0..steps) {
                    val x = cx - halfAtSurface + halfAtSurface * 2f * i / steps
                    val y = yTop + amplitude *
                        sin(2.0 * PI * (x - cx) / wavelength + phase).toFloat()
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.lineTo(cx + g.bottomHalf - g.inset, g.innerBottom)
                path.lineTo(cx - g.bottomHalf + g.inset, g.innerBottom)
                path.close()
                return path
            }
            val backPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = Color.argb(70, Color.red(surface), Color.green(surface), Color.blue(surface))
            }
            canvas.drawPath(wavePath(g.waterTop - widthPx * 0.018f, widthPx * 0.014f, 1.4f), backPaint)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                shader = LinearGradient(
                    0f, g.waterTop, 0f, g.innerBottom,
                    intArrayOf(
                        Color.argb(184, Color.red(surface), Color.green(surface), Color.blue(surface)),
                        fill,
                        Color.argb(240, Color.red(fill), Color.green(fill), Color.blue(fill))
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawPath(wavePath(g.waterTop, widthPx * 0.011f, 0f), fillPaint)
            // 水面线：静态帧也有一条明确水面，不是一整块平蓝
            val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.argb(215, Color.red(surface), Color.green(surface), Color.blue(surface))
                strokeWidth = g.stroke * 0.9f
                strokeCap = Paint.Cap.ROUND
            }
            val surfacePath = Path()
            val wavelength = widthPx * 0.72f
            val halfAtSurface = (g.halfAt(g.waterTop) - g.inset).coerceAtLeast(1f)
            for (i in 0..24) {
                val x = cx - halfAtSurface + halfAtSurface * 2f * i / 24
                val y = g.waterTop + widthPx * 0.011f *
                    sin(2.0 * PI * (x - cx) / wavelength).toFloat()
                if (i == 0) surfacePath.moveTo(x, y) else surfacePath.lineTo(x, y)
            }
            canvas.drawPath(surfacePath, surfacePaint)
            // 水内柔和竖反光（卡通玻璃质感 B 版，与首页 WaterCup 同口径）：
            // 宽淡光晕打底 + 窄亮芯纵向渐变，只在水里出现。
            val reflLeft = cx - g.innerHalf + widthPx * 0.09f
            val reflWidth = widthPx * 0.07f
            val reflTop = maxOf(g.top + g.mouth * 0.55f, g.waterTop + heightPx * 0.03f)
            val reflBottom = g.innerBottom - heightPx * 0.022f
            if (reflBottom > reflTop + heightPx * 0.05f) {
                val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL; color = Color.argb(26, 255, 255, 255)
                }
                canvas.drawRoundRect(
                    RectF(reflLeft - reflWidth * 0.5f, reflTop, reflLeft + reflWidth * 1.5f, reflBottom),
                    reflWidth, reflWidth, haloPaint
                )
                val reflPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = LinearGradient(
                        0f, reflTop, 0f, reflBottom,
                        intArrayOf(
                            Color.argb(87, 255, 255, 255),
                            Color.argb(41, 255, 255, 255),
                            Color.argb(15, 255, 255, 255)
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(
                    RectF(reflLeft, reflTop, reflLeft + reflWidth, reflBottom),
                    reflWidth / 2f, reflWidth / 2f, reflPaint
                )
            }
        }
        canvas.restore()

        // 杯外左侧短刻度：画在玻璃白边外，不再埋进水里看不见
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = outline; strokeWidth = g.stroke * 0.85f
            alpha = 175; strokeCap = Paint.Cap.ROUND
        }
        listOf(0.20f, 0.35f, 0.50f, 0.65f, 0.80f).forEach { fraction ->
            val y = g.bottom - (g.bottom - g.top) * fraction
            val tickEnd = cx - g.halfAt(y) - widthPx * 0.025f
            canvas.drawLine(tickEnd - widthPx * 0.05f, y, tickEnd, y, tickPaint)
        }

        // 单圈椭圆杯口（无内圈）+ 杯壁细描边（B 版与首页同步收细一档，
        // alpha 不降，小尺寸仍看得清杯形；刻度/胶囊描边不变）
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = outline; strokeWidth = g.stroke * 0.78f
        }
        outlinePaint.alpha = 195
        canvas.drawOval(RectF(cx - g.half, g.top - g.mouth / 2, cx + g.half, g.top + g.mouth / 2), outlinePaint)
        outlinePaint.alpha = 215
        val wall = Path().apply {
            moveTo(cx - g.half, g.top)
            lineTo(cx - g.bottomHalf, g.bottom - g.radius)
            quadTo(cx - g.bottomHalf, g.bottom, cx - g.bottomHalf + g.radius, g.bottom)
            lineTo(cx + g.bottomHalf - g.radius, g.bottom)
            quadTo(cx + g.bottomHalf, g.bottom, cx + g.bottomHalf, g.bottom - g.radius)
            lineTo(cx + g.half, g.top)
        }
        canvas.drawPath(wall, outlinePaint)

        // 百分比胶囊：浮在水面上方；满水时整颗在杯口上方，尖角贴杯口
        val capsuleRect = RectF(
            cx - g.capsuleWidth / 2f, g.capsuleTop,
            cx + g.capsuleWidth / 2f, g.capsuleBottom
        )
        val capsuleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL; color = Color.argb(238, 255, 255, 255)
        }
        val pointerPath = Path().apply {
            moveTo(cx - widthPx * 0.045f, capsuleRect.bottom - 1f)
            lineTo(cx + widthPx * 0.045f, capsuleRect.bottom - 1f)
            lineTo(cx, capsuleRect.bottom + g.pointer)
            close()
        }
        canvas.drawPath(pointerPath, capsuleFill)
        canvas.drawRoundRect(capsuleRect, g.capsuleHeight * 0.42f, g.capsuleHeight * 0.42f, capsuleFill)
        val capsuleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = surface; strokeWidth = g.stroke
            alpha = 230
        }
        canvas.drawRoundRect(capsuleRect, g.capsuleHeight * 0.42f, g.capsuleHeight * 0.42f, capsuleStroke)
        val baseline = g.capsuleCenterY - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(percentText, cx, baseline, textPaint)
        return bmp
    }

}
