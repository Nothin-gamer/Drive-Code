package com.drivecode.app.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

actual suspend fun readProjectInstructions(workspace: String): ProjectInstructions? =
    withContext(Dispatchers.IO) {
        val path = workspace.trim()
        if (path.isEmpty()) return@withContext null
        val root = File(path)
        if (!root.isDirectory) return@withContext null
        val file = root.listFiles()
            ?.filter { it.isFile }
            ?.firstOrNull { it.name.equals(PROJECT_INSTRUCTIONS_FILE, ignoreCase = true) }
            ?: return@withContext null
        if (file.length() > 1_000_000) return@withContext null
        val raw = runCatching { file.readText() }.getOrNull() ?: return@withContext null
        projectInstructions(file.name, raw)
    }
