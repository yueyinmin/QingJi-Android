package com.qingji.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 入口整理批次 3/3 回归（2026-12-20，mulin 批准，审计
 * qingji-settings-subtitle-one-line-audit-2026-12-20）：
 * 设置说明精简一行——入口行改 5 条、页首约 14 条、开关行改约 8 条
 * + 删 16 条重复说明、HintBox 缩 6 条；规则入口 ≤20 字、页首 ≤26 字、
 * 一句一事、标题说清删说明，不用 maxLines 截断。
 * 例外保留只压缩：隐私 / 清除范围 / 安全下限 / 自启动 / 补偿举例。
 * 批次 1 已删旧四子页，营养素 / 每日目标 / 补偿条目落在目标与热量
 * 统一页；批次 2 改名后的快捷按钮标题原样。AI 预选入口与扫描食物名不动。
 * 沿用项目惯例做静态源码断言，真机观感由人工验收覆盖。
 */
class EntryOrganizationBatch3Test {

    private fun sourceOf(relative: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    private val settings by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/SettingsScreen.kt")
    }
    private val goal by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/GoalCalorieScreen.kt")
    }
    private val reminder by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/SettingsReminderPages.kt")
    }
    private val widget by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/WidgetSettingsScreen.kt")
    }
    private val icon by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/screen/settings/AppIconSettingsPage.kt")
    }
    private val l10n by lazy {
        sourceOf("app/src/main/java/com/qingji/app/ui/i18n/L10n.kt")
    }
    private val agents by lazy { sourceOf("AGENTS.md") }

    @Test
    fun `入口行五条改到一行 旧长副标题不再出现`() {
        listOf(
            "授权、同步与数据来源", "卡片、快捷按钮与小结", "外观、预览与添加",
            "服务商、模型与 Key", "按你修正过的份量校准"
        ).forEach { assertTrue("入口缺 $it", settings.contains("s(\"$it\")")) }
        listOf(
            "Health Connect 授权、同步与数据来源",
            "AI 分析、饮水卡、快捷按钮、小结、营养素比例",
            "今日剩余 / 体重 / 记一笔的外观与预览",
            "服务商、模型、API 地址与 Key 管理",
            "AI 估算按你以往修正的份量校准，可查看与清空"
        ).forEach { assertFalse("旧入口副标题还在 $it", settings.contains(it)) }
    }

    @Test
    fun `页首说明一行 语言页保留真信息`() {
        listOf(
            "选首页显示哪些模块", "选右下角显示哪几颗，三页一起生效",
            "底栏与页面切换方式", "页面与进度条动效分开控制",
            "决定「今天」从几点开始算", "只改显示，数据仍存公斤",
            "周条、月历与周统计的起始日", "关掉「进度条动效」后全部静态",
            "改过两次的菜，下次按你的份量校准", "还没有数据，改两次同类菜后开始",
            // 界面语言后半句是真信息，保留
            "切换后立即生效，未翻译的条目仍显示中文"
        ).forEach { assertTrue("页首缺 $it", settings.contains(it)) }
        listOf(
            "控制首页各模块是否显示，不影响记录数据",
            "记一笔的记录都能放右下角",
            "调整底栏与页面切换方式，不影响手势与点击",
            "页面切换与进度条动效分开控制；刷新率为调试辅助",
            "改这里会影响「今天」从几点开始算",
            "数据库里永远存公斤",
            "首页周条、运动日记、月历和周统计按这一天起算一周",
            "作用于热量、营养素与减重进度条"
        ).forEach { assertFalse("旧页首还在 $it", settings.contains(it)) }
        // 目标与热量统一页承接审计的营养素 / 每日目标 / 补偿条目
        assertTrue(goal.contains("三项加起来要是 100%"))
        assertFalse(goal.contains("改完会重新算首页和进展页的目标克数"))
        assertTrue(goal.contains("千卡，可直接改"))
        assertTrue(goal.contains("运动消耗按比例加回饮食额度"))
        assertFalse(goal.contains("运动设备和算法普遍高估消耗"))
        assertFalse(goal.contains("0% 等于关闭；25% 和 75% 是折中档，保存后生效"))
        // 自定义字体两处统一一句
        assertEquals(2, reminder.split("选 ttf / otf 文件换全 App 字体").size - 1)
        assertFalse(reminder.contains("支持导入 ttf / otf 字体文件，整个 App 换字"))
    }

    @Test
    fun `开关行改八条 删十六条重复说明`() {
        listOf(
            "进展页近 7 天一句话小结", "餐次卡底部比例条",
            "按含水量自动记一笔饮水", "首页右上角显示实测 FPS"
        ).forEach { assertTrue("开关说明缺 $it", settings.contains(it)) }
        listOf("打开后所有提醒都不响", "通知栏显示断食计时（无声）", "喝够目标当天不再提醒")
            .forEach { assertTrue("开关说明缺 $it", reminder.contains(it)) }
        assertTrue(widget.contains("关掉后桌面显示「已隐藏」"))
        // 首页布局三条 + 快捷按钮十三条：标题已说清，说明删空
        listOf(
            "AI 分析按钮", "饮水卡", "悬浮快捷按钮",
            "记录喝水", "食物库", "拍照识别", "AI 管家", "语音输入", "文字录入",
            "扫条形码", "每日打卡", "睡眠记录", "记录有氧", "开始训练",
            "记录体重", "记录心情"
        ).forEach { title ->
            assertTrue(
                "$title 说明应删空",
                settings.contains("ToggleItem(s(\"$title\"), \"\",")
            )
        }
        listOf(
            "不配 AI 可以关掉", "不记喝水可以关掉", "首页右下角快捷按钮总开关",
            "点开快速记录喝水", "点开食物库选食物", "点开拍照识别食物",
            "点开 AI 管家", "点开语音记录", "点开记录心情"
        ).forEach { assertFalse("重复说明还在 $it", settings.contains(it)) }
    }

    @Test
    fun `HintBox缩六条 例外只压缩不删`() {
        assertTrue(widget.contains("没反应就长按桌面空白处添加"))
        assertTrue(widget.contains("0% 全透明，浅色壁纸可能看不清"))
        assertTrue(icon.contains("点一下立即切换，可能延迟几秒"))
        assertFalse(reminder.contains("换主色后，按钮、进度条、三大营养素的配色会一起变"))
        assertFalse(reminder.contains("所有提醒已禁用。关掉上面的开关即可恢复"))
        // 例外保留：自启动合并一行、补偿举例与默认档位、安全下限、清除范围、份量隐私尾行
        assertTrue(reminder.contains("小米/华为/OPPO 需开自启动，否则可能不提醒"))
        assertTrue(goal.contains("举例：今天运动消耗"))
        assertTrue(goal.contains("if (option == 50) s(\"默认\")"))
        assertTrue(goal.contains("低于安全下限"))
        assertTrue(goal.contains("长期吃这么少容易饿、掉肌肉，也难坚持"))
        // v1.5.7 清缓存范围扩大到饮食贴纸，清除范围说明仍保留（例外只压缩不删）
        assertTrue(settings.contains("只删临时图片和贴纸，记录与原图不受影响"))
        assertTrue(settings.contains("数据只存本机，不上传、不进备份包"))
    }

    @Test
    fun `规则进AGENTS 英文表同步 搜索关键词不丢`() {
        assertTrue(agents.contains("设置说明一行"))
        assertTrue(agents.contains("入口行副标题 ≤20 字"))
        assertTrue(agents.contains("二级页页首说明 ≤26 字"))
        listOf(
            "授权、同步与数据来源", "选右下角显示哪几颗，三页一起生效",
            "三项加起来要是 100%", "小米/华为/OPPO 需开自启动，否则可能不提醒",
            "没反应就长按桌面空白处添加"
        ).forEach { assertTrue("英文表缺 $it", l10n.contains("\"$it\" to")) }
        // 设置搜索：热量 / 营养素 / 快捷按钮仍命中（别名索引未动）
        assertTrue(settings.contains("s(\"营养素分配\") to listOf(\"营养素\""))
        assertTrue(settings.contains("home_quick_actions"))
        assertTrue(settings.contains("s(\"每日目标热量\") to listOf(\"热量\""))
    }
}
