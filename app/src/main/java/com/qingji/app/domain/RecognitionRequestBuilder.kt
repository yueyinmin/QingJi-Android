package com.qingji.app.domain

/**
 * 图片+文字联合识别的请求文本构建器。
 * 纯函数，便于测试证明 taskId/日期/餐次/用户描述真实进入模型请求。
 */
object RecognitionRequestBuilder {

    /**
     * 相机识别设置抽屉的参数。全部可选，不选就不进提示词；
     * 选了就拼进用户补充描述随请求发给模型（优先采用），不是摆设。
     */
    data class RecognitionSettings(
        val note: String = "",
        val deep: Boolean = false,
        val sugar: String? = null,
        val oil: String? = null,
        val salt: String? = null,
        val cooking: String? = null,
        val sauce: Boolean? = null,
        val state: String? = null,
        val noSideDishes: Boolean = false,
        val rinsed: Boolean = false
    ) {
        /** 拼成给模型的设置说明；全不选返回空串。 */
        fun toHint(): String {
            val parts = mutableListOf<String>()
            sugar?.let { parts += "含糖量$it" }
            oil?.let { parts += "含油量$it" }
            salt?.let { parts += "含盐量$it" }
            cooking?.let { parts += "烹饪方式$it" }
            sauce?.let { parts += if (it) "添加了酱料" else "未添加酱料" }
            state?.let { parts += "食物状态$it" }
            if (noSideDishes) parts += "不吃配菜（配菜不计入）"
            if (rinsed) parts += "已过水（油盐按过水后估）"
            if (deep) parts += "深度识别：更仔细分辨菜品种类、隐藏食材与份量"
            val body = if (parts.isEmpty()) "" else "识别设置：" + parts.joinToString("、") + "。"
            val n = note.trim().take(100)
            return listOf(body, if (n.isBlank()) "" else "特殊说明：$n")
                .filter { it.isNotBlank() }.joinToString("")
        }
    }

    /**
     * 任务页只有一个「补充说明」入口：旧任务的 settings.note（相机抽屉的
     * 特殊说明）与 userHint（补充一句）合并回显，相同内容只留一份，
     * 重新识别时统一走 userHint，避免同一句话在提示词里出现两次。
     */
    fun mergeNote(note: String, userHint: String): String =
        listOf(note.trim(), userHint.trim())
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString("；")

    /** 快捷词点一下填入补充说明，再点一次移除；填入后仍可手改。 */
    fun toggleQuickWord(note: String, word: String): String {
        val current = note.trim()
        if (!current.contains(word)) {
            return if (current.isBlank()) word else "$current、$word"
        }
        return current.replace(word, "")
            .replace(Regex("[、，,；;]{2,}"), "、")
            .trim('、', '，', ',', '；', ';', ' ')
    }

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
            append("这是饭前饭后两张图：第一张饭前（source_image_index=0）、第二张饭后（source_image_index=1）。每道菜只输出一条差量结果：before_grams=饭前克数、after_grams=饭后剩余克数、eaten_grams=before_grams-after_grams，grams 必须等于 eaten_grams，营养按 eaten_grams 算。不要把饭前整份和饭后剩余各输出一条，也不要重复相加。看不清剩余量就保守估差量并降 confidence，不要 need_clarify=true。\n")
        } else if (ctx.photoCount > 1) {
            append("共").append(ctx.photoCount).append("张照片，按顺序编号 source_image_index=0..").append(ctx.photoCount-1).append("。两种拍法都可能：同一餐多角度（合并识别，同一道菜只输出一条）或每道菜一张特写（逐道输出）。每条必须填 source_image_index=这道菜主要出现的那张图编号；多角度同一道菜填最清楚的一张。不要把同一道菜在不同照片里重复计数，也不要把不同特写里的菜合并掉。\n")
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
