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
        val reSplit: Boolean = false,
        val photoCount: Int = 1,
        val beforeAfter: Boolean = false
    )

    fun visionText(ctx: Context): String = buildString {
        append("识别这份食物并估算份量。")
        append("默认按整份记录；只有明确可分辨的多道独立菜才逐条输出，拆不出来不要报错也不要硬拆。\n")
        append("taskId=").append(ctx.taskId.ifBlank { "unknown" }).append('\n')
        append("记录日期=").append(ctx.date.ifBlank { "unknown" }).append('\n')
        append("餐次=").append(ctx.mealType.ifBlank { "unknown" }).append('\n')
        if (ctx.beforeAfter) {
            append("这是饭前饭后两张图：第一张饭前、第二张饭后。只估算实际吃掉的差量，不要把饭前整份和饭后剩余重复相加。\n")
        } else if (ctx.photoCount > 1) {
            append("这是同一餐的").append(ctx.photoCount).append("张多角度照片：合并识别，不要把同一道菜在不同照片里重复计数。\n")
        }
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
