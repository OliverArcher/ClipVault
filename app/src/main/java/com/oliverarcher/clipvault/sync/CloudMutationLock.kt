package com.oliverarcher.clipvault.sync

import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject
import javax.inject.Singleton

/** 串行化手动同步与云端删除；本地删除登记不等待网络。 */
@Singleton
class CloudMutationLock @Inject constructor() {
    val mutex = Mutex()
}
