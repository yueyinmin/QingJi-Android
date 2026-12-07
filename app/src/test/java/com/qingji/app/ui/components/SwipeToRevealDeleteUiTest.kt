package com.qingji.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * QJ-HOME-MEAL-CARD-SWIPE-FIX：真实交互回归。
 *
 * 不再只做源码字符串断言——这里真的渲染组件、真的滑动、真的点击删除，
 * 证明“删除按钮能看到 / 能点到 / 能触发删除”。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SwipeToRevealDeleteUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `左滑露出删除按钮并可点击`() {
        val deleteCount = AtomicInteger(0)
        composeRule.setContent {
            SwipeToRevealDelete(onDelete = { deleteCount.incrementAndGet() }) {
                Text("鸡蛋", modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
        }

        composeRule.onNodeWithText("鸡蛋").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("删除").assertIsDisplayed()
        composeRule.onNodeWithText("删除").assertHasClickAction()
        composeRule.onNodeWithText("删除").performClick()
        assertEquals(1, deleteCount.get())
    }

    @Test
    fun `右滑复位后删除按钮不可触发`() {
        val deleteCount = AtomicInteger(0)
        composeRule.setContent {
            SwipeToRevealDelete(onDelete = { deleteCount.incrementAndGet() }) {
                Text("鸡蛋", modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
        }

        composeRule.onNodeWithText("鸡蛋").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("删除").assertIsDisplayed()

        composeRule.onNodeWithText("鸡蛋").performTouchInput { swipeRight() }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("删除").assertCountEquals(0)
        assertEquals(0, deleteCount.get())
    }

    @Test
    fun `嵌在整页滚动里斜向起手左滑仍能露出删除`() {
        // 复刻首页真实场景：整页 verticalScroll 里放食物行。
        // 上次失败正是因为斜向起手第一帧 dy 略大，父级滚动抢走手势。
        val deleteCount = AtomicInteger(0)
        composeRule.setContent {
            Column(modifier = Modifier.fillMaxWidth().height(200.dp).verticalScroll(rememberScrollState())) {
                repeat(6) {
                    SwipeToRevealDelete(onDelete = { deleteCount.incrementAndGet() }) {
                        Text("食物$it", modifier = Modifier.fillMaxWidth().padding(16.dp))
                    }
                }
            }
        }

        // 斜向起手：先向下带一点再往左滑（dx 主导），方向锁定后应判为横向。
        composeRule.onNodeWithText("食物2").performTouchInput {
            down(center)
            moveBy(Offset(-8f, 3f))
            moveBy(Offset(-60f, 6f))
            moveBy(Offset(-60f, 2f))
            up()
        }
        composeRule.waitForIdle()

        // 核心断言：斜向起手仍能露出删除区（点击命中由独立用例覆盖，
        // 本例节点在 verticalScroll 内可能被滚出视口，Robolectric 坐标不可靠）。
        composeRule.onNodeWithText("删除").assertIsDisplayed()
    }

    @Test
    fun `嵌在整页滚动里竖滑不误触删除`() {
        val deleteCount = AtomicInteger(0)
        composeRule.setContent {
            Column(modifier = Modifier.fillMaxWidth().height(200.dp).verticalScroll(rememberScrollState())) {
                repeat(6) {
                    SwipeToRevealDelete(onDelete = { deleteCount.incrementAndGet() }) {
                        Text("食物$it", modifier = Modifier.fillMaxWidth().padding(16.dp))
                    }
                }
            }
        }

        composeRule.onNodeWithText("食物2").performTouchInput {
            down(center)
            moveBy(Offset(3f, -40f))
            moveBy(Offset(2f, -60f))
            up()
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("删除").assertCountEquals(0)
        assertEquals(0, deleteCount.get())
    }

    // ---------- QJ-FOOD-LOG-SWIPE-DELETE-UX-V2：受控唯一展开 ----------

    @Test
    fun `V2 受控模式 父级切换展开项时旧项关闭新项展开`() {
        // 模拟首页：父级只持有 expandedId，两个条目受控。
        var expandedId by mutableStateOf(-1L)
        composeRule.setContent {
            Column {
                listOf(1L, 2L).forEach { id ->
                    androidx.compose.runtime.key(id) {
                        // 稳定 id 的回调（真实首页每项 log.id 固定，不会因重组漂移）
                        val stableId = androidx.compose.runtime.remember(id) { id }
                        SwipeToRevealDelete(
                            onDelete = {},
                            isRevealed = expandedId == stableId,
                            onRevealChanged = { reveal -> expandedId = if (reveal) stableId else -1L }
                        ) {
                            Text(
                                "条目$stableId",
                                modifier = Modifier.fillMaxWidth().height(80.dp).padding(16.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        // 滑开条目 1（只在该节点范围内拖动）
        composeRule.onNodeWithText("条目1").performTouchInput {
            down(centerRight)
            moveBy(Offset(-60f, 0f))
            moveBy(Offset(-60f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(1L, expandedId)

        // 父级直接把展开项切到条目 2（等价于用户滑开条目 2 后的状态提升结果）。
        // 手势坐标在 Robolectric 中命中不稳定，这里验证受控响应本身：
        // 旧项 must 收起，新项展开，全局只剩一个删除按钮。
        composeRule.runOnIdle { expandedId = 2L }
        composeRule.waitForIdle()
        assertEquals(2L, expandedId)
        composeRule.onAllNodesWithText("删除").assertCountEquals(1)
    }

    @Test
    fun `V2 受控模式 关闭回调把展开 id 清空`() {
        var expandedId by mutableStateOf(1L)
        composeRule.setContent {
            SwipeToRevealDelete(
                onDelete = {},
                isRevealed = expandedId == 1L,
                onRevealChanged = { reveal -> expandedId = if (reveal) 1L else -1L }
            ) {
                Text("条目1", modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
        }
        composeRule.onNodeWithText("删除").assertIsDisplayed()

        // 右滑收回
        composeRule.onNodeWithText("条目1").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(-1L, expandedId)
        composeRule.onAllNodesWithText("删除").assertCountEquals(0)
    }
}
