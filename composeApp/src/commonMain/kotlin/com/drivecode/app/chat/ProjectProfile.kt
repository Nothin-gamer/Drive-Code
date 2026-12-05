package com.drivecode.app.chat

/** What the selected folder looks like: build tooling, size and language mix. */
data class ProjectProfile(
    val summary: String,
    val detail: String,
) {
    val block: String get() = "Project profile: $detail."
}

/** Null when the platform has no project access or the folder holds no files. */
expect suspend fun readProjectProfile(workspace: String): ProjectProfile?
