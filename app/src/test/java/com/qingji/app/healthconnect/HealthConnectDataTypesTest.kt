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
    fun `权限映射覆盖读写且能反查数据类型`() {
        val mapping = HealthConnectDataTypes.permissionToType()
        assertTrue(mapping.values.contains(HealthConnectDataTypes.STEPS))
        assertTrue(mapping.keys.any { it.contains("WRITE") })
        assertTrue(HealthConnectDataTypes.allPermissions().isNotEmpty())
    }
}
