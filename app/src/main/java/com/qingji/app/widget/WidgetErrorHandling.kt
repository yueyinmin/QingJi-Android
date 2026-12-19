package com.qingji.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import com.qingji.app.MainActivity
import com.qingji.app.R

/**
 * 五个小组件的共同基类：组合/会话出错时不再停在加载转圈。
 *
 * 背景（2026-12-20 真机）：小组件一直显示 glance_default_loading_layout
 * 的转圈，导出日志里没有任何小组件记录——Glance 默认 onCompositionError
 * 只换上库自带 error 布局、不写我们的可导出日志，失败完全不可见；
 * 若会话卡在出第一帧之前，桌面就一直是转圈。
 *
 * 这里统一：
 * - errorUiLayout 用自己的静态布局（文案说清点开 App 后自动重试）；
 * - onCompositionError 先把 throwable 记入可导出日志（带组件名），
 *   再用 RemoteViews 换上错误布局，并给整块挂点击打开 App 的
 *   PendingIntent——打开 App 时冷启动会主动刷新小组件（见 QingJiApp），
 *   用户点一下就能自愈，不用删掉重加。
 */
abstract class QingJiGlanceWidget : GlanceAppWidget(R.layout.widget_error_layout) {

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        com.qingji.app.util.AppErrorLog.record(
            "WidgetCompose",
            "小组件组合失败已显示错误态: ${javaClass.simpleName}",
            throwable
        )
        runCatching {
            val views = RemoteViews(context.packageName, R.layout.widget_error_layout)
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pending = PendingIntent.getActivity(
                context,
                appWidgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_error_root, pending)
            AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, views)
        }.onFailure { e ->
            // 错误态都换不上时至少留日志，不能再静默。
            com.qingji.app.util.AppErrorLog.record(
                "WidgetCompose",
                "小组件错误态布局更新失败: ${javaClass.simpleName}",
                e
            )
        }
    }
}
