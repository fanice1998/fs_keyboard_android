package com.fskeyboard.ime.rerank

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.fskeyboard.ime.candidate.Candidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.FloatBuffer

/**
 * Locks the training port to [ContextCandidateEncoder] and checks the model
 * file CI places at assets/rerank/model.onnx. Scores reorder candidate
 * objects; they do not rewrite [Candidate.engineIndex].
 *
 * The expected rows are the UTF-16 feature vector
 * tools/rerank_encoder.py prints for context 你好世界, preedit ㄋ,
 * candidates 世界 and 甲. A mismatch means the Python port drifted.
 */
class ShippedOnnxRerankTest {
    @Test
    fun encoderMatchesTheTrainingPort() {
        val encoded = ContextCandidateEncoder().encode(
            NeuralRerankInput(
                contextBefore = "你好世界",
                preedit = "ㄋ",
                candidates = listOf(
                    Candidate("世界", engineIndex = 3),
                    Candidate("甲", engineIndex = 4),
                ),
            ),
        )
        val features = encoded[0] as ModelTensor.Floats
        val mask = encoded[1] as ModelTensor.Floats
        assertEquals(OnnxContract.FEATURES, features.name)
        assertEquals(OnnxContract.MASK, mask.name)
        assertEquals(2 * OnnxContract.FEATURE_DIM, features.values.size)
        for (index in FIRST.indices) {
            assertEquals("first[$index]", FIRST[index], features.values[index], 1e-4f)
        }
        for (index in SECOND.indices) {
            assertEquals(
                "second[$index]",
                SECOND[index],
                features.values[OnnxContract.FEATURE_DIM + index],
                1e-4f,
            )
        }
    }

    @Test
    fun shippedModelScoresKeepEngineIndexes() {
        val file = locateModel()
        val candidates = listOf(
            Candidate("的", engineIndex = 4),
            Candidate("得", engineIndex = 9),
            Candidate("地", engineIndex = 1),
            Candidate("德", engineIndex = 7),
            Candidate("底", engineIndex = 2),
        )
        val scores = score(
            file,
            NeuralRerankInput(contextBefore = "這是", preedit = "ㄉㄜ˙", candidates = candidates),
        )
        assertEquals(candidates.size, scores.size)
        assertTrue(scores.all { it.isFinite() })
        val trace = RerankDecider.decide(
            candidates = candidates,
            windowSize = 5,
            scores = scores,
            elapsedMillis = 0,
            budgetMillis = RerankLimits.BUDGET_MILLIS,
            failure = null,
        )
        assertEquals(null, trace.fallback)
        assertEquals(candidates.size, trace.candidates.size)
        for (candidate in trace.candidates) {
            assertTrue(candidates.any { it === candidate })
        }
        assertEquals(
            candidates.map { it.engineIndex }.sorted(),
            trace.candidates.map { it.engineIndex }.sorted(),
        )

        val nine = (0 until 9).map { Candidate("詞$it", engineIndex = 20 + it) }
        val wide = score(file, NeuralRerankInput("上文", "ㄕˋ", nine))
        assertEquals(9, wide.size)
        assertTrue(wide.all { it.isFinite() })
        val wideTrace = RerankDecider.decide(
            candidates = nine,
            windowSize = 9,
            scores = wide,
            elapsedMillis = 0,
            budgetMillis = RerankLimits.BUDGET_MILLIS,
            failure = null,
        )
        assertEquals(null, wideTrace.fallback)
        assertEquals(
            nine.map { it.engineIndex }.sorted(),
            wideTrace.candidates.map { it.engineIndex }.sorted(),
        )
    }

    private fun score(file: File, input: NeuralRerankInput): FloatArray {
        val specs = ContextCandidateEncoder().encode(input)
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions()
        val session = try {
            options.setIntraOpNumThreads(1)
            options.setInterOpNumThreads(1)
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
            options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
            env.createSession(file.absolutePath, options)
        } catch (error: Throwable) {
            options.close()
            throw error
        }
        val feeds = LinkedHashMap<String, OnnxTensor>(specs.size)
        try {
            for (spec in specs) {
                val floats = spec as ModelTensor.Floats
                feeds[spec.name] = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(floats.values),
                    floats.shape,
                )
            }
            session.run(feeds).use { result ->
                val named = result.get(OnnxContract.SCORES)
                assertTrue(named.isPresent)
                return readScoreVector(named.get().value)
            }
        } finally {
            feeds.values.forEach { runCatching { it.close() } }
            session.close()
            options.close()
        }
    }

    private fun locateModel(): File {
        val candidates = listOf(
            File("src/main/assets/rerank/model.onnx"),
            File("app/src/main/assets/rerank/model.onnx"),
        )
        return candidates.firstOrNull { it.isFile && it.length() > 0L }
            ?: error("missing model.onnx. The train job writes it before unit tests.")
    }

    private companion object {
        val FIRST = floatArrayOf(
            0.00000000f, 0.12500000f, 0.20000000f, 0.06250000f,
            1.00000000f, -0.35355338f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.70710677f,
            0.70710677f, 0.00000000f, -0.35355338f, -0.35355338f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            -0.35355338f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
        )
        val SECOND = floatArrayOf(
            0.11111111f, 0.06250000f, 0.20000000f, 0.06250000f,
            0.00000000f, -0.37796450f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, -0.37796450f, 0.75592899f,
            0.37796450f, 0.00000000f, -0.37796450f, -0.37796450f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
            0.00000000f, 0.00000000f, 0.00000000f, 0.00000000f,
        )
    }
}
