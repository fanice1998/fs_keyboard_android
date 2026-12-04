package com.fskeyboard.ime

/**
 * Which zhuyin engines [FsKeyboardService] opens for one process.
 *
 * A merged pack already stores the ChiaKey unigrams inside the 靈犀 lexicon, and
 * that build does not ship `ChiaKeySource.db`, so the native engine and the
 * partial-lexicon scan stay off. 靈犀 still has to decode `lexicon.merged`.
 * Leaving it off keeps [com.fskeyboard.ime.candidate.PartialLexicon.EMPTY] and a
 * null 靈犀 engine: the row has no Hanzi, and Enter commits the raw bopomofo.
 */
internal data class ZhuyinEngines(
    val openChiaKey: Boolean,
    val startLingxi: Boolean,
)

internal fun zhuyinEnginesFor(mergedPack: Boolean): ZhuyinEngines {
    return ZhuyinEngines(
        openChiaKey = !mergedPack,
        startLingxi = true,
    )
}
