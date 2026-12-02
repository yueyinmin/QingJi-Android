package com.qingji.app.data.remote

import android.os.SystemClock
import android.util.Log
import java.util.UUID

/**
 * QJ-UNIFIED-REPAIR-V1：识别链路分阶段耗时。
 * 只记录 requestId、阶段名和耗时，不记录 API Key、图片内容或用户文本。
 */
object RecognitionPerf {
    private data class Entry(val task: String, val start: Long, var last: Long)

    private val entries = mutableMapOf<String, Entry>()

    fun start(task: String): String {
        val id = UUID.randomUUID().toString()
        val now = SystemClock.elapsedRealtime()
        entries[id] = Entry(task, now, now)
        Log.d("RecognitionPerf", "start id=$id task=$task")
        return id
    }

    /** @param detail 只允许放数字/枚举，不放用户原文。 */
    fun stage(id: String, stage: String, detail: String = "") {
        val entry = entries[id] ?: return
        val now = SystemClock.elapsedRealtime()
        Log.d(
            "RecognitionPerf",
            "stage id=$id task=${entry.task} stage=$stage step=${now - entry.last}ms total=${now - entry.start}ms $detail"
        )
        entry.last = now
    }

    fun finish(id: String, resultCount: Int = -1, error: String = "") {
        val entry = entries[id] ?: return
        val now = SystemClock.elapsedRealtime()
        Log.d(
            "RecognitionPerf",
            "finish id=$id task=${entry.task} total=${now - entry.start}ms results=$resultCount error=$error"
        )
        entries.remove(id)
    }
}
