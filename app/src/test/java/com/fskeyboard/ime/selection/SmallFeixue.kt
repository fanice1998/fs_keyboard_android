package com.fskeyboard.ime.selection

import com.fskeyboard.ime.decoder.FeixueDecoder
import com.fskeyboard.ime.decoder.SentenceEngine
import com.fskeyboard.ime.decoder.WordPack
import com.fskeyboard.ime.decoder.packOf

/** Lets [decoder] answer from [words], as it does once its files are open. */
internal fun FeixueDecoder.open(words: DecoderContract.Words) = open(SentenceEngine(WordPack(packOf(words))))

/** The keyboard's own engine with a few words and no model. */
internal fun feixueOf(words: DecoderContract.Words): FeixueDecoder = FeixueDecoder().apply { open(words) }
