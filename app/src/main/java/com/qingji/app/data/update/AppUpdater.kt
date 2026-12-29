package com.qingji.app.data.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.qingji.app.BuildConfig
import com.qingji.app.util.AppErrorLog
import com.qingji.app.util.CrashLogStore
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * 应用内更新（2026-12-21 mulin 定，规范见仓库 AGENTS.md「应用内更新规范」）。
 *
 * 以前轻记没有云端更新检查，用户只能自己去 GitHub 下新包覆盖安装。
 * 现在：启动后每天最多自动查一次 GitHub Release（国内镜像 update.json 兜底），
 * 有新版弹窗，用户确认才下载；下载断点续传，校验大小 / SHA-256 / 包名 /
 * 版本号 / 签名证书与当前正式包一致后，才调系统安装器。安装仍由用户在
 * 系统界面确认，轻记不静默安装、不上传任何用户数据（只发一个 GET 读版本清单）。
 */
data class UpdateInfo(
    val versionName: String,
    val versionCode: Int?,
    val notes: String,
    val apkUrl: String,
    val apkSize: Long,
    val sha256: String?
)

/** 纯规则（可单测）：版本比较、清单解析、自动弹窗频率。 */
object AppUpdateRules {
    /** 自动检查间隔：每天最多一次（行业惯例，避免每次冷启动都联网）。 */
    const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    /** 点「稍后」后 24 小时内不再自动弹同一版。 */
    const val SNOOZE_MS = 24L * 60 * 60 * 1000

    fun compareVersion(a: String, b: String): Int {
        fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
            .split(".", "-", "_").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pa = parts(a); val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun isNewer(info: UpdateInfo, currentName: String, currentCode: Int): Boolean {
        val code = info.versionCode
        if (code != null && code > 0) return code > currentCode
        return compareVersion(info.versionName, currentName) > 0
    }

    /** 自动弹窗门禁：跳过此版 / 稍后未到期都不弹；手动检查不走这里。 */
    fun shouldAutoPrompt(
        info: UpdateInfo,
        skippedVersionName: String?,
        snoozeUntilMs: Long,
        nowMs: Long
    ): Boolean {
        if (skippedVersionName == info.versionName) return false
        if (nowMs < snoozeUntilMs) return false
        return true
    }

    fun checkDue(lastCheckMs: Long, nowMs: Long): Boolean =
        lastCheckMs <= 0L || nowMs - lastCheckMs >= CHECK_INTERVAL_MS

    /** GitHub Release latest 的 JSON。资产优先 *-release.apk，避开 debug / ci 包。 */
    fun parseGithubRelease(json: String): UpdateInfo? = runCatching {
        val obj = JSONObject(json)
        if (obj.optBoolean("draft") || obj.optBoolean("prerelease")) return null
        val tag = obj.optString("tag_name").removePrefix("v")
        if (tag.isBlank()) return null
        val assets = obj.optJSONArray("assets") ?: return null
        var best: JSONObject? = null
        var fallback: JSONObject? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (name.contains("debug", true) || name.contains("ci-", true)) continue
            if (name.contains("release", true)) best = a else if (fallback == null) fallback = a
        }
        val asset = best ?: fallback ?: return null
        val url = asset.optString("browser_download_url")
        if (url.isBlank()) return null
        // GitHub 资产 digest 形如 "sha256:abcd…"，有就拿来校验，没有不编。
        val digest = asset.optString("digest").substringAfter("sha256:", "")
            .takeIf { it.length == 64 }
        UpdateInfo(
            versionName = tag,
            versionCode = parseVersionCodeFromName(asset.optString("name")),
            notes = obj.optString("body").trim(),
            apkUrl = url,
            apkSize = asset.optLong("size", 0L),
            sha256 = digest
        )
    }.getOrNull()

    /** 仓库根 update.json（镜像兜底清单，发版时与 Release 同步更新）。 */
    fun parseUpdateJson(json: String): UpdateInfo? = runCatching {
        val obj = JSONObject(json)
        val name = obj.optString("versionName").removePrefix("v")
        val url = obj.optString("apkUrl")
        if (name.isBlank() || url.isBlank()) return null
        UpdateInfo(
            versionName = name,
            versionCode = obj.optInt("versionCode", 0).takeIf { it > 0 },
            notes = obj.optString("notes").trim(),
            apkUrl = url,
            apkSize = obj.optLong("apkSize", 0L),
            sha256 = obj.optString("sha256").takeIf { it.length == 64 }
        )
    }.getOrNull()

    /**
     * QingJi-v1.5.4-154-release.apk → 154；
     * QingJi-v1.5.8-158-cb85af73-release.apk（带提交哈希）→ 158。
     * 此前正则要求 versionCode 后紧跟 -release，带哈希的正式资产名
     * 认不出 versionCode，只能退回比 versionName。认不出返回 null。
     */
    fun parseVersionCodeFromName(fileName: String): Int? =
        Regex(
            """-(\d{3,})(?:-[0-9a-f]{7,40})?-release\.apk$""",
            RegexOption.IGNORE_CASE
        ).find(fileName)?.groupValues?.get(1)?.toIntOrNull()
}

/** 更新偏好：自动检查开关、上次检查、跳过此版、稍后到期。只存本机。 */
class AppUpdateStore(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("app_update", Context.MODE_PRIVATE)

    var autoCheck: Boolean
        get() = sp.getBoolean(KEY_AUTO, true)
        set(v) = sp.edit().putBoolean(KEY_AUTO, v).apply()

    var lastCheckMs: Long
        get() = sp.getLong(KEY_LAST_CHECK, 0L)
        set(v) = sp.edit().putLong(KEY_LAST_CHECK, v).apply()

    var skippedVersionName: String?
        get() = sp.getString(KEY_SKIPPED, null)
        set(v) = sp.edit().putString(KEY_SKIPPED, v).apply()

    var snoozeUntilMs: Long
        get() = sp.getLong(KEY_SNOOZE, 0L)
        set(v) = sp.edit().putLong(KEY_SNOOZE, v).apply()

    companion object {
        private const val KEY_AUTO = "auto_check"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_SKIPPED = "skipped_version_name"
        private const val KEY_SNOOZE = "snooze_until_ms"
    }
}

object AppUpdater {

    // 主源 GitHub API；国内连不上时依次试镜像上的 update.json（Eta 同款镜像思路）。
    private val GITHUB_API =
        "https://api.github.com/repos/yueyinmin/QingJi-Android/releases/latest"
    private const val RAW_UPDATE_JSON =
        "https://raw.githubusercontent.com/yueyinmin/QingJi-Android/main/update.json"
    private val MIRRORS = listOf(
        "https://gh-proxy.com/$RAW_UPDATE_JSON",
        "https://ghfast.top/$RAW_UPDATE_JSON",
        "https://ghproxy.net/$RAW_UPDATE_JSON",
        RAW_UPDATE_JSON
    )

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    sealed interface CheckResult {
        data class Found(val info: UpdateInfo) : CheckResult
        data object UpToDate : CheckResult
        data class Failed(val message: String) : CheckResult
    }

    /**
     * 查最新版。只发 GET 读公开清单，不带任何用户数据、不用 Key。
     * 自动检查失败静默（只进日志），手动检查失败由界面提示重试。
     */
    suspend fun check(context: Context, manual: Boolean): CheckResult =
        withContext(Dispatchers.IO) {
            val store = AppUpdateStore(context)
            var lastError: Exception? = null
            val sources: List<Pair<String, (String) -> UpdateInfo?>> =
                listOf(GITHUB_API to AppUpdateRules::parseGithubRelease) +
                    MIRRORS.map { it to AppUpdateRules::parseUpdateJson }
            for ((url, parser) in sources) {
                try {
                    val req = Request.Builder().url(url)
                        .header("Accept", "application/json")
                        .header("User-Agent", "QingJi/${BuildConfig.VERSION_NAME}")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        val body = resp.body?.string().orEmpty()
                        val info = parser(body)
                            ?: throw IOException("更新清单解析失败")
                        store.lastCheckMs = System.currentTimeMillis()
                        return@withContext if (
                            AppUpdateRules.isNewer(
                                info, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE
                            )
                        ) CheckResult.Found(info) else CheckResult.UpToDate
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    lastError = e
                }
            }
            // 全部源失败：自动检查不打扰用户，只记可导出日志；不更新 lastCheck，
            // 下次冷启动还会再试（仍受调用方频率门禁约束时手动可重试）。
            AppErrorLog.record(
                "应用内更新/检查",
                "全部更新源失败（manual=$manual）：${lastError?.message}",
                lastError
            )
            CheckResult.Failed("检查更新失败，网络可能连不上更新源。检查网络后点重试；当前版本不受影响")
        }

    /** 当前是否计费网络（移动流量）。查不到按计费处理，先提示再下载。 */
    fun isMetered(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    sealed interface DownloadResult {
        data class Ready(val file: File) : DownloadResult
        data class Failed(val message: String) : DownloadResult
    }

    private fun updateDir(context: Context): File =
        File(context.cacheDir, "updates").apply { mkdirs() }

    private fun apkFileName(info: UpdateInfo): String =
        "QingJi-v${info.versionName}-release.apk"

    /**
     * 下载新版 APK：断点续传（Range）、进度回调、失败自动重试 2 次（退避），
     * 完成后校验大小 / SHA-256 / 包名 / 版本号 / 签名证书，任一不对删包报错，
     * 绝不把没验过的包交给系统安装器。验过后另存一份到 Download/QingJi
     * 供用户在文件管理器里找到（与备份导出同一口径）。
     */
    suspend fun download(
        context: Context,
        info: UpdateInfo,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        val dir = updateDir(context)
        val finalFile = File(dir, apkFileName(info))
        val partFile = File(dir, apkFileName(info) + ".part")
        // 上次已下完验过：直接复用，不重复耗流量。
        if (finalFile.exists() && verify(context, info, finalFile) == null) {
            onProgress(finalFile.length(), finalFile.length())
            return@withContext DownloadResult.Ready(finalFile)
        }
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                downloadOnce(info, partFile, onProgress)
                val problem = verify(context, info, partFile)
                if (problem != null) {
                    partFile.delete()
                    AppErrorLog.record("应用内更新/校验", problem)
                    return@withContext DownloadResult.Failed(problem)
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                // 用户可见副本：Download/QingJi（安卓 10+ MediaStore，免存储权限）。
                CrashLogStore.saveFileToDownloads(
                    context, finalFile, "application/vnd.android.package-archive"
                )
                return@withContext DownloadResult.Ready(finalFile)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                lastError = e
                if (attempt < 2) delay(1_500L * (attempt + 1))
            }
        }
        AppErrorLog.record(
            "应用内更新/下载",
            "下载失败（已重试）：${lastError?.message}",
            lastError
        )
        DownloadResult.Failed("新版下载失败，已保留进度。检查网络后点重试，会断点续传；当前版本不受影响")
    }

    private fun downloadOnce(
        info: UpdateInfo,
        partFile: File,
        onProgress: (Long, Long) -> Unit
    ) {
        val existing = if (partFile.exists()) partFile.length() else 0L
        if (info.apkSize > 0 && existing == info.apkSize) {
            onProgress(existing, info.apkSize)
            return
        }
        val reqBuilder = Request.Builder().url(info.apkUrl)
            .header("User-Agent", "QingJi/${BuildConfig.VERSION_NAME}")
        if (existing > 0) reqBuilder.header("Range", "bytes=$existing-")
        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code == 416) {
                // 断点已失效：删掉重下，不拿半截文件冒充完整包。
                partFile.delete()
                throw IOException("断点失效，重新下载")
            }
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("下载内容为空")
            // 服务器不支持 Range 时回 200 全量：从头写，不能往半截后面接。
            val append = existing > 0 && resp.code == 206
            val total = when {
                info.apkSize > 0 -> info.apkSize
                body.contentLength() > 0 ->
                    body.contentLength() + if (append) existing else 0L
                else -> 0L
            }
            var downloaded = if (append) existing else 0L
            java.io.FileOutputStream(partFile, append).use { out ->
                body.byteStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    var lastReport = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 200) {
                            lastReport = now
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            onProgress(downloaded, total)
            if (info.apkSize > 0 && downloaded != info.apkSize) {
                throw IOException("下载不完整：$downloaded/${info.apkSize}")
            }
        }
    }

    /**
     * 安装前校验，返回问题描述，null = 通过。
     * 大小、SHA-256（清单给了才验）、包名、版本号必须高于当前、
     * 签名证书必须与当前已装正式包一致（防镜像包被换、防 debug 包覆盖不了）。
     */
    fun verify(context: Context, info: UpdateInfo, file: File): String? {
        if (!file.exists() || file.length() == 0L) return "安装包不存在或为空"
        if (info.apkSize > 0 && file.length() != info.apkSize) {
            return "安装包大小对不上（${file.length()}/${info.apkSize}），已删除，请重试"
        }
        val sha = info.sha256
        if (!sha.isNullOrBlank()) {
            val actual = sha256Of(file)
            if (!actual.equals(sha, ignoreCase = true)) {
                return "安装包哈希校验没通过，已删除，请重试"
            }
        }
        val pm = context.packageManager
        val archive = archiveInfo(pm, file.absolutePath)
            ?: return "安装包解析失败，已删除损坏的下载文件。检查网络后重新下载"
        if (archive.packageName != context.packageName) {
            return "安装包包名对不上，已删除，请重试"
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION") archive.versionCode.toLong()
        }
        if (archiveCode <= BuildConfig.VERSION_CODE) {
            return "下载到的不是更新的版本，已删除"
        }
        val currentCerts = signingCertDigests(
            packageInfo(pm, context.packageName)
        )
        val archiveCerts = signingCertDigests(archive)
        if (currentCerts.isEmpty() || archiveCerts.isEmpty() ||
            currentCerts.intersect(archiveCerts).isEmpty()
        ) {
            return "安装包签名与当前轻记不一致，已删除，请重试"
        }
        return null
    }

    private fun archiveInfo(pm: PackageManager, path: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        }
        return runCatching { pm.getPackageArchiveInfo(path, flags) }.getOrNull()
    }

    private fun packageInfo(pm: PackageManager, pkg: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        }
        return runCatching { pm.getPackageInfo(pkg, flags) }.getOrNull()
    }

    private fun signingCertDigests(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val certs: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.map { it.toByteArray() } ?: emptyList()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.map { it.toByteArray() } ?: emptyList()
        }
        return certs.map { bytes ->
            MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 是否已允许轻记安装未知应用（安卓 8+ 按应用授权）。 */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** 跳系统设置给轻记开「安装未知应用」；回来后用户再点安装。 */
    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure {
                AppErrorLog.record("应用内更新/安装权限", "打开安装权限设置失败", it)
            }
    }

    /** 调系统安装器。用户在系统界面确认，轻记不静默安装。 */
    fun install(context: Context, file: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            AppErrorLog.record("应用内更新/安装", "调起系统安装器失败", it)
            false
        }
    }
}
