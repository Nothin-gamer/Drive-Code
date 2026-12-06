package com.drivecode.app.tools

import com.drivecode.app.APP_VERSION
import com.drivecode.app.provider.ToolSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Collections

/**
 * MCP servers from the project's `.drivecode/mcp.json`, spoken to over stdio.
 *
 * The file uses the common shape:
 * `{ "mcpServers": { "name": { "command": "...", "args": ["..."], "env": { } } } }`
 *
 * Servers start once per workspace and stay attached for the session. Every call
 * still goes through the app's approval card, because a server can do anything its
 * own process can. Output is capped and a server that fails to start only costs
 * its own tools, not the rest.
 */
private const val MAX_SERVERS = 4
private const val MAX_TOOLS = 48
private const val MAX_CONFIG_BYTES = 200_000L

private data class ServerConfig(
    val id: String,
    val command: String,
    val args: List<String>,
    val env: Map<String, String>,
)

private fun readServers(root: File): List<ServerConfig> {
    val file = File(File(root, ".drivecode"), "mcp.json")
    if (!file.isFile || file.length() > MAX_CONFIG_BYTES) return emptyList()
    val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
    val parsed = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
        ?: return emptyList()
    val servers = parsed["mcpServers"] as? JsonObject ?: return emptyList()

    return servers.entries.mapNotNull { (id, element) ->
        val entry = element as? JsonObject ?: return@mapNotNull null
        if ((entry["disabled"] as? JsonPrimitive)?.booleanOrNull == true) return@mapNotNull null
        val command = (entry["command"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (command.isEmpty()) return@mapNotNull null
        val args = (entry["args"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        val env = (entry["env"] as? JsonObject)
            ?.mapNotNull { (key, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.let { key to it }
            }
            ?.toMap()
            .orEmpty()
        ServerConfig(id = id.take(40), command = command, args = args, env = env)
    }.take(MAX_SERVERS)
}

/** Live processes, so closing the app never leaves a server running. */
private object McpProcesses {
    private val open: MutableSet<Process> = Collections.synchronizedSet(mutableSetOf())

    init {
        runCatching {
            Runtime.getRuntime().addShutdownHook(
                Thread {
                    val running = synchronized(open) { open.toList() }
                    running.forEach { process -> kill(process) }
                },
            )
        }
    }

    fun add(process: Process) {
        open += process
    }

    fun remove(process: Process) {
        open -= process
    }

    private fun kill(process: Process) {
        runCatching { process.descendants().forEach { it.destroyForcibly() } }
        runCatching { process.destroyForcibly() }
    }
}

/** One stdio connection: newline-delimited JSON-RPC 2.0, one request at a time. */
private class Server(
    val id: String,
    private val process: Process,
    private val writer: BufferedWriter,
) {
    private val incoming = Channel<String>(Channel.UNLIMITED)
    private val lock = Mutex()
    private var nextId = 1

    init {
        Thread {
            try {
                process.inputStream.bufferedReader(StandardCharsets.UTF_8).forEachLine { line ->
                    incoming.trySend(line)
                }
            } catch (_: Exception) {
                // The request that was waiting reports the closed pipe.
            } finally {
                incoming.close()
            }
        }.apply {
            isDaemon = true
            start()
        }
        // An unread stderr fills the pipe and stalls the server, so it is drained.
        Thread {
            runCatching { process.errorStream.bufferedReader().forEachLine { } }
        }.apply {
            isDaemon = true
            start()
        }
    }

    suspend fun initialize() {
        request(
            method = "initialize",
            params = buildJsonObject {
                put("protocolVersion", "2024-11-05")
                put("capabilities", buildJsonObject {})
                put("clientInfo", buildJsonObject {
                    put("name", "drive-code")
                    put("version", APP_VERSION)
                })
            },
            timeoutMs = 25_000,
        )
        notify("notifications/initialized")
    }

    suspend fun tools(): List<JsonObject> {
        val found = mutableListOf<JsonObject>()
        var cursor: String? = null
        var pages = 0
        do {
            val params = cursor?.let { value -> buildJsonObject { put("cursor", value) } }
            val result = request("tools/list", params, 25_000)
            (result["tools"] as? JsonArray)?.forEach { element ->
                (element as? JsonObject)?.let(found::add)
            }
            cursor = (result["nextCursor"] as? JsonPrimitive)?.contentOrNull
            pages++
        } while (cursor != null && pages < 5 && found.size < 100)
        return found
    }

    suspend fun callTool(tool: String, arguments: JsonObject): ToolResult {
        val result = request(
            method = "tools/call",
            params = buildJsonObject {
                put("name", tool)
                put("arguments", arguments)
            },
            timeoutMs = 180_000,
        )
        val text = (result["content"] as? JsonArray)
            ?.mapNotNull { element ->
                val part = element as? JsonObject ?: return@mapNotNull null
                val type = (part["type"] as? JsonPrimitive)?.contentOrNull
                if (type == "text") (part["text"] as? JsonPrimitive)?.contentOrNull else null
            }
            .orEmpty()
            .joinToString("\n")
            .ifBlank { "(no text output)" }
        val failed = (result["isError"] as? JsonPrimitive)?.booleanOrNull == true
        return ToolResult(text.take(60_000), failed)
    }

    fun close() {
        McpProcesses.remove(process)
        runCatching { writer.close() }
        runCatching { process.descendants().forEach { it.destroyForcibly() } }
        runCatching { process.destroyForcibly() }
    }

    private suspend fun notify(method: String) {
        lock.withLock {
            val message = buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", method)
            }
            write(message)
        }
    }

    private suspend fun request(method: String, params: JsonElement?, timeoutMs: Long): JsonObject =
        lock.withLock {
            val id = nextId++
            val message = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", id)
                put("method", method)
                if (params != null) put("params", params)
            }
            write(message)

            withTimeout(timeoutMs) {
                var result: JsonObject? = null
                while (result == null) {
                    val line = incoming.receive()
                    val reply = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull()
                        ?: continue
                    if ((reply["id"] as? JsonPrimitive)?.intOrNull != id) continue
                    val error = reply["error"]
                    if (error != null) {
                        throw IllegalStateException("MCP error: ${error.toString().take(400)}")
                    }
                    result = reply["result"] as? JsonObject ?: JsonObject(emptyMap())
                }
                result
            }
        }

    private fun write(message: JsonObject) {
        try {
            writer.write(message.toString())
            writer.write("\n")
            writer.flush()
        } catch (error: Exception) {
            throw IllegalStateException("MCP server $id stopped reading: ${error.message}")
        }
    }

    companion object {
        suspend fun connect(config: ServerConfig, root: File): Server {
            val line = buildList {
                add(config.command)
                addAll(config.args)
            }.joinToString(" ") { argument ->
                if (argument.any { it.isWhitespace() || it == '"' }) {
                    "\"" + argument.replace("\"", "\\\"") + "\""
                } else {
                    argument
                }
            }
            val windows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
            val commandLine = if (windows) {
                listOf(System.getenv("COMSPEC") ?: "cmd.exe", "/c", line)
            } else {
                listOf("/bin/sh", "-c", line)
            }

            val builder = ProcessBuilder(commandLine)
                .directory(root)
                .redirectErrorStream(false)
            config.env.forEach { (key, value) -> builder.environment()[key] = value }
            val process = builder.start()
            McpProcesses.add(process)
            val server = Server(
                id = config.id,
                process = process,
                writer = BufferedWriter(
                    OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8),
                ),
            )
            return try {
                server.initialize()
                server
            } catch (error: Exception) {
                server.close()
                throw error
            }
        }
    }
}

private data class Exposed(val server: Server, val toolName: String, val spec: ToolSpec)

private class DesktopMcp(
    private val sessions: List<Server>,
    private val exposed: List<Exposed>,
    override val servers: List<String>,
    override val problems: List<String>,
) : McpTools {

    override val specs: List<ToolSpec> = exposed.map { it.spec }

    override suspend fun call(name: String, argumentsJson: String): ToolResult {
        val target = exposed.firstOrNull { it.spec.name == name }
            ?: return ToolResult("No MCP tool called \"$name\" is loaded.", true)
        val arguments = runCatching {
            Json.parseToJsonElement(argumentsJson.ifBlank { "{}" }) as? JsonObject
        }.getOrNull() ?: JsonObject(emptyMap())
        return try {
            target.server.callTool(target.toolName, arguments)
        } catch (error: Exception) {
            ToolResult(
                "MCP tool \"${target.toolName}\" failed: ${error.message?.take(500) ?: "no message"}",
                true,
            )
        }
    }

    override fun close() {
        sessions.forEach { it.close() }
    }
}

actual suspend fun openMcpTools(workspace: String): McpTools? {
    val root = File(workspace).takeIf { it.isDirectory } ?: return null
    val configs = readServers(root)
    if (configs.isEmpty()) return null

    return withContext(Dispatchers.IO) {
        val attempts = coroutineScope {
            configs.map { config ->
                async { config to runCatching { Server.connect(config, root) } }
            }.awaitAll()
        }

        val problems = mutableListOf<String>()
        val servers = mutableListOf<Server>()
        val exposed = mutableListOf<Exposed>()
        val used = mutableSetOf<String>()

        for ((config, attempt) in attempts) {
            attempt.onFailure { error ->
                problems += "${config.id}: ${error.message?.take(160) ?: "could not start"}"
            }
            val server = attempt.getOrNull() ?: continue
            servers += server
            val tools = runCatching { server.tools() }.getOrElse { error ->
                problems += "${config.id}: ${error.message?.take(160) ?: "could not list tools"}"
                emptyList()
            }
            for (tool in tools) {
                if (exposed.size >= MAX_TOOLS) break
                val toolName = (tool["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (toolName.isEmpty()) continue
                val description = (tool["description"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val label = uniqueName(config.id, toolName, used)
                exposed += Exposed(
                    server = server,
                    toolName = toolName,
                    spec = ToolSpec(
                        name = label,
                        description = "MCP · ${config.id}: " +
                            description.take(1200).ifBlank { toolName },
                        parameters = (tool["inputSchema"] as? JsonObject) ?: emptyParameters(),
                    ),
                )
            }
        }

        if (servers.isEmpty() && problems.isEmpty()) {
            return@withContext null
        }
        DesktopMcp(
            sessions = servers,
            exposed = exposed,
            servers = servers.map { it.id },
            problems = problems,
        )
    }
}

private fun uniqueName(server: String, tool: String, used: MutableSet<String>): String {
    fun clean(value: String): String = value.lowercase()
        .map { character ->
            if (character.isLetterOrDigit() || character == '_' || character == '-') {
                character
            } else {
                '_'
            }
        }
        .joinToString("")

    val base = (MCP_TOOL_PREFIX + clean(server) + "__" + clean(tool)).take(64)
    if (used.add(base)) return base
    var index = 2
    while (true) {
        val suffix = "_$index"
        val candidate = base.take((64 - suffix.length).coerceAtLeast(1)) + suffix
        if (used.add(candidate)) return candidate
        index++
    }
}

private fun emptyParameters(): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", buildJsonObject {})
}
