package com.fskeyboard.ime.engine

/**
 * One pass. The one-syllable publish is not a plan step.
 * Each range is a separate read-only query, so a later plan can scan the table
 * in shards instead of one result set. This plan is the single range `1..4`,
 * the same query the index used before that split existed. The last slice is
 * the one published.
 */
internal object ChiaKeyIndexPlan {
    fun ranges(): List<IntRange> = listOf(1..4)
}
