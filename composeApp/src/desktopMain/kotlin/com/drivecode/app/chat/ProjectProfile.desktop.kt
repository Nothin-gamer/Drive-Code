package com.drivecode.app.chat

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val PROFILE_SKIPPED = setOf(
    ".git", ".gradle", ".idea", ".venv", "venv", "node_modules", "build",
    "dist", "out", "target", "__pycache__", ".next", ".kotlin",
)

/** Source extensions only; counts for JSON, images and lock files are noise here. */
private val SOURCE_LANGUAGES = mapOf(
    "kt" to "Kotlin",
    "kts" to "Kotlin",
    "java" to "Java",
    "ts" to "TypeScript",
    "tsx" to "TypeScript",
    "js" to "JavaScript",
    "jsx" to "JavaScript",
    "py" to "Python",
    "rs" to "Rust",
    "go" to "Go",
    "swift" to "Swift",
    "cs" to "C#",
    "cpp" to "C++",
    "cc" to "C++",
    "c" to "C",
    "h" to "C/C++ header",
    "rb" to "Ruby",
    "php" to "PHP",
    "dart" to "Dart",
    "html" to "HTML",
    "css" to "CSS",
)

private const val PROFILE_MAX_FILES = 6_000
private const val PROFILE_MAX_DEPTH = 8

actual suspend fun readProjectProfile(workspace: String): ProjectProfile? =
    withContext(Dispatchers.IO) {
        val path = workspace.trim()
        if (path.isEmpty()) return@withContext null
        val root = File(path)
        if (!root.isDirectory) return@withContext null

        val byExtension = HashMap<String, Int>()
        var files = 0
        var truncated = false

        fun walk(directory: File, depth: Int) {
            if (files >= PROFILE_MAX_FILES) {
                truncated = true
                return
            }
            if (depth > PROFILE_MAX_DEPTH) return
            val children = directory.listFiles() ?: return
            for (child in children) {
                if (files >= PROFILE_MAX_FILES) {
                    truncated = true
                    return
                }
                if (child.isDirectory) {
                    if (child.name !in PROFILE_SKIPPED) walk(child, depth + 1)
                } else {
                    files++
                    val extension = child.extension.lowercase()
                    if (extension.isNotEmpty()) {
                        byExtension[extension] = (byExtension[extension] ?: 0) + 1
                    }
                }
            }
        }

        walk(root, 0)
        if (files == 0) return@withContext null

        val tooling = LinkedHashSet<String>()
        fun marker(name: String, label: String) {
            if (File(root, name).exists()) tooling += label
        }

        marker("build.gradle.kts", "Gradle")
        marker("build.gradle", "Gradle")
        marker("settings.gradle.kts", "Gradle")
        marker("pom.xml", "Maven")
        marker("package.json", "Node")
        marker("Cargo.toml", "Cargo")
        marker("go.mod", "Go modules")
        marker("pyproject.toml", "Python")
        marker("requirements.txt", "Python")
        marker("pubspec.yaml", "Flutter")
        marker("CMakeLists.txt", "CMake")
        marker("Dockerfile", "Docker")
        marker("composeApp", "Compose Multiplatform")
        if (File(root, ".git").exists()) tooling += "git"

        val languages = HashMap<String, Int>()
        byExtension.forEach { (extension, count) ->
            val name = SOURCE_LANGUAGES[extension] ?: return@forEach
            languages[name] = (languages[name] ?: 0) + count
        }
        val mix = languages.entries
            .sortedByDescending { it.value }
            .take(3)
            .joinToString(", ") { "${it.key} ${it.value}" }

        val parts = mutableListOf<String>()
        parts += if (tooling.isEmpty()) "plain folder" else tooling.joinToString(", ")
        parts += "$files files"
        if (mix.isNotEmpty()) parts += mix

        val summary = parts.joinToString(" · ")
        val detail = if (truncated) "$summary, partly scanned" else summary
        ProjectProfile(summary = summary, detail = detail)
    }
