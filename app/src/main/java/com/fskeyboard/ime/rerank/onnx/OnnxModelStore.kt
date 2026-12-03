package com.fskeyboard.ime.rerank.onnx

import android.content.Context
import java.io.File

/**
 * Resolves model.onnx. The shipped file is assets/rerank/model.onnx.
 * [resolve] copies it to files/rerank so ONNX Runtime can map a path.
 * A non-empty files/rerank/model.onnx already on disk wins.
 * [install] replaces that file without restarting the process.
 * A missing or empty file leaves the original candidate order.
 */
internal class OnnxModelStore(context: Context) : RerankModelFiles {
    private val appContext = context.applicationContext

    override fun hasModel(): Boolean {
        if (localFile().let { it.isFile && it.length() > 0L }) return true
        return assetHasBytes
    }

    override fun stamp(): Long {
        val local = localFile()
        return if (local.isFile && local.length() > 0L) local.lastModified() else 0L
    }

    /**
     * Writes [bytes] to files/rerank/model.onnx. The bytes land in a temp
     * file and then replace the installed name. The caller reloads on the
     * rerank thread; this method does not open a session.
     */
    fun install(bytes: ByteArray): File {
        return installModelFile(localFile().parentFile ?: error("rerank directory"), bytes)
    }

    override fun resolve(): File? {
        val local = localFile()
        if (local.isFile && local.length() > 0L) return local
        synchronized(this) {
            if (local.isFile && local.length() > 0L) return local
            try {
                appContext.assets.open(ASSET_PATH).use { input ->
                    local.parentFile?.mkdirs()
                    local.outputStream().use { input.copyTo(it) }
                }
            } catch (_: Exception) {
                if (local.exists()) local.delete()
                return null
            }
            if (local.length() == 0L) {
                local.delete()
                return null
            }
            return local
        }
    }

    private fun localFile(): File {
        return File(appContext.filesDir, "$DIR/$FILE_NAME")
    }

    private val assetHasBytes: Boolean by lazy {
        runCatching {
            appContext.assets.open(ASSET_PATH).use { input -> input.read() != -1 }
        }.getOrDefault(false)
    }

    companion object {
        const val DIR = "rerank"
        const val FILE_NAME = "model.onnx"
        const val ASSET_PATH = "rerank/model.onnx"
    }
}

/**
 * Replaces [directory]/model.onnx. A reader of the previous file is not
 * truncated in place: the new bytes are written aside, then the name moves.
 */
internal fun installModelFile(directory: File, bytes: ByteArray): File {
    require(bytes.isNotEmpty()) { "rerank model missing" }
    directory.mkdirs()
    val dest = File(directory, OnnxModelStore.FILE_NAME)
    val tmp = File(directory, "${OnnxModelStore.FILE_NAME}.tmp")
    try {
        tmp.writeBytes(bytes)
        if (dest.exists() && !dest.delete()) error("rerank model file is busy")
        if (!tmp.renameTo(dest)) {
            dest.writeBytes(bytes)
        }
    } finally {
        if (tmp.exists()) tmp.delete()
    }
    return dest
}
