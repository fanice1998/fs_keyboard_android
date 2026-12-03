package com.fskeyboard.ime.rerank

import com.fskeyboard.ime.candidate.Candidate
import java.io.File
import java.util.concurrent.ExecutorService

/**
 * Reorders at most [RerankLimits.MAX_WINDOW] candidate strings using the
 * last [RerankLimits.CONTEXT_CHARS] characters of [context].
 *
 * Window and budget are [config] ([NeuralRerankConfig], default window
 * [RerankLimits.DEFAULT_WINDOW], budget [RerankLimits.BUDGET_MILLIS]).
 * The encoder is the [RerankEncoder] on [model]; [com.fskeyboard.ime.rerank.onnx.OnnxRerankModel]
 * takes [ContextCandidateEncoder] unless the caller passes another one.
 *
 * The returned list is a permutation of the same string instances, so
 * duplicate texts stay distinguishable. Anything past the window keeps
 * its original place. Timeout, a model error, a missing file, or the
 * settings switch returns the original list and does not throw. With no
 * `assets/rerank/model.onnx`, [willScore] is false and [score][RerankModel.score]
 * is not called. The row on screen is then [RuleBasedRanker].
 *
 * [load] is the startup load. [replaceModel] and [reloadInstalledModel]
 * swap the file later, on the rerank thread, without restarting the IME.
 * The IME also calls [rerank] with a [RerankRequest]; that path keeps each
 * [Candidate] and its engine index.
 */
internal class OnnxCandidateRanker(
    model: RerankModel,
    enabled: () -> Boolean = { true },
    config: NeuralRerankConfig = NeuralRerankConfig(),
    clock: NanoClock = NanoClock { System.nanoTime() },
    executor: ExecutorService = newRerankExecutor(),
    logger: RerankLogger = RerankLogger { },
) : AsyncCandidateReranker {
    private val neural = NeuralCandidateReranker(
        model = model,
        enabled = enabled,
        config = config,
        clock = clock,
        executor = executor,
        logger = logger,
    )

    val lastTrace: RerankTrace?
        get() = neural.lastTrace

    /** Copies the asset, if needed, and opens the session on the rerank thread. */
    fun load() {
        neural.load()
    }

    /**
     * Swaps in [file] on the rerank thread and returns without waiting.
     * The key thread is not the caller that opens the session.
     * While the new session is opening, and if that open fails,
     * [willScore] is false and the row stays [RuleBasedRanker] order.
     */
    fun replaceModel(file: File) {
        neural.updateModel(file)
    }

    /**
     * Reloads `files/rerank/model.onnx` when its stamp changed.
     * Returns without waiting. A missing file does nothing.
     */
    fun reloadInstalledModel() {
        neural.reloadModel()
    }

    fun rerank(context: String, candidates: List<String>, preedit: String = ""): List<String> {
        if (candidates.isEmpty()) return candidates
        val wrapped = candidates.mapIndexed { index, text ->
            Candidate(text = text, engineIndex = index)
        }
        return neural.rerank(
            RerankRequest(
                preedit = preedit,
                preview = "",
                candidates = wrapped,
                contextBefore = context,
            ),
        ).map { it.text }
    }

    override fun rerank(request: RerankRequest): List<Candidate> = neural.rerank(request)

    override fun willScore(candidateCount: Int): Boolean = neural.willScore(candidateCount)

    override fun rerankAsync(request: RerankRequest, onResult: (RerankTrace) -> Unit) {
        neural.rerankAsync(request, onResult)
    }

    override fun close() {
        neural.close()
    }
}
