package com.qingji.app.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 应用内更新纯规则回归：版本比较、清单解析、弹窗频率门禁。 */
class AppUpdateRulesTest {

    @Test
    fun compareVersionOrdersSemver() {
        assertTrue(AppUpdateRules.compareVersion("1.5.5", "1.5.4") > 0)
        assertTrue(AppUpdateRules.compareVersion("v1.6.0", "1.5.9") > 0)
        assertEquals(0, AppUpdateRules.compareVersion("1.5.4", "v1.5.4"))
        assertTrue(AppUpdateRules.compareVersion("1.5.4", "1.5.5") < 0)
    }

    @Test
    fun parseGithubReleasePicksReleaseApkAndDigest() {
        val json = """
            {"tag_name":"v1.5.5","body":"更新内容","draft":false,"prerelease":false,
             "assets":[
               {"name":"QingJi-ci-latest-debug.apk","browser_download_url":"https://x/debug.apk","size":10},
               {"name":"QingJi-v1.5.5-155-release.apk","browser_download_url":"https://x/release.apk","size":2048,
                "digest":"sha256:${"a".repeat(64)}"}
             ]}
        """.trimIndent()
        val info = AppUpdateRules.parseGithubRelease(json)!!
        assertEquals("1.5.5", info.versionName)
        assertEquals(155, info.versionCode)
        assertEquals("https://x/release.apk", info.apkUrl)
        assertEquals(2048L, info.apkSize)
        assertEquals("a".repeat(64), info.sha256)
    }

    @Test
    fun parseGithubReleaseRejectsPrereleaseAndNoApk() {
        assertNull(
            AppUpdateRules.parseGithubRelease(
                """{"tag_name":"v9.9.9","prerelease":true,"assets":[]}"""
            )
        )
        assertNull(
            AppUpdateRules.parseGithubRelease(
                """{"tag_name":"v9.9.9","assets":[{"name":"notes.txt","browser_download_url":"https://x/n"}]}"""
            )
        )
    }

    @Test
    fun parseUpdateJsonMirror() {
        val info = AppUpdateRules.parseUpdateJson(
            """{"versionName":"1.5.5","versionCode":155,"notes":"n",
                "apkUrl":"https://x/a.apk","apkSize":123,"sha256":""}"""
        )!!
        assertEquals(155, info.versionCode)
        assertNull(info.sha256)
        assertNull(AppUpdateRules.parseUpdateJson("""{"versionName":"1.5.5"}"""))
    }

    @Test
    fun isNewerPrefersVersionCode() {
        val info = UpdateInfo("1.5.5", 155, "", "https://x", 0, null)
        assertTrue(AppUpdateRules.isNewer(info, "1.5.4", 154))
        assertFalse(AppUpdateRules.isNewer(info, "1.5.5", 155))
        val noCode = info.copy(versionCode = null)
        assertTrue(AppUpdateRules.isNewer(noCode, "1.5.4", 154))
        assertFalse(AppUpdateRules.isNewer(noCode, "1.5.6", 156))
    }

    @Test
    fun autoPromptRespectsSkipAndSnooze() {
        val info = UpdateInfo("1.5.5", 155, "", "https://x", 0, null)
        val now = 1_000_000L
        assertTrue(AppUpdateRules.shouldAutoPrompt(info, null, 0L, now))
        assertFalse(AppUpdateRules.shouldAutoPrompt(info, "1.5.5", 0L, now))
        assertTrue(AppUpdateRules.shouldAutoPrompt(info, "1.5.4", 0L, now))
        assertFalse(AppUpdateRules.shouldAutoPrompt(info, null, now + 1, now))
        assertTrue(AppUpdateRules.shouldAutoPrompt(info, null, now - 1, now))
    }

    @Test
    fun checkDueDaily() {
        val now = AppUpdateRules.CHECK_INTERVAL_MS * 2
        assertTrue(AppUpdateRules.checkDue(0L, now))
        assertFalse(AppUpdateRules.checkDue(now - 1000, now))
        assertTrue(AppUpdateRules.checkDue(now - AppUpdateRules.CHECK_INTERVAL_MS, now))
    }

    @Test
    fun versionCodeFromAssetName() {
        assertEquals(154, AppUpdateRules.parseVersionCodeFromName("QingJi-v1.5.4-154-release.apk"))
        // 带提交哈希的正式资产名（v1.5.8 实发命名）也要认出 versionCode
        assertEquals(
            158,
            AppUpdateRules.parseVersionCodeFromName("QingJi-v1.5.8-158-cb85af73-release.apk")
        )
        assertNull(AppUpdateRules.parseVersionCodeFromName("app-release.apk"))
        assertNull(AppUpdateRules.parseVersionCodeFromName("QingJi-v1.5.8-158-cb85af73-debug.apk"))
    }
}
