package com.fskeyboard.ime.decoder

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.LongBuffer

/** Gives each question of an input a score, higher is better. [ModelRunner] owns one and is the only one to call it. */
internal interface SentenceModel<in Input> : AutoCloseable {
    fun score(input: Input): FloatArray

    /** Makes a [score] that is running stop early and throw. From any thread; without one running it does nothing. */
    fun interrupt()
}

/**
 * A network in ONNX Runtime, on the thread that calls [score]. [open] makes the session with the options
 * given, [fill] writes an input into tensors and [read] turns the only output into scores.
 */
internal class OnnxNetwork<Input>(
    open: (OrtEnvironment, OrtSession.SessionOptions) -> OrtSession,
    private val fill: Tensors.(Input) -> Unit,
    private val read: (Input, FloatArray) -> FloatArray = { _, scores -> scores },
) : SentenceModel<Input> {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(1)
        options.setInterOpNumThreads(1)
        options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
        // Between two runs a thread must sleep, not keep a core awake.
        options.addConfigEntry("session.intra_op.allow_spinning", "0")
        options.addConfigEntry("session.inter_op.allow_spinning", "0")
        open(environment, options)
    }

    /** The options of the run going on. Read and changed under [lock], so nobody uses them after they are closed. */
    private var running: OrtSession.RunOptions? = null
    private val lock = Any()

    override fun score(input: Input): FloatArray = Tensors(environment).use { tensors ->
        tensors.fill(input)
        OrtSession.RunOptions().use { options ->
            synchronized(lock) { running = options }
            try {
                session.run(tensors.byName, options).use { result ->
                    val scores = (result[0] as OnnxTensor).floatBuffer
                    read(input, FloatArray(scores.remaining()).also { scores.get(it) })
                }
            } finally {
                synchronized(lock) { running = null }
            }
        }
    }

    override fun interrupt() {
        synchronized(lock) { running?.setTerminate(true) }
    }

    override fun close() = session.close()

    /** The inputs of one run, closed with it. */
    class Tensors(private val environment: OrtEnvironment) : AutoCloseable {
        val byName = LinkedHashMap<String, OnnxTensor>()

        fun longs(name: String, values: LongArray, vararg shape: Int) {
            byName[name] = OnnxTensor.createTensor(environment, LongBuffer.wrap(values), wide(shape))
        }

        /** One row of the tensor per array. All are as long as the first. */
        fun rows(name: String, values: List<LongArray>) =
            longs(name, values.flatMap { it.asIterable() }.toLongArray(), values.size, values[0].size)

        fun flags(name: String, values: ByteArray, vararg shape: Int) {
            byName[name] = OnnxTensor.createTensor(environment, ByteBuffer.wrap(values), wide(shape), OnnxJavaType.BOOL)
        }

        override fun close() = byName.values.forEach { it.close() }

        private fun wide(shape: IntArray) = LongArray(shape.size) { shape[it].toLong() }
    }
}
