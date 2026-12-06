package com.drivecode.app.tools

import com.drivecode.app.provider.ToolSpec

/** Tools an external MCP server exposes, ready to hand to the model. */
interface McpTools {
    val specs: List<ToolSpec>

    /** Names of the servers that are connected and answering. */
    val servers: List<String>

    /** Servers that could not start, kept for the context panel and one notice. */
    val problems: List<String>

    suspend fun call(name: String, argumentsJson: String): ToolResult

    fun close()
}

/** Tool names made from the server and tool names, so they cannot clash. */
const val MCP_TOOL_PREFIX = "mcp__"

fun isMcpTool(name: String): Boolean = name.startsWith(MCP_TOOL_PREFIX)

/**
 * Starts the servers listed in `.drivecode/mcp.json`, completes the MCP handshake
 * and returns their tools. Null when the folder has no such file or the build
 * cannot spawn processes. The caller owns the returned session and must close it.
 */
expect suspend fun openMcpTools(workspace: String): McpTools?
