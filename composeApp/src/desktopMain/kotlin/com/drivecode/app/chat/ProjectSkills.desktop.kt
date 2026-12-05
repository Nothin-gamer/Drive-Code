package com.drivecode.app.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

actual suspend fun readProjectSkills(workspace: String): ProjectSkills? =
    withContext(Dispatchers.IO) {
        val path = workspace.trim()
        if (path.isEmpty()) return@withContext null
        val root = File(path)
        if (!root.isDirectory) return@withContext null
        val folder = File(root, PROJECT_SKILLS_FOLDER)
        if (!folder.isDirectory) return@withContext null

        val files = folder.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".md", ignoreCase = true) }
            ?.sortedBy { it.name.lowercase() }
            ?.take(PROJECT_SKILLS_LIMIT)
            ?: return@withContext null

        val entries = files.mapNotNull { file ->
            if (file.length() > 200_000) return@mapNotNull null
            runCatching { file.name to file.readText() }.getOrNull()
        }
        projectSkills(PROJECT_SKILLS_FOLDER, entries)
    }
