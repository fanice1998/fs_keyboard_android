package com.fskeyboard.ime.crash

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.fskeyboard.ime.CrashLog
import com.fskeyboard.ime.R

/**
 * Debug launcher for filesDir/crash/last-crash.txt.
 * The icon label is [R.string.crash_log_launcher]. Release builds do not include this activity.
 */
class CrashLogActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = TextView(this).apply {
            text = displayedLog()
            setTextIsSelectable(true)
            typeface = Typeface.MONOSPACE
            textSize = 12f
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val share = Button(this).apply {
            setText(R.string.crash_share)
            setOnClickListener {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_log_launcher))
                    putExtra(Intent.EXTRA_TEXT, displayedLog())
                }
                startActivity(Intent.createChooser(send, getString(R.string.crash_share)))
            }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(
                share,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                ScrollView(this@CrashLogActivity).apply { addView(body) },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        setContentView(column)
    }

    private fun displayedLog(): String {
        return CrashLog.read(filesDir)?.takeIf { it.isNotBlank() }
            ?: getString(R.string.crash_log_empty)
    }
}
