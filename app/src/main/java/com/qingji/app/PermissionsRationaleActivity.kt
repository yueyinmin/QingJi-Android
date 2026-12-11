package com.qingji.app

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/**
 * Health Connect 权限说明页（官方集成要求）：
 * Android 13- 经 ACTION_SHOW_PERMISSIONS_RATIONALE 打开，
 * Android 14+ 经受 START_VIEW_PERMISSION_USAGE 保护的 alias 打开。
 * 必须实际展示健康数据用途，不能只注册 Intent。
 */
class PermissionsRationaleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = TextView(this).apply {
            text = """
                轻记如何使用 Health Connect 数据

                轻记是纯本地应用：没有账号、没有服务器。经你授权后，轻记从 Health Connect 读取步数、距离、运动、睡眠、体重等数据，只保存在你的手机本地，用于在轻记内展示和统计，不会上传到任何服务器，也不会分享给第三方。

                你可以随时在系统「Health Connect」设置中撤销轻记的任何一项权限；撤销后轻记将无法再读取对应数据，已保存在本地的历史记录可由你在应用内删除。

                轻记只申请健康数据页中列出的类型，不读取其它健康数据。
            """.trimIndent()
            textSize = 15f
            setPadding(48, 48, 48, 48)
        }
        setContentView(ScrollView(this).apply { addView(text) })
    }
}
