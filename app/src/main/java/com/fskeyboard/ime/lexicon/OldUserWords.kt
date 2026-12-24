package com.fskeyboard.ime.lexicon

import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Words the user taught the ChiaKey engine, which earlier versions shipped.
 * Nothing writes this file any more. It is read so those words are not lost.
 */
internal object OldUserWords {
    const val FILE = "chiakey/writable/SmartMandarinUserData.db"

    /** `user_unigrams`, read-only. A missing file or table yields nothing. */
    fun read(file: File, accept: (qstring: String, text: String, probability: Double) -> Unit) {
        if (!file.isFile) return
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            if (!hasTable(db)) return
            db.rawQuery("SELECT qstring, current, probability FROM user_unigrams", null).use { rows ->
                while (rows.moveToNext()) {
                    val qstring = rows.getString(0) ?: continue
                    val text = rows.getString(1) ?: continue
                    accept(qstring, text, rows.getDouble(2))
                }
            }
        }
    }

    private fun hasTable(db: SQLiteDatabase): Boolean {
        return db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'user_unigrams'", null)
            .use { it.moveToFirst() }
    }
}
