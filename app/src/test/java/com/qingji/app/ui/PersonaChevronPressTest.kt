package com.qingji.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2026-12-21 mulin 三处：日期粗 V 换细 chevron、首页与 AI 页人格单源、
 *  AI 页点头像无灰方片。 */
class PersonaChevronPressTest {
    private fun source(rel: String): String {
        var dir = File(System.getProperty("user.dir"))
        repeat(6) {
            val f = File(dir, "app/src/main/java/com/qingji/app/$rel")
            if (f.exists()) return f.readText()
            dir = dir.parentFile ?: return ""
        }
        return ""
    }

    @Test fun `日期箭头用细chevron不用粗V`() {
        val home = source("ui/screen/HomeScreen.kt")
        assertTrue(home.contains("QingJiChevronDown("))
        assertFalse(home.contains("KeyboardArrowDown"))
    }

    @Test fun `人格单源同步`() {
        val vm = source("ui/viewmodel/AiChatViewModel.kt")
        assertTrue(vm.contains("syncCurrentPersona"))
        assertTrue(vm.contains("PersonaPrefs.setDefault"))
    }

    @Test fun `头像按压A版无灰方片`() {
        val ui = source("ui/screen/aichat/PersonaUi.kt")
        assertTrue(ui.contains(".width(168.dp)"))
        assertTrue(ui.contains(".pressable(cornerRadius = 24.dp, scaleOnPress = false) { onClick() }"))
        assertFalse(ui.contains("modifier.clickable { onClick() }"))
    }
}
