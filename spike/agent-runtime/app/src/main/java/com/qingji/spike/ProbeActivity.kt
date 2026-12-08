package com.qingji.spike

import android.app.Activity
import android.os.Bundle
import android.widget.TextView

/** 空壳 Activity：只用来把依赖真正打进 APK，测量体积增量。 */
class ProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply { text = "probe" })
    }
}
