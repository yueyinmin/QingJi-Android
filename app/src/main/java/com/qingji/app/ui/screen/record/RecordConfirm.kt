package com.qingji.app.ui.screen.record


import com.qingji.app.domain.AppClock
import com.qingji.app.domain.AiItemSnapshot
import com.qingji.app.domain.AiSaveGate
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.qingji.app.data.local.entity.FoodLog
import com.qingji.app.data.remote.AiRecognitionResult
import com.qingji.app.domain.PortionRules
import com.qingji.app.ui.components.HintBox
import com.qingji.app.ui.components.PrimaryButton
import com.qingji.app.ui.components.SectionCard
import com.qingji.app.ui.theme.CardWhite
import com.qingji.app.ui.theme.SurfaceInput
import com.qingji.app.ui.theme.DangerRed
import com.qingji.app.ui.theme.DividerColor
import com.qingji.app.ui.theme.QingJiGreen
import com.qingji.app.ui.theme.QingJiGreenDark
import com.qingji.app.ui.theme.QingJiGreenLight
import com.qingji.app.ui.theme.PageBackground
import com.qingji.app.ui.theme.TextPrimary
import com.qingji.app.ui.theme.TextSecondary
import java.time.LocalDate
import kotlin.math.round
import com.qingji.app.ui.i18n.s
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import com.qingji.app.domain.FoodRefineApplyResult
import com.qingji.app.domain.FoodRefineOperation
import com.qingji.app.domain.FoodRefinePatch
import com.qingji.app.domain.FoodRefinePatchApplier
import com.qingji.app.domain.RefineItem
import com.qingji.app.domain.RefineRequestItem
import kotlinx.coroutines.launch
import com.qingji.app.ui.i18n.sNow

/**
 * ============================================================
 * 识别结果确认区（PRD 9.3 第 11 页：文字 / 图片 / 语音共用）
 * ------------------------------------------------------------
 * 需求 1.4 的头号坑是「AI 估不准」，所以三种识别方式拿到的结果
 * 都必须经过同一套「可编辑列表」才能入库：
 *   - 能改名、改克数、改千卡、删条目、改餐次
 *   - 改克数按比例自动重算热量和三大营养素
 *   - 置信度 < 0.6 的条目标红提醒核对
 * 共用一份代码 = 修一个 bug 三条路一起好，也不会出现「图片那条
 * 忘了让人确认」这种漏网之鱼。
 * ============================================================
 */

/** 界面里一行可编辑的食物条目。所有数字都用字符串存，方便直接绑定输入框。 */
/** 贴纸纸背色：贴纸的纸面本身，深浅主题都保持纸白（不是页面容器白底）。 */
private val StickerPaper = Color(0xFFFFFDF6)

data class EditableItem(
    val name: String,
    /** 英文名（AI 双名）；用户改中文名时保留，落库 foodNameEn。 */
    val nameEn: String = "",
    val grams: String,
    val kcal: String,
    val proteinG: String,
    val carbG: String,
    val fatG: String,
    val confidence: Double,
    val amountText: String = "",
    /** v3.4.0：AI 最初给的名字，用来和最终保存的名字比对，记下用户的纠错。 */
    val aiName: String = name,
    // 下面这组是「当前用户认可的那一份基准」。改克数、点倍数都从它换算，
    // 两条路径结果只取决于最终克数，与操作先后顺序无关，也不会连点累积。
    val baseGrams: String = grams,
    val baseKcal: String = kcal,
    val baseProteinG: String = proteinG,
    val baseCarbG: String = carbG,
    val baseFatG: String = fatG,
    /** 最近一次点过的快捷倍数，只用于展示语义，不参与计算。 */
    val multiplier: Double = 1.0,
    /**
     * 稳定客户端 id：一次识别内生成后不再变化，补丁靠它精确定位条目。
     * 默认 UUID 只在构造时生成，copy() 会原样保留。
     */
    val clientId: String = java.util.UUID.randomUUID().toString(),
    /** 用户是否手动改过这一条；补丁默认不覆盖，除非用户在差异预览里确认。 */
    val userEdited: Boolean = false,
    /** 修订版本：手动编辑或应用补丁后 +1，用来挡掉过期的旧补丁。 */
    val baseRevision: Int = 0,
    /** V2：字段级手动修改保护，AI 默认不覆盖这些字段。 */
    val editedFields: Set<String> = emptySet(),
    /** V2：拆分/合并来源关系，用于展示与撤销追踪。 */
    val sourceClientIds: List<String> = emptyList(),
    /** V2：最近一次修订原因。 */
    val changeReason: String = "",
    /** 初次识别营养来源：catalog / estimate / label。 */
    val nutritionSource: String = "estimate",
    /** 营养字段缺失，界面显示待补，保存门禁仍按当前值校验。 */
    val nutritionUnknown: Boolean = false,
    /** 量词（piece/bowl/cup/plate/pack/serving）与每单位克数，AI 给、本地校验；空 = 只按克。 */
    val unit: String = "",
    val gramsPerUnit: Double = 0.0,
    val sourceImageIndex: Int = -1,
    /** 这道菜在来源图中的区域 "l,t,r,b"（归一化），空 = 无 bbox，贴纸走连通域分件。 */
    val stickerRegion: String = "",
    val beforeGrams: Double = 0.0,
    val afterGrams: Double = 0.0,
    val eatenGrams: Double = 0.0,
    /** AI 原始建议克数（份量校准前）；0 = 未知。 */
    val aiGrams: Double = 0.0,
    /** 卡上最初展示的建议克数（校准后或 AI 原始）。 */
    val suggestedGrams: Double = 0.0,
    /** 本卡应用的份量校准样本数；0 = 未校准。 */
    val calibrationSamples: Int = 0,
    /** 本卡应用的份量校准比例；1.0 = 未校准。 */
    val calibrationRatio: Double = 1.0
)

fun oneDecimal(value: Double): String = (round(value * 10) / 10.0).toString()

/** AI 返回 → 可编辑列表。 */
fun AiRecognitionResult.toEditableItems(): List<EditableItem> = items.map {
    EditableItem(
        name = it.name,
        nameEn = it.nameEn,
        grams = oneDecimal(it.grams),
        kcal = oneDecimal(it.kcal),
        proteinG = oneDecimal(it.proteinG),
        carbG = oneDecimal(it.carbG),
        fatG = oneDecimal(it.fatG),
        confidence = it.confidence,
        amountText = it.amountText,
        aiName = it.name,
        nutritionSource = it.nutritionSource,
        nutritionUnknown = it.nutritionUnknown,
        unit = it.unit,
        gramsPerUnit = it.gramsPerUnit,
        sourceImageIndex = it.sourceImageIndex,
        stickerRegion = it.stickerRegion,
        beforeGrams = it.beforeGrams,
        afterGrams = it.afterGrams,
        eatenGrams = it.eatenGrams,
        aiGrams = it.grams,
        suggestedGrams = it.grams
    )
}

/**
 * v3.4.0：挑出用户真的改过名字的条目，交给 ViewModel 记成纠错映射。
 * 只改了克数 / 营养值的不会进来；空名字也不会被记（保存时本来就会被跳过）。
 */
fun List<EditableItem>.nameCorrections(): List<Pair<String, String>> = mapNotNull {
    val from = it.aiName.trim()
    val to = it.name.trim()
    if (from.isEmpty() || to.isEmpty() || from == to) null else from to to
}

/**
 * 可编辑列表 → 能写进 food_log 的记录。
 * 除了跳过没填好的条目，这里还有**最后一道闸门**：即使界面被绕过，
 * 自相矛盾的数据也不会落库。正常路径下按钮已禁用，不会静默少存条目。
 */
fun List<EditableItem>.toFoodLogs(
    mealType: String,
    source: String,
    date: LocalDate = AppClock.today(),
    imagePath: String? = null
): List<FoodLog> = mapNotNull {
    val g = it.grams.toDoubleOrNull() ?: return@mapNotNull null
    val k = it.kcal.toDoubleOrNull() ?: return@mapNotNull null
    val p = it.proteinG.toDoubleOrNull() ?: return@mapNotNull null
    val c = it.carbG.toDoubleOrNull() ?: return@mapNotNull null
    val f = it.fatG.toDoubleOrNull() ?: return@mapNotNull null
    if (g <= 0 || it.name.isBlank()) return@mapNotNull null
    val snapshot = AiItemSnapshot(it.name, g, k, p, c, f, nutritionUnknown = it.nutritionUnknown)
    if (!AiSaveGate.check(listOf(snapshot)).canSave) return@mapNotNull null
    FoodLog(
        date = date,
        mealType = mealType,
        foodName = it.name.trim(),
        foodNameEn = it.nameEn.trim(),
        grams = g,
        kcal = k,
        proteinG = p,
        carbG = c,
        fatG = f,
        source = source,
        aiConfidence = it.confidence,
        imagePath = imagePath,
        stickerRegion = it.stickerRegion.ifBlank { null }
    )
}

/** 用界面当前数值算一次保存闸门；每次编辑都会重算，不再是识别时的旧快照。 */
fun List<EditableItem>.verdict(): AiSaveGate.Verdict = AiSaveGate.check(map {
    AiItemSnapshot(
        name = it.name,
        grams = it.grams.toDoubleOrNull(),
        kcal = it.kcal.toDoubleOrNull(),
        proteinG = it.proteinG.toDoubleOrNull(),
        carbG = it.carbG.toDoubleOrNull(),
        fatG = it.fatG.toDoubleOrNull(),
        nutritionUnknown = it.nutritionUnknown
    )
})

/**
 * 用户手动改过某个数值后，把「当前这一份」立为新基准。
 * 之后点倍数 / 改克数都从这份用户确认过的值换算，不会把手动修正覆盖掉。
 */
fun EditableItem.rebase(): EditableItem = copy(
    baseGrams = grams,
    baseKcal = kcal,
    baseProteinG = proteinG,
    baseCarbG = carbG,
    baseFatG = fatG,
    multiplier = 1.0
)

/**
 * 用户手动改过名称 / 克数 / 营养：标记为已编辑，并把修订版本 +1。
 * 这样一来，基于旧版本的补丁就盖不到用户新改的数据上。
 */
fun EditableItem.markUserEdited(): EditableItem =
    copy(userEdited = true, baseRevision = baseRevision + 1)

/** V2：只标记被用户真正改过的字段，AI 后续默认跳过这些字段。 */
fun EditableItem.markFieldEdited(field: String): EditableItem =
    copy(userEdited = true, editedFields = editedFields + field, baseRevision = baseRevision + 1)

/** 营养四字段：未知候选逐项补齐的判定集合。 */
val NUTRITION_FIELDS = setOf("kcal", "proteinG", "carbG", "fatG")

/**
 * 用户手动改营养字段：未知营养候选只有热量+三大营养素四项都被
 * 用户逐项改过（确认过每个占位 0 是真值或已补上）才清未知标记；
 * 只改一项不清，防其余缺失项仍以占位 0 静默落库。改克数/倍数
 * 只是等比缩放占位值，同样不清。
 */
fun EditableItem.markNutritionFieldEdited(field: String): EditableItem {
    val edited = markFieldEdited(field)
    return if (edited.editedFields.containsAll(NUTRITION_FIELDS)) {
        edited.copy(nutritionUnknown = false)
    } else edited
}

/** 发给 AI 的当前结果摘要：只给定位字段和份量，不给营养数值。 */
fun List<EditableItem>.toRefineRequestItems(): List<RefineRequestItem> = map {
    RefineRequestItem(
        clientId = it.clientId,
        name = it.name,
        grams = it.grams.toDoubleOrNull() ?: 0.0,
        kcal = it.kcal.toDoubleOrNull() ?: 0.0,
        proteinG = it.proteinG.toDoubleOrNull() ?: 0.0,
        carbG = it.carbG.toDoubleOrNull() ?: 0.0,
        fatG = it.fatG.toDoubleOrNull() ?: 0.0,
        userEdited = it.userEdited,
        editedFields = it.editedFields
    )
}

/** 当前整体修订版本；补丁的 baseRevision 必须等于它才允许应用。 */
fun List<EditableItem>.refineBaseRevision(): Int = maxOfOrNull { it.baseRevision } ?: 0

/** AI 推荐卡预填 → 可编辑条目，仍然必须经过 AiSaveGate 才能保存。 */
fun prefillEditableItems(items: List<com.qingji.app.domain.ai.AiRecordPrefillStore.Item>): List<EditableItem> =
    items.map { item ->
        EditableItem(
            name = item.name,
            grams = oneDecimal(item.grams),
            kcal = oneDecimal(item.kcal),
            proteinG = oneDecimal(item.proteinG),
            carbG = oneDecimal(item.carbG),
            fatG = oneDecimal(item.fatG),
            confidence = 0.7,
            aiName = item.name,
            nutritionSource = "estimate"
        )
    }

/** 界面条目 → 补丁应用器输入。 */
fun List<EditableItem>.toRefineItems(): List<RefineItem> = map {
    RefineItem(
        clientId = it.clientId,
        name = it.name,
        grams = it.grams.toDoubleOrNull() ?: 0.0,
        kcal = it.kcal.toDoubleOrNull() ?: 0.0,
        proteinG = it.proteinG.toDoubleOrNull() ?: 0.0,
        carbG = it.carbG.toDoubleOrNull() ?: 0.0,
        fatG = it.fatG.toDoubleOrNull() ?: 0.0,
        userEdited = it.userEdited,
        baseRevision = it.baseRevision,
        confidence = it.confidence,
        sourceClientIds = it.sourceClientIds,
        changeReason = it.changeReason,
        editedFields = it.editedFields
    )
}

/**
 * 把应用后的结果合并回界面条目：只覆盖补丁真正改过的数值字段，
 * amountText / aiName / confidence 等原始信息全部保留，并把当前份立为新基准。
 */
fun List<EditableItem>.mergeRefineResult(result: FoodRefineApplyResult): List<EditableItem> {
    val originalById = associateBy { it.clientId }
    return result.items.map { refined ->
        val original = originalById[refined.clientId]
        if (original == null) {
            EditableItem(
                clientId = refined.clientId,
                name = refined.name,
                grams = oneDecimal(refined.grams),
                kcal = oneDecimal(refined.kcal),
                proteinG = oneDecimal(refined.proteinG),
                carbG = oneDecimal(refined.carbG),
                fatG = oneDecimal(refined.fatG),
                confidence = refined.confidence,
                aiName = refined.name,
                userEdited = false,
                baseRevision = refined.baseRevision,
                sourceClientIds = refined.sourceClientIds,
                changeReason = refined.changeReason,
                nutritionSource = "estimate",
                nutritionUnknown = false
            )
        } else {
            original.copy(
                name = refined.name,
                grams = oneDecimal(refined.grams),
                kcal = oneDecimal(refined.kcal),
                proteinG = oneDecimal(refined.proteinG),
                carbG = oneDecimal(refined.carbG),
                fatG = oneDecimal(refined.fatG),
                confidence = refined.confidence,
                userEdited = refined.userEdited,
                baseRevision = refined.baseRevision,
                editedFields = emptySet(),
                sourceClientIds = refined.sourceClientIds,
                changeReason = refined.changeReason,
                nutritionSource = original.nutritionSource,
                nutritionUnknown = original.nutritionUnknown
            ).rebase()
        }
    }
}

/**
 * 唯一的缩放入口：目标克数 / 基准克数 得到比例，五个数值全部一起换算。
 * 改克数和点倍数都走这里，所以操作顺序不同结果也相同，连点 2x 也不会累积成 4x。
 */
private fun EditableItem.fromBase(newGrams: Double, newMultiplier: Double): EditableItem {
    val base = baseGrams.toDoubleOrNull() ?: 0.0
    if (base <= 0.0) return this
    val ratio = newGrams / base
    return copy(
        grams = oneDecimal(newGrams),
        kcal = oneDecimal((baseKcal.toDoubleOrNull() ?: 0.0) * ratio),
        proteinG = oneDecimal((baseProteinG.toDoubleOrNull() ?: 0.0) * ratio),
        carbG = oneDecimal((baseCarbG.toDoubleOrNull() ?: 0.0) * ratio),
        fatG = oneDecimal((baseFatG.toDoubleOrNull() ?: 0.0) * ratio),
        multiplier = newMultiplier
    )
}

/** 手动改克数：四个营养值同步按同一比例变化。 */
fun EditableItem.withGrams(newGrams: String): EditableItem {
    val new = newGrams.toDoubleOrNull() ?: return copy(grams = newGrams)
    return fromBase(new, multiplier)
}

/** 快捷倍数：始终以基准为起点，不累积、不覆盖用户已确认的修正值。 */
fun EditableItem.withMultiplier(value: Double): EditableItem {
    val base = baseGrams.toDoubleOrNull() ?: return this
    if (base <= 0.0) return this
    return fromBase(PortionRules.scaled(base, value), value)
}

/**
 * 一键恢复 AI 原始估算：撤销份量校准，克数与营养按 AI 原始克数等比还原，
 * 校准标记清除（之后确认时按「改离建议」正常记样本，不会被校准值污染）。
 */
fun EditableItem.restoreAiPortion(): EditableItem {
    if (calibrationSamples <= 0 || aiGrams <= 0.0 || suggestedGrams <= 0.0) return this
    val factor = aiGrams / suggestedGrams
    fun scaled(raw: String): String = oneDecimal((raw.toDoubleOrNull() ?: 0.0) * factor)
    return copy(
        grams = oneDecimal(aiGrams),
        kcal = scaled(baseKcal),
        proteinG = scaled(baseProteinG),
        carbG = scaled(baseCarbG),
        fatG = scaled(baseFatG),
        baseGrams = oneDecimal(aiGrams),
        baseKcal = scaled(baseKcal),
        baseProteinG = scaled(baseProteinG),
        baseCarbG = scaled(baseCarbG),
        baseFatG = scaled(baseFatG),
        multiplier = 1.0,
        suggestedGrams = aiGrams,
        calibrationSamples = 0,
        calibrationRatio = 1.0
    )
}

/**
 * 补充修正入口（文字 / 图片 / 语音三条识别链路共用）。
 *
 * 文字输入，或点「语音输入」调系统 RecognizerIntent 把话转成文字
 * （和语音记录页同一套 Intent，不申请新权限、不花 AI 额度）；
 * 点「应用补充」才真正调用一次 AI，拿到局部补丁后先出差异预览，
 * 用户确认后才写回列表。歧义 / 版本过期 / 用户已手动改过的条目一律不猜、不覆盖。
 */
@Composable
fun FoodRefinePanel(
    items: List<EditableItem>,
    refine: suspend (String) -> Result<FoodRefinePatch>,
    onApply: (List<EditableItem>) -> Unit,
    refineGuard: com.qingji.app.ui.viewmodel.RecognitionRequestGuard
) {
    val scope = rememberCoroutineScope()
    val voiceContext = androidx.compose.ui.platform.LocalContext.current
    var correctionText by remember { mutableStateOf("") }
    val isRefining by refineGuard.busy.collectAsState()
    var errorText by remember { mutableStateOf("") }
    var patch by remember { mutableStateOf<FoodRefinePatch?>(null) }
    var operations by remember { mutableStateOf<List<FoodRefineOperation>>(emptyList()) }
    var preview by remember { mutableStateOf<FoodRefineApplyResult?>(null) }
    var overwriteUserEdited by remember { mutableStateOf(false) }
    var snapshot by remember { mutableStateOf<List<EditableItem>?>(null) }
    /** 补丁已写入列表：仍允许一键整体回退到修订前。 */
    var applied by remember { mutableStateOf(false) }

    // 系统语音输入：与 VoiceRecordScreen 的降级分支完全相同的 Intent，
    // 不需要 RECORD_AUDIO 权限（系统界面自己管），转文字这一步完全免费。
    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val text = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!text.isNullOrBlank()) correctionText = text
    }

    fun recompute(ops: List<FoodRefineOperation>, overwrite: Boolean): FoodRefineApplyResult? {
        val currentPatch = patch ?: return null
        return FoodRefinePatchApplier.apply(
            current = items.toRefineItems(),
            patch = currentPatch.copy(operations = ops),
            expectedBaseRevision = items.refineBaseRevision(),
            overwriteUserEdited = overwrite
        )
    }

    fun resetDraft() {
        patch = null
        operations = emptyList()
        preview = null
        overwriteUserEdited = false
        correctionText = ""
    }

    val currentPreview: FoodRefineApplyResult? = preview
    val statusText = when {
        isRefining -> "正在处理"
        errorText.isNotBlank() || currentPreview?.rejectionReason?.isNotBlank() == true -> "修订失败"
        applied && currentPreview == null -> "已确认"
        currentPreview?.applied == true ->
            if (currentPreview.advice.isNotBlank()) "部分不确定" else "修订成功"
        currentPreview?.needClarify == true -> "等待补充"
        else -> "等待修订"
    }
    val statusColor = when (statusText) {
        "修订失败" -> DangerRed
        "修订成功", "已确认" -> QingJiGreenDark
        else -> TextSecondary
    }

    SectionCard(contentPadding = 14.dp) {
        // ---------- 第一部分：输入 ----------
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(s("补充修正"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Spacer(Modifier.weight(1f))
            Text(s(statusText), fontSize = 11.sp, color = statusColor)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = s("说一句要怎么改，例如「只喝了半杯牛奶」「上面鸡肉下面豆腐」「另外加个鸡蛋」。应用一次消耗 1 次 AI 额度。"),
            fontSize = 11.sp,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = correctionText,
            onValueChange = { correctionText = it },
            label = { Text(text = s("要补充修正什么？"), fontSize = 11.sp) },
            singleLine = false,
            minLines = 2,
            shape = RoundedCornerShape(8.dp),
            trailingIcon = {
                IconButton(onClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, sNow("说说要补充修正什么"))
                    }
                    if (!com.qingji.app.ui.components.canResolveSystemVoice(voiceContext, intent)) {
                        errorText = sNow("这台手机没有系统语音输入，请直接打字")
                    } else {
                        runCatching { voiceLauncher.launch(intent) }
                            .onFailure { errorText = sNow("这台手机没有系统语音输入，请直接打字") }
                    }
                }) {
                    Icon(Icons.Outlined.Mic, contentDescription = s("语音输入"), tint = QingJiGreenDark)
                }
            },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = SurfaceInput,
                unfocusedContainerColor = SurfaceInput,
                focusedIndicatorColor = QingJiGreen,
                unfocusedIndicatorColor = DividerColor,
                cursorColor = QingJiGreen
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        val canApplyRefine = !isRefining && correctionText.isNotBlank() && items.isNotEmpty()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(if (canApplyRefine) QingJiGreenLight else PageBackground)
                .clickable(enabled = canApplyRefine) {
                    if (!refineGuard.begin()) return@clickable
                    val job = scope.launch {
                        errorText = ""
                        applied = false
                        snapshot = items.toList()
                        refine(correctionText.trim()).fold(
                            onSuccess = { result ->
                                patch = result
                                operations = result.operations
                                overwriteUserEdited = false
                                preview = recompute(result.operations, false)
                            },
                            onFailure = { e -> com.qingji.app.util.AppErrorLog.record("补充修正", e.message, e); errorText = com.qingji.app.util.UserErrorMessage.ai(e, "补充修正失败，原记录没有改动。稍后重试") }
                        )
                        refineGuard.end()
                    }
                    refineGuard.attach(job)
                }
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (isRefining) s("正在分析…") else s("应用补充"),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (canApplyRefine) QingJiGreenDark else TextSecondary
            )
        }

        if (errorText.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            HintBox(text = errorText, isError = true)
        }

        // ---------- 第二部分：修订结果 ----------
        if (currentPreview != null) {
            Spacer(Modifier.height(12.dp))
            Text(s("修订结果"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)

            val softNote = currentPreview.advice.ifBlank {
                if (currentPreview.needClarify) currentPreview.clarification else ""
            }
            if (softNote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                HintBox(text = softNote, isError = false)
            }
            if (currentPreview.rejectionReason.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                HintBox(text = currentPreview.rejectionReason, isError = true)
            }

            if (currentPreview.changes.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                currentPreview.changes.forEach { change ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(PageBackground)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = s(change.kind.ifBlank { "修改" }) + " · " + change.before + " → " + change.after,
                                fontSize = 12.sp,
                                color = TextPrimary
                            )
                            if (change.reason.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(s("原因：") + (change.reason).toString(), fontSize = 11.sp, color = TextSecondary)
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = s("撤销"),
                            fontSize = 12.sp,
                            color = QingJiGreenDark,
                            modifier = Modifier
                                .clickable {
                                    val idx = change.operationIndex
                                    val next = if (idx in operations.indices) {
                                        operations.filterIndexed { i, _ -> i != idx }
                                    } else {
                                        operations.filterNot { op ->
                                            op.clientId == change.clientId && op.op == change.op
                                        }
                                    }
                                    operations = next
                                    preview = recompute(next, overwriteUserEdited)
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
            } else if (currentPreview.rejectionReason.isBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(s("没有可应用的改动，原记录保持不变。"), fontSize = 12.sp, color = TextSecondary)
            }

            val protectedCount = currentPreview.skipped.count { it.reason.contains("手动改过") }
            if (protectedCount > 0) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = overwriteUserEdited,
                        onCheckedChange = { checked ->
                            overwriteUserEdited = checked
                            preview = recompute(operations, checked)
                        }
                    )
                    Text(s("仍要覆盖这 ") + (protectedCount).toString() + s(" 条手动修改"), fontSize = 12.sp, color = TextSecondary)
                }
            }
            currentPreview.skipped.forEach { skipped ->
                // ADD 被跳过等原因明示给用户（如引导从食物库添加），文案走 L10n 双语。
                Text(s("已跳过：") + s(skipped.reason), fontSize = 11.sp, color = TextSecondary)
            }

            // ---------- 第三部分：操作 ----------
            Spacer(Modifier.height(10.dp))
            PrimaryButton(
                text = if (applied) s("修订已应用") else s("确认应用修订（") + (currentPreview.changes.size).toString() + s(" 条）"),
                enabled = currentPreview.applied && !applied,
                onClick = {
                    onApply(items.mergeRefineResult(currentPreview))
                    applied = true
                    resetDraft()
                }
            )
        }

        val revertSnapshot = snapshot
        if (revertSnapshot != null && (currentPreview != null || applied)) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = s("整体恢复到修订前"),
                fontSize = 12.sp,
                color = QingJiGreenDark,
                modifier = Modifier
                    .clickable {
                        onApply(revertSnapshot)
                        snapshot = null
                        applied = false
                        resetDraft()
                    }
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }
    }
}

/** 结果列表：标题 + 合计 + 每一条紧凑候选卡（A 版）。 */
@Composable
fun EditableFoodList(
    items: SnapshotStateList<EditableItem>,
    onUpdate: (Int, EditableItem) -> Unit,
    onDelete: (Int) -> Unit,
    onScale: (Int, Double) -> Unit,
    enabled: Boolean = true,
    deleteLabel: String? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = s("识别结果（") + (items.size).toString() + s(" 条，请核对）"),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = s("共 ") + (items.sumOf { it.kcal.toDoubleOrNull() ?: 0.0 }.toInt()).toString() + s(" 千卡"),
            fontSize = 12.sp,
            color = TextSecondary
        )
    }
    Spacer(Modifier.height(8.dp))

    val verdict = items.verdict()

    items.forEachIndexed { index, item ->
        // 识别完贴纸落位（2026-12-26 mulin 定）：候选卡按条错峰从上方
        // 落下、spring 弹一下落稳；key 绑 clientId，编辑/重组不重播，
        // 重新识别换新候选才再落一次。关页面切换动画直接落位。
        key(item.clientId) {
        val landingEnabled =
            com.qingji.app.ui.LocalAppSettings.current.pageTransition
        val landing = remember(item.clientId) {
            Animatable(if (landingEnabled) 0f else 1f)
        }
        LaunchedEffect(item.clientId) {
            if (landingEnabled && landing.value < 1f) {
                kotlinx.coroutines.delay((index * 90L).coerceAtMost(450L))
                landing.animateTo(
                    1f,
                    spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessLow)
                )
            }
        }
        val landingDensity = LocalDensity.current
        val landingDropPx = with(landingDensity) { 44.dp.toPx() }
        Box(
            modifier = Modifier.graphicsLayer {
                val p = landing.value
                translationY = (1f - p) * -landingDropPx
                rotationZ = (1f - p) * if (index % 2 == 0) -1.6f else 1.6f
                alpha = (p * 2.4f).coerceIn(0f, 1f)
            }
        ) {
        EditableFoodRow(
            item = item,
            issue = verdict.issues.firstOrNull { it.index == index }?.reason,
            enabled = enabled,
            deleteLabel = deleteLabel ?: s("删除这条"),
            onNameChange = { onUpdate(index, item.copy(name = it).markFieldEdited("name")) },
            onGramsChange = { onUpdate(index, item.withGrams(it).markFieldEdited("grams")) },
            onKcalChange = { onUpdate(index, item.copy(kcal = it).rebase().markNutritionFieldEdited("kcal")) },
            onProteinChange = { onUpdate(index, item.copy(proteinG = it).rebase().markNutritionFieldEdited("proteinG")) },
            onCarbChange = { onUpdate(index, item.copy(carbG = it).rebase().markNutritionFieldEdited("carbG")) },
            onFatChange = { onUpdate(index, item.copy(fatG = it).rebase().markNutritionFieldEdited("fatG")) },
            onScale = { onScale(index, it) },
            onRestoreAiPortion = { onUpdate(index, item.restoreAiPortion().markFieldEdited("grams")) },
            onDelete = { onDelete(index) }
        )
        }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** 数字展示去掉无意义的 .0：160.0 显示 160，15.5 保留。 */
private fun fmtNum(raw: String): String {
    val v = raw.toDoubleOrNull() ?: return raw
    return if (v == v.toInt().toDouble()) v.toInt().toString() else oneDecimal(v)
}

/**
 * 一条候选（A 紧凑卡片）：默认只看名称/热量/份量/三大营养素，
 * 点「修改」才展开输入框；份量倍数有选中态，点了立刻显示换算结果。
 * enabled=false 时整卡变灰只读（重新识别期间的上一轮结果）。
 */
@Composable
private fun EditableFoodRow(
    item: EditableItem,
    issue: String?,
    enabled: Boolean,
    deleteLabel: String,
    onNameChange: (String) -> Unit,
    onGramsChange: (String) -> Unit,
    onKcalChange: (String) -> Unit,
    onProteinChange: (String) -> Unit,
    onCarbChange: (String) -> Unit,
    onFatChange: (String) -> Unit,
    onScale: (Double) -> Unit,
    onRestoreAiPortion: () -> Unit = {},
    onDelete: () -> Unit
) {
    SectionCard(contentPadding = 14.dp) {
        var editing by remember { mutableStateOf(false) }
        var showDetails by remember { mutableStateOf(false) }
        var showPortionSheet by remember { mutableStateOf(false) }
        val gramsNow = item.grams.toDoubleOrNull() ?: 0.0
        val portionLabel = if (item.unit.isNotBlank() && item.gramsPerUnit > 0) {
            val count = PortionRules.countForGrams(gramsNow, item.gramsPerUnit)
            val countText = if (count == count.toInt().toDouble()) {
                count.toInt().toString()
            } else oneDecimal(count)
            countText + s(com.qingji.app.ui.components.portionUnitLabel(item.unit)) +
                " · " + fmtNum(item.grams) + s(" 克")
        } else fmtNum(item.grams) + s(" 克")

        Column(
            modifier = if (enabled) Modifier else Modifier.alpha(0.45f)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 纸面感贴纸：食物 emoji 贴在白纸背卡上、微倾带投影，
                // 与等待页/详情贴纸同一语言；候选还没生成实拍抠图，
                // 先用 emoji，确认保存后详情换实拍贴纸。
                // （自绘标准化贴纸 2026-12-26 mulin 真机看后定删，
                // 还不如 emoji，恢复 emoji 优先、实拍抠图保留。）
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .rotate(if (item.name.hashCode() % 2 == 0) -3f else 3f)
                        .shadow(4.dp, RoundedCornerShape(12.dp), clip = false)
                        .background(StickerPaper, RoundedCornerShape(12.dp))
                        .padding(5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = com.qingji.app.domain.FoodIcon.emoji(item.name),
                        fontSize = 34.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = item.name.ifBlank { s("未命名食物") },
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = fmtNum(item.kcal) + s(" 千卡"),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = QingJiGreenDark
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = portionLabel +
                    if (item.amountText.isNotBlank() && item.unit.isBlank()) {
                        " · " + s("AI 估：") + item.amountText
                    } else "",
                fontSize = 13.sp,
                color = TextSecondary
            )
            Text(
                text = s("蛋白 ") + fmtNum(item.proteinG) + "g  " +
                    s("碳水 ") + fmtNum(item.carbG) + "g  " +
                    s("脂肪 ") + fmtNum(item.fatG) + "g",
                fontSize = 12.sp,
                color = TextSecondary
            )

            // 一条只留一句提醒：校验错误优先，其次置信度低；不再每卡刷两行小字。
            val warning = when {
                issue != null -> s("需要核对：") + s(issue)
                item.confidence < 0.6 -> s("把握不大，请核对份量")
                item.nutritionUnknown -> s("营养字段未给全 · 点修改逐项补齐后才能保存")
                else -> null
            }
            if (warning != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = warning,
                    fontSize = 12.sp,
                    color = if (issue != null) DangerRed else TextPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (issue != null) DangerRed.copy(alpha = 0.10f)
                            else com.qingji.app.ui.theme.WarnOrange.copy(alpha = 0.16f)
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            if (item.calibrationSamples > 0 && item.aiGrams > 0.0) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(QingJiGreenLight)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = s("按你以往份量校准（AI 估 ") + fmtNum(oneDecimal(item.aiGrams)) +
                            s(" 克 → ") + fmtNum(oneDecimal(item.suggestedGrams)) + s(" 克）"),
                        fontSize = 12.sp,
                        color = QingJiGreenDark,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = s("恢复 AI 估算"),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = QingJiGreenDark,
                        modifier = Modifier
                            .clickable(enabled = enabled) { onRestoreAiPortion() }
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(s("份量"), fontSize = 12.sp, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PortionRules.MULTIPLIERS.forEach { multiplier ->
                    val selected = item.multiplier == multiplier
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) QingJiGreen else PageBackground)
                            .clickable(enabled = enabled) { onScale(multiplier) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = PortionRules.label(multiplier),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) Color.White else TextPrimary
                        )
                    }
                }
            }
            if (item.multiplier != 1.0) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = s("改成 ") + PortionRules.label(item.multiplier) + s(" 后：") +
                        fmtNum(item.grams) + s(" 克 · ") + fmtNum(item.kcal) + s(" 千卡"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark
                )
            }

            if (editing) {
                Spacer(Modifier.height(10.dp))
                SmallField(
                    value = item.name,
                    onValueChange = onNameChange,
                    label = s("名称"),
                    modifier = Modifier.fillMaxWidth(),
                    isNumber = false
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallField(
                        value = item.grams,
                        onValueChange = onGramsChange,
                        label = s("克数 g"),
                        modifier = Modifier.weight(1f),
                        isNumber = true
                    )
                    SmallField(
                        value = item.kcal,
                        onValueChange = onKcalChange,
                        label = s("热量 kcal"),
                        modifier = Modifier.weight(1f),
                        isNumber = true
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (showDetails) s("收起") else s("营养详情"),
                    fontSize = 12.sp,
                    color = QingJiGreenDark,
                    modifier = Modifier
                        .clickable(enabled = enabled) { showDetails = !showDetails }
                        .padding(vertical = 4.dp)
                )
                if (showDetails) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallField(
                            value = item.proteinG,
                            onValueChange = onProteinChange,
                            label = s("蛋白 g"),
                            modifier = Modifier.weight(1f),
                            isNumber = true
                        )
                        SmallField(
                            value = item.carbG,
                            onValueChange = onCarbChange,
                            label = s("碳水 g"),
                            modifier = Modifier.weight(1f),
                            isNumber = true
                        )
                        SmallField(
                            value = item.fatG,
                            onValueChange = onFatChange,
                            label = s("脂肪 g"),
                            modifier = Modifier.weight(1f),
                            isNumber = true
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PageBackground)
                        .clickable(enabled = enabled) { editing = !editing }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (editing) s("收起") else s("修改"),
                        fontSize = 13.sp,
                        color = TextPrimary
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PageBackground)
                        .clickable(enabled = enabled) { showPortionSheet = true }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(s("调整份量"), fontSize = 13.sp, color = TextPrimary)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(PageBackground)
                        .clickable(enabled = enabled) { onDelete() }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(deleteLabel, fontSize = 13.sp, color = DangerRed)
                }
            }
        }

        if (showPortionSheet && enabled) {
            com.qingji.app.ui.components.PortionEditSheet(
                title = item.name,
                unit = item.unit,
                gramsPerUnit = item.gramsPerUnit,
                initialGrams = gramsNow,
                kcalAtInitial = item.kcal.toDoubleOrNull() ?: 0.0,
                onDismiss = { showPortionSheet = false },
                onConfirm = { newGrams ->
                    onGramsChange(oneDecimal(newGrams))
                    showPortionSheet = false
                }
            )
        }
    }
}

/**
 * 底部保存区。三个识别页共用，判断口径只有一份：
 * 有任意一条数据不自洽就禁用保存，并把原因写在按钮下方。
 * 用户把数值改到自洽（或删掉那条）后，下一帧自动解禁。
 */
@Composable
fun ConfirmSaveBar(
    items: List<EditableItem>,
    onSave: () -> Unit,
    hint: String = sNow("保存后自动回到首页，数据只存本机")
) {
    val verdict = items.verdict()
    // 与识别任务页同口径：条数和千卡记左侧，按钮缩小只留「全部保存」四字不换行；
    // 数据不自洽时按钮禁用，原因仍写在下方红字
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = s("共 ") + items.size.toString() + s(" 条 · ") +
                items.sumOf { it.kcal.toDoubleOrNull() ?: 0.0 }.toInt().toString() + s(" 千卡"),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        PrimaryButton(
            text = s("全部保存"),
            enabled = items.isNotEmpty() && verdict.canSave,
            onClick = onSave,
            modifier = Modifier.width(132.dp)
        )
    }
    if (!verdict.canSave && items.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        Text(text = verdict.summary, fontSize = 11.sp, color = DangerRed)
    }
    Spacer(Modifier.height(8.dp))
    Text(text = hint, fontSize = 11.sp, color = TextSecondary)
}

@Composable
private fun SmallField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isNumber: Boolean
) {
    Column(modifier = modifier) {
        Text(text = label, fontSize = 11.sp, color = TextSecondary, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (isNumber) KeyboardType.Decimal else KeyboardType.Text
            ),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = SurfaceInput,
                unfocusedContainerColor = SurfaceInput,
                focusedIndicatorColor = QingJiGreen,
                unfocusedIndicatorColor = DividerColor,
                cursorColor = QingJiGreen
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * 「记到哪一天」一行（v3.5.0）：默认今天，点右侧文字弹出日期/时/分三列滚轮。
 * 文字 / 拍照 / 语音三条识别链路共用；弹层本身直接复用运动模块的
 * ExerciseDateTimeWheelSheet（最多回看最近 7 天）。
 */
@Composable
fun RecordDateRow(date: LocalDate, onClick: () -> Unit) {
    val today = AppClock.today()
    val label = when (date) {
        today -> s("今天")
        today.minusDays(1) -> s("昨天")
        today.minusDays(2) -> s("前天")
        else -> (date.monthValue).toString() + s(" 月 ") + (date.dayOfMonth).toString() + s(" 日")
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = s("记到哪一天"), fontSize = 13.sp, color = TextSecondary)
        Spacer(Modifier.weight(1f))
        Text(
            text = label,
            fontSize = 13.sp,
            color = QingJiGreenDark,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable { onClick() }
                .padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}
