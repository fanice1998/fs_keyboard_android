package com.fskeyboard.ime.latency

/**
 * Optional callback for the zhuyin lookup [com.fskeyboard.ime.compose.ZhuyinCompositionSession]
 * already measures before [KeyStages.noteLookup].
 * Production leaves this null. It does not see candidates and cannot change their order.
 */
internal object Phase0Timing {
    @Volatile
    var onLookupNanos: ((Long) -> Unit)? = null
}
