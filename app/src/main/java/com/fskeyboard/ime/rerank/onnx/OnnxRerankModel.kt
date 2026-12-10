package com.fskeyboard.ime.rerank.onnx

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.fskeyboard.ime.rerank.ContextCandidateEncoder
import com.fskeyboard.ime.rerank.ModelTensor
import com.fskeyboard.ime.rerank.NeuralRerankInput
import com.fskeyboard.ime.rerank.OnnxContract
import com.fskeyboard.ime.rerank.RerankEncoder
import com.fskeyboard.ime.rerank.RerankModel
import com.fskeyboard.ime.rerank.readScoreVector
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * CPU session for an INT8 rerank file. One intra-op thread and one inter-op
 * thread, sequential, all graph optimizations, no NNAPI. INT8 is the weight
 * type of the file (QOperator or QDQ). This session does not dequantize it
 * onto extra threads.
 */
internal data class OnnxSessionSpec(
    val intraOpThreads: Int,
    val interOpThreads: Int,
    val int8Weights: Boolean,
    val nnapi: Boolean,
) {
    fun applyTo(options: OrtSession.SessionOptions) {
        require(int8Weights) { "rerank model is INT8" }
        require(!nnapi) { "rerank session stays on CPU" }
        require(intraOpThreads == 1 && interOpThreads == 1) { "rerank session is one thread" }
        options.setIntraOpNumThreads(intraOpThreads)
        options.setInterOpNumThreads(interOpThreads)
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
    }

    companion object {
        val RERANK = OnnxSessionSpec(
            intraOpThreads = 1,
            interOpThreads = 1,
            int8Weights = true,
            nnapi = false,
        )
    }
}

/** One opened model. [score] does not close it. */
internal interface RerankSession : Closeable {
    fun score(encoder: RerankEncoder, input: NeuralRerankInput, outputName: String): FloatArray
}

/** Opens [file] with [spec]. Tests pass a fake. Production uses [OrtRerankSessions]. */
internal fun interface RerankSessionFactory {
    fun open(file: File, spec: OnnxSessionSpec): RerankSession
}

internal object OrtRerankSessions : RerankSessionFactory {
    override fun open(file: File, spec: OnnxSessionSpec): RerankSession {
        val options = OrtSession.SessionOptions()
        try {
            spec.applyTo(options)
            val created = OrtEnvironment.getEnvironment().createSession(file.absolutePath, options)
            return OrtRerankSession(created)
        } finally {
            options.close()
        }
    }
}

/**
 * Where [OnnxRerankModel] reads `model.onnx`. [OnnxModelStore] is the
 * installed file. Tests supply a stand-in so no model has to be committed.
 */
internal interface RerankModelFiles {
    fun hasModel(): Boolean
    fun stamp(): Long
    fun resolve(): File?
}

/**
 * Loads an ONNX model and runs one scoring pass. [load] and [reload] run on
 * the caller thread. [OnnxCandidateRanker] posts them to the rerank executor,
 * which is not the key thread.
 *
 * [update] opens the new file before it publishes the session. The previous
 * session stays open until any score already inside it returns, then it is
 * closed. [available] is false while that open runs and after it fails, so
 * the keyboard keeps [com.fskeyboard.ime.rerank.RuleBasedRanker] order.
 * No file leaves [available] false and does not throw.
 *
 * The session is [OnnxSessionSpec.RERANK]: INT8 weights, one thread.
 * Swap [encoder] for character features or raw strings, or replace this
 * class with another [RerankModel].
 *
 * Expected outputs are named [OnnxContract.SCORES] with shape [N] or [1, N].
 */
internal class OnnxRerankModel(
    private val store: RerankModelFiles,
    private val encoder: RerankEncoder = ContextCandidateEncoder(),
    private val outputName: String = OnnxContract.SCORES,
    private val sessions: RerankSessionFactory = OrtRerankSessions,
) : RerankModel {
    private class Live(val session: RerankSession) {
        var uses: Int = 0
        var retired: Boolean = false
    }

    private val pinLock = Any()
    private val updateLock = Any()

    @Volatile
    private var current: Live? = null

    @Volatile
    private var loading: Boolean = false

    @Volatile
    private var loadedStamp: Long = 0L

    @Volatile
    private var closed: Boolean = false

    private var loadStarted = false

    override val available: Boolean
        get() = !loading && !closed && current != null

    override fun load() {
        synchronized(pinLock) {
            if (loadStarted || closed) return
            loadStarted = true
        }
        reload()
    }

    /**
     * Opens the installed file when [RerankModelFiles.stamp] is not the one
     * already published. A missing file returns. This does not throw when
     * the file is absent.
     */
    override fun reload() {
        if (closed || !store.hasModel()) return
        val file = store.resolve() ?: return
        val stamp = store.stamp()
        if (!loading && current != null && loadedStamp == stamp && stamp != 0L) return
        update(file)
    }

    /**
     * Opens [file] on this thread, then swaps it in. Not the key thread.
     * [com.fskeyboard.ime.rerank.OnnxCandidateRanker.replaceModel] posts it.
     * Two calls are serialized. A failure removes the published session.
     */
    override fun update(file: File) {
        synchronized(updateLock) {
            if (closed) return
            loading = true
            try {
                if (!file.isFile || file.length() == 0L) error("rerank model missing")
                val opened = sessions.open(file, OnnxSessionSpec.RERANK)
                if (closed) {
                    opened.close()
                    loading = false
                    return
                }
                publish(opened, file.lastModified())
            } catch (error: Throwable) {
                fail()
                throw error
            }
        }
    }

    override fun score(input: NeuralRerankInput): FloatArray {
        val live = pin() ?: error("rerank model unavailable")
        try {
            return live.session.score(encoder, input, outputName)
        } finally {
            unpin(live)
        }
    }

    override fun close() {
        val closing = synchronized(pinLock) {
            closed = true
            loading = false
            retireLocked(current).also { current = null }
        }
        closing?.close()
    }

    private fun publish(session: RerankSession, stamp: Long) {
        val closing = ArrayList<RerankSession>(2)
        synchronized(pinLock) {
            if (closed) {
                loading = false
                closing += session
            } else {
                val previous = current
                current = Live(session)
                loadedStamp = stamp
                loading = false
                retireLocked(previous)?.let { closing += it }
            }
        }
        closing.forEach { runCatching { it.close() } }
    }

    private fun fail() {
        val closing = synchronized(pinLock) {
            loading = false
            loadedStamp = 0L
            if (closed) {
                null
            } else {
                retireLocked(current).also { current = null }
            }
        }
        closing?.close()
    }

    /** Caller holds [pinLock]. Returns a session that nobody is scoring. */
    private fun retireLocked(live: Live?): RerankSession? {
        if (live == null) return null
        live.retired = true
        return if (live.uses == 0) live.session else null
    }

    private fun pin(): Live? = synchronized(pinLock) {
        if (loading || closed) return null
        val live = current ?: return null
        live.uses += 1
        live
    }

    private fun unpin(live: Live) {
        val closing = synchronized(pinLock) {
            live.uses -= 1
            if (live.uses == 0 && live.retired) live.session else null
        }
        closing?.close()
    }
}

private class OrtRerankSession(private val session: OrtSession) : RerankSession {
    private val closedOnce = java.util.concurrent.atomic.AtomicBoolean(false)
    override fun score(
        encoder: RerankEncoder,
        input: NeuralRerankInput,
        outputName: String,
    ): FloatArray {
        val specs = encoder.encode(input)
        val env = OrtEnvironment.getEnvironment()
        val feeds = LinkedHashMap<String, OnnxTensor>(specs.size)
        try {
            for (spec in specs) {
                feeds[spec.name] = tensor(env, spec)
            }
            session.run(feeds).use { result ->
                val named = result.get(outputName)
                if (!named.isPresent) error("missing output $outputName")
                return readScoreVector(named.get().value)
            }
        } finally {
            feeds.values.forEach { runCatching { it.close() } }
        }
    }

    override fun close() {
        if (!closedOnce.compareAndSet(false, true)) return
        runCatching { session.close() }
    }

    private fun tensor(env: OrtEnvironment, spec: ModelTensor): OnnxTensor {
        val expected = spec.shape.fold(1L) { product, dim -> product * dim }
        return when (spec) {
            is ModelTensor.Floats -> {
                require(expected == spec.values.size.toLong()) { spec.name }
                OnnxTensor.createTensor(env, FloatBuffer.wrap(spec.values), spec.shape)
            }
            is ModelTensor.Longs -> {
                require(expected == spec.values.size.toLong()) { spec.name }
                OnnxTensor.createTensor(env, LongBuffer.wrap(spec.values), spec.shape)
            }
            is ModelTensor.Strings -> {
                require(expected == spec.values.size.toLong()) { spec.name }
                OnnxTensor.createTensor(env, spec.values, spec.shape)
            }
        }
    }
}
