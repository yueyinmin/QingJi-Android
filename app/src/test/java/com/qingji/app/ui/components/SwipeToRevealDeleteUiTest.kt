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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.File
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
        // V4：受控展开由 AnchoredDraggable 的 snap 动画驱动，等首帧落位再断言。
        composeRule.waitForIdle()
        composeRule.onNodeWithText("删除").assertIsDisplayed()

        // 右滑收回
        composeRule.onNodeWithText("条目1").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(-1L, expandedId)
        composeRule.onAllNodesWithText("删除").assertCountEquals(0)
    }

    // ---------- QJ-FOOD-LOG-SWIPE-ENGINE-V4：AnchoredDraggable 引擎专项 ----------

    @Test
    fun `V4 默认 Settled 不显示删除且无展开回调`() {
        var revealedCall = 0
        composeRule.setContent {
            SwipeToRevealDelete(
                onDelete = {},
                isRevealed = false,
                onRevealChanged = { revealedCall++ }
            ) {
                Text("普通条目", modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("删除").assertCountEquals(0)
        // 首帧跳过上报：外部初始为 false 时不得误触发回调。
        assertEquals(0, revealedCall)
    }

    @Test
    fun `V4 左滑过半展开 右滑收回 且每次只上报一次`() {
        var expandedId by mutableStateOf(-1L)
        var calls = 0
        composeRule.setContent {
            SwipeToRevealDelete(
                onDelete = {},
                isRevealed = expandedId == 7L,
                onRevealChanged = { reveal ->
                    calls++
                    expandedId = if (reveal) 7L else -1L
                }
            ) {
                Text("条目7", modifier = Modifier.fillMaxWidth().height(80.dp).padding(16.dp))
            }
        }
        composeRule.waitForIdle()

        // 左滑过半：框架按 positionalThreshold(0.5) 吸附到 Revealed。
        composeRule.onNodeWithText("条目7").performTouchInput {
            down(centerRight)
            moveBy(Offset(-60f, 0f))
            moveBy(Offset(-60f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(7L, expandedId)
        composeRule.onNodeWithText("删除").assertIsDisplayed()

        // 右滑收回。
        composeRule.onNodeWithText("条目7").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(-1L, expandedId)
        composeRule.onAllNodesWithText("删除").assertCountEquals(0)
        assertEquals("每次落点只上报一次", 2, calls)
    }

    @Test
    fun `V4 受控切换展开项 旧项关闭后只剩一个删除区`() {
        var expandedId by mutableStateOf(1L)
        composeRule.setContent {
            Column {
                listOf(1L, 2L).forEach { id ->
                    androidx.compose.runtime.key(id) {
                        SwipeToRevealDelete(
                            onDelete = {},
                            isRevealed = expandedId == id,
                            onRevealChanged = { reveal ->
                                expandedId = if (reveal) id else -1L
                            }
                        ) {
                            Text("第 ${id} 条", modifier = Modifier.fillMaxWidth().height(80.dp).padding(16.dp))
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("删除").assertCountEquals(1)

        // 父级把唯一展开项从 1 切到 2（跨餐次同理：父级 ID 是唯一来源）。
        composeRule.runOnIdle { expandedId = 2L }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("删除").assertCountEquals(1)
    }

    @Test
    fun `V4 非受控默认参数行为不变 自定义食物库兼容`() {
        val deleteCount = AtomicInteger(0)
        composeRule.setContent {
            // 完全复刻 CustomFoodLibraryScreen 的调用方式：不传任何可选参数。
            SwipeToRevealDelete(onDelete = { deleteCount.incrementAndGet() }) {
                Text("自定义食物", modifier = Modifier.fillMaxWidth().padding(16.dp))
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("自定义食物").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("删除").assertIsDisplayed()
        composeRule.onNodeWithText("删除").performClick()
        assertEquals(1, deleteCount.get())
    }

    @Test
    fun `V4 受控展开项被清空时旧项立即关闭`() {
        var expandedId by mutableStateOf(9L)
        composeRule.setContent {
            SwipeToRevealDelete(
                onDelete = {},
                isRevealed = expandedId == 9L,
                onRevealChanged = { expandedId = if (it) 9L else -1L }
            ) {
                Text("第九条", modifier = Modifier.fillMaxWidth().height(80.dp).padding(16.dp))
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("删除").assertIsDisplayed()

        // 模拟切日期/删除成功后父级清 ID。
        composeRule.runOnIdle { expandedId = -1L }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("删除").assertCountEquals(0)
    }

    @Test
    fun `首页 softStyle 受控模式左滑露出红色删除区并可点击`() {
        // 首页餐食条目走 softStyle=true + 受控展开，此前用例全是默认样式，
        // soft 路径无覆盖——真机反馈「左滑没删除键」后补此回归。
        val deleteCount = AtomicInteger(0)
        var expandedId by mutableStateOf(-1L)
        composeRule.setContent {
            SwipeToRevealDelete(
                onDelete = { deleteCount.incrementAndGet() },
                isRevealed = expandedId == 3L,
                onRevealChanged = { reveal -> expandedId = if (reveal) 3L else -1L },
                softStyle = true
            ) {
                Text("三文鱼", modifier = Modifier.fillMaxWidth().height(64.dp).padding(16.dp))
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("删除").assertCountEquals(0)

        composeRule.onNodeWithText("三文鱼").performTouchInput {
            down(centerRight)
            moveBy(Offset(-70f, 0f))
            moveBy(Offset(-70f, 0f))
            up()
        }
        composeRule.waitForIdle()

        assertEquals(3L, expandedId)
        // 删除区节点存在且有实际尺寸（红底条带），「删除」文字可见可点。
        val actionBounds = composeRule.onNodeWithTag("swipe_delete_action")
            .fetchSemanticsNode().boundsInRoot
        assertEquals(true, actionBounds.width > 0f && actionBounds.height > 0f)
        composeRule.onNodeWithText("删除").assertIsDisplayed()
        composeRule.onNodeWithText("删除").performClick()
        assertEquals(1, deleteCount.get())
    }

    @Test
    fun `前景白底必须在graphicsLayer层内绘制不遮罩删除区`() {
        // 语义树断言查不出像素遮罩：background 若在 graphicsLayer 之前（外层），
        // 白底不随内容平移，整行盖住右侧红色删除区，真机只见内容左移、无删除按钮。
        val candidates = listOf(
            File("src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt"),
            File("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        )
        val source = candidates.first { it.exists() }.readText()
        val layerIndex = source.indexOf(".graphicsLayer { translationX = state.requireOffset() }")
        val bgIndex = source.indexOf(".background(backgroundColor)")
        assertTrue("找不到前景 graphicsLayer", layerIndex >= 0)
        assertTrue("前景白底必须写在 graphicsLayer 之后（层内）", bgIndex > layerIndex)
    }

    @Test
    fun `删除按钮是内嵌圆角胶囊不是贴边整块红`() {
        val candidates = listOf(
            File("src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt"),
            File("app/src/main/java/com/qingji/app/ui/components/SwipeToRevealDelete.kt")
        )
        val source = candidates.first { it.exists() }.readText()
        assertTrue(source.contains("actionVerticalInset: Dp = 4.dp"))
        assertTrue(source.contains("start = 6.dp, top = actionVerticalInset"))
        assertTrue(source.contains("actionCornerRadius: Dp = 16.dp"))
        assertTrue(source.contains(".clip(RoundedCornerShape(actionCornerRadius))"))
        // 所有页面渐变去掉：删除胶囊纯色，不再纵向渐变。
        assertTrue(source.contains(".background(DeleteActionBg)"))
        assertFalse(source.contains("Brush.verticalGradient"))
    }

    @Test
    fun `整页滚动44dp行高下删除胶囊不裁切且点击层有真实高度`() {
        // 真机截图回归：首页食物行高 44dp 且整页 verticalScroll。
        // 旧版竖排图标+文字溢出胶囊裁掉文字下半截；透明点击层
        // fillMaxHeight 在无限高约束下测成 0 高，点击没反应。
        val deleteCount = AtomicInteger(0)
        var expandedId by mutableStateOf(-1L)
        composeRule.setContent {
            Column(modifier = Modifier.fillMaxWidth().height(200.dp).verticalScroll(rememberScrollState())) {
                SwipeToRevealDelete(
                    onDelete = { deleteCount.incrementAndGet() },
                    isRevealed = expandedId == 5L,
                    onRevealChanged = { reveal -> expandedId = if (reveal) 5L else -1L },
                    softStyle = true
                ) {
                    Text("包子", modifier = Modifier.fillMaxWidth().height(44.dp).padding(12.dp))
                }
            }
        }
        composeRule.onNodeWithText("包子").performTouchInput {
            down(centerRight)
            moveBy(Offset(-70f, 0f))
            moveBy(Offset(-70f, 0f))
            up()
        }
        composeRule.waitForIdle()
        assertEquals(5L, expandedId)

        val clickBounds = composeRule.onNodeWithTag("swipe_delete_action")
            .fetchSemanticsNode().boundsInRoot
        assertTrue("点击层高度不能为 0，实际 $clickBounds", clickBounds.height > 0f)

        val capsuleBounds = composeRule.onNodeWithTag("swipe_delete_action", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val textBounds = composeRule.onNodeWithText("删除", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        // 横排证据：文字在图标右侧（左缘明显右移），且不超出胶囊右缘/高度；
        // Robolectric 文字 bounds 高度含字体行高，不按像素内缩断言。
        val iconPx = with(composeRule.density) { 18.dp.toPx() }
        assertTrue(
            "删除文字须横排在图标右侧且落在胶囊内，文字 $textBounds 胶囊 $capsuleBounds",
            textBounds.left >= capsuleBounds.left + iconPx &&
                textBounds.right <= capsuleBounds.right + 1f &&
                textBounds.height <= capsuleBounds.height + 1f
        )

        composeRule.onNodeWithTag("swipe_delete_action").performClick()
        assertEquals(1, deleteCount.get())
    }
}
