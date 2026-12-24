package com.fskeyboard.ime.decoder

import com.fskeyboard.ime.selection.Decoder
import com.fskeyboard.ime.selection.DecoderContract

internal class FeixueDecoderContractTest : DecoderContract() {
    override fun decoder(words: Words): Decoder = FeixueDecoder().apply { open(SentenceEngine(WordPack(packOf(words)))) }
}
