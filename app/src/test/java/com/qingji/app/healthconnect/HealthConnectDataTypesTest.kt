package com.qingji.app.healthconnect

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthConnectDataTypesTest {
    @Test
    fun `每种数据类型都有读权限且只读类型不申请写权限`() {
        HealthConnectDataTypes.ALL.forEach { type ->
            assertTrue(type, HealthConnectDataTypes.permissionsFor(type, false).isNotEmpty())
        }
        assertFalse(HealthConnectDataTypes.supportsWrite(HealthConnectDataTypes.HEART_RATE))
        // 只读不写的类型不申请写权限（清单也不声明），写回真正用到的才申请
        assertFalse(HealthConnectDataTypes.supportsWrite(HealthConnectDataTypes.STEPS))
        assertFalse(HealthConnectDataTypes.supportsWrite(HealthConnectDataTypes.SLEEP))
        assertFalse(HealthConnectDataTypes.supportsWrite(HealthConnectDataTypes.HEIGHT))
        assertTrue(HealthConnectDataTypes.supportsWrite(HealthConnectDataTypes.NUTRITION))
        assertTrue(HealthConnectDataTypes.supportsWrite(HealthConnectDataTypes.EXERCISE))
    }

    @Test
    fun `单组补授权只申请未授类型`() {
        // 步数已授、睡眠未授：只补睡眠组时只申请睡眠读权限，不连带步数。
        val granted = setOf(HealthConnectDataTypes.STEPS)
        val sleepPerms = HealthConnectDataTypes.ungrantedReadPermissions(
            HealthConnectDataTypes.READ_GROUPS.getValue("睡眠"), granted
        )
        assertTrue(sleepPerms.isNotEmpty())
        assertTrue(sleepPerms.all { it.contains("SLEEP") })
        // 全授后不再申请任何读权限（避免空集合拉起授权页闪退）。
        val none = HealthConnectDataTypes.ungrantedReadPermissions(
            HealthConnectDataTypes.ALL, HealthConnectDataTypes.ALL.toSet()
        )
        assertTrue(none.isEmpty())
    }

    @Test
    fun `回填超过30天且未授历史权限时需要先申请`() {
        // 历史权限常量与清单声明一致，且此前从未被申请是回填截断的根因之一。
        assertTrue(HealthConnectDataTypes.HISTORY_PERMISSION.contains("READ_HEALTH_DATA_HISTORY"))
        assertTrue(HealthConnectDataTypes.needsHistoryPermission(90, granted = false, featureAvailable = true))
        assertTrue(HealthConnectDataTypes.needsHistoryPermission(365, granted = false, featureAvailable = true))
        // 30 天以内不用申请；已授不用再弹；设备不支持时申请也没用。
        assertFalse(HealthConnectDataTypes.needsHistoryPermission(30, granted = false, featureAvailable = true))
        assertFalse(HealthConnectDataTypes.needsHistoryPermission(7, granted = false, featureAvailable = true))
        assertFalse(HealthConnectDataTypes.needsHistoryPermission(90, granted = true, featureAvailable = true))
        assertFalse(HealthConnectDataTypes.needsHistoryPermission(90, granted = false, featureAvailable = false))
    }

    @Test
    fun `权限映射只认读权限 写权限不能算可读`() {
        val mapping = HealthConnectDataTypes.permissionToType()
        assertTrue(mapping.values.contains(HealthConnectDataTypes.STEPS))
        assertTrue("写权限不得映射成可读类型，否则只授写没授读时同步反复读运动抛 SecurityException 刷日志", mapping.keys.none { it.contains("WRITE") })
        assertTrue(HealthConnectDataTypes.allPermissions().isNotEmpty())
    }
}
