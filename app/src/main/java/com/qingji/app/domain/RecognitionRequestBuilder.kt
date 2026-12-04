package com.qingji.app.domain

/**
 * 图片+文字联合识别的请求文本构建器。
 * 纯函数，便于测试证明 taskId/日期/餐次/用户描述真实进入模型请求。
 */
object RecognitionRequestBuilder {

    data class Context(
        val taskId: String,
        val date: String,
        val mealType: String,
        val hint: String,
        val reSplit: Boolean = false
    )

    fun visionText(ctx: Context): String = buildString {
        append("识别这份食物并估算份量。")
        append("默认按整份记录；只有明确可分辨的多道独立菜才逐条输出，拆不出来不要报错也不要硬拆。\n")
        append("taskId=").append(ctx.taskId.ifBlank { "unknown" }).append('\n')
        append("记录日期=").append(ctx.date.ifBlank { "unknown" }).append('\n')
        append("餐次=").append(ctx.mealType.ifBlank { "unknown" }).append('\n')
        if (ctx.reSplit) {
            append("这是重新拆分请求：请复用同一张图片和下面的用户描述，" +
                "把可分辨的每一道独立菜分别输出，不要合并，也不要重新拍照。\n")
        }
        val hint = ctx.hint.trim()
        if (hint.isNotBlank()) append("用户补充描述（优先采用）：").append(hint).append('\n')
        else append("用户补充描述：无\n")
        append("未知份量或营养可留空/标记估算，禁止编造精确值。")
    }
}
