package com.oliverarcher.clipvault.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * AI 处理进度：本次会话启动时记录的 total（待处理总数） + 累计已完成的 totalDone。
 *
 * - Service 启动时清零 total，然后设 total = getPendingAi().size
 * - 每处理完一张 totalDone++
 * - Service 结束时清零 total 与 totalDone
 * - ViewModel 直接订阅这个 StateFlow，主页 chip 直接显示 (totalDone/total)
 */
object AiProgress {
    data class Snapshot(val done: Int, val total: Int)

    private val _state = MutableStateFlow(Snapshot(done = 0, total = 0))
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    fun reset(total: Int) {
        _state.value = Snapshot(done = 0, total = total)
    }

    fun incrementDone() {
        _state.value = _state.value.copy(done = _state.value.done + 1)
    }

    fun clear() {
        _state.value = Snapshot(done = 0, total = 0)
    }
}