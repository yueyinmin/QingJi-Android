package com.qingji.app.domain.ai

import com.qingji.app.ai.agent.StructuredProposal
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AiActionCardGeneratorTest {
    @Test
    fun imageAnswerGeneratesCustomFoodProposal() {
        val generated = AiActionCardGenerator.forCustomFood(
            "我拍了这张图，加入自定义食物库",
            "「虾仁滑蛋盖饭」约 450 kcal，估算值。"
        )
        assertNotNull(generated)
        assertEquals("CUSTOM_FOOD_ADD", generated!!.proposalType)
        assertTrue(generated.afterJson.contains("ESTIMATED"))
        assertTrue(generated.payload.summary.contains("估算"))
    }

    @Test
    fun foodLogAndTrainingPlanGenerateDistinctProposals() {
        val food = AiActionCardGenerator.forFoodLog("记录到午餐：虾仁滑蛋盖饭", "虾仁滑蛋盖饭约 450 kcal")
        val plan = AiActionCardGenerator.forTrainingPlan("给我今天的训练计划并添加到训练里", "深蹲、俯卧撑、平板支撑")
        assertNotNull(food)
        assertNotNull(plan)
        assertEquals("FOOD_LOG_ADD", food!!.proposalType)
        assertEquals("TRAINING_PLAN_CREATE", plan!!.proposalType)
        assertTrue(food.afterJson.contains("lunch"))
        assertTrue(plan.afterJson.contains("深蹲"))
    }
    @Test
    fun completeFoodLogIntentGeneratesCard() {
        val generated = AiActionCardGenerator.generate(
            "今天午餐吃了一碗牛肉面，大约500克，帮我记录。",
            "牛肉面约 500 kcal"
        )!!
        assertEquals("FOOD_LOG_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("牛肉面"))
        assertTrue(generated.afterJson.contains("lunch"))
        assertTrue(generated.afterJson.contains("500"))
    }

    @Test
    fun missingFoodTriggersClarification() {
        val text = AiActionCardGenerator.clarification("我刚才吃了一碗，帮我记下来。")
        assertNotNull(text)
        assertTrue(text!!.contains("什么食物"))
    }

    @Test
    fun missingMealTriggersClarification() {
        val text = AiActionCardGenerator.clarification("我吃了牛肉面一碗，帮我记下来。")
        assertNotNull(text)
        assertTrue(text!!.contains("早餐"))
    }

    @Test
    fun missingAmountTriggersClarification() {
        val text = AiActionCardGenerator.clarification("今天午餐吃了牛肉面，帮我记下来。")
        assertNotNull(text)
        assertTrue(text!!.contains("多少克"))
    }

    @Test
    fun estimatedNutritionIsMarked() {
        val generated = AiActionCardGenerator.generate(
            "今天午餐吃了牛肉面一碗，帮我记下来。",
            "看起来是牛肉面"
        )!!
        assertTrue(generated.afterJson.contains("ESTIMATED"))
        assertTrue(generated.payload.summary.contains("估算"))
    }

    @Test
    fun promptNoLongerSaysReadOnlyAssistant() {
        var dir = java.io.File(System.getProperty("user.dir"))
        repeat(6) {
            val f = java.io.File(dir, "app/src/main/java/com/qingji/app/ai/agent/ContextBuilder.kt")
            if (f.exists()) {
                val source = f.readText()
                assertTrue(!source.contains("不得要求宿主执行写操作"))
                assertTrue(source.contains("由用户确认后执行"))
                return
            }
            dir = dir.parentFile ?: return
        }
        fail("ContextBuilder.kt not found")
    }

    @Test
    fun trainingRecordIntentDoesNotAskForFood() {
        val generated = AiActionCardGenerator.generate(
            "帮我计入今日训练记录，我已经做完了",
            "已完成训练",
            "高位下拉、坐姿绳索划船、面拉、锤式弯举"
        )
        assertNotNull(generated)
        assertEquals("TRAINING_RECORD_CREATE", generated!!.proposalType)
        assertTrue(generated.afterJson.contains("高位下拉"))
        assertTrue(generated.payload.summary.contains("3 组"))
        assertEquals(null, AiActionCardGenerator.clarification("帮我计入今日训练记录，我已经做完了"))
    }

    @Test
    fun runningAndWalkingIsCardioWithDurationNotStrengthSets() {
        // 真机反馈：跑步被记成力量 3 组×10 次、时长 0，今日运动不计入。
        val generated = AiActionCardGenerator.generate(
            "我今天训练了一个小时，主要是跑步，然后走路",
            "给你生成一张运动记录候选卡，混合有氧记 60 分钟"
        )!!
        assertEquals("TRAINING_RECORD_CREATE", generated.proposalType)
        assertTrue(generated.payload.title.contains("运动记录"))
        assertTrue(generated.payload.summary.contains("有氧"))
        assertTrue(generated.payload.summary.contains("60 分钟"))
        assertTrue(!generated.payload.summary.contains("3 组"))
        val after = org.json.JSONObject(generated.afterJson)
        assertEquals(60, after.getInt("durationMinutes"))
        val items = after.getJSONArray("items")
        assertEquals(1, items.length())
        val item = com.qingji.app.domain.WorkoutItem.fromJson(items.getString(0))
        assertTrue(item is com.qingji.app.domain.WorkoutItem.Cardio)
        item as com.qingji.app.domain.WorkoutItem.Cardio
        assertEquals("跑步+走路", item.name)
        assertEquals(3600L, item.durationSec)
    }

    @Test
    fun pureRunningMinutesParsed() {
        val generated = AiActionCardGenerator.generate(
            "我刚跑步了 30 分钟，帮我记一下",
            "好的"
        )!!
        val after = org.json.JSONObject(generated.afterJson)
        assertEquals(30, after.getInt("durationMinutes"))
        val item = com.qingji.app.domain.WorkoutItem.fromJson(
            after.getJSONArray("items").getString(0)
        )
        assertTrue(item is com.qingji.app.domain.WorkoutItem.Cardio)
    }

    @Test
    fun completedCardioStatementWithoutRecordVerbCreatesCard() {
        // 真机截图 2026-12-21：只说活动+时长/配速、没说「记录」，旧门禁当查询不落卡，
        // 模型正文却说已生成候选卡，界面无卡。
        val first = AiActionCardGenerator.generate("今天跑步一个小时", "好的")!!
        assertEquals("TRAINING_RECORD_CREATE", first.proposalType)
        assertEquals(60, org.json.JSONObject(first.afterJson).getInt("durationMinutes"))
        val second = AiActionCardGenerator.generate("今天跑步一小时配速12km每小时", "好的")!!
        assertEquals("TRAINING_RECORD_CREATE", second.proposalType)
        val item = com.qingji.app.domain.WorkoutItem.fromJson(
            org.json.JSONObject(second.afterJson).getJSONArray("items").getString(0)
        ) as com.qingji.app.domain.WorkoutItem.Cardio
        assertEquals(3600L, item.durationSec)
        assertTrue(item.note.contains("12km/h"))
        assertTrue(item.note.contains("12 公里"))
        // 未来计划与疑问仍不落卡。
        assertEquals(null, AiActionCardGenerator.generate("明天打算跑步一个小时", "好的"))
        assertEquals(null, AiActionCardGenerator.generate("跑步一个小时消耗多少", "约600千卡"))
    }


    @Test
    fun deadliftLoadIsNotBodyWeight() {
        // 真机截图 2026-12-22：100公斤硬拉误生成体重卡，训练卡重量未填。
        val g = AiActionCardGenerator.generate("我跑了两公里并且做了100公斤的硬拉三组", "好的")!!
        assertEquals("TRAINING_RECORD_CREATE", g.proposalType)
        val items = org.json.JSONObject(g.afterJson).getJSONArray("items")
        val parsed = (0 until items.length()).map { com.qingji.app.domain.WorkoutItem.fromJson(items.getString(it)) }
        val strength = parsed.filterIsInstance<com.qingji.app.domain.WorkoutItem.Strength>().single()
        assertEquals("硬拉", strength.name)
        assertEquals(3, strength.sets.size)
        assertTrue(strength.sets.all { it.weightKg == 100.0 })
        val cardio = parsed.filterIsInstance<com.qingji.app.domain.WorkoutItem.Cardio>().single()
        assertEquals(2000.0, cardio.distanceMeters!!, 0.1)
        assertTrue(g.payload.summary.contains("100kg"))
        // 上一轮说了重量、这一轮只说组数，也要带上。
        val g2 = AiActionCardGenerator.generate("我做了硬拉三组", "好的", "硬拉 100 公斤×3 组")!!
        val item2 = com.qingji.app.domain.WorkoutItem.fromJson(
            org.json.JSONObject(g2.afterJson).getJSONArray("items").getString(0)
        ) as com.qingji.app.domain.WorkoutItem.Strength
        assertTrue(item2.sets.all { it.weightKg == 100.0 })
        // 真说体重仍出体重卡。
        assertEquals("WEIGHT_LOG_ADD",
            AiActionCardGenerator.generate("我体重 87 公斤，帮我记一下", "好的")!!.proposalType)
    }

    @Test
    fun eveningMealIsDinnerNotLunch() {
        val generated = AiActionCardGenerator.generate(
            "昨天晚上吃了牛肉面，帮我记下来",
            "牛肉面约 500 kcal"
        )!!
        assertEquals("FOOD_LOG_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("dinner"))
        assertTrue(generated.payload.title.contains("昨天晚餐"))
    }

    @Test
    fun yesterdayWaterIsNotToday() {
        val generated = AiActionCardGenerator.generate("昨天喝了 500ml 水", "")!!
        assertEquals("WATER_ADD", generated.proposalType)
        assertTrue(generated.afterJson.contains("500"))
        assertTrue(generated.payload.summary.contains("昨天"))
    }

    // ---- P1-6 结构化提案意图门禁 ----
    private fun structured(
        name: String = "牛肉面", grams: Double = 300.0, kcal: Double = 600.0,
        protein: Double = 30.0, carb: Double = 60.0, fat: Double = 15.0
    ) = StructuredProposal(
        type = "FOOD_LOG_ADD", foodName = name, grams = grams, kcal = kcal,
        proteinG = protein, carbG = carb, fatG = fat, mealType = "lunch"
    )

    @Test
    fun structuredProposalDroppedInReviewQueryAndChat() {
        assertNull(AiActionCardGenerator.fromStructured("今日复盘", structured()))
        assertNull(AiActionCardGenerator.fromStructured("本周复盘", structured()))
        assertNull(AiActionCardGenerator.fromStructured("请帮我分析这一餐。记录日期：今天", structured()))
        assertNull(AiActionCardGenerator.fromStructured("牛肉面多少卡？", structured()))
        assertNull(AiActionCardGenerator.fromStructured("我今天吃得怎么样", structured()))
        assertNull(AiActionCardGenerator.fromStructured("你好，今天心情不错", structured()))
    }

    @Test
    fun structuredProposalAcceptedForRecordIntentImageAndDishName() {
        assertNotNull(AiActionCardGenerator.fromStructured(
            "帮我记一下", structured(), proposedActions = setOf("FOOD_LOG_ADD")))
        assertNotNull(AiActionCardGenerator.fromStructured(
            "看看这张图", structured(), hasImage = true))
        assertNotNull(AiActionCardGenerator.fromStructured(
            "海陆空三鲜包", structured(name = "海陆空三鲜包")))
        assertNotNull(AiActionCardGenerator.fromStructured(
            "午餐吃了牛肉面", structured()))
        // 复盘同句明确记菜名是复合意图，仍接受
        assertNotNull(AiActionCardGenerator.fromStructured(
            "复盘今天，顺便帮我记一下牛肉面", structured()))
    }

    // ---- P1-6 默认值明示 ----
    @Test
    fun structuredDefaultsAreMarkedForReview() {
        val generated = AiActionCardGenerator.fromStructured(
            "牛肉面", structured(grams = 0.0, kcal = 0.0, protein = 0.0, carb = 0.0, fat = 0.0))!!
        val after = JSONObject(generated.afterJson)
        // 牛肉面按一碗面整份估，不再一律 250g/400 千卡
        assertEquals(450.0, after.getDouble("grams"), 0.001)
        assertEquals(550.0, after.getDouble("kcal"), 0.001)
        assertTrue(after.getDouble("proteinG") > 0)
        assertTrue(after.getBoolean("needsReview"))
        val fields = after.getJSONArray("defaultedFields").toString()
        listOf("grams", "kcal", "proteinG", "carbG", "fatG").forEach {
            assertTrue("$it 应标记默认", fields.contains(it))
        }
        assertTrue(generated.payload.summary.contains("待核对"))
        assertTrue(generated.payload.summary.contains("份量"))
        assertTrue(generated.payload.summary.contains("热量"))
    }

    @Test
    fun structuredOutOfRangeValuesAreMarkedForReview() {
        val generated = AiActionCardGenerator.fromStructured(
            "牛肉面", structured(grams = 9999.0, kcal = 99999.0, protein = 999.0))!!
        val after = JSONObject(generated.afterJson)
        assertEquals(450.0, after.getDouble("grams"), 0.001)
        assertEquals(550.0, after.getDouble("kcal"), 0.001)
        val fields = after.getJSONArray("defaultedFields").toString()
        assertTrue(fields.contains("grams") && fields.contains("kcal") && fields.contains("proteinG"))
        assertTrue(!fields.contains("carbG"))
    }

    @Test
    fun claypotRiceImageDefaultsToWholeServingNot250g() {
        // 真机：腊味滑鸡煲仔饭识别出菜名但正文没给克数营养，旧默认 250g/400 千卡太少。
        val cards = AiActionCardGenerator.generateForImageList(
            "今日吃了这些，帮我记一下",
            "识别为一碗腊味滑鸡煲仔饭，里面有腊肠、鸡肉和青菜，营养为估算"
        )
        assertEquals(1, cards.size)
        val after = JSONObject(cards[0].afterJson)
        assertEquals(450.0, after.getDouble("grams"), 0.001)
        assertEquals(760.0, after.getDouble("kcal"), 0.001)
        assertTrue(after.getBoolean("needsReview"))
    }

    @Test
    fun structuredCompleteValuesHaveNoDefaultMark() {
        val generated = AiActionCardGenerator.fromStructured("牛肉面", structured())!!
        val after = JSONObject(generated.afterJson)
        assertEquals(0, after.getJSONArray("defaultedFields").length())
        assertTrue(!after.getBoolean("needsReview"))
        assertTrue(!generated.payload.summary.contains("待核对"))
    }

    @Test
    fun foodLogAndImageDefaultsAreMarkedForReview() {
        val food = AiActionCardGenerator.forFoodLog("记录到午餐：牛肉面", "牛肉面")!!
        val foodAfter = JSONObject(food.afterJson)
        assertTrue(foodAfter.getBoolean("needsReview"))
        assertTrue(foodAfter.getJSONArray("defaultedFields").toString().contains("proteinG"))
        assertTrue(food.payload.summary.contains("按菜品类别估算"))

        val image = AiActionCardGenerator.generateForImage("午餐", "内容：牛肉面")!!
        val imageAfter = JSONObject(image.afterJson)
        assertTrue(imageAfter.getBoolean("needsReview"))
        val fields = imageAfter.getJSONArray("defaultedFields").toString()
        assertTrue(fields.contains("grams") && fields.contains("kcal") && fields.contains("fatG"))
        assertTrue(image.payload.summary.contains("待核对"))
    }

    @Test
    fun imageRecordIntentDoesNotAskForFoodName() {
        // 真机：发食物照片+「记一下今天的饮食」，旧实现追问食物名称，图等于白发。
        assertNull(
            AiActionCardGenerator.clarification("记一下今天的饮食", hasImage = true)
        )
        // 无图纯文字缺名称仍追问。
        val text = AiActionCardGenerator.clarification("记一下今天的饮食", hasImage = false)
        assertNotNull(text)
        assertTrue(text!!.contains("什么食物"))
    }

    @Test
    fun bareFoodListGeneratesOneCardPerDish() {
        // 真机：追问后用户报「半盒西兰花加一个卤鸡腿和一个鸡爪」，
        // 模型声称三张候选卡，界面却无卡。裸清单本地兜底一菜一卡。
        val q = "半盒西兰花加一个卤鸡腿和一个鸡爪"
        assertEquals(listOf("西兰花", "卤鸡腿", "鸡爪"), AiActionCardGenerator.foodListFromQuestion(q))
        val cards = AiActionCardGenerator.generateFoodList(
            q,
            "三样都识别好了，一共三张候选卡，确认就写入午餐。",
            "你想记录什么食物？告诉我食物名称，我再帮你生成记录卡。"
        )
        assertEquals(3, cards.size)
        assertTrue(cards.all { it.proposalType == "FOOD_LOG_ADD" })
        assertTrue(cards[0].afterJson.contains("西兰花"))
        assertTrue(cards[1].afterJson.contains("卤鸡腿"))
        assertTrue(cards[2].afterJson.contains("鸡爪"))
        assertTrue(cards.all { JSONObject(it.afterJson).getBoolean("needsReview") })
    }

    @Test
    fun foodListQuestionOrShoppingDoesNotGenerateCards() {
        assertTrue(AiActionCardGenerator.foodListFromQuestion("西兰花和鸡腿哪个热量高？").isEmpty())
        assertTrue(AiActionCardGenerator.foodListFromQuestion("我买了一盒西兰花和一个鸡腿").isEmpty())
        assertTrue(AiActionCardGenerator.generateFoodList("今天天气怎么样", "晴天").isEmpty())
    }

    @Test
    fun imageAnswerNameExtractionVariants() {
        val a = AiActionCardGenerator.generateForImage("记一下今天的饮食", "菜名：卤鸡腿西兰花 约 650 kcal")!!
        assertTrue(a.afterJson.contains("卤鸡腿西兰花"))
        val b = AiActionCardGenerator.generateForImage("记一下今天的饮食", "识别为牛肉面，约 500 kcal")!!
        assertTrue(b.afterJson.contains("牛肉面"))
    }

    @Test
    fun imageAnswerItemizedGeneratesCardsMatchingAnswerNotQuestion() {
        // 真机 2026-12-24：发图说「今日吃了这些，帮我记一下 今天的饮食」，
        // 正文认对三样，合卡却把原话切成「今日吃了这些」「一下 今天的饮食」两道假菜。
        val q = "今日吃了这些，帮我记一下 今天的饮食"
        assertTrue(AiActionCardGenerator.foodListFromQuestion(q).isEmpty())
        val answer = "看图认出来啦：一个馒头（咬过一口，按约80g估）、一盒香菇炖鸡（菌菇炖鸡肉，约200g）、" +
            "还有几片午餐肉（约50g）。今天还没记过吃的呢，这三张候选卡都按估算填好了，" +
            "可以单独改重量和餐次，确认一下就写入~一起记嘛！"
        val cards = AiActionCardGenerator.generateForImageList(q, answer)
        assertEquals(3, cards.size)
        assertEquals(listOf("馒头", "香菇炖鸡", "午餐肉"),
            cards.map { JSONObject(it.afterJson).getString("foodName") })
        assertEquals(80.0, JSONObject(cards[0].afterJson).getDouble("grams"), 0.001)
        assertEquals(200.0, JSONObject(cards[1].afterJson).getDouble("grams"), 0.001)
        assertEquals(50.0, JSONObject(cards[2].afterJson).getDouble("grams"), 0.001)
        assertTrue(cards.none { it.afterJson.contains("今日吃了这些") })
        // 回答提取不到菜名时不出假卡。
        assertTrue(AiActionCardGenerator.generateForImageList(q, "看起来很好吃，确认就写入。").isEmpty())
        assertNull(AiActionCardGenerator.generateForImage(q, "看起来很好吃。"))
    }

    @Test
    fun typedListFirstSegmentWithoutQuantityStillGeneratesCardsWithAnswerNutrition() {
        // 真机 2026-12-24：打字报三样，正文逐项给了克数千卡宏量并声称三张卡，界面无新卡。
        // 旧规则要求清单每段都带份量，第一段「蘑菇炖豆花」没份量整表被否。
        val q = "蘑菇炖豆花加三片午餐肉，还有半个纯手工大馒头"
        assertEquals(
            listOf("蘑菇炖豆花", "午餐肉", "纯手工大馒头"),
            AiActionCardGenerator.foodListFromQuestion(q)
        )
        val answer = "都识别好了：蘑菇炖豆花约200g、180千卡、蛋白12g、碳水10g、脂肪9g；" +
            "午餐肉约45g、140千卡、蛋白6g、碳水2g、脂肪12g；" +
            "纯手工大馒头约90g、210千卡、蛋白7g、碳水42g、脂肪1g。" +
            "一共三张候选卡，确认一下就写入午餐。"
        val cards = AiActionCardGenerator.generateFoodList(q, answer)
        assertEquals(3, cards.size)
        val first = JSONObject(cards[0].afterJson)
        assertEquals("蘑菇炖豆花", first.getString("foodName"))
        assertEquals(200.0, first.getDouble("grams"), 0.001)
        assertEquals(180.0, first.getDouble("kcal"), 0.001)
        assertEquals(12.0, first.getDouble("proteinG"), 0.001)
        assertEquals(10.0, first.getDouble("carbG"), 0.001)
        assertEquals(9.0, first.getDouble("fatG"), 0.001)
        assertTrue(!first.getBoolean("needsReview"))
        val second = JSONObject(cards[1].afterJson)
        assertEquals(45.0, second.getDouble("grams"), 0.001)
        assertEquals(140.0, second.getDouble("kcal"), 0.001)
        val third = JSONObject(cards[2].afterJson)
        assertEquals("纯手工大馒头", third.getString("foodName"))
        assertEquals(90.0, third.getDouble("grams"), 0.001)
        assertEquals(210.0, third.getDouble("kcal"), 0.001)
    }

    @Test
    fun partialStructuredFourDishesAreCompletedAndAlignedWithAnswer() {
        // 真机截图原句：一碗饭被剥成单字「饭」曾让整表作废；结构化又只剩
        // 一张 120g 的饭，正文却声称 4 张、米饭 150g。必须补齐且数值同源。
        val q = "今天中午吃了一碗饭，土豆丝、蒸蛋，还有一个玉米炒排骨吧"
        val answer = "米饭一碗150g约175千卡，土豆丝一盘约150千卡，蒸蛋一份约120千卡，" +
            "玉米炒排骨一盘约400千卡。已生成 4 张候选卡片（一菜一卡），请逐张确认后再写入。"
        assertEquals(
            listOf("米饭", "土豆丝", "蒸蛋", "玉米炒排骨"),
            AiActionCardGenerator.foodListFromQuestion(q)
        )
        assertEquals(4, AiActionCardGenerator.claimedCandidateCount(answer))
        val partial = listOfNotNull(
            AiActionCardGenerator.fromStructured(
                q,
                StructuredProposal(
                    type = "FOOD_LOG_ADD", foodName = "饭", grams = 120.0, kcal = 175.0,
                    proteinG = 4.0, carbG = 38.0, fatG = 2.0, mealType = "lunch"
                ),
                proposedActions = setOf("FOOD_LOG_ADD")
            )
        )
        val cards = AiActionCardGenerator.reconcileFoodCards(q, answer, partial)
        assertEquals(4, cards.size)
        assertEquals(
            listOf("米饭", "土豆丝", "蒸蛋", "玉米炒排骨"),
            cards.map { JSONObject(it.afterJson).getString("foodName") }
        )
        assertEquals(150.0, JSONObject(cards[0].afterJson).getDouble("grams"), 0.001)
        assertEquals(175.0, JSONObject(cards[0].afterJson).getDouble("kcal"), 0.001)
        assertEquals(150.0, JSONObject(cards[1].afterJson).getDouble("kcal"), 0.001)
        assertEquals(120.0, JSONObject(cards[2].afterJson).getDouble("kcal"), 0.001)
        assertEquals(400.0, JSONObject(cards[3].afterJson).getDouble("kcal"), 0.001)
        assertTrue(cards.all { it.payload.status == "PENDING" })
    }

    @Test
    fun mealKeywordsCoverColloquial() {
        assertEquals("breakfast", AiActionCardGenerator.mealForQuestion("早上吃了鸡蛋"))
        assertEquals("lunch", AiActionCardGenerator.mealForQuestion("中午吃了米饭"))
        assertEquals("dinner", AiActionCardGenerator.mealForQuestion("晚上吃了面条"))
        assertEquals("snack", AiActionCardGenerator.mealForQuestion("夜宵吃了烧烤"))
    }
}
