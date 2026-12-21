package com.qingji.app.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline Profile 关键旅程（v1.5.6 D批性能P1）。
 *
 * 覆盖：冷启动（含开屏）→ 首页滚动 → 四个底部 Tab（首页/进展/日记/我的）
 * → AI 管家页 → 返回首页。profile 只记录这条旅程真正执行到的代码，
 * 所以旅程要贴近用户每天打开 App 的真实路径，不要往里塞设置深处页面。
 *
 * 防御式点击：找不到某个入口（引导未完成、入口被设置关掉、文案改版）
 * 就跳过该步继续采集，不让整次生成失败——但生成后要人工核对
 * baseline-prof.txt 里确实有 HomeScreen/AiChatScreen 等类，
 * 没有就说明旅程没走到，先修旅程再重新生成，不要拿残缺 profile 发版。
 *
 * BLOCKED（本批未实测）：生成需要 API 28+ 设备（API 33+ 免 root），
 * 且生成用的 profileable 包是 debug 签名、盖不住正式签名包，
 * 不要直接在装有真实数据的手机上跑，先导出 .qjbackup 或用模拟器/备用机。
 * 命令与完整注意事项见 baselineprofile/README.md。
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        rule.collect(
            packageName = TARGET_PACKAGE,
            includeInStartupProfile = true
        ) {
            pressHome()
            startActivityAndWait()

            // 冷启动：等开屏动画（约 1 秒）播完、首页真正组合出来。
            device.wait(Until.hasObject(By.pkg(TARGET_PACKAGE).depth(0)), WAIT_MS)
            device.waitForIdle()
            Thread.sleep(SPLASH_WAIT_MS)
            device.waitForIdle()

            // 首页：上下滚动一遍，覆盖卡片组合/测量/绘制热点。
            device.swipeUpDown()

            // 主要导航：四个底部 Tab 依次点一遍，最后回首页。
            listOf("进展", "日记", "我的", "首页").forEach { label ->
                device.clickTextIfPresent(label)
                device.waitForIdle()
                Thread.sleep(STEP_WAIT_MS)
            }

            // AI 管家：首页人格区/快捷列有入口时直接点；没有就经「记一笔」面板进。
            if (!device.clickTextIfPresent("AI 管家")) {
                if (device.clickTextIfPresent("记一笔")) {
                    device.waitForIdle()
                    Thread.sleep(STEP_WAIT_MS)
                    device.clickTextIfPresent("AI 管家")
                }
            }
            device.waitForIdle()
            Thread.sleep(STEP_WAIT_MS)

            // 返回首页收尾，让 profile 覆盖回程导航。
            device.pressBack()
            device.waitForIdle()
            device.clickTextIfPresent("首页")
            device.waitForIdle()
        }
    }

    private fun UiDevice.clickTextIfPresent(text: String): Boolean {
        val target = wait(Until.findObject(By.text(text)), FIND_MS) ?: return false
        return runCatching {
            target.click()
            true
        }.getOrDefault(false)
    }

    private fun UiDevice.swipeUpDown() {
        val x = displayWidth / 2
        val top = displayHeight / 4
        val bottom = displayHeight * 3 / 4
        swipe(x, bottom, x, top, SWIPE_STEPS)
        waitForIdle()
        Thread.sleep(STEP_WAIT_MS)
        swipe(x, top, x, bottom, SWIPE_STEPS)
        waitForIdle()
    }

    private companion object {
        const val TARGET_PACKAGE = "com.qingji.app"
        const val WAIT_MS = 10_000L
        const val FIND_MS = 2_000L
        const val SPLASH_WAIT_MS = 1_500L
        const val STEP_WAIT_MS = 600L
        const val SWIPE_STEPS = 12
    }
}
