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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.onSizeChanged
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
import com.qingji.app.domain.WeekStart
import com.qingji.app.ui.LocalAppSettings
import com.qingji.app.ui.components.AppDialog
import com.qingji.app.ui.components.ExportLogButton
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade
import com.qingji.app.ui.i18n.LocalUiLang
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.screen.FoodStickerThumb
import com.qingji.app.ui.theme.foodStickerSharedElement
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.util.AppErrorLog
import com.qingji.app.util.CrashLogStore
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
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

private val PaperColor = Color(0xFFFFFEF9)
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
    val initialDate = remember(dateIso) {
        runCatching { LocalDate.parse(dateIso) }.getOrDefault(AppClock.today())
    }
    // 周条切日期只在本页内换数据，不改导航参数；从详情返回仍停在所选日期。
    var date by rememberSaveable(dateIso) { mutableStateOf(initialDate) }
    val repo = remember { QingJiRepository(context.applicationContext) }
    val logs by remember(date) { repo.observeFoodLogs(date) }
        .collectAsState(initial = emptyList())
    val profile by remember { repo.observeProfile() }.collectAsState(initial = null)
    val goalKcal = profile?.dailyKcalGoal?.takeIf { it > 0 } ?: 2000
    val totalKcal = logs.sumOf { it.kcal }.roundToInt()
    val sorted = logs.sortedBy { it.createdAt }
    val lang = LocalUiLang.current
    val settings = LocalAppSettings.current
    var editMode by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<FoodLog?>(null) }
    // 吐纸动画：同一日期只播一次（rememberSaveable 跨详情返回保留），
    // 周条切到新日期才重播；关页面动画/系统动画缩放为 0 时直接落位无声。
    val printProgress = remember { Animatable(1f) }
    var paperHeightPx by remember { mutableIntStateOf(0) }
    var printedDate by rememberSaveable { mutableStateOf<String?>(null) }
    val printerSound = remember { ReceiptPrinterSound() }
    DisposableEffect(printerSound) {
        printerSound.prepareAsync()
        onDispose { printerSound.release() }
    }
    val motionEnabled = settings.pageTransition &&
        android.animation.ValueAnimator.areAnimatorsEnabled()
    LaunchedEffect(date, motionEnabled) {
        if (printedDate == date.toString()) {
            printProgress.snapTo(1f)
            return@LaunchedEffect
        }
        printedDate = date.toString()
        if (!motionEnabled) {
            printProgress.snapTo(1f)
        } else {
            printProgress.snapTo(0f)
            val audioManager = context.getSystemService(android.content.Context.AUDIO_SERVICE)
                as? android.media.AudioManager
            if (audioManager?.ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL) {
                printerSound.play()
            }
            printProgress.animateTo(1f, tween(1200, easing = LinearEasing))
        }
    }

    val paperLayer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()

    // 小票导出状态：确认弹窗 / 进行中 / 成功（含部分成功）提示 / 失败提示。
    // 以前点导出直接跑、失败只记日志不提示，用户看不到任何反应（见下方根因注释）。
    var showExportConfirm by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportResult by remember { mutableStateOf<String?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }

    fun startReceiptExport() {
        if (exporting) return
        exporting = true
        // 导出图不能带吐纸位移：先落位再录制
        scope.launch { printProgress.snapTo(1f) }
        scope.launch {
            // 失败阶段只进日志定位用，界面文案走 sNow 双语，不把内部阶段名甩给用户。
            var stage = "录制小票图片"
            try {
                val bitmap = paperLayer.toImageBitmap().asAndroidBitmap()
                check(bitmap.width > 0 && bitmap.height > 0) {
                    "bitmap size ${bitmap.width}x${bitmap.height}"
                }
                stage = "写入缓存图片"
                // 文件名带时分秒：多次导出不互相覆盖，MediaStore 也不会自动改名
                // 导致成功提示里的路径对不上实际文件。
                val timeSuffix = LocalTime.now().format(DateTimeFormatter.ofPattern("HHmmss"))
                val file = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "receipt").apply { mkdirs() }
                    val f = File(dir, "qingji-receipt-$date-$timeSuffix.png")
                    val written = FileOutputStream(f).use { out ->
                        bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                    }
                    check(written && f.length() > 0) {
                        "compress=$written length=${f.length()}"
                    }
                    f
                }
                stage = "存到 Download/QingJi"
                // 复用日志/备份同一套存 Download 逻辑：安卓 10+ MediaStore 免存储
                // 权限、IS_PENDING 防半成品、写一半失败删占位条目；更老系统返回
                // false 走分享兜底，不静默假装存好了。
                val savedToDownloads = withContext(Dispatchers.IO) {
                    CrashLogStore.saveFileToDownloads(context, file, "image/png")
                }
                if (!savedToDownloads) {
                    AppErrorLog.record(
                        "小票导出",
                        "存 Download/QingJi 失败（MediaStore 返回失败或系统低于安卓 10），文件 ${file.name}"
                    )
                }
                stage = "打开系统分享"
                var shareError: Throwable? = null
                runCatching {
                    // 根因修复：cache/receipt 已补进 res/xml/file_paths.xml 白名单。
                    // 以前没配，getUriForFile 必抛 IllegalArgumentException
                    // (Failed to find configured root)，又被 runCatching 吞掉只记
                    // 日志，所以点导出没弹窗、没分享、看上去毫无用处。
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        context, "${context.packageName}.fileprovider", file
                    )
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_SEND
                    ).apply {
                        type = "image/png"
                        putExtra(android.content.Intent.EXTRA_STREAM, uri)
                        putExtra(android.content.Intent.EXTRA_SUBJECT, file.name)
                        addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(intent, sNow("分享小票图片"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure { e ->
                    shareError = e
                    AppErrorLog.record("小票导出", "打开系统分享失败：${e.message}", e)
                }
                exportResult = when {
                    savedToDownloads && shareError == null ->
                        sNow("小票已导出到 Download/QingJi/") + file.name
                    savedToDownloads ->
                        sNow("小票已导出到 Download/QingJi/") + file.name + "\n" +
                            sNow("分享没打开，可以到下载目录里找这张图")
                    shareError == null ->
                        sNow("小票没能存到 Download/QingJi，已打开系统分享，可以从分享里保存到别处")
                    // 存下载和分享都失败 = 真导出失败，进下面的失败弹窗，不报成功。
                    else -> throw shareError!!
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppErrorLog.record("小票导出", "$stage 失败：${e.message}", e)
                exportError = sNow("小票导出失败，请重试。失败原因已记入日志，可以导出日志发给开发者排查。") +
                    (e.message?.takeIf { it.isNotBlank() }?.let { "\n($it)" } ?: "")
            } finally {
                exporting = false
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(
            title = s("今日饮食"),
            onBack = onBack,
            actionContent = {
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                // 编辑铅笔：进编辑模式，点格子删菜（二次确认）；再点退出
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(if (editMode) PaperInk else PaperColor)
                        .border(1.dp, PaperMuted.copy(alpha = 0.25f), CircleShape)
                        .clickable { editMode = !editMode },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = s("编辑"),
                        tint = if (editMode) PaperColor else PaperInk,
                        modifier = Modifier.size(18.dp)
                    )
                }
                // 右上角导出：整张小票存成图片并分享
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(PaperColor)
                        .border(1.dp, PaperMuted.copy(alpha = 0.25f), CircleShape)
                        .clickable(enabled = !exporting) { showExportConfirm = true },
                    contentAlignment = Alignment.Center
                ) {
                    if (exporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = PaperInk
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.IosShare,
                            contentDescription = s("导出小票图片"),
                            tint = PaperInk,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
                }
            }
        )
        // 周日期条：按用户周起始设置轮转，点选在本页切日期并重播吐纸
        val weekStart = WeekStart.weekStart(date, settings.weekStartDay)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)
        ) {
            WeekStart.weekdayLabels(settings.weekStartDay).forEachIndexed { i, label ->
                val d = weekStart.plusDays(i.toLong())
                val selectedDay = d == date
                Column(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(if (selectedDay) PaperInk else PaperColor.copy(alpha = 0.7f))
                        .clickable { date = d }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(s(label), fontSize = 11.sp, color = if (selectedDay) PaperColor else PaperMuted)
                    Text(
                        d.dayOfMonth.toString(), fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (selectedDay) PaperColor else PaperInk
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade(rememberScrollState())
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(8.dp))
            AnimatedVisibility(
                visible = printProgress.value < 0.99f,
                exit = fadeOut(tween(200)) + shrinkVertically(tween(200))
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.weight(1f).height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(PaperMuted.copy(alpha = 0.25f))
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(s("打印中") + "…", fontSize = 12.sp, color = PaperMuted)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth().height(3.dp)
                            .clip(RoundedCornerShape(50))
                            .background(PaperMuted.copy(alpha = 0.18f))
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(printProgress.value.coerceIn(0f, 1f))
                                .height(3.dp).clip(RoundedCornerShape(50))
                                .background(Color(0xFF4C9A5F))
                        )
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth().clipToBounds()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { paperHeightPx = it.height }
                    .graphicsLayer {
                        translationY = -paperHeightPx * (1f - printProgress.value)
                    }
                    .shadow(
                        elevation = 4.dp,
                        shape = RoundedCornerShape(20.dp),
                        ambientColor = PaperInk.copy(alpha = 0.08f),
                        spotColor = PaperInk.copy(alpha = 0.12f)
                    )
                    .drawWithContent {
                        paperLayer.record { this@drawWithContent.drawContent() }
                        drawLayer(paperLayer)
                    }
                    .clip(RoundedCornerShape(20.dp))
                    .background(PaperColor)
                    // B 纸感只小票页：纸边描边，其它页不改纸感
                    .border(1.dp, PaperMuted.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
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
                    // 顶部装订孔：沿纸顶等距一排，贴纸直接浮在点阵纸上
                    var hx = 26.dp.toPx()
                    while (hx < size.width - 14.dp.toPx()) {
                        drawCircle(
                            color = PaperMuted.copy(alpha = 0.35f),
                            radius = 4.5.dp.toPx(),
                            center = Offset(hx, 14.dp.toPx())
                        )
                        hx += 34.dp.toPx()
                    }
                }
                // 小票随内容收高：高度只由菜品内容决定，装订孔/点阵
                // 在底纹层按实际纸高绘制，内容少时不再留大半张空纸。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 34.dp, bottom = 22.dp)
                ) {
                        Text(
                            text = s("总摄入") + " (kcal) · " + date.year.toString() + s("年") +
                                date.monthValue + s("月") + date.dayOfMonth + s("日"),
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
                        val diffKcal = goalKcal - totalKcal
                        val isOverKcal = diffKcal < 0
                        val kcalProgress = if (goalKcal > 0) {
                            (totalKcal.toFloat() / goalKcal.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        Spacer(Modifier.height(10.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(50))
                                .background(PaperMuted.copy(alpha = 0.18f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(kcalProgress)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (isOverKcal) Color(0xFFB85C5C) else PaperInk)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = (if (isOverKcal) s("超出") + " ${-diffKcal} "
                                    else s("还剩") + " $diffKcal ") +
                                s("千卡") + " · " + sorted.size + " " + s("道菜"),
                            fontSize = 13.sp,
                            color = if (isOverKcal) Color(0xFFA04545) else PaperMuted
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
                            // 双列贴纸网格：去大块属性彩底，白边贴纸浮在点阵纸上
                            sorted.chunked(2).forEachIndexed { rowIndex, rowLogs ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)
                                ) {
                                    rowLogs.forEachIndexed { colIndex, log ->
                                        ReceiptGridItem(
                                            log = log,
                                            // 拍立得 C 版：兜底白边卡交替 ±2°，
                                            // 真抠图贴纸不转（morph 进详情不跳）
                                            polaroidRotation = polaroidRotationDeg(
                                                log.stickerKind, log.stickerPath, rowIndex * 2 + colIndex
                                            ),
                                            lang = lang,
                                            editMode = editMode,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                if (editMode) pendingDelete = log
                                                else onOpenMealDetail(log.date, log.mealType, log.id)
                                            }
                                        )
                                    }
                                    if (rowLogs.size == 1) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                                Spacer(Modifier.height(18.dp))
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

    pendingDelete?.let { target ->
        AppDialog(
            title = "删除这条食物记录？",
            confirmText = "删除",
            dismissText = "取消",
            onConfirm = {
                scope.launch {
                    runCatching { repo.deleteFoodLog(target.id) }
                        .onFailure { e -> AppErrorLog.record("小票删菜", e.message ?: "", e) }
                }
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null }
        ) {
            Text(
                text = s("「") + target.displayName(lang) + s("」删除后不可恢复。"),
                fontSize = 13.sp, color = TextSecondary
            )
        }
    }
    // 导出确认：先说清存到哪、还会打开分享，点了确认才真导出。
    // AppDialog 内部对标题/按钮走 s()，这里传中文原文即可，正文自己走 s()。
    if (showExportConfirm) {
        AppDialog(
            title = "导出小票图片",
            confirmText = "导出并分享",
            dismissText = "取消",
            onConfirm = { startReceiptExport() },
            onDismiss = { showExportConfirm = false }
        ) {
            Text(
                text = s("把这张小票存成图片到 Download/QingJi，并打开系统分享？"),
                fontSize = 13.sp,
                color = TextSecondary
            )
        }
    }
    // 成功（含部分成功）提示：写明实际路径；分享面板盖在上面时，
    // 从分享回来就能看到，不靠 Toast 一闪而过。
    exportResult?.let { message ->
        AppDialog(
            title = "导出完成",
            confirmText = "知道了",
            dismissText = "关闭",
            onConfirm = { exportResult = null },
            onDismiss = { exportResult = null }
        ) {
            Text(text = message, fontSize = 13.sp, color = TextSecondary)
        }
    }
    // 失败提示：说明原因已进日志，并直接给「导出日志」入口，不静默。
    exportError?.let { message ->
        AppDialog(
            title = "导出失败",
            confirmText = "知道了",
            dismissText = "关闭",
            onConfirm = { exportError = null },
            onDismiss = { exportError = null }
        ) {
            Text(text = message, fontSize = 13.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            ExportLogButton()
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
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        )
    }
}

/**
 * 拍立得兜底卡在小票页的交替旋转角（C 版 ±2°）；真抠图贴纸与无贴纸
 * emoji 不转，避免共享元素 morph 时角度跳变。判定走 stickerKind 列
 * （备份改名不失效），列为空的旧记录才回退文件名前缀。
 */
internal fun polaroidRotationDeg(stickerKind: String?, stickerPath: String?, index: Int): Float {
    if (!com.qingji.app.data.sticker.StickerKindCodec.isFallbackSquare(stickerKind, stickerPath)) {
        return 0f
    }
    return if (index % 2 == 0) -2f else 2f
}

/** 双列网格一格：贴纸居中浮在点阵纸上，菜名 + 热量，编辑模式右上删除角标。 */
@Composable
private fun ReceiptGridItem(
    log: FoodLog,
    lang: String,
    editMode: Boolean,
    polaroidRotation: Float = 0f,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .clickable { onClick() }.padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            FoodStickerThumb(
                log = log, sizeDp = 96,
                modifier = Modifier
                    .graphicsLayer { rotationZ = polaroidRotation }
                    .foodStickerSharedElement(log.id, source = "receipt")
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = log.displayName(lang),
                fontSize = 15.sp, fontWeight = FontWeight.Medium, color = PaperInk,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                text = s(MealRules.label(log.mealType)) + " · ${log.kcal.roundToInt()} kcal",
                fontSize = 12.sp, color = PaperMuted
            )
        }
        if (editMode) {
            Box(
                modifier = Modifier.align(Alignment.TopEnd).size(24.dp)
                    .clip(CircleShape).background(Color(0xFFD64545))
                    .clickable { onClick() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Close, contentDescription = s("删除"),
                    tint = Color.White, modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

/**
 * 热敏打印机音效：复用木鱼的 PCM 合成 + MODE_STATIC + 低延迟 AudioTrack，
 * 零音频文件；时长与吐纸动画同为 1200ms。prepare 在 IO 线程合成，
 * 失败只记日志不崩（音效是装饰，不能拖垮小票页）。
 */
internal class ReceiptPrinterSound {
    private val sampleRate = 22050
    @Volatile private var track: android.media.AudioTrack? = null
    @Volatile private var preparing = false

    fun prepareAsync() {
        if (track != null || preparing) return
        preparing = true
        Thread {
            runCatching {
                val pcm = synthesizeReceiptPcm(1200, sampleRate)
                track = android.media.AudioTrack.Builder()
                    .setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        android.media.AudioFormat.Builder()
                            .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                    .setPerformanceMode(android.media.AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
                    .apply { write(pcm, 0, pcm.size) }
            }.onFailure { e -> AppErrorLog.record("打印机音效", "合成失败：${e.message}", e) }
            preparing = false
        }.start()
    }

    fun play() {
        val t = track ?: run { prepareAsync(); return }
        if (t.state != android.media.AudioTrack.STATE_INITIALIZED) return
        runCatching {
            if (t.playState == android.media.AudioTrack.PLAYSTATE_PLAYING) t.stop()
            t.reloadStaticData()
            t.play()
        }.onFailure { e -> AppErrorLog.record("打印机音效", "播放失败：${e.message}", e) }
    }

    fun release() {
        runCatching { track?.stop(); track?.release() }
        track = null
    }
}

internal fun synthesizeReceiptPcm(durationMs: Int, sampleRate: Int): ShortArray {
    val total = sampleRate * durationMs / 1000
    val out = ShortArray(total)
    val rng = kotlin.random.Random(42)
    val stepInterval = sampleRate / 38
    val tearStart = (total * 0.86f).toInt()
    for (i in 0 until total) {
        val time = i.toFloat() / sampleRate
        val sample = if (i < tearStart) {
            val motor = kotlin.math.sin(2.0 * kotlin.math.PI * 140.0 * time).toFloat() * 0.04f +
                kotlin.math.sin(2.0 * kotlin.math.PI * 280.0 * time).toFloat() * 0.02f
            val phase = i % stepInterval
            val pulseEnv = if (phase < 45) (1f - phase / 45f) else 0f
            val headTick = (rng.nextFloat() * 2f - 1f) * pulseEnv * 0.22f
            val fadeIn = (i / (sampleRate * 0.04f)).coerceAtMost(1f)
            (motor + headTick) * fadeIn
        } else {
            val p = (i - tearStart).toFloat() / (total - tearStart)
            val env = (1f - p) * (1f - p)
            (rng.nextFloat() * 2f - 1f) * env * 0.28f
        }
        out[i] = (sample.coerceIn(-1f, 1f) * 32767).toInt().toShort()
    }
    return out
}
