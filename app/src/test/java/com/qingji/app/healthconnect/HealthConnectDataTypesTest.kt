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
        assertTrue(HealthConnectDataTypes.supportsWrite(HealthConnectDataTypes.STEPS))
    }

    @Test
    fun `权限映射覆盖读写且能反查数据类型`() {
        val mapping = HealthConnectDataTypes.permissionToType()
        assertTrue(mapping.values.contains(HealthConnectDataTypes.STEPS))
        assertTrue(mapping.keys.any { it.contains("WRITE") })
        assertTrue(HealthConnectDataTypes.allPermissions().isNotEmpty())
    }
}
