package com.qingji.app.healthconnect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QJ-HEALTH-PLATFORM-V3 · 错误分类回归。
 *
 * 工单 6.6 禁止「统一 catch 返回空列表」：每一类错误必须有独立标签，
 * 且「没数据」不能算失败。
 */
class HealthSyncErrorTest {

    @Test
    fun `没数据是独立的一类，不算失败`() {
        val e = HealthSyncError.NoData
        assertEquals("暂无数据", e.uiLabel)
    }

    @Test
    fun `未授权与不可用文案不同`() {
        assertEquals("未授权", HealthSyncError.PermissionDenied.uiLabel)
        assertEquals("不可用", HealthSyncError.ProviderUnavailable.uiLabel)
        assertTrue(HealthSyncError.PermissionDenied.message != HealthSyncError.ProviderUnavailable.message)
    }

    @Test
    fun `部分授权带出已授与缺失`() {
        val e = HealthSyncError.PartialPermission(
            granted = setOf(HealthConnectDataTypes.STEPS),
            missing = setOf(HealthConnectDataTypes.SLEEP)
        )
        assertEquals("部分授权", e.uiLabel)
        assertEquals(setOf(HealthConnectDataTypes.STEPS), e.granted)
        assertTrue(e.message.contains("1"))
    }

    @Test
    fun `token 失效标记为已重建而不是失败`() {
        assertEquals("已重建游标", HealthSyncError.TokenExpired.uiLabel)
    }

    @Test
    fun `读失败与写失败要能区分`() {
        assertEquals("读取失败", HealthSyncError.ReadFailed("rpc").uiLabel)
        assertEquals("保存失败", HealthSyncError.DbFailed("disk").uiLabel)
    }

    @Test
    fun `解析失败带上类型名便于定位`() {
        val e = HealthSyncError.ParseFailed(HealthConnectDataTypes.SLEEP, "缺 endTime")
        assertTrue(e.message.contains(HealthConnectDataTypes.SLEEP))
        assertTrue(e.message.contains("缺 endTime"))
    }

    @Test
    fun `所有分类都有非空 UI 标签`() {
        val all = listOf(
            HealthSyncError.NoData,
            HealthSyncError.PermissionDenied,
            HealthSyncError.PartialPermission(emptySet(), emptySet()),
            HealthSyncError.ProviderUnavailable,
            HealthSyncError.TokenExpired,
            HealthSyncError.ReadFailed("x"),
            HealthSyncError.ParseFailed("t", "d"),
            HealthSyncError.DbFailed("d")
        )
        all.forEach { assertTrue(it.uiLabel.isNotBlank()) }
    }
}
