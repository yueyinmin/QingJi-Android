package com.qingji.app.ui.screen.record

import com.qingji.app.data.recognition.RecognitionCandidatePayload

/**
 * 识别占位链路阶段 1：候选持久化载荷 ↔ 界面 EditableItem 转换。
 * 字段一一对应（含用户编辑态/基准/unit），任务页直接复用
 * EditableFoodList，不另写一套候选编辑 UI。
 */
fun RecognitionCandidatePayload.toEditableItem(): EditableItem = EditableItem(
    name = name,
    nameEn = nameEn,
    grams = grams,
    kcal = kcal,
    proteinG = proteinG,
    carbG = carbG,
    fatG = fatG,
    confidence = confidence,
    amountText = amountText,
    aiName = aiName,
    baseGrams = baseGrams,
    baseKcal = baseKcal,
    baseProteinG = baseProteinG,
    baseCarbG = baseCarbG,
    baseFatG = baseFatG,
    multiplier = multiplier,
    clientId = clientId,
    userEdited = userEdited,
    baseRevision = baseRevision,
    editedFields = editedFields,
    sourceClientIds = sourceClientIds,
    changeReason = changeReason,
    nutritionSource = nutritionSource,
    nutritionUnknown = nutritionUnknown,
    unit = unit,
    gramsPerUnit = gramsPerUnit,
    sourceImageIndex = sourceImageIndex,
    stickerRegion = stickerRegion,
    beforeGrams = beforeGrams,
    afterGrams = afterGrams,
    eatenGrams = eatenGrams,
    aiGrams = aiGrams,
    suggestedGrams = suggestedGrams,
    calibrationSamples = calibrationSamples,
    calibrationRatio = calibrationRatio
)

fun EditableItem.toCandidatePayload(): RecognitionCandidatePayload = RecognitionCandidatePayload(
    clientId = clientId,
    name = name,
    nameEn = nameEn,
    grams = grams,
    kcal = kcal,
    proteinG = proteinG,
    carbG = carbG,
    fatG = fatG,
    confidence = confidence,
    amountText = amountText,
    aiName = aiName,
    baseGrams = baseGrams,
    baseKcal = baseKcal,
    baseProteinG = baseProteinG,
    baseCarbG = baseCarbG,
    baseFatG = baseFatG,
    multiplier = multiplier,
    userEdited = userEdited,
    baseRevision = baseRevision,
    editedFields = editedFields,
    sourceClientIds = sourceClientIds,
    changeReason = changeReason,
    nutritionSource = nutritionSource,
    nutritionUnknown = nutritionUnknown,
    unit = unit,
    gramsPerUnit = gramsPerUnit,
    sourceImageIndex = sourceImageIndex,
    stickerRegion = stickerRegion,
    beforeGrams = beforeGrams,
    afterGrams = afterGrams,
    eatenGrams = eatenGrams,
    aiGrams = aiGrams,
    suggestedGrams = suggestedGrams,
    calibrationSamples = calibrationSamples,
    calibrationRatio = calibrationRatio
)
