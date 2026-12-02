package com.qingji.app.ui.viewmodel

import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * QJ-UNIFIED-REPAIR-V1：识别请求状态必须归 ViewModel 管，
 * 不能只靠 Composable 的 isLoading 布尔——连点会重复扣 AI 额度。
 */
class RecognitionRequestGuard {
    private val running = AtomicBoolean(false)
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private var job: Job? = null

    fun begin(): Boolean {
        if (!running.compareAndSet(false, true)) return false
        _busy.value = true
        return true
    }

    fun attach(job: Job) {
        if (running.get()) this.job = job
    }

    fun end() {
        running.set(false)
        _busy.value = false
        job = null
    }

    fun cancel() {
        job?.cancel()
        end()
    }
}
