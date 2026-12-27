package com.qingji.app.ui.screen

import com.qingji.app.ui.components.qingJiVerticalScrollWithEdgeFade

import com.qingji.app.domain.AppClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.qingji.app.data.local.entity.Diary
import com.qingji.app.domain.DiaryRules
import com.qingji.app.data.remote.ImageRecorder
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.LabeledTextField
import com.qingji.app.ui.components.PageTopBar
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.RecordDateChip
import com.qingji.app.ui.components.RecordDateDialog
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.i18n.s
import com.qingji.app.ui.i18n.sNow
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.ScreenBackground
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import com.qingji.app.ui.viewmodel.DiaryEditViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/**
 * ============================================================
 * 日记编辑（M5）
 * ------------------------------------------------------------
 * 需求：日期、1-5 星、文字、最多 9 张图、关联当日体重。
 * 照片会复制进 App 私有目录再存路径——系统相册给的临时地址
 * 重启后会失效，直接存 Uri 会让日记里的图变空白。
 * ============================================================
 */
@Composable
fun DiaryEditScreen(
    onBack: () -> Unit,
    diaryId: Long = 0L,
    /** 新建时月历/查询选中的日期；编辑时以记录原日期为准。 */
    initialDate: LocalDate? = null,
    /** 保存成功回传落库日期，列表页据此切到该日（改期后不再停在旧日期）。 */
    onSaved: (LocalDate) -> Unit = {},
    vm: DiaryEditViewModel = viewModel(),
    privacyVm: com.qingji.app.ui.viewmodel.DiaryPrivacyViewModel? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var recordDate by remember(diaryId) { mutableStateOf(initialDate ?: AppClock.today()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var rating by remember { mutableStateOf(3) }
    var mood by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var imagePaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var includeWeight by remember { mutableStateOf(false) }
    var weightValue by remember { mutableStateOf<Double?>(null) }
    var errorText by remember { mutableStateOf("") }

    LaunchedEffect(diaryId) {
        weightValue = vm.latestWeight()
        if (diaryId > 0) {
            vm.load(diaryId)?.let { old ->
                recordDate = old.date
                rating = old.rating.coerceIn(0, 5)
                mood = old.mood
                content = old.content
                imagePaths = old.imagePaths.split(",").filter { it.isNotBlank() }
                old.weightKg?.let { includeWeight = true; weightValue = it }
            }
        }
    }

    val pickImages = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        val remain = 9 - imagePaths.size
        if (remain <= 0) {
            errorText = sNow("最多 9 张图，先删掉几张再加")
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val copied = uris.take(remain).mapNotNull { ImageRecorder.copyToPrivate(context, it) }
            imagePaths = imagePaths + copied
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(ScreenBackground)
    ) {
        PageTopBar(title = if (diaryId > 0) s("编辑日记") else s("写一篇日记"), onBack = onBack)

        if (privacyVm != null) {
            com.qingji.app.ui.components.DiaryPrivacyGate(vm = privacyVm) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .qingJiVerticalScrollWithEdgeFade()
                    .padding(horizontal = 16.dp)
            ) {
                Spacer(Modifier.height(14.dp))
    
                SectionCard {
                    Text(text = s("日期"), fontSize = 13.sp, color = TextSecondary)
                    Spacer(Modifier.height(6.dp))
                    RecordDateChip(date = recordDate, onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(14.dp))
                    Text(text = s("今天给自己打几分"), fontSize = 13.sp, color = TextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (1..5).forEach { star ->
                            val selected = star <= rating
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) QingJiGreenLight else PageBackground)
                                    .clickable { rating = star }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$star★",
                                    fontSize = 14.sp,
                                    color = if (selected) QingJiGreenDark else TextSecondary
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    MoodPicker(mood = mood, onPick = { choice -> mood = choice.labelKey; rating = choice.rating })
                    Spacer(Modifier.height(14.dp))
                    LabeledTextField(
                        label = s("写点什么"),
                        value = content,
                        onValueChange = { content = it },
                        hint = s("今天吃了什么、感觉怎么样…"),
                        singleLine = false,
                        minLines = 5
                    )
                }
    
                Spacer(Modifier.height(12.dp))
    
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = s("照片（最多 9 张）"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            Text(
                                text = s("照片只存在这个 App 里，不会进系统相册"),
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                        Text(
                            text = s("+ 添加"),
                            fontSize = 13.sp,
                            color = QingJiGreenDark,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(QingJiGreenLight)
                                .clickable { pickImages.launch("image/*") }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
    
                    if (imagePaths.isNotEmpty()) {
                        Spacer(Modifier.height(12.dp))
                        // 3 列一行，点一下删掉
                        imagePaths.chunked(3).forEach { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                row.forEach { path ->
                                    Box(modifier = Modifier.weight(1f)) {
                                        AsyncImage(
                                            model = File(path),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .height(84.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(QingJiGreenLight)
                                        )
                                        Text(
                                            text = "×",
                                            fontSize = 16.sp,
                                            color = Color.White,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color(0x99000000))
                                                .clickable { imagePaths = imagePaths - path }
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
    
                Spacer(Modifier.height(12.dp))
    
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = s("关联当日体重"), fontSize = 14.sp, color = TextPrimary)
                            Text(
                                text = if (weightValue != null) "${s("最近记录")} ${weightValue}kg" else s("还没有体重记录"),
                                fontSize = 11.sp,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = includeWeight,
                            onCheckedChange = { includeWeight = it },
                            enabled = weightValue != null
                        )
                    }
                }
    
                if (errorText.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    HintBox(text = errorText, isError = true)
                }
    
                Spacer(Modifier.height(14.dp))
    
                PrimaryButton(
                    text = s("保存日记"),
                    onClick = {
                        val date = recordDate
                        errorText = ""
                        scope.launch {
                            vm.save(
                                Diary(
                                    id = diaryId,           // 0 = 新增；非 0 = 覆盖同一行
                                    date = date,
                                    rating = rating,
                                    mood = mood,
                                    content = content.trim(),
                                    imagePaths = imagePaths.joinToString(","),
                                    weightKg = if (includeWeight) weightValue else null,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            onSaved(date)
                            onBack()
                        }
                    }
                )
    
                Spacer(Modifier.height(24.dp))
            }
            }
        } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .qingJiVerticalScrollWithEdgeFade()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(14.dp))

            SectionCard {
                Text(text = s("日期"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                RecordDateChip(date = recordDate, onClick = { showDatePicker = true }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                Text(text = s("今天给自己打几分"), fontSize = 13.sp, color = TextSecondary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..5).forEach { star ->
                        val selected = star <= rating
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) QingJiGreenLight else PageBackground)
                                .clickable { rating = star }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$star★",
                                fontSize = 14.sp,
                                color = if (selected) QingJiGreenDark else TextSecondary
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                MoodPicker(mood = mood, onPick = { choice -> mood = choice.labelKey; rating = choice.rating })
                Spacer(Modifier.height(14.dp))
                LabeledTextField(
                    label = s("写点什么"),
                    value = content,
                    onValueChange = { content = it },
                    hint = s("今天吃了什么、感觉怎么样…"),
                    singleLine = false,
                    minLines = 5
                )
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = s("照片（最多 9 张）"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            text = s("照片只存在这个 App 里，不会进系统相册"),
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = s("+ 添加"),
                        fontSize = 13.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(QingJiGreenLight)
                            .clickable { pickImages.launch("image/*") }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                if (imagePaths.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    // 3 列一行，点一下删掉
                    imagePaths.chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { path ->
                                Box(modifier = Modifier.weight(1f)) {
                                    AsyncImage(
                                        model = File(path),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .height(84.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(QingJiGreenLight)
                                    )
                                    Text(
                                        text = "×",
                                        fontSize = 16.sp,
                                        color = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color(0x99000000))
                                            .clickable { imagePaths = imagePaths - path }
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = s("关联当日体重"), fontSize = 14.sp, color = TextPrimary)
                        Text(
                            text = if (weightValue != null) "${s("最近记录")} ${weightValue}kg" else s("还没有体重记录"),
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = includeWeight,
                        onCheckedChange = { includeWeight = it },
                        enabled = weightValue != null
                    )
                }
            }

            if (errorText.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HintBox(text = errorText, isError = true)
            }

            Spacer(Modifier.height(14.dp))

            PrimaryButton(
                text = s("保存日记"),
                onClick = {
                    val date = recordDate
                    errorText = ""
                    scope.launch {
                        vm.save(
                            Diary(
                                id = diaryId,           // 0 = 新增；非 0 = 覆盖同一行
                                date = date,
                                rating = rating,
                                mood = mood,
                                content = content.trim(),
                                imagePaths = imagePaths.joinToString(","),
                                weightKg = if (includeWeight) weightValue else null,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        onSaved(date)
                        onBack()
                    }
                }
            )

            Spacer(Modifier.height(24.dp))
        }
        }
    }
    if (showDatePicker) {
        RecordDateDialog(
            initialDate = recordDate,
            onDismiss = { showDatePicker = false },
            onConfirm = { recordDate = it; showDatePicker = false }
        )
    }
}

/**
 * 心情选择（2026-12-19 mulin：写日记页只有打分、没有设心情的地方）。
 * 与心情日记页同一套：默认一行 5 个快捷 emoji +「更多」展开 12 种，
 * 选中绿底描边；点选同步打分到该心情映射档，之后仍可手动改星。
 * 只改本地状态，随保存日记一起落库，不点选即存。
 */
@Composable
private fun MoodPicker(mood: String, onPick: (DiaryRules.MoodChoice) -> Unit) {
    var showAll by remember { mutableStateOf(false) }
    val quick = listOf("开心", "平静", "焦虑", "难过", "生气")
        .mapNotNull { label -> DiaryRules.MOOD_CHOICES.firstOrNull { it.labelKey == label } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = s("此刻的心情是？"), fontSize = 13.sp, color = TextSecondary)
        Spacer(Modifier.weight(1f))
        Text(
            text = s(if (showAll) "收起" else "更多"),
            fontSize = 12.sp, color = QingJiGreen,
            modifier = Modifier.clickable { showAll = !showAll }
                .padding(horizontal = 6.dp, vertical = 4.dp)
        )
    }
    Spacer(Modifier.height(8.dp))
    if (!showAll) {
        Row(modifier = Modifier.fillMaxWidth()) {
            quick.forEach { choice ->
                MoodCell(choice, selected = mood == choice.labelKey, emojiSize = 28, modifier = Modifier.weight(1f)) { onPick(choice) }
            }
        }
        val current = DiaryRules.MOOD_CHOICES.firstOrNull { it.labelKey == mood }
        if (current != null && quick.none { it.labelKey == mood }) {
            Spacer(Modifier.height(6.dp))
            Text(text = "${current.emoji} ${s(current.labelKey)}", fontSize = 12.sp, color = QingJiGreen)
        }
    } else {
        DiaryRules.MOOD_CHOICES.chunked(3).forEach { rowChoices ->
            Row(modifier = Modifier.fillMaxWidth()) {
                rowChoices.forEach { choice ->
                    MoodCell(choice, selected = mood == choice.labelKey, emojiSize = 34, modifier = Modifier.weight(1f)) { onPick(choice) }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun MoodCell(
    choice: DiaryRules.MoodChoice,
    selected: Boolean,
    emojiSize: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) QingJiGreenLight else Color.Transparent)
            .then(if (selected) Modifier.border(1.5.dp, QingJiGreen, RoundedCornerShape(12.dp)) else Modifier)
            .clickable { onClick() }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(choice.emoji, fontSize = emojiSize.sp)
        Spacer(Modifier.height(2.dp))
        Text(s(choice.labelKey), fontSize = 11.sp, color = TextSecondary, maxLines = 1)
    }
}
