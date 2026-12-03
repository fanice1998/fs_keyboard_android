package com.fskeyboard.ime.engine

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.fskeyboard.ime.candidate.UnigramRow
import java.io.File

/** Read-only immutable open of one unigram file. [flags] is [SQLiteDatabase.OPEN_READONLY]. */
internal data class UnigramOpen(
    val uri: String,
    val fallbackPath: String,
    val flags: Int,
)

/**
 * One pass over ChiaKey `unigrams`, then `user_unigrams` when that table exists.
 * The scan is not on the key thread. It does not run a prefix query.
 * [rows] streams the cursor. It does not copy the table into a list first.
 */
internal object ChiaKeyUnigramScan {
    fun userUnigramFile(root: File): File = File(root, "writable/SmartMandarinUserData.db")

    /**
     * Reads unigrams whose qstring length is [syllables] times two bytes.
     * The connection is read-only and, when the platform allows it, immutable,
     * so this scan does not take a lock the engine needs.
     */
    fun read(root: File, accept: (qstring: String, text: String, probability: Double) -> Unit) {
        read(root, 1..Int.MAX_VALUE, accept)
    }

    fun read(
        root: File,
        syllables: IntRange,
        accept: (qstring: String, text: String, probability: Double) -> Unit,
    ) {
        for (row in rows(root, syllables)) {
            accept(row.qstring, row.text, row.probability)
        }
    }

    /**
     * `unigrams` in `ChiaKeySource.db`, then `user_unigrams` when that file exists.
     * One cursor at a time. A missing file or table yields nothing.
     */
    fun rows(root: File, syllables: IntRange): Sequence<UnigramRow> {
        return stream(
            listOf(
                File(root, "ChiaKeySource.db") to "unigrams",
                userUnigramFile(root) to "user_unigrams",
            ),
            lengthClause(syllables),
        )
    }

    /**
     * One of [table] `unigrams` or `user_unigrams`, limited to [syllables].
     * The same read-only open as [rows]. A missing file or table yields nothing.
     */
    fun tableRows(file: File, table: String, syllables: IntRange): Sequence<UnigramRow> {
        require(table == "unigrams" || table == "user_unigrams") { "unsupported unigram table" }
        return stream(listOf(file to table), lengthClause(syllables))
    }

    /** Read-only `user_unigrams`. Missing file or table yields nothing. Does not open the engine. */
    fun readUserFile(file: File, accept: (qstring: String, text: String, probability: Double) -> Unit) {
        for (row in tableRows(file, "user_unigrams", 1..Int.MAX_VALUE)) {
            accept(row.qstring, row.text, row.probability)
        }
    }

    /** One syllable is two ASCII bytes in ChiaKey's absolute order. */
    internal fun lengthClause(syllables: IntRange): String? {
        val first = syllables.first.coerceAtLeast(1)
        if (first == 1 && syllables.last == Int.MAX_VALUE) return null
        val min = first * 2
        val max = syllables.last.coerceAtLeast(first) * 2
        return "length(qstring) BETWEEN $min AND $max"
    }

    /**
     * One cursor at a time. [yield] stays in this lambda: a helper cannot call it.
     * The cursor closes when the sequence finishes or the caller stops on an error.
     */
    private fun stream(tables: List<Pair<File, String>>, where: String?): Sequence<UnigramRow> = sequence {
        val scan = TableScan(tables, where)
        try {
            while (scan.hasNext()) {
                yield(scan.next())
            }
        } finally {
            scan.close()
        }
    }

    private class TableScan(
        private val tables: List<Pair<File, String>>,
        private val where: String?,
    ) : Iterator<UnigramRow>, AutoCloseable {
        private var nextTable = 0
        private var db: SQLiteDatabase? = null
        private var cursor: Cursor? = null
        private var qstring = -1
        private var text = -1
        private var probability = -1
        private var pending: UnigramRow? = null
        private var done = false

        override fun hasNext(): Boolean {
            if (pending != null) return true
            if (done) return false
            pending = advance()
            if (pending == null) {
                done = true
                close()
            }
            return pending != null
        }

        override fun next(): UnigramRow {
            if (!hasNext()) throw NoSuchElementException()
            val row = pending ?: throw NoSuchElementException()
            pending = null
            return row
        }

        override fun close() {
            done = true
            try {
                cursor?.close()
            } catch (_: RuntimeException) {
            }
            cursor = null
            try {
                db?.close()
            } catch (_: RuntimeException) {
            }
            db = null
        }

        private fun advance(): UnigramRow? {
            while (true) {
                val current = cursor
                if (current != null) {
                    if (!current.moveToNext()) {
                        closeCursor()
                        continue
                    }
                    if (current.isNull(qstring) || current.isNull(text) || current.isNull(probability)) {
                        continue
                    }
                    return UnigramRow(
                        current.getString(qstring),
                        current.getString(text),
                        current.getDouble(probability),
                    )
                }
                if (nextTable >= tables.size) return null
                val (file, table) = tables[nextTable]
                nextTable += 1
                if (!file.isFile) continue
                open(file, table)
            }
        }

        private fun open(file: File, table: String) {
            val opened = openReadOnly(file)
            db = opened
            if (!hasTable(opened, table)) {
                closeCursor()
                return
            }
            val sql = if (where == null) {
                "SELECT qstring, current, probability FROM $table"
            } else {
                "SELECT qstring, current, probability FROM $table WHERE $where"
            }
            val queried = opened.rawQuery(sql, null)
            qstring = queried.getColumnIndex("qstring")
            text = queried.getColumnIndex("current")
            probability = queried.getColumnIndex("probability")
            if (qstring < 0 || text < 0 || probability < 0) {
                queried.close()
                closeCursor()
                return
            }
            cursor = queried
        }

        private fun closeCursor() {
            try {
                cursor?.close()
            } catch (_: RuntimeException) {
            }
            cursor = null
            try {
                db?.close()
            } catch (_: RuntimeException) {
            }
            db = null
        }
    }

    /**
     * Immutable open takes no file lock, so this scan does not stall the
     * engine. A platform that rejects the URI falls back to a plain read.
     * [unigramOpen] is the only flag set this scan uses.
     */
    internal fun unigramOpen(file: File): UnigramOpen {
        return UnigramOpen(
            uri = "file:${file.absolutePath}?mode=ro&immutable=1",
            fallbackPath = file.absolutePath,
            flags = SQLiteDatabase.OPEN_READONLY,
        )
    }

    private fun openReadOnly(file: File): SQLiteDatabase {
        val spec = unigramOpen(file)
        val opened = try {
            SQLiteDatabase.openDatabase(spec.uri, null, spec.flags)
        } catch (_: RuntimeException) {
            SQLiteDatabase.openDatabase(spec.fallbackPath, null, spec.flags)
        }
        try {
            opened.execSQL("PRAGMA busy_timeout = 2000")
        } catch (_: RuntimeException) {
            // The scan still works if this platform rejects the pragma.
        }
        return opened
    }

    private fun hasTable(db: SQLiteDatabase, table: String): Boolean {
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(table),
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }
}
