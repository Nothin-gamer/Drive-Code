package com.drivecode.app.tools

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Runs a small stand-in MCP server over stdio so the handshake, the tool list and
 * a tool call are exercised against a real process, not a stub.
 */
class McpTest {

    @Test
    fun startsServerListsToolsAndCallsOne() = runBlocking {
        val python = pythonCommand() ?: return@runBlocking
        val root = Files.createTempDirectory("mcp-test").toFile()
        val script = File(root, "fake_mcp.py").apply { writeText(FAKE_SERVER) }
        val configDir = File(root, ".drivecode").apply { mkdirs() }
        File(configDir, "mcp.json").writeText(
            """
            {
              "mcpServers": {
                "demo": {
                  "command": "$python",
                  "args": ["${script.absolutePath.replace("\\", "\\\\")}"]
                }
              }
            }
            """.trimIndent(),
        )

        val tools = assertNotNull(openMcpTools(root.absolutePath), "server should load")
        try {
            assertEquals(emptyList(), tools.problems)
            assertEquals(1, tools.specs.size)
            val spec = tools.specs.first()
            assertEquals("mcp__demo__echo", spec.name)
            assertTrue(spec.description.startsWith("MCP · demo:"))

            val reply = tools.call(spec.name, """{"text":"hello from mcp"}""")
            assertEquals("hello from mcp", reply.output.trim())
            assertTrue(!reply.isError)
        } finally {
            tools.close()
        }
    }

    @Test
    fun reportsAServerThatCannotStart() = runBlocking {
        val root = Files.createTempDirectory("mcp-bad").toFile()
        val configDir = File(root, ".drivecode").apply { mkdirs() }
        File(configDir, "mcp.json").writeText(
            """{"mcpServers":{"missing":{"command":"definitely-not-a-real-command-xyz"}}}""",
        )

        val tools = assertNotNull(openMcpTools(root.absolutePath), "a broken server is still reported")
        try {
            assertTrue(tools.specs.isEmpty())
            assertEquals(1, tools.problems.size)
            assertTrue(tools.problems.first().startsWith("missing:"))
        } finally {
            tools.close()
        }
    }

    private fun pythonCommand(): String? {
        val candidates = listOf("python", "python3")
        return candidates.firstOrNull { name ->
            runCatching {
                ProcessBuilder(name, "--version").redirectErrorStream(true).start()
                    .also { it.waitFor() }
                    .exitValue() == 0
            }.getOrDefault(false)
        }
    }

    private companion object {
        const val FAKE_SERVER = """
import json
import sys

def reply(mid, result):
    sys.stdout.write(json.dumps({"jsonrpc": "2.0", "id": mid, "result": result}) + "\n")
    sys.stdout.flush()

for line in sys.stdin:
    line = line.strip()
    if not line:
        continue
    message = json.loads(line)
    method = message.get("method")
    mid = message.get("id")
    if method == "initialize":
        reply(mid, {
            "protocolVersion": "2024-11-05",
            "capabilities": {"tools": {}},
            "serverInfo": {"name": "fake", "version": "1"},
        })
    elif method == "notifications/initialized":
        continue
    elif method == "tools/list":
        reply(mid, {
            "tools": [{
                "name": "echo",
                "description": "Echo text back",
                "inputSchema": {
                    "type": "object",
                    "properties": {"text": {"type": "string"}},
                    "required": ["text"],
                },
            }],
        })
    elif method == "tools/call":
        arguments = message.get("params", {}).get("arguments", {})
        reply(mid, {"content": [{"type": "text", "text": str(arguments.get("text", ""))}]})
    elif mid is not None:
        sys.stdout.write(json.dumps({
            "jsonrpc": "2.0",
            "id": mid,
            "error": {"code": -32601, "message": "unknown method"},
        }) + "\n")
        sys.stdout.flush()
"""
    }
}
