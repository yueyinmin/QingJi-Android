package com.qingji.app.ui.screen.food

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.local.entity.displayName
import com.qingji.app.data.repository.QingJiRepository
import com.qingji.app.domain.AppClock
import com.qingji.app.domain.MealRules
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.i18n.LocalUiLang
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.screen.FoodStickerThumb
import com.qingji.app.ui.theme.ScreenBackground
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** 食物属性（小票配色与副标题用）：按菜名关键词归类，不跟主题色。 */
internal enum class FoodAttribute(val labelKey: String) {
    STAPLE("主食"), MEAT("肉类"), EGG_DAIRY("蛋奶"),
    VEG_FRUIT("蔬果"), DRINK("饮品"), DESSERT("甜品"), OTHER("其他")
}

internal fun foodAttributeOf(name: String): FoodAttribute {
    val n = name.lowercase()
    fun has(vararg keys: String) = keys.any { n.contains(it) }
    return when {
        has("奶茶", "咖啡", "可乐", "果汁", "豆浆", "汽水", "拿铁", "茶", "饮", "cola", "coffee", "juice", "latte", "tea") &&
            !has("茶叶蛋") -> FoodAttribute.DRINK
        has("蛋糕", "巧克力", "冰淇淋", "饼干", "糖", "甜", "布丁", "cake", "chocolate", "cookie", "candy") ->
            FoodAttribute.DESSERT
        has("鸡蛋", "鸭蛋", "牛奶", "酸奶", "芝士", "奶酪", "egg", "milk", "yogurt", "cheese") ->
            FoodAttribute.EGG_DAIRY
        has("鸡", "鸭", "鱼", "虾", "牛肉", "羊肉", "猪肉", "排骨", "肉", "蟹", "chicken", "beef", "pork", "fish", "shrimp") ->
            FoodAttribute.MEAT
        has("饭", "面", "馒头", "包子", "饺", "饼", "粥", "粉", "馄饨", "面包", "rice", "noodle", "dumpling", "bread", "porridge") ->
            FoodAttribute.STAPLE
        has("菜", "瓜", "果", "蔬", "番茄", "黄瓜", "苹果", "香蕉", "橙", "梨", "桃", "葡萄", "salad", "apple", "banana") ->
            FoodAttribute.VEG_FRUIT
        else -> FoodAttribute.OTHER
    }
}

/** 属性配色：纸感小票调性内的浅色系（背景/文字），夜间也保持纸面不跟主题。 */
internal fun foodAttributeColors(attribute: FoodAttribute): Pair<Color, Color> = when (attribute) {
    FoodAttribute.STAPLE -> Color(0xFFF7E3BC) to Color(0xFF7A5514)
    FoodAttribute.MEAT -> Color(0xFFF6D3D3) to Color(0xFF8A3B3B)
    FoodAttribute.EGG_DAIRY -> Color(0xFFF9EFC0) to Color(0xFF7A6414)
    FoodAttribute.VEG_FRUIT -> Color(0xFFD9EDD2) to Color(0xFF3E6B34)
    FoodAttribute.DRINK -> Color(0xFFD6E6F5) to Color(0xFF365A7A)
    FoodAttribute.DESSERT -> Color(0xFFF8DCEA) to Color(0xFF8A3B63)
    FoodAttribute.OTHER -> Color(0xFFE9E4DA) to Color(0xFF5F5648)
}

private val PaperColor = Color(0xFFFBF6EC)
/** 小票纸面固定色：夜间也保持纸面，千卡标签白底不随主题。 */
private val PaperLabelWhite = Color(0xFFFFFFFF)
private val PaperInk = Color(0xFF4A3F30)
private val PaperMuted = Color(0xFF9A8B76)

/**
 * v1.5.7 今日饮食「全部」小票页（结合示意图与 nosh 图定版）。
 *
 * 纸感小票：点阵底纹 + 左侧装订孔 + 虚线分隔；顶部日期与
 * 总摄入/目标大字；每道菜一张属性配色彩卡（折角、副标题餐次克数时间），
 * 贴纸挂卡片右上、千卡小标签挂贴纸右上。数据少就不堆宏量，
 * 小票只说吃了什么、多少千卡。点卡进餐详情。
 */
@Composable
fun FoodReceiptScreen(
    dateIso: String,
    onBack: () -> Unit,
    onOpenMealDetail: (LocalDate, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val date = remember(dateIso) {
        runCatching { LocalDate.parse(dateIso) }.getOrDefault(AppClock.today())
    }
    val repo = remember { QingJiRepository(context.applicationContext) }
    val logs by remember(date) { repo.observeFoodLogs(date) }
        .collectAsState(initial = emptyList())
    val profile by remember { repo.observeProfile() }.collectAsState(initial = null)
    val goalKcal = profile?.dailyKcalGoal?.takeIf { it > 0 } ?: 2000
    val totalKcal = logs.sumOf { it.kcal }.roundToInt()
    val sorted = logs.sortedBy { it.createdAt }
    val lang = LocalUiLang.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = s("今日饮食"), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(PaperColor)
            ) {
                // 点阵底纹
                Canvas(modifier = Modifier.matchParentSize()) {
                    val step = 26.dp.toPx()
                    var y = step
                    while (y < size.height) {
                        var x = step * 1.6f
                        while (x < size.width) {
                            drawCircle(
                                color = PaperMuted.copy(alpha = 0.16f),
                                radius = 1.6.dp.toPx() / 2,
                                center = Offset(x, y)
                            )
                            x += step
                        }
                        y += step
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    // 左侧装订孔
                    Column(
                        modifier = Modifier
                            .width(34.dp)
                            .padding(top = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        repeat(14) {
                            Box(
                                modifier = Modifier
                                    .size(13.dp)
                                    .clip(CircleShape)
                                    .background(ScreenBackground)
                                    .border(1.dp, PaperMuted.copy(alpha = 0.45f), CircleShape)
                            )
                            Spacer(Modifier.height(34.dp))
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 18.dp, top = 22.dp, bottom = 22.dp)
                    ) {
                        Text(
                            text = date.year.toString() + s("年") + date.monthValue +
                                s("月") + date.dayOfMonth + s("日") + " · " + s("热量"),
                            fontSize = 14.sp,
                            color = PaperMuted
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = totalKcal.toString(),
                                fontSize = 46.sp,
                                fontWeight = FontWeight.Bold,
                                color = PaperInk
                            )
                            Text(
                                text = " / $goalKcal ",
                                fontSize = 26.sp,
                                color = PaperMuted,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                            Text(
                                text = s("千卡"),
                                fontSize = 15.sp,
                                color = PaperMuted,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                        Text(
                            text = s("还剩") + " ${goalKcal - totalKcal} " + s("千卡") +
                                " · " + sorted.size + " " + s("道菜"),
                            fontSize = 13.sp,
                            color = PaperMuted
                        )
                        Spacer(Modifier.height(14.dp))
                        DashedDivider()
                        Spacer(Modifier.height(18.dp))

                        if (sorted.isEmpty()) {
                            Text(
                                text = s("这天还没有饮食记录"),
                                fontSize = 14.sp,
                                color = PaperMuted
                            )
                            Spacer(Modifier.height(18.dp))
                        } else {
                            sorted.forEach { log ->
                                ReceiptItem(
                                    log = log,
                                    lang = lang,
                                    onClick = { onOpenMealDetail(log.date, log.mealType) }
                                )
                                Spacer(Modifier.height(22.dp))
                            }
                        }
                        DashedDivider()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "— " + s("轻记") + " QingJi —",
                            fontSize = 12.sp,
                            color = PaperMuted,
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun DashedDivider() {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
    ) {
        drawLine(
            color = PaperMuted.copy(alpha = 0.55f),
            start = Offset(0f, 0f),
            end = Offset(size.width, 0f),
            strokeWidth = 1.2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
        )
    }
}

@Composable
private fun ReceiptItem(log: FoodLog, lang: String, onClick: () -> Unit) {
    val attribute = foodAttributeOf(log.foodName)
    val (bg, ink) = foodAttributeColors(attribute)
    Box(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 30.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(bg)
                .clickable { onClick() }
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Text(
                text = log.displayName(lang),
                fontSize = 19.sp,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 84.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = s(attribute.labelKey) + " · " + s(MealRules.label(log.mealType)) +
                    " · ${log.grams.roundToInt()}" + s("克") + " · " +
                    DateTimeFormatter.ofPattern("HH:mm").format(
                        java.time.Instant.ofEpochMilli(log.createdAt)
                            .atZone(java.time.ZoneId.systemDefault())
                    ),
                fontSize = 13.sp,
                color = ink.copy(alpha = 0.75f)
            )
        }
        // 折角：右下小三角（纸面色盖出折痕）
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = (-2).dp, y = (-2).dp)
                .size(18.dp)
                .rotate(45f)
                .background(PaperColor)
        )
        // 贴纸挂卡片右上，千卡标签挂贴纸右上
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 10.dp)
        ) {
            FoodStickerThumb(log = log, sizeDp = 76)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 14.dp, y = 6.dp)
                    .clip(RoundedCornerShape(50))
                    .background(PaperLabelWhite.copy(alpha = 0.94f))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "${log.kcal.roundToInt()} " + s("千卡"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = PaperInk
                )
            }
        }
    }
}
