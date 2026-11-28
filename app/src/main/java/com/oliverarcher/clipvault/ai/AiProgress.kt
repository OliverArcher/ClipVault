package com.oliverarcher.clipvault.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * AI 处理进度：本次会话累计已完成 done 与动态刷新的总数 total。
 */
object AiProgress {
    data class Snapshot(val done: Int, val total: Int)

    private val _state = MutableStateFlow(Snapshot(done = 0, total = 0))
    val state: StateFlow<Snapshot> = _state.asStateFlow()

    fun update(done: Int, total: Int) {
        _state.value = Snapshot(done = done, total = maxOf(done, total))
    }

    fun clear() {
        _state.value = Snapshot(done = 0, total = 0)
    }
}
