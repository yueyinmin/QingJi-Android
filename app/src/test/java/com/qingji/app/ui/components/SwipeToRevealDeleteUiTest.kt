package com.qingji.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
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

        composeRule.onNodeWithText("删除").assertIsDisplayed()
        composeRule.onNodeWithText("删除").performClick()
        assertEquals(1, deleteCount.get())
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
}
