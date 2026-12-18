package com.qingji.app.ui.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3.5.0：双语回落逻辑。
 * 设计承诺：英文表没收录的条目回落中文，绝不显示 key 或空白；
 * 中文模式零成本直出。
 */
class L10nTest {

    @Test
    fun chineseModeReturnsSourceTextDirectly() {
        assertEquals("首页", sStatic("首页", "zh"))
        // 表里根本没有这条也照样返回
        assertEquals("随便什么文案", sStatic("随便什么文案", "zh"))
    }

    @Test
    fun englishModeFallsBackToChineseWhenMissing() {
        assertEquals("这个没翻译", sStatic("这个没翻译", "en"))
        assertEquals("", sStatic("", "en"))
    }

    @Test
    fun englishModeTranslatesKnownKeys() {
        assertEquals("Home", sStatic("首页", "en"))
        assertEquals("Settings", sStatic("设置", "en"))
        assertEquals("Back", sStatic("返回", "en"))
    }

    @Test
    fun unknownLanguageBehavesLikeChinese() {
        assertEquals("首页", sStatic("首页", "jp"))
        assertEquals("首页", sStatic("首页", ""))
    }

    @Test
    fun coreEntriesAreAllPresent() {
        // 底部导航四个 tab + 通用按钮必须双语齐全，漏了会导致英文模式下导航退回中文
        val mustHave = listOf(
            "首页", "进展", "日记", "我的", "记一笔",
            "返回", "保存", "取消", "确定", "知道了", "删除", "搜索",
            "设置", "去设置", "界面语言",
            "今日记录", "当日记录", "今日剩余", "暂无记录",
            "标准食物库", "自定义食物", "吃过的", "我的收藏",
            "家庭厨房", "外卖快餐",
            // 2026-12-13 英文模式第一批：首页/设置
            "今日数据", "今日自律", "查看明细", "编辑食物记录",
            "隐私与安全", "通知与提醒", "主题与外观", "桌面小组件", "恢复出厂设置",
            // 2026-12-13 英文全量补齐：设置分类/食物分类/计划模板
            "显示与交互", "饮食与健康", "通用设置", "AI 与数据", "首页布局", "导航设置",
            "西式快餐", "炒菜", "蒸菜", "推拉腿三分化", "新手入门", "食物组", "匹配结果",
            // 2026-12-18 目标时长热量预算
            "热量预算算法", "固定缺口/盈余", "按目标时长", "计划时长", "个月",
            "目标速度", "实际可达速度", "预计达成", "按当前预算达不到",
            "目标时长计划", "已减", "已增", "还差", "每日预算", "计划结束",
            // 2026-12-18 ModelGateway 结构化错误
            "多图输入", "今天的 AI 调用已达上限", "图片过大，请减少图片数量或压缩后再试",
            "当前模型不支持多图输入", "当前模型不支持图片输入",
            "图片数量超出模型限制，请减少图片后再试", "图片格式不受支持，请重新选择图片后再试",
            "还没配置 AI 服务，去 设置 → AI 服务配置 填一次", "没有可用模型满足本次识别要求",
            "连不上 AI 服务，请检查网络", "API Key 无效或没有权限",
            // 2026-12-18 口径页文案修正（v1.5.3）
            "减脂按 TDEE−500 千卡、增肌按 TDEE+300 千卡、保持按 TDEE；",
            "预算不低于安全下限 max(BMR×1.1，女 1200 / 男 1500 千卡）。",
            "默认开启：运动消耗按 50% 加回当天饮食额度，可在设置里选 0% / 25% / 50% / 75% / 100%，0% 即关闭。",
            "内置食物库共 ", " 条已核对、", " 条为估算未核对；"
        )
        val missing = mustHave.filter { !L10nEnKeys.has(it) }
        assertTrue("英文表缺条目: $missing", missing.isEmpty())
    }
}

/** 测试专用小门面：不动 L10n.kt 的可见性。 */
private object L10nEnKeys {
    fun has(zh: String): Boolean {
        // 通过 sStatic 不够（回落无法区分「翻译了」和「原本就是英文」），
        // 直接反射拿 EN 表？不行——private。这里换个思路：英文模式返回值 != 中文原值即视为已翻译。
        return sStatic(zh, "en") != zh || zh == "English"
    }
}
