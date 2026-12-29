package com.qingji.app.data.remote.ai

import com.qingji.app.data.remote.AiFoodItem
import com.qingji.app.data.remote.AiRecognitionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** QJ-UNIFIED-REPAIR-V2 第二部分：初次识别质量与可观测性回归。 */
class AiRecognitionQualityTest {

    private fun sourceOf(relative: String): String {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = java.io.File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private fun item(name: String, grams: Double, kcal: Double = 100.0, confidence: Double = 0.9) =
        AiFoodItem(name, "", "", grams, kcal, 5.0, 10.0, 3.0, confidence)

    @Test
    fun `parser读取营养来源并压低估算置信度`() {
        val json = """{"meal_type":"lunch","items":[{"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.9,"nutrition_source":"catalog"},{"name":"神秘炖菜","grams":200,"kcal":220,"protein_g":8,"carb_g":20,"fat_g":8,"confidence":0.9,"nutrition_source":"estimate"}],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        // AI 自报 catalog 不算数，本地食物库命中才标 catalog
        assertEquals("estimate", result.items[0].nutritionSource)
        assertEquals("estimate", result.items[1].nutritionSource)
        assertTrue(result.items[1].confidence <= 0.59)
    }

    @Test
    fun `parser读取每道菜bbox供贴纸分件`() {
        // 千分比数组、对象写法、整图假框、没给，四种都要处理
        val json = """{"meal_type":"lunch","items":[
          {"name":"番茄炒蛋","grams":200,"kcal":220,"protein_g":8,"carb_g":10,"fat_g":16,"confidence":0.9,"bbox":[50,100,450,900]},
          {"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.9,"bbox":{"x_min":550,"y_min":100,"x_max":950,"y_max":900}},
          {"name":"汤","grams":250,"kcal":60,"protein_g":3,"carb_g":5,"fat_g":3,"confidence":0.9,"bbox":[0,0,1000,1000]},
          {"name":"咸菜","grams":30,"kcal":20,"protein_g":1,"carb_g":3,"fat_g":0,"confidence":0.9}
        ],"advice":"","need_clarify":false}"""
        val items = AiRecognitionParser.parse(json).items
        assertEquals("0.0500,0.1000,0.4500,0.9000", items[0].stickerRegion)
        assertEquals("0.5500,0.1000,0.9500,0.9000", items[1].stickerRegion)
        // 整图框对分件没信息量，丢弃走连通域
        assertEquals("", items[2].stickerRegion)
        assertEquals("", items[3].stickerRegion)
    }

    @Test
    fun `包装标签每百克本地折算覆盖模型总量`() {
        // 汤老鸭爆鸭腿标签：1175千焦/蛋白34.5/脂肪12.6/碳水7.2 每100克。
        // 模型自己算的总量故意给错，本地折算必须覆盖：1175/4.184≈280.8千卡。
        val json = """{"meal_type":"snack","items":[{"name":"爆鸭腿（香辣味）","grams":120,"kcal":999,"protein_g":99,"carb_g":99,"fat_g":50,"confidence":0.9,"nutrition_source":"label","label_per100":{"energy_kj":1175,"protein_g":34.5,"carb_g":7.2,"fat_g":12.6},"net_grams":120}],"advice":"","need_clarify":false}"""
        val item = AiRecognitionParser.parse(json).items[0]
        assertEquals("label", item.nutritionSource)
        assertEquals(120.0, item.grams, 0.01)
        assertEquals(337.0, item.kcal, 1.0)
        assertEquals(41.4, item.proteinG, 0.1)
        assertEquals(15.1, item.fatG, 0.1)
    }

    @Test
    fun `包装标签没净含量按每百克展示并提示核对`() {
        val json = """{"meal_type":"snack","items":[{"name":"爆鸭腿（香辣味）","grams":120,"kcal":337,"protein_g":41.4,"carb_g":8.6,"fat_g":15.1,"confidence":0.9,"nutrition_source":"label","label_per100":{"energy_kj":1175,"protein_g":34.5,"carb_g":7.2,"fat_g":12.6},"net_grams":0}],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        val item = result.items[0]
        // 图上没印净含量就不编120克：按每100克，置信度压低并提示。
        assertEquals(100.0, item.grams, 0.01)
        assertEquals(280.8, item.kcal, 1.0)
        assertTrue(item.confidence <= 0.5)
        assertTrue(result.advice.contains("净含量"))
    }

    @Test
    fun `自报label无标签证据降为estimate`() {
        // 模型把含肉菜估算自报 label、无 label_per100：不许跳过库校正与护栏
        val json = """{"meal_type":"lunch","items":[{"name":"冬瓜炒鸭肉","grams":150,"kcal":18,"protein_g":0.6,"carb_g":3.9,"fat_g":0.3,"confidence":0.9,"nutrition_source":"label"}],"advice":"","need_clarify":false}"""
        val item = AiRecognitionParser.parse(json).items[0]
        assertEquals("estimate", item.nutritionSource)
        assertTrue(item.confidence <= 0.59)
    }

    @Test
    fun `缺份量时按常见份量估算并降低置信度`() {
        val json = """{"meal_type":"lunch","items":[{"name":"鸡蛋","kcal":72,"protein_g":6,"carb_g":1,"fat_g":5,"confidence":0.9,"nutrition_source":"catalog"}],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        assertEquals(100.0, result.items[0].grams, 0.01)
        assertTrue(result.items[0].confidence <= 0.4)
        assertTrue(result.advice.contains("份量"))
    }

    @Test
    fun `少量调味料并入主菜不单独成条`() {
        val result = AiRecognitionResult(
            mealType = "lunch",
            items = listOf(item("番茄炒蛋", 250.0, 300.0), item("食用油", 8.0, 72.0)),
            totalKcal = 372.0, advice = "", needClarify = false
        )
        val cleaned = AiRecognitionSanitizer.sanitize(result)
        assertEquals(1, cleaned.items.size)
        assertEquals(258.0, cleaned.items[0].grams, 0.01)
        assertEquals(372.0, cleaned.items[0].kcal, 0.01)
        assertTrue(cleaned.advice.contains("调味料"))
    }

    @Test
    fun `调味料并入最大主菜不是第一道且不污染label`() {
        val label = AiFoodItem(
            name = "包装酸奶", nameEn = "", amountText = "", grams = 400.0,
            kcal = 280.0, proteinG = 12.0, carbG = 20.0, fatG = 16.0,
            confidence = 0.9, nutritionSource = "label"
        )
        val result = AiRecognitionResult(
            mealType = "lunch",
            items = listOf(
                item("凉拌黄瓜", 80.0, 40.0),
                label,
                item("红烧牛肉", 350.0, 700.0),
                item("食用油", 10.0, 90.0),
                item("盐", 2.0, 0.0)
            ),
            totalKcal = 1110.0, advice = "", needClarify = false
        )
        val cleaned = AiRecognitionSanitizer.sanitize(result)
        assertEquals(3, cleaned.items.size)
        val beef = cleaned.items.first { it.name == "红烧牛肉" }
        assertEquals(362.0, beef.grams, 0.01)
        assertEquals(790.0, beef.kcal, 0.01)
        // 第一道小菜与 label 卡原样，不被调味料污染
        assertEquals(80.0, cleaned.items.first { it.name == "凉拌黄瓜" }.grams, 0.01)
        val labelAfter = cleaned.items.first { it.name == "包装酸奶" }
        assertEquals(400.0, labelAfter.grams, 0.01)
        assertEquals("label", labelAfter.nutritionSource)
        assertTrue(cleaned.advice.contains("红烧牛肉"))
    }

    @Test
    fun `原料被误拆时保留记录但降置信度`() {
        val result = AiRecognitionResult(
            mealType = "lunch",
            items = listOf(item("番茄炒蛋", 250.0), item("番茄", 50.0)),
            totalKcal = 150.0, advice = "", needClarify = false
        )
        val cleaned = AiRecognitionSanitizer.sanitize(result)
        assertEquals(2, cleaned.items.size)
        assertTrue(cleaned.items[1].confidence <= 0.4)
        assertTrue(cleaned.advice.contains("原料"))
    }

    @Test
    fun `提示词明确多菜独立且禁止编造营养`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/data/remote/ai/AiPrompts.kt")
        assertTrue(source.contains("禁止编造精确数字"))
        assertTrue(source.contains("nutrition_source"))
        assertTrue(source.contains("默认按整体一餐/一盘菜记录"))
        assertTrue(source.contains("拆不出来不是失败"))
    }

    @Test
    fun `仓储层包含解析重试与parse match埋点`() {
        val source = sourceOf("app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt")
        assertTrue(source.contains("startsWith") && source.contains("PARSE:"))
        assertTrue(source.contains("RecognitionPerf.stage(requestId, \"parse\")"))
        assertTrue(source.contains("RecognitionPerf.stage(requestId, \"match\")"))
    }
    @Test
    fun `空items按软失败返回而不是硬报错`() {
        val json = """{"meal_type":"lunch","items":[],"advice":"看不清是不是两道菜","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        assertTrue(result.items.isEmpty())
        assertTrue(result.needClarify)
        assertTrue(result.advice.contains("没有识别到食物"))
    }

    @Test
    fun `拍照页支持用户补充描述并传入仓储`() {
        val vm = sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/ImageRecordViewModel.kt")
        val repo = sourceOf("app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt")
        val screen = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/ImageRecordScreen.kt")
        assertTrue(vm.contains("userHint"))
        assertTrue(repo.contains("RecognitionRequestBuilder.visionText"))
        // 阶段 1：补充描述随任务落库，执行器读任务参数再调仓储识别
        assertTrue(screen.contains("vm.submitImageTask("))
        assertTrue(screen.contains("userHint = hint"))
        assertTrue(vm.contains("RecognitionSettingsJson.encode(settings)"))
    }

    @Test
    fun `V01请求文本包含taskId日期餐次与用户描述`() {
        val text = com.qingji.app.domain.RecognitionRequestBuilder.visionText(
            com.qingji.app.domain.RecognitionRequestBuilder.Context(
                taskId = "task-1", date = "2026-12-02", mealType = "lunch",
                hint = "上面是奥尔良烤鸡肉，下面是黑豆花煮蘑菇"
            )
        )
        assertTrue(text.contains("taskId=task-1"))
        assertTrue(text.contains("记录日期=2026-12-02"))
        assertTrue(text.contains("餐次=lunch"))
        assertTrue(text.contains("上面是奥尔良烤鸡肉"))
    }

    @Test
    fun `重新拆解请求保留原上下文并追加拆分指令`() {
        val text = com.qingji.app.domain.RecognitionRequestBuilder.visionText(
            com.qingji.app.domain.RecognitionRequestBuilder.Context(
                taskId = "task-1", date = "2026-12-02", mealType = "lunch",
                hint = "上面鸡肉下面豆腐", reSplit = true
            )
        )
        assertTrue(text.contains("重新拆分请求"))
        assertTrue(text.contains("逐条输出"))
        assertTrue(text.contains("上面鸡肉下面豆腐"))
    }

    @Test
    fun `营养字段缺失时标记unknown`() {
        val json = """{"meal_type":"lunch","items":[{"name":"神秘菜","grams":100,"kcal":120,"protein_g":5,"confidence":0.7,"nutrition_source":"estimate"}],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        assertTrue(result.items[0].nutritionUnknown)
        assertTrue(result.items[0].confidence <= 0.45)
    }

    @Test
    fun `任务页有重新拆分入口`() {
        val screen = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/RecognitionTaskScreen.kt")
        assertTrue(screen.contains("多道菜才用：重新拆分"))
        assertTrue(screen.contains("reSplit = true"))
    }

    @Test
    fun `修订请求守卫由ViewModel持有`() {
        val textVm = sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/TextAiViewModel.kt")
        val imageVm = sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/ImageRecordViewModel.kt")
        val panel = sourceOf("app/src/main/java/com/qingji/app/ui/screen/record/RecordConfirm.kt")
        assertTrue(textVm.contains("val refineGuard = RecognitionRequestGuard()"))
        assertTrue(imageVm.contains("val refineGuard = RecognitionRequestGuard()"))
        assertTrue(panel.contains("refineGuard.begin()"))
        assertTrue(panel.contains("refineGuard.attach(job)"))
    }

    @Test
    fun `拆不出多条时顶层食物名按整份保留而不是报错`() {
        val json = """{"meal_type":"lunch","food_name":"混合饭菜","grams":300,"kcal":360,"protein_g":12,"carb_g":45,"fat_g":14,"advice":"看起来是混在一起的一盘","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        assertEquals(1, result.items.size)
        assertEquals("混合饭菜", result.items[0].name)
        assertEquals(300.0, result.items[0].grams, 0.01)
        assertFalse(result.needClarify)
        assertTrue(result.advice.contains("按整份记录"))
    }

    @Test
    fun `空items区分原因`() {
        val empty = AiRecognitionParser.parse("""{"meal_type":"lunch","items":[],"advice":"","need_clarify":false}""")
        assertEquals("EMPTY_ITEMS", empty.failureReason)
        val invalid = AiRecognitionParser.parse("""{"meal_type":"lunch","items":[{}],"advice":"","need_clarify":false}""")
        assertEquals("NO_VALID_NAME", invalid.failureReason)
    }


    @Test
    fun `多菜逐条保留且完全重复只留一条`() {
        val json = """{"meal_type":"dinner","items":[
          {"name":"宫保鸡丁","grams":250,"kcal":380,"protein_g":28,"carb_g":18,"fat_g":22,"confidence":0.7,"nutrition_source":"estimate"},
          {"name":"清炒青菜","grams":200,"kcal":90,"protein_g":4,"carb_g":8,"fat_g":5,"confidence":0.7,"nutrition_source":"estimate"},
          {"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.8,"nutrition_source":"estimate"},
          {"name":"米饭","grams":150,"kcal":174,"protein_g":4,"carb_g":39,"fat_g":1,"confidence":0.8,"nutrition_source":"estimate"}
        ],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        assertEquals(3, result.items.size)
        assertEquals(listOf("宫保鸡丁", "清炒青菜", "米饭"), result.items.map { it.name })
        assertTrue(result.advice.contains("重复"))
    }

    @Test
    fun `同名不同份量视为两份保留`() {
        val json = """{"meal_type":"lunch","items":[
          {"name":"水煮蛋","grams":50,"kcal":72,"protein_g":6,"carb_g":1,"fat_g":5,"confidence":0.8,"nutrition_source":"estimate"},
          {"name":"水煮蛋","grams":100,"kcal":144,"protein_g":12,"carb_g":2,"fat_g":10,"confidence":0.8,"nutrition_source":"estimate"}
        ],"advice":"","need_clarify":false}"""
        assertEquals(2, AiRecognitionParser.parse(json).items.size)
    }

    @Test
    fun `提示词一菜一卡不拆食材不重复计算`() {
        val prompts = sourceOf("app/src/main/java/com/qingji/app/data/remote/ai/AiPrompts.kt")
        assertTrue(prompts.contains("一桌多道菜"))
        assertTrue(prompts.contains("禁止既算整菜又把其中主料"))
        assertTrue(prompts.contains("只在 advice 问最关键的一个问题"))
        val layers = sourceOf("app/src/main/java/com/qingji/app/domain/ai/AiPromptLayers.kt")
        assertTrue(layers.contains("一菜一卡"))
        assertTrue(layers.contains("多个 proposals"))
        assertTrue(prompts.contains("兰州拉面普通碗约 450~600 千卡"))
        assertTrue(prompts.contains("禁止拿干重密度乘熟重"))
        assertTrue(layers.contains("兰州拉面普通碗"))
        assertTrue(layers.contains("禁止估到900千卡"))
        val vm = sourceOf("app/src/main/java/com/qingji/app/ui/viewmodel/AiChatViewModel.kt")
        assertTrue(vm.contains("generatedList.forEachIndexed"))
        assertFalse(vm.contains("firstNotNullOfOrNull"))
    }

    @Test
    fun `压力 超长自助菜单六十道菜全部解析不截断`() {
        val items = (1..60).joinToString(",") { i ->
            """{"name":"自助菜品$i","grams":${80 + i},"kcal":${100 + i},"protein_g":8,"carb_g":10,"fat_g":5,"confidence":0.7,"nutrition_source":"estimate"}"""
        }
        val json = """{"meal_type":"dinner","items":[$items],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        assertEquals(60, result.items.size)
        assertEquals("自助菜品60", result.items.last().name)
    }

    @Test
    fun `压力 截断JSON受控失败且完整重试可恢复`() {
        val full = """{"meal_type":"dinner","items":[{"name":"黄焖鸡米饭","grams":450,"kcal":650,"protein_g":30,"carb_g":80,"fat_g":20,"confidence":0.8,"nutrition_source":"estimate"}],"advice":"","need_clarify":false}"""
        val truncated = full.substring(0, full.length / 2)
        var controlled = false
        try {
            AiRecognitionParser.parse(truncated)
        } catch (e: Exception) {
            controlled = true
        }
        assertTrue("截断样本应受控抛错而非崩溃/假成功", controlled)
        // 模拟截断后以更大上限重试拿到完整输出
        val recovered = AiRecognitionParser.parse(full)
        assertEquals(1, recovered.items.size)
        assertEquals("黄焖鸡米饭", recovered.items[0].name)
    }

    @Test
    fun `压力 截断重试与预算接线`() {
        // P1-2 后预算收敛到 AiTokenBudget 单一口径：仓库只引用常量，
        // 4096 与截断文案在 AiModels 里定义，聊天/refine/analyze 共用。
        val repo = sourceOf("app/src/main/java/com/qingji/app/data/repository/QingJiRepository.kt")
        assertTrue(repo.contains("AiTokenBudget.DEFAULT_MAX_TOKENS"))
        assertFalse(repo.contains("maxTokens = 800"))
        assertTrue(repo.contains("truncationRetryMaxTokens"))
        assertTrue(repo.contains("disableThinking = true"))
        val models = sourceOf("app/src/main/java/com/qingji/app/data/remote/ai/AiModels.kt")
        assertTrue(models.contains("DEFAULT_MAX_TOKENS = 4096"))
        assertTrue(models.contains("换非思考模型"))
    }

    @Test
    fun `多图来源下标与饭前饭后差量解析且needClarify降级`() {
        val json = """{"meal_type":"lunch","items":[
          {"name":"饭团","grams":300,"kcal":355,"protein_g":7,"carb_g":77,"fat_g":3,"confidence":0.8,"source_image_index":0},
          {"name":"炸里脊","grams":50,"kcal":148,"protein_g":8,"carb_g":8,"fat_g":9,"confidence":0.8,"source_image_index":1},
          {"name":"白米饭","grams":200,"kcal":232,"protein_g":5,"carb_g":52,"fat_g":1,"confidence":0.55,"source_image_index":0,"before_grams":200,"after_grams":100,"eaten_grams":100}
        ],"advice":"剩余量不确定","need_clarify":true}"""
        val result = AiRecognitionParser.parse(json)
        assertEquals(listOf(0, 1, 0), result.items.map { it.sourceImageIndex })
        assertEquals(100.0, result.items[2].grams, 0.01)
        assertEquals(116.0, result.items[2].kcal, 0.01)
        assertEquals(100.0, result.items[2].eatenGrams, 0.01)
        assertFalse(result.needClarify)
    }

    @Test
    fun `饭前饭后重复条目只保留一条`() {
        val item = """{"name":"白米饭","grams":100,"kcal":118.5,"protein_g":3,"carb_g":26,"fat_g":0.5,"confidence":0.55}"""
        val result = AiRecognitionParser.parse(
            """{"meal_type":"lunch","items":[$item,$item],"advice":"","need_clarify":true}"""
        )
        assertEquals(1, result.items.size)
        assertFalse(result.needClarify)
    }

    @Test
    fun `解析容错剥fence思考块说明文字尾逗号与数组顶层`() {
        val item = """{"name":"米饭","grams":200,"kcal":232,"protein_g":5,"carb_g":52,"fat_g":1,}"""
        // fence + 首尾说明（含括号）+ 尾逗号
        val fenced = "好的，结果如下（共1项）：\n```json\n{\"items\":[$item],}\n```\n以上。"
        assertEquals(1, AiRecognitionParser.parse(fenced).items.size)
        // 思考块里有括号不能吞
        val think = "<think>看看 {不是json}</think>{\"items\":[$item]}"
        assertEquals(1, AiRecognitionParser.parse(think).items.size)
        // 顶层数组包 items
        assertEquals(1, AiRecognitionParser.parse("[$item]").items.size)
        // 结构特征只记形状
        val features = AiRecognitionParser.structuralFeatures(fenced)
        assertTrue(features.contains("fence=true"))
        assertTrue(features.contains("hasBrace=true"))
    }

    @Test
    fun `估算塞label_per100冒充label被拒`() {
        // v1.5.9：source=estimate 但 label_per100 有值，旧版任一>0 即判
        // label 跳过库校正；双条件门禁后必须降 estimate 并用估算值。
        val json = """{"meal_type":"lunch","items":[{"name":"清炒菠菜","grams":200,"kcal":110,"protein_g":5.6,"carb_g":8,"fat_g":6,"confidence":0.9,"nutrition_source":"estimate","label_per100":{"energy_kj":1920,"protein_g":9.9,"carb_g":10.4,"fat_g":42.6},"net_grams":200}],"advice":"","need_clarify":false}"""
        val item = AiRecognitionParser.parse(json).items[0]
        assertEquals("estimate", item.nutritionSource)
        assertEquals(110.0, item.kcal, 0.01)
        assertTrue(item.confidence <= 0.59)
    }

    @Test
    fun `真label缺失宏量保持未知不填0冒充`() {
        // 标签只读到能量+蛋白，碳水/脂肪字段缺失（非印了0）：
        // 判 label、确定性折算能量与蛋白，缺失项标未知待补。
        val json = """{"meal_type":"snack","items":[{"name":"蛋白棒","grams":60,"kcal":0,"protein_g":0,"carb_g":0,"fat_g":0,"confidence":0.9,"nutrition_source":"label","label_per100":{"energy_kj":1500,"protein_g":30},"net_grams":60}],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(json)
        val item = result.items[0]
        assertEquals("label", item.nutritionSource)
        assertTrue(item.nutritionUnknown)
        assertEquals(1500 / 4.184 * 0.6, item.kcal, 1.0)
        assertEquals(18.0, item.proteinG, 0.01)
        assertTrue(result.advice.contains("保持未知"))
    }

    @Test
    fun `真label完整不标未知且超上限只标suspect不改印刷值`() {
        val ok = """{"meal_type":"snack","items":[{"name":"蛋白棒","grams":60,"kcal":0,"protein_g":0,"carb_g":0,"fat_g":0,"confidence":0.9,"nutrition_source":"label","label_per100":{"energy_kj":1500,"protein_g":30,"carb_g":40,"fat_g":10},"net_grams":60}],"advice":"","need_clarify":false}"""
        assertFalse(AiRecognitionParser.parse(ok).items[0].nutritionUnknown)
        // 每100克能量折算 >900 千卡：印刷值保留，只压置信度标待核对。
        val over = """{"meal_type":"snack","items":[{"name":"神秘油膏","grams":100,"kcal":0,"protein_g":0,"carb_g":0,"fat_g":0,"confidence":0.9,"nutrition_source":"label","label_per100":{"energy_kj":4200,"protein_g":10,"carb_g":10,"fat_g":90},"net_grams":100}],"advice":"","need_clarify":false}"""
        val result = AiRecognitionParser.parse(over)
        val item = result.items[0]
        assertEquals("label", item.nutritionSource)
        assertTrue(item.kcal > 900.0)
        assertTrue(item.confidence <= 0.3)
        assertTrue(result.advice.contains("印刷值保留"))
    }

    @Test
    fun `label不被调味料并入或原料降级污染`() {
        val label = AiFoodItem(
            name = "鸡蛋", nameEn = "", amountText = "", grams = 100.0,
            kcal = 144.0, proteinG = 13.0, carbG = 3.0, fatG = 9.0,
            confidence = 0.9, nutritionSource = "label"
        )
        val main = AiFoodItem(
            name = "鸡蛋炒饭", nameEn = "", amountText = "", grams = 300.0,
            kcal = 450.0, proteinG = 12.0, carbG = 60.0, fatG = 15.0,
            confidence = 0.8, nutritionSource = "estimate"
        )
        val out = AiRecognitionSanitizer.sanitize(
            AiRecognitionResult("lunch", listOf(label, main), 594.0, "", false)
        )
        assertEquals("label", out.items.first { it.name == "鸡蛋" }.nutritionSource)
    }
}
