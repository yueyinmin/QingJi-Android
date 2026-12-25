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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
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
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
        has("蛋糕", "蛋挞", "巧克力", "冰淇淋", "饼干", "糖", "甜", "布丁", "cake", "chocolate", "cookie", "candy") ->
            FoodAttribute.DESSERT
        has("蛋", "牛奶", "酸奶", "芝士", "奶酪", "egg", "milk", "yogurt", "cheese") ->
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
    onOpenMealDetail: (LocalDate, String, Long) -> Unit = { _, _, _ -> }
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

    val paperLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(
            title = s("今日饮食"),
            onBack = onBack,
            actionContent = {
                // 右上角导出：整张小票存成图片并分享
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(PaperColor)
                        .clickable {
                            scope.launch {
                                runCatching {
                                    val bitmap = paperLayer.toImageBitmap().asAndroidBitmap()
                                    val file = withContext(Dispatchers.IO) {
                                        val dir = File(context.cacheDir, "receipt").apply { mkdirs() }
                                        val f = File(dir, "qingji-receipt-$date.png")
                                        FileOutputStream(f).use { out ->
                                            bitmap.compress(
                                                android.graphics.Bitmap.CompressFormat.PNG, 100, out
                                            )
                                        }
                                        // 同时存 Download/QingJi，文件管理器找得到
                                        runCatching {
                                            val values = android.content.ContentValues().apply {
                                                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                                                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png")
                                                put(
                                                    android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                                                    android.os.Environment.DIRECTORY_DOWNLOADS + "/QingJi"
                                                )
                                            }
                                            val uri = context.contentResolver.insert(
                                                android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                                values
                                            )
                                            uri?.let {
                                                context.contentResolver.openOutputStream(it)?.use { out ->
                                                    bitmap.compress(
                                                        android.graphics.Bitmap.CompressFormat.PNG, 100, out
                                                    )
                                                }
                                            }
                                        }
                                        f
                                    }
                                    val uri = androidx.core.content.FileProvider.getUriForFile(
                                        context, "${context.packageName}.fileprovider", file
                                    )
                                    val intent = android.content.Intent(
                                        android.content.Intent.ACTION_SEND
                                    ).apply {
                                        type = "image/png"
                                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        android.content.Intent.createChooser(intent, com.qingji.app.ui.i18n.sNow("导出"))
                                    )
                                }.onFailure { e ->
                                    com.qingji.app.util.AppErrorLog.record(
                                        "小票导出", "导出小票图片失败：${e.message}", e
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text("⇪", fontSize = 19.sp, color = PaperInk)
                }
            }
        )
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
                    .drawWithContent {
                        paperLayer.record { this@drawWithContent.drawContent() }
                        drawLayer(paperLayer)
                    }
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
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(PaperMuted.copy(alpha = 0.35f))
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
                            sorted.forEachIndexed { index, log ->
                                ReceiptItem(
                                    log = log,
                                    index = index,
                                    lang = lang,
                                    onClick = { onOpenMealDetail(log.date, log.mealType, log.id) }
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

/**
 * 小票餐卡多形态轮换（2026-12-25 mulin 定：不要全同形横条）：
 * 有图大贴纸卡 / 小贴纸横排卡 / emoji 大表情卡 / 纯文字横幅卡，
 * 按有无图与序号轮换。副标题只留餐次一句少数据，
 * 不塞属性克数时间（定版：结合两图少带数据）。
 */
@Composable
private fun ReceiptItem(log: FoodLog, index: Int, lang: String, onClick: () -> Unit) {
    val attribute = foodAttributeOf(log.foodName)
    val (bg, ink) = foodAttributeColors(attribute)
    val hasImage = !log.stickerPath.isNullOrBlank() || !log.imagePath.isNullOrBlank()
    val variant = when {
        !hasImage && index % 2 == 0 -> 2 // emoji 大表情卡
        !hasImage -> 3 // 纯文字横幅卡
        index % 3 == 1 -> 1 // 小贴纸横排卡
        else -> 0 // 大贴纸卡
    }
    val kcalLabel: @Composable () -> Unit = {
        Box(
            modifier = Modifier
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
    when (variant) {
        1 -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(bg)
                .clickable { onClick() }
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            FoodStickerThumb(log = log, sizeDp = 52, emojiIfNoSticker = true)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = log.displayName(lang),
                    fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = ink,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = s(MealRules.label(log.mealType)),
                    fontSize = 12.sp, color = ink.copy(alpha = 0.75f)
                )
            }
            kcalLabel()
        }
        2 -> Box(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 26.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(bg)
                    .clickable { onClick() }
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Text(
                    text = log.displayName(lang),
                    fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 76.dp)
                )
                Text(
                    text = s(MealRules.label(log.mealType)),
                    fontSize = 12.sp, color = ink.copy(alpha = 0.75f)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 12.dp)
                    .rotate(-6f)
            ) {
                FoodStickerThumb(log = log, sizeDp = 64, emojiIfNoSticker = true)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 12.dp, bottom = 10.dp)
            ) { kcalLabel() }
        }
        3 -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(50))
                .background(bg)
                .clickable { onClick() }
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            Text(
                text = com.qingji.app.domain.FoodIcon.emoji(log.foodName),
                fontSize = 24.sp
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = log.displayName(lang),
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            kcalLabel()
        }
        else -> Box(modifier = Modifier.fillMaxWidth()) {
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
                    fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = ink,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 84.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = s(MealRules.label(log.mealType)),
                    fontSize = 12.sp, color = ink.copy(alpha = 0.75f)
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp)
            ) {
                FoodStickerThumb(log = log, sizeDp = 76, emojiIfNoSticker = true)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = 14.dp, y = 6.dp)
                ) { kcalLabel() }
            }
        }
    }
}
