package com.fskeyboard.ime

import java.io.File

internal fun projectFile(relative: String): File =
    listOf(File(relative), File("app/$relative")).firstOrNull { it.isFile }
        ?: error("missing $relative from ${File(".").absolutePath}")

internal fun readProjectFile(relative: String): String = projectFile(relative).readText()
