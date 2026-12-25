package com.qingji.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.qingji.app.domain.FoodIcon

/**
 * 标准化餐食贴纸图集（2026-12-26 mulin 批准）。
 *
 * 不逐条配图：食物库 1281 条按 [FoodIcon] 类别/关键词规则映射到几十种
 * 类别贴纸，火龙果/榴莲等无 emoji 的食物由类别贴纸兜底，不再出现餐盘。
 * 优先级：实拍抠图贴纸 > 本图集 > emoji（仅映射缺失时，正常不触发）。
 *
 * 素材为代码自绘矢量形状：零图片素材、包体积增量近零、无第三方许可证
 * 负担（外部图集 Twemoji 为 CC-BY 需署名、OpenMoji 为 CC-BY-SA 传染、
 * Noto Emoji 图片 Apache-2.0；自绘避开全部约束且风格与轻记一致）。
 */
enum class FoodStickerKind {
    FRUIT_RED, FRUIT_ORANGE, FRUIT_GREEN, FRUIT_PURPLE, MELON, TROPICAL,
    LEAF, BROCCOLI, ROOT, MUSHROOM, CORN, POTATO, TOMATO, EGGPLANT, PEPPER,
    RICE, NOODLE, BREAD, DUMPLING, BURGER, PIZZA, SUSHI,
    MEAT, POULTRY, FISH, SHRIMP, EGG, DAIRY,
    DRINK, HOT_DRINK, DESSERT, SNACK, SOUP, SALAD, SKEWER, NUT, BEAN,
    GENERIC
}

object FoodStandardSticker {
    /** emoji 规则结果 -> 类别贴纸；未知 emoji 回 GENERIC（餐盖，非餐盘）。 */
    fun kindForEmoji(emoji: String): FoodStickerKind = when (emoji.replace("\uFE0F", "")) {
        "🍎", "🍒", "🍓" -> FoodStickerKind.FRUIT_RED
        "🍊", "🍋", "🥭", "🍑" -> FoodStickerKind.FRUIT_ORANGE
        "🍏", "🍐", "🥝", "🥑" -> FoodStickerKind.FRUIT_GREEN
        "🍇", "🫐" -> FoodStickerKind.FRUIT_PURPLE
        "🍉", "🍈" -> FoodStickerKind.MELON
        "🍍", "🥥", "🍌", "🎃" -> FoodStickerKind.TROPICAL
        "🥬", "🥒" -> FoodStickerKind.LEAF
        "🥦" -> FoodStickerKind.BROCCOLI
        "🥕", "🧄", "🧅" -> FoodStickerKind.ROOT
        "🍄" -> FoodStickerKind.MUSHROOM
        "🌽" -> FoodStickerKind.CORN
        "🥔", "🍠" -> FoodStickerKind.POTATO
        "🍅" -> FoodStickerKind.TOMATO
        "🍆" -> FoodStickerKind.EGGPLANT
        "🫑", "🌶" -> FoodStickerKind.PEPPER
        "🍚", "🍙", "🍘", "🥣", "🍛", "🍱" -> FoodStickerKind.RICE
        "🍜", "🍝" -> FoodStickerKind.NOODLE
        "🍞", "🥐", "🥖", "🥯", "🥞", "🧇", "🫓", "🥨" -> FoodStickerKind.BREAD
        "🥟", "🥮" -> FoodStickerKind.DUMPLING
        "🍔", "🌭", "🥪", "🌮", "🌯", "🥙" -> FoodStickerKind.BURGER
        "🍕" -> FoodStickerKind.PIZZA
        "🍣", "🍥" -> FoodStickerKind.SUSHI
        "🍖", "🥩", "🥓", "🧆" -> FoodStickerKind.MEAT
        "🍗", "🦆" -> FoodStickerKind.POULTRY
        "🐟", "🐠", "🐡", "🦈", "🐋", "🦪", "🦑", "🐙" -> FoodStickerKind.FISH
        "🦐", "🍤", "🦀", "🦞" -> FoodStickerKind.SHRIMP
        "🥚", "🍳" -> FoodStickerKind.EGG
        "🥛", "🧀", "🧈" -> FoodStickerKind.DAIRY
        "🥤", "🧃", "🧋", "🍺", "🍻", "🍷", "🥂", "🍸", "🍹", "🥃", "🍶", "🍾", "🧊" ->
            FoodStickerKind.DRINK
        "🍵", "☕" -> FoodStickerKind.HOT_DRINK
        "🍰", "🎂", "🧁", "🍮", "🍦", "🍨", "🍧", "🍩", "🍡" -> FoodStickerKind.DESSERT
        "🍪", "🍫", "🍬", "🍭", "🍿", "🍟", "🥫", "🧂", "🍯", "🫒", "🏺" ->
            FoodStickerKind.SNACK
        "🍲", "🥘", "🥡" -> FoodStickerKind.SOUP
        "🥗" -> FoodStickerKind.SALAD
        "🍢" -> FoodStickerKind.SKEWER
        "🥜", "🌰" -> FoodStickerKind.NUT
        "🫘" -> FoodStickerKind.BEAN
        else -> FoodStickerKind.GENERIC
    }

    fun kindFor(name: String, category: String? = null): FoodStickerKind =
        kindForEmoji(FoodIcon.emoji(name, category))
}

@Composable
fun FoodStandardStickerImage(
    name: String,
    modifier: Modifier = Modifier,
    category: String? = null,
    contentDescription: String? = null
) {
    val kind = FoodStandardSticker.kindFor(name, category)
    Canvas(modifier = modifier) { drawKind(kind) }
}

private fun DrawScope.c(color: Color, cx: Float, cy: Float, r: Float) =
    drawCircle(color, r * size.minDimension, Offset(cx * size.width, cy * size.height))

private fun DrawScope.oval(color: Color, x: Float, y: Float, w: Float, h: Float) =
    drawOval(
        color,
        Offset(x * size.width, y * size.height),
        Size(w * size.width, h * size.height)
    )

private fun DrawScope.rr(color: Color, x: Float, y: Float, w: Float, h: Float, rad: Float = 0.08f) =
    drawRoundRect(
        color,
        Offset(x * size.width, y * size.height),
        Size(w * size.width, h * size.height),
        CornerRadius(rad * size.minDimension, rad * size.minDimension)
    )

private fun DrawScope.tri(color: Color, pts: List<Pair<Float, Float>>) {
    val p = Path()
    pts.forEachIndexed { i, (x, y) ->
        if (i == 0) p.moveTo(x * size.width, y * size.height)
        else p.lineTo(x * size.width, y * size.height)
    }
    p.close(); drawPath(p, color)
}

private fun DrawScope.line(color: Color, x1: Float, y1: Float, x2: Float, y2: Float, w: Float = 0.035f) =
    drawLine(
        color, Offset(x1 * size.width, y1 * size.height),
        Offset(x2 * size.width, y2 * size.height), w * size.minDimension
    )

private fun DrawScope.leaf(cx: Float = 0.58f, cy: Float = 0.16f) {
    oval(Color(0xFF43A047), cx - 0.14f, cy - 0.07f, 0.28f, 0.15f)
    line(Color(0xFF6D4C41), 0.5f, 0.30f, 0.52f, 0.16f, 0.04f)
}

private fun DrawScope.bowl(body: Color, rim: Color = Color.White) {
    oval(rim, 0.14f, 0.34f, 0.72f, 0.20f)
    val p = Path().apply {
        moveTo(0.14f * size.width, 0.44f * size.height)
        quadraticBezierTo(
            0.5f * size.width, 0.98f * size.height,
            0.86f * size.width, 0.44f * size.height
        )
        close()
    }
    drawPath(p, body)
    rr(body, 0.36f, 0.84f, 0.28f, 0.07f, 0.03f)
}

private fun DrawScope.drawKind(kind: FoodStickerKind) {
    when (kind) {
        FoodStickerKind.FRUIT_RED -> { c(Color(0xFFE53935), 0.5f, 0.58f, 0.34f); leaf() }
        FoodStickerKind.FRUIT_ORANGE -> { c(Color(0xFFFB8C00), 0.5f, 0.58f, 0.34f); leaf() }
        FoodStickerKind.FRUIT_GREEN -> { c(Color(0xFF9CCC65), 0.5f, 0.58f, 0.34f); leaf() }
        FoodStickerKind.FRUIT_PURPLE -> {
            listOf(0.38f to 0.42f, 0.62f to 0.42f, 0.5f to 0.58f, 0.38f to 0.74f, 0.62f to 0.74f)
                .forEach { (x, y) -> c(Color(0xFF7E57C2), x, y, 0.17f) }
            leaf()
        }
        FoodStickerKind.MELON -> {
            oval(Color(0xFF2E7D32), 0.12f, 0.28f, 0.76f, 0.58f)
            oval(Color(0xFFEF5350), 0.20f, 0.36f, 0.60f, 0.42f)
            line(Color(0xFF6D4C41), 0.5f, 0.28f, 0.54f, 0.16f, 0.04f)
        }
        FoodStickerKind.TROPICAL -> {
            oval(Color(0xFFFDD835), 0.28f, 0.34f, 0.44f, 0.56f)
            tri(Color(0xFF43A047), listOf(0.5f to 0.36f, 0.34f to 0.10f, 0.5f to 0.20f))
            tri(Color(0xFF66BB6A), listOf(0.5f to 0.36f, 0.66f to 0.10f, 0.5f to 0.20f))
            tri(Color(0xFF2E7D32), listOf(0.5f to 0.36f, 0.5f to 0.06f, 0.58f to 0.22f))
        }
        FoodStickerKind.LEAF -> {
            oval(Color(0xFF66BB6A), 0.18f, 0.30f, 0.64f, 0.52f)
            oval(Color(0xFFA5D6A7), 0.30f, 0.40f, 0.40f, 0.34f)
            line(Color(0xFF2E7D32), 0.5f, 0.82f, 0.5f, 0.34f)
        }
        FoodStickerKind.BROCCOLI -> {
            rr(Color(0xFFAED581), 0.42f, 0.52f, 0.16f, 0.36f)
            listOf(0.32f to 0.42f, 0.5f to 0.32f, 0.68f to 0.42f, 0.5f to 0.5f)
                .forEach { (x, y) -> c(Color(0xFF2E7D32), x, y, 0.19f) }
        }
        FoodStickerKind.ROOT -> {
            tri(Color(0xFFFB8C00), listOf(0.34f to 0.34f, 0.66f to 0.34f, 0.5f to 0.92f))
            oval(Color(0xFF43A047), 0.36f, 0.12f, 0.28f, 0.24f)
        }
        FoodStickerKind.MUSHROOM -> {
            rr(Color(0xFFFFF3E0), 0.40f, 0.48f, 0.20f, 0.38f)
            oval(Color(0xFFC62828), 0.14f, 0.18f, 0.72f, 0.44f)
            c(Color.White, 0.36f, 0.36f, 0.06f); c(Color.White, 0.62f, 0.32f, 0.05f)
        }
        FoodStickerKind.CORN -> {
            oval(Color(0xFFFDD835), 0.34f, 0.14f, 0.32f, 0.66f)
            tri(Color(0xFF43A047), listOf(0.36f to 0.92f, 0.30f to 0.52f, 0.5f to 0.78f))
            tri(Color(0xFF66BB6A), listOf(0.64f to 0.92f, 0.70f to 0.52f, 0.5f to 0.78f))
        }
        FoodStickerKind.POTATO -> {
            oval(Color(0xFFBCAAA4), 0.16f, 0.30f, 0.68f, 0.48f)
            c(Color(0xFF8D6E63), 0.38f, 0.48f, 0.035f); c(Color(0xFF8D6E63), 0.62f, 0.60f, 0.035f)
        }
        FoodStickerKind.TOMATO -> { c(Color(0xFFE53935), 0.5f, 0.58f, 0.34f); leaf(0.5f, 0.22f) }
        FoodStickerKind.EGGPLANT -> {
            oval(Color(0xFF6A1B9A), 0.26f, 0.34f, 0.48f, 0.56f)
            oval(Color(0xFF43A047), 0.38f, 0.20f, 0.24f, 0.18f)
        }
        FoodStickerKind.PEPPER -> {
            rr(Color(0xFFE53935), 0.30f, 0.32f, 0.40f, 0.54f, 0.16f)
            rr(Color(0xFF43A047), 0.42f, 0.18f, 0.16f, 0.16f, 0.05f)
        }
        FoodStickerKind.RICE -> {
            bowl(Color(0xFF5C6BC0))
            oval(Color.White, 0.24f, 0.28f, 0.52f, 0.24f)
        }
        FoodStickerKind.NOODLE -> {
            bowl(Color(0xFFEF6C00))
            oval(Color(0xFFFFE082), 0.24f, 0.28f, 0.52f, 0.24f)
            line(Color(0xFF6D4C41), 0.58f, 0.38f, 0.86f, 0.10f, 0.03f)
            line(Color(0xFF6D4C41), 0.66f, 0.40f, 0.92f, 0.16f, 0.03f)
        }
        FoodStickerKind.BREAD -> {
            rr(Color(0xFFFFB74D), 0.16f, 0.30f, 0.68f, 0.48f, 0.20f)
            line(Color(0xFFEF6C00), 0.36f, 0.42f, 0.44f, 0.54f)
            line(Color(0xFFEF6C00), 0.56f, 0.42f, 0.64f, 0.54f)
        }
        FoodStickerKind.DUMPLING -> {
            oval(Color(0xFFFFECB3), 0.14f, 0.34f, 0.72f, 0.44f)
            oval(Color(0xFFFFF8E1), 0.24f, 0.28f, 0.52f, 0.30f)
        }
        FoodStickerKind.BURGER -> {
            oval(Color(0xFFFFB74D), 0.16f, 0.22f, 0.68f, 0.30f)
            rr(Color(0xFF66BB6A), 0.14f, 0.48f, 0.72f, 0.09f, 0.04f)
            rr(Color(0xFF6D4C41), 0.16f, 0.58f, 0.68f, 0.13f, 0.05f)
            oval(Color(0xFFFFB74D), 0.16f, 0.68f, 0.68f, 0.22f)
        }
        FoodStickerKind.PIZZA -> {
            tri(Color(0xFFFFCA28), listOf(0.16f to 0.24f, 0.84f to 0.24f, 0.5f to 0.90f))
            rr(Color(0xFFEF6C00), 0.14f, 0.16f, 0.72f, 0.12f, 0.06f)
            c(Color(0xFFC62828), 0.40f, 0.42f, 0.07f); c(Color(0xFFC62828), 0.60f, 0.42f, 0.07f)
            c(Color(0xFFC62828), 0.5f, 0.62f, 0.07f)
        }
        FoodStickerKind.SUSHI -> {
            rr(Color(0xFF263238), 0.20f, 0.34f, 0.60f, 0.42f, 0.10f)
            oval(Color.White, 0.28f, 0.42f, 0.44f, 0.26f)
            c(Color(0xFFFF8A65), 0.5f, 0.55f, 0.10f)
        }
        FoodStickerKind.MEAT -> {
            oval(Color(0xFFC62828), 0.18f, 0.28f, 0.56f, 0.48f)
            c(Color(0xFFFFCDD2), 0.46f, 0.52f, 0.13f)
            line(Color(0xFFFFF3E0), 0.68f, 0.66f, 0.86f, 0.84f, 0.09f)
            c(Color(0xFFFFF3E0), 0.88f, 0.86f, 0.09f)
        }
        FoodStickerKind.POULTRY -> {
            oval(Color(0xFFEF6C00), 0.20f, 0.18f, 0.52f, 0.58f)
            line(Color(0xFFFFF3E0), 0.62f, 0.68f, 0.82f, 0.86f, 0.09f)
            c(Color(0xFFFFF3E0), 0.84f, 0.88f, 0.09f)
        }
        FoodStickerKind.FISH -> {
            oval(Color(0xFF42A5F5), 0.14f, 0.32f, 0.58f, 0.38f)
            tri(Color(0xFF1E88E5), listOf(0.68f to 0.5f, 0.90f to 0.30f, 0.90f to 0.70f))
            c(Color.White, 0.30f, 0.46f, 0.05f)
        }
        FoodStickerKind.SHRIMP -> {
            oval(Color(0xFFFF8A65), 0.22f, 0.22f, 0.52f, 0.52f)
            oval(Color.White, 0.38f, 0.36f, 0.34f, 0.34f)
            tri(Color(0xFFFF7043), listOf(0.68f to 0.62f, 0.90f to 0.52f, 0.84f to 0.82f))
        }
        FoodStickerKind.EGG -> {
            oval(Color.White, 0.24f, 0.16f, 0.52f, 0.68f)
            c(Color(0xFFFFB300), 0.5f, 0.56f, 0.17f)
        }
        FoodStickerKind.DAIRY -> {
            rr(Color(0xFFE3F2FD), 0.34f, 0.24f, 0.32f, 0.62f, 0.06f)
            rr(Color(0xFF42A5F5), 0.34f, 0.46f, 0.32f, 0.14f, 0.02f)
            rr(Color(0xFF1E88E5), 0.42f, 0.14f, 0.16f, 0.12f, 0.03f)
        }
        FoodStickerKind.DRINK -> {
            tri(Color(0xFFAB47BC), listOf(0.30f to 0.30f, 0.70f to 0.30f, 0.62f to 0.88f))
            tri(Color(0xFFAB47BC), listOf(0.30f to 0.30f, 0.38f to 0.88f, 0.62f to 0.88f))
            line(Color(0xFFE53935), 0.56f, 0.34f, 0.74f, 0.08f, 0.045f)
            rr(Color(0xFFCE93D8), 0.26f, 0.24f, 0.48f, 0.09f, 0.04f)
        }
        FoodStickerKind.HOT_DRINK -> {
            rr(Color.White, 0.24f, 0.34f, 0.46f, 0.42f, 0.08f)
            oval(Color(0xFF6D4C41), 0.28f, 0.36f, 0.38f, 0.14f)
            drawArc(
                Color(0xFFB0BEC5), -60f, 120f, false,
                Offset(0.64f * size.width, 0.40f * size.height),
                Size(0.24f * size.width, 0.28f * size.height),
                style = Stroke(0.05f * size.minDimension)
            )
        }
        FoodStickerKind.DESSERT -> {
            rr(Color(0xFFF8BBD0), 0.22f, 0.48f, 0.56f, 0.34f, 0.06f)
            rr(Color.White, 0.22f, 0.38f, 0.56f, 0.14f, 0.06f)
            c(Color(0xFFE53935), 0.5f, 0.30f, 0.09f)
        }
        FoodStickerKind.SNACK -> {
            c(Color(0xFFFFCA28), 0.5f, 0.52f, 0.34f)
            listOf(0.38f to 0.42f, 0.60f to 0.40f, 0.48f to 0.60f, 0.64f to 0.62f)
                .forEach { (x, y) -> c(Color(0xFF6D4C41), x, y, 0.045f) }
        }
        FoodStickerKind.SOUP -> {
            bowl(Color(0xFF26A69A))
            oval(Color(0xFFFFCC80), 0.24f, 0.28f, 0.52f, 0.24f)
            line(Color(0xFFB0BEC5), 0.42f, 0.22f, 0.42f, 0.10f, 0.03f)
            line(Color(0xFFB0BEC5), 0.58f, 0.22f, 0.58f, 0.10f, 0.03f)
        }
        FoodStickerKind.SALAD -> {
            bowl(Color(0xFF66BB6A))
            c(Color(0xFF43A047), 0.36f, 0.36f, 0.14f)
            c(Color(0xFFE53935), 0.56f, 0.34f, 0.11f)
            c(Color(0xFFA5D6A7), 0.68f, 0.40f, 0.12f)
        }
        FoodStickerKind.SKEWER -> {
            line(Color(0xFF8D6E63), 0.24f, 0.90f, 0.78f, 0.14f, 0.035f)
            c(Color(0xFFC62828), 0.66f, 0.30f, 0.13f)
            c(Color(0xFFFB8C00), 0.54f, 0.46f, 0.13f)
            c(Color(0xFF66BB6A), 0.42f, 0.62f, 0.13f)
        }
        FoodStickerKind.NUT -> {
            oval(Color(0xFFD7CCC8), 0.30f, 0.18f, 0.40f, 0.64f)
            oval(Color(0xFFBCAAA4), 0.38f, 0.28f, 0.24f, 0.44f)
        }
        FoodStickerKind.BEAN -> {
            oval(Color(0xFF8D6E63), 0.24f, 0.30f, 0.36f, 0.24f)
            oval(Color(0xFFA1887F), 0.44f, 0.50f, 0.36f, 0.24f)
            oval(Color(0xFF6D4C41), 0.28f, 0.66f, 0.32f, 0.22f)
        }
        FoodStickerKind.GENERIC -> {
            // 餐盖（非餐盘）：半圆盖 + 把手 + 底线
            drawArc(
                Color(0xFF90A4AE), 180f, 180f, true,
                Offset(0.14f * size.width, 0.28f * size.height),
                Size(0.72f * size.width, 0.56f * size.height)
            )
            c(Color(0xFF607D8B), 0.5f, 0.26f, 0.07f)
            rr(Color(0xFF607D8B), 0.10f, 0.62f, 0.80f, 0.07f, 0.03f)
        }
    }
}
