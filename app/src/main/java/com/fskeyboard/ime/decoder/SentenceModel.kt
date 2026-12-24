package com.fskeyboard.ime.decoder

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.LongBuffer

/** Gives each question of an input a score, higher is better. [ModelRunner] owns one and is the only one to call it. */
internal interface SentenceModel : AutoCloseable {
    fun score(input: RerankInput): FloatArray

    /** Makes a [score] that is running stop early and throw. From any thread; without one running it does nothing. */
    fun interrupt()
}

/** The network in ONNX Runtime, on the thread that calls [score]. [open] makes the session with the options given. */
internal class OnnxSentenceModel(open: (OrtEnvironment, OrtSession.SessionOptions) -> OrtSession) : SentenceModel {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(1)
        options.setInterOpNumThreads(1)
        options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
        open(environment, options)
    }

    /** The options of the run going on. Read and changed under [lock], so nobody uses them after they are closed. */
    private var running: OrtSession.RunOptions? = null
    private val lock = Any()

    override fun score(input: RerankInput): FloatArray {
        val tensors = LinkedHashMap<String, OnnxTensor>()
        try {
            fill(tensors, input)
            OrtSession.RunOptions().use { options ->
                synchronized(lock) { running = options }
                try {
                    session.run(tensors, options).use { result ->
                        val scores = (result[0] as OnnxTensor).floatBuffer
                        return input.perQuestion(FloatArray(scores.remaining()).also { scores.get(it) })
                    }
                } finally {
                    synchronized(lock) { running = null }
                }
            }
        } finally {
            tensors.values.forEach { it.close() }
        }
    }

    override fun interrupt() {
        synchronized(lock) { running?.setTerminate(true) }
    }

    override fun close() = session.close()

    private fun fill(tensors: MutableMap<String, OnnxTensor>, input: RerankInput) {
        val length = input.length.toLong()
        val row = longArrayOf(1, length)
        val cells = longArrayOf(input.answers.size.toLong(), input.answers[0].size.toLong())
        fun longs(name: String, values: LongArray, shape: LongArray) {
            tensors[name] = OnnxTensor.createTensor(environment, LongBuffer.wrap(values), shape)
        }
        longs("ids", input.ids, row)
        longs("bases", input.bases, row)
        longs("tones", input.tones, row)
        longs("types", input.types, row)
        longs("positions", input.positions, row)
        tensors["mask"] = OnnxTensor.createTensor(environment, ByteBuffer.wrap(input.mask()), longArrayOf(1, 1, length, length), OnnxJavaType.BOOL)
        longs("proj_pos", input.asked, longArrayOf(input.asked.size.toLong()))
        longs("target_node", flat(input.askedAt), cells)
        longs("target_ids", flat(input.answers), cells)
    }

    private fun flat(rows: Array<LongArray>): LongArray = rows.flatMap { it.asIterable() }.toLongArray()
}
