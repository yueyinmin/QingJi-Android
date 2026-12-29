package com.qingji.app.healthconnect

/**
 * QJ-HEALTH-PLATFORM-V3 · 同步错误分类。
 *
 * 工单 6.6 明令禁止「统一 catch 后返回空列表」。
 * 这里把「没数据」和「读失败」彻底分开：两者在 UI 上文案不同，日志里结论不同。
 */
sealed class HealthSyncError(private val rawMessage: String) {

    val message: String get() = com.qingji.app.ui.i18n.sNow(rawMessage)

    /** 成功执行，但该时间范围内确实没有记录。不是错误，只是没数据。 */
    data object NoData : HealthSyncError("这段范围没有健康数据")

    /** 一个有效权限都没有。 */
    data object PermissionDenied : HealthSyncError("健康数据权限未授予")

    /** 只授了一部分：能同步已授权的，剩下的如实标注。 */
    data class PartialPermission(val granted: Set<String>, val missing: Set<String>) :
        HealthSyncError("仅部分权限已授予（已授 ${granted.size} 项）")

    /** 未安装 / 需更新 / 系统版本过低。 */
    data object ProviderUnavailable : HealthSyncError("这台设备没有可用的 Health Connect")

    /**
     * token 失效：新游标已领、等历史补偿。补偿成功时只作记录不算失败；
     * 补偿失败时引擎另加 ReadFailed 如实报失败，不会只剩这一条冒充成功。
     */
    data object TokenExpired : HealthSyncError("健康数据变更游标已失效，正在自动补偿历史数据")

    /** App 不在前台且未授后台读取：本次同步未完成，如实报失败不报成功。 */
    data object BackgroundReadDenied :
        HealthSyncError("后台读取未授权，本次同步未完成；请在健康数据页授权后台读取，或回到轻记再同步")

    /** SDK 调用失败（RPC / IO / 限流）。 */
    data class ReadFailed(val detail: String) : HealthSyncError("读取健康数据失败：$detail")

    /** 记录拿到了但解析不出来（缺字段、值非法）。 */
    data class ParseFailed(val recordType: String, val detail: String) :
        HealthSyncError("解析 $recordType 记录失败：$detail")

    /** 落库失败。此时游标不能推进。 */
    data class DbFailed(val detail: String) : HealthSyncError("写入本地数据库失败：$detail")

    /** 界面完整提示：发生了什么 + 下一步，不拼 detail 原文。 */
    val userMessage: String
        get() = com.qingji.app.ui.i18n.sNow(
            when (this) {
                is NoData -> "这段时间 Health Connect 里没有可同步的数据。先确认手表或健康应用已把数据写进 Health Connect，再同步"
                is PermissionDenied -> "还没有授权健康数据。点授权，勾选要同步的类型后再同步"
                is PartialPermission -> "只授权了一部分健康数据，已同步有权限的部分。想补齐就点授权，把缺的类型勾上"
                is ProviderUnavailable -> "这台设备没有可用的 Health Connect。先安装或更新 Health Connect，再回来同步"
                is TokenExpired -> "健康数据游标已失效，轻记正在自动补历史数据。稍后再同步一次确认结果"
                is BackgroundReadDenied -> "后台读取未授权，本次同步未完成。在健康数据页授权后台读取，或打开轻记后手动同步"
                is ReadFailed -> "读取 Health Connect 失败，现有记录没有改动。稍后再同步；反复出现检查 Health Connect 和来源应用是否正常"
                is ParseFailed -> "Health Connect 里有记录格式异常，这部分没有导入。稍后再同步；反复出现检查来源应用的数据"
                is DbFailed -> "健康数据读到了，但没能保存到轻记。确认手机空间足够后重新同步"
            }
        )

    /** 供 UI 展示的短标签，避免把堆栈丢给用户。 */
    val uiLabel: String
        get() = when (this) {
            is NoData -> "暂无数据"
            is PermissionDenied -> "未授权"
            is PartialPermission -> "部分授权"
            is ProviderUnavailable -> "不可用"
            is TokenExpired -> "已重建游标"
            is BackgroundReadDenied -> "后台未授权"
            is ReadFailed -> "读取失败"
            is ParseFailed -> "数据异常"
            is DbFailed -> "保存失败"
        }
}
