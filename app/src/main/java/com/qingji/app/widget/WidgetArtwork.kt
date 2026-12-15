package com.qingji.app.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
     * 直筒水杯（静态帧，与首页竞品式 WaterCup 同形态）。
     * outline/fill/surface 为颜色 Int（App MultiColor 固定语义色，不随主题）。
     * level 0..1；杯壁竖直、单圈椭圆杯口、水体内缩留玻璃白边、
     * 左壁短刻度、百分比胶囊浮在水面上方。
     */
    fun waterCup(
        widthPx: Int,
        heightPx: Int,
        level: Float,
        outline: Int,
        fill: Int,
        surface: Int,
        bubbleTint: Int
    ): Bitmap {
        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val safe = level.coerceIn(0f, 1f)
        val stroke = (widthPx * 0.014f).coerceAtLeast(1f)
        val mouth = widthPx * 0.19f
        val top = mouth / 2 + stroke
        val bottom = heightPx - stroke * 2
        val cx = widthPx / 2f
        val half = widthPx / 2f - stroke
        val radius = widthPx * 0.15f
        val inset = widthPx * 0.045f
        val innerHalf = half - inset
        val innerBottom = bottom - inset * 0.8f
        val innerRadius = (radius - inset * 0.5f).coerceAtLeast(2f)

        fun cupPath(h: Float, b: Float, r: Float) = Path().apply {
            moveTo(cx - h, top)
            lineTo(cx + h, top)
            lineTo(cx + h, b - r)
            quadTo(cx + h, b, cx + h - r, b)
            lineTo(cx - h + r, b)
            quadTo(cx - h, b, cx - h, b - r)
            close()
        }

        val waterTop = bottom - (bottom - top) * safe
        canvas.save()
        canvas.clipPath(cupPath(innerHalf, innerBottom, innerRadius))
        if (safe > 0.02f) {
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = fill }
            canvas.drawRect(cx - innerHalf, waterTop, cx + innerHalf, innerBottom, fillPaint)
            // 水内竖直反光条
            val reflPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL; color = Color.argb(76, 255, 255, 255)
            }
            val reflLeft = cx - innerHalf + widthPx * 0.10f
            val reflWidth = widthPx * 0.11f
            val reflTop = maxOf(top + mouth * 0.55f, waterTop + heightPx * 0.035f)
            val reflBottom = innerBottom - heightPx * 0.025f
            if (reflBottom > reflTop + heightPx * 0.05f) {
                canvas.drawRoundRect(
                    RectF(reflLeft, reflTop, reflLeft + reflWidth, reflBottom),
                    reflWidth / 2f, reflWidth / 2f, reflPaint
                )
            }
            // 稀疏不均匀气泡（静态帧固定位置）
            val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL; color = bubbleTint; alpha = 130
            }
            listOf(
                0.62f to 0.78f, 0.38f to 0.88f, 0.70f to 0.62f, 0.30f to 0.70f
            ).forEachIndexed { i, (xr, yr) ->
                val y = top + (bottom - top) * yr
                if (y > waterTop + heightPx * 0.04f) {
                    canvas.drawCircle(cx - innerHalf + innerHalf * 2 * xr, y, widthPx * (0.018f + i * 0.006f), bubblePaint)
                }
            }
        }
        canvas.restore()

        // 左壁短刻度
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = outline; strokeWidth = stroke
            alpha = 115; strokeCap = Paint.Cap.ROUND
        }
        listOf(0.20f, 0.35f, 0.50f, 0.65f, 0.80f).forEach { fraction ->
            val y = bottom - (bottom - top) * fraction
            val startX = cx - half + stroke * 2.2f
            canvas.drawLine(startX, y, startX + widthPx * 0.09f, y, tickPaint)
        }

        // 单圈椭圆杯口（无内圈）+ 直筒杯壁
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = outline; strokeWidth = stroke
        }
        outlinePaint.alpha = 140
        canvas.drawOval(RectF(cx - half, top - mouth / 2, cx + half, top + mouth / 2), outlinePaint)
        outlinePaint.alpha = 166
        val wall = Path().apply {
            moveTo(cx - half, top)
            lineTo(cx - half, bottom - radius)
            quadTo(cx - half, bottom, cx - half + radius, bottom)
            lineTo(cx + half - radius, bottom)
            quadTo(cx + half, bottom, cx + half, bottom - radius)
            lineTo(cx + half, top)
        }
        canvas.drawPath(wall, outlinePaint)

        // 百分比胶囊：浮在水面上方，满水时盖住杯口
        val percentText = "${(level.coerceAtLeast(0f) * 100f).toInt()}%"
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fill; textSize = widthPx * 0.20f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val textWidth = textPaint.measureText(percentText)
        val capsuleWidth = (textWidth + widthPx * 0.24f).coerceAtMost(widthPx * 0.96f)
        val capsuleHeight = widthPx * 0.34f
        val pointer = widthPx * 0.07f
        val desiredCenter = waterTop - pointer - capsuleHeight / 2f
        val centerY = desiredCenter.coerceIn(capsuleHeight / 2f - widthPx * 0.05f, bottom - capsuleHeight / 2f)
        val capsuleRect = RectF(
            cx - capsuleWidth / 2f, centerY - capsuleHeight / 2f,
            cx + capsuleWidth / 2f, centerY + capsuleHeight / 2f
        )
        val capsuleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL; color = Color.argb(224, 255, 255, 255)
        }
        val pointerPath = Path().apply {
            moveTo(cx - widthPx * 0.07f, capsuleRect.bottom - 1f)
            lineTo(cx + widthPx * 0.07f, capsuleRect.bottom - 1f)
            lineTo(cx, capsuleRect.bottom + pointer)
            close()
        }
        canvas.drawPath(pointerPath, capsuleFill)
        canvas.drawRoundRect(capsuleRect, capsuleHeight * 0.38f, capsuleHeight * 0.38f, capsuleFill)
        val capsuleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = surface; strokeWidth = stroke
        }
        canvas.drawRoundRect(capsuleRect, capsuleHeight * 0.38f, capsuleHeight * 0.38f, capsuleStroke)
        val baseline = centerY - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(percentText, cx, baseline, textPaint)
        return bmp
    }

}
