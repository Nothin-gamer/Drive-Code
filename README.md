# Drive Code

Kotlin Multiplatform coding agent for Android and Windows desktop. Chat with an LLM and, on desktop, let it read, write and run things inside a project folder you pick.

Built with Compose Multiplatform, Ktor and kotlinx-serialization. One shared `composeApp` module: `commonMain` holds UI and logic, `androidMain` and `desktopMain` hold the platform bits.

## Providers

Keys are entered in the app under Settings and stored on the device in encrypted form (Android Keystore, Windows DPAPI). Nothing is baked into the repo. The `test connection` button under the model field lists the provider's models, so a wrong key, base URL or model name shows up before you send a prompt.

| Provider | Endpoint | Notes |
| --- | --- | --- |
| OpenAI | any OpenAI-compatible base URL, e.g. `https://api.openai.com/v1` | also works for OpenRouter, Groq, LM Studio, Ollama `/v1` (API key optional on localhost) |
| Gemini | `https://generativelanguage.googleapis.com` | sent as `x-goog-api-key` |
| Anthropic | `https://api.anthropic.com` | native messages API |

Responses stream over SSE. A reply the provider cut at its output limit is continued in the same message, twice at most, instead of stopping mid-sentence. Tool calls are parsed per provider so the agent loop behaves the same on all three. Rate limits and server errors are retried up to three times with backoff, honoring `Retry-After`, and the status line shows the wait.

Anthropic requests mark the system prompt and the newest two turns for prompt caching, so later steps of a long thread read the shared prefix from the cache. Cached and cache-writing tokens are counted as input tokens, so the context panel reports the full window the provider charged for.

Reasoning a provider streams (`reasoning_content` from OpenAI-compatible gateways, `thought` parts from Gemini, thinking blocks from Anthropic) is kept on the message and shown folded under the answer as `reasoning`. It is for reading only and is never sent back to the model.

## Agent tools (desktop only)

Settings → toggle "Agent tools" and pick a workspace folder. Available tools:

- `list_files`, `glob`, `search_files`, regular-expression `code_search`, line-numbered `read_file` and batched `read_files` run automatically.
- `start_command`, `command_output` and `stop_command` cover work that outlives one step: a dev server, a watch build, a test suite that runs for minutes. `run_command` is killed after 180 seconds, while `start_command` returns an id at once and keeps the process alive after the turn ends. `command_output` returns the newest lines (80 by default, 20–300 on request), whether it is still running and its exit code; `stop_command` ends it and returns the last lines it printed. Output is held in a bounded buffer, at most three run at once, and a row above the composer lists what is live with a `stop` action. Leaving the folder or closing the app ends them, so nothing is left running unseen.
- `edit_file`, `write_file`, `run_command` and `start_command` show a preview and wait for your approval in the chat (per call, for the rest of the turn, or for that exact command from then on). "Always allow" remembers the command line character for character, so `npm test` approved once still asks for `npm test -- --watch`; the list holds the last 20 and Settings → Agent tools clears it. The phone's approval card has the same button.
- `find_files` narrows a large project before reading: it walks up to 1200 paths (respecting `.gitignore` and skipping build output), sorts them by how well the names match the query, and asks the model in one short extra request which eight to read. If that request fails or names nothing it returns that name ranking instead, so a broken call still leaves the agent somewhere to look.
- `read_url` opens a link the user points at and returns the page as plain text (title first, scripts and styles dropped, 40 000 characters at most) so the agent can read documentation instead of guessing. Public `http` and `https` addresses only: localhost, `127.x`, `10.x`, `192.168.x`, `172.16–31.x` and `169.254.x` are refused, and each call asks for approval first.
- `web_search` looks up current documentation or release notes: it searches the public web and returns up to eight titles with their links and one-line snippets, after the same approval as `read_url`. A promising link goes to `read_url`. A blocked search reports that and points at `read_url`, so it costs one step.
- `apply_patch` changes several places or several files in one approved patch: `*** Update File:` with `@@` hunks of context, `-` and `+` lines, plus `*** Add File:` and `*** Delete File:`. A hunk that does not match is refused with its number, the file it names is left untouched, and the files it did change show up in the undo row like any other edit.
- `write_todos` sets the plan for the chat. A strip above the composer lists the steps with done, active and pending marks, shows the done count, and keeps the first four visible; the plan is stored with the chat, so it survives a restart and disappears when you clear it or start a new chat.
- `spawn_agent` hands one self-contained question to a helper that reads the project for itself: up to six steps of `list_files`, `glob`, `search_files`, `code_search`, `read_file` and `read_files`, capped at 40 000 characters of tool output per step, then one short answer that names the paths it used. It cannot edit, run commands or open links, so it never asks for approval and its reads stay out of the thread; when it times out or reaches no answer the tool says so and the main assistant searches instead.
- `ask_user` pauses the turn and shows a question card with up to four tappable options and a one-line answer field. The answer returns as the tool result; skipping tells the agent to continue with a stated assumption. The card also reaches the phone, so a turn waiting on a choice can be unblocked from there.
- Commands typed at the start of a composer line run on the device instead of being sent: `/help`, `/new`, `/compact`, `/restore`, `/undo`, `/regenerate`, `/stop`, `/plan` and `/rename name`. They cost no provider request; `/help` shows the list as a tappable card above the composer. While a turn is running only `/stop` and `/help` work.
- `/plan` turns on read-only mode: `edit_file`, `write_file`, `apply_patch` and `run_command` are left out of the request, the system prompt asks for a proposal instead, and a call that still arrives is refused without touching anything. A strip above the composer shows the mode and turns it off; the phone shows the same strip and can toggle it. It resets when the app restarts.
- The turn loop guards itself: the same call with the same arguments is refused after it runs twice with nothing changed in between (a successful edit, write, patch or command clears the record for later reads), and the last allowed step is sent without tools so the turn ends with an answer instead of stopping mid-action. When the same call fails twice with the same error instead of merely repeating, the second failure comes back with a line telling the agent to change approach, and the next attempt at it is refused with the error quoted, so a broken path, missing tool or bad argument costs two steps rather than the whole turn.
- Reads made back to back in the same step run side by side: `list_files`, `glob`, `search_files`, `code_search`, `read_file` and `read_files` go four at a time and their results are appended in the order the calls were made, so a step with several searches costs the slowest one instead of their sum. A read is only paired with the reads next to it, never across an edit or a command that could change what it would find.
- Paths are jailed to the workspace folder, skipped folders and binary files are ignored, and commands time out after 180s with capped output.
- `list_files` and `search_files` also skip what the project's `.gitignore` lists, so build output and vendored code stay out of the request.

The loop stops after `maxSteps` (default 12, configurable 1–30 in Settings) tool turns. Android builds the chat only and shows "desktop only" where the tools would be.

## Project instructions

Settings → Project instructions (on by default) reads `AGENTS.md` from the root of the selected folder and appends it to the system prompt, so the rules live in the repo instead of in the settings field. The file is re-read at the start of every turn, so edits apply without restarting, and the context panel shows the file name and its line count. Files over 12 000 characters are cut before they are sent.

## Project skills

A project can keep short procedures in `.drivecode/skills/`, one Markdown file per procedure (`release.md`, `android-signing.md`, …). The first non-heading line of each file becomes its one-line description, up to 20 files are listed, and only the list reaches the prompt: the agent opens a skill with `read_file` when the task matches it. The skills folder is re-read at the start of every turn, so editing a procedure applies immediately, and the context panel names what was found.

The same toggle as project instructions turns the skills list on and off, and nothing outside that folder is read.

## MCP tool servers

Settings → Agent tools → **MCP servers** (off by default) reads `.drivecode/mcp.json` from the project root and starts the servers it lists over stdio, using the usual shape:

```json
{
  "mcpServers": {
    "docs": { "command": "npx", "args": ["-y", "some-mcp-server"] },
    "db": { "command": "node", "args": ["server.js"], "env": { "DB_URL": "..." } }
  }
}
```

- Up to four servers and 48 tools are loaded. Each tool reaches the model as `mcp__<server>__<tool>`, keeps the server's own JSON schema, and carries the server name in its description.
- Servers start once per folder and stay attached while it is open; leaving the folder, turning the toggle off or closing the app ends them. A server that fails to start costs only its own tools and the turn begins with a one-line `MCP:` note naming it.
- Every MCP call needs approval and shows its JSON arguments in the card; plan mode leaves these tools out of the request and refuses them if they still arrive. Only read what the config names — nothing else in the folder is started.
- Android has no process access, so the toggle and the config apply to the desktop app only.

The same panel shows a project profile built from the folder: the build tooling found at its root (Gradle, Node, Cargo, Python, CMake, git and so on), how many files it holds and the top source languages. One line of it goes into the prompt, so the agent knows the stack before its first tool call. It is rebuilt when you change folders.

## Undo a turn

After a turn that wrote or edited files, a row above the composer lists what changed with added and removed line counts, and `undo` puts every file back, deleting the ones the turn created. Tapping a file opens its review: the original and current text compared line by line, removed lines in red and added lines in teal.

Undo walks back through the session: each finished turn is kept with its original file contents, up to eight turns, and the row above the composer offers another undo while older ones remain. The originals live in memory, so undo stays available until you switch chat or close the app.

## Context

Long threads do not grow without a limit. The app estimates each request at about four characters per token, always keeps the current turn, shortens the oldest tool output first and only then leaves the oldest turns out. A turn that is left out is replaced by a short digest naming what was asked and which tools ran, so the thread keeps its shape without carrying the text. The window defaults to 1,000,000 tokens and can be set to another size in Settings.

The top bar shows a live context meter. Tap it for the window use and the point where the thread is compacted, a Compact button that keeps older messages in the chat but leaves them out of the next requests (Restore puts them back), cumulative input, cached input, output and reasoning output reported by the provider, and the compaction history. Compacting never deletes messages.

## Composer

- **Queue a follow-up.** Typing while the agent is working does not get dropped: enter (or the new `queue` action) holds the message, and a row above the composer shows it with `send now` and a discard action. A turn that finishes on its own sends it automatically; after you press `stop` it waits, so nothing you typed disappears.
- **Edit a prompt.** Every user message has an `edit` action under it. Opening one loads its text and images back into the composer; sending replaces that prompt and everything after it, then answers the edited version.
- **Images.** Use the `image` action next to send: the photo picker on Android (screenshots included) or a file chooser on desktop. On desktop you can also paste with Ctrl+V/Cmd+V or drop image files on the window. Attachments show as chips above the input and with the message, and are sent to the provider as vision input. Up to two images per message, scaled to 1600 px and capped near 1 MB each.
- **Open chats.** Picking chats from the sidebar keeps them in a tab strip under the top bar, newest last and at most six; the `×` on a tab closes it without deleting the chat.
- **Switch models.** The model chip under the composer opens the provider's model list, with the provider's presets shown while it loads. Picking one applies at once and leaves the key, endpoint and folder untouched; `all settings` goes to the full editor.

## Phone control (Android drives the PC)

No coding on the phone. Turn on Settings → Phone control on the desktop app and it hosts a small control server on the local network. On the phone, tap `pc` in the top bar, type the address the desktop shows (`192.168.x.x:8790`) and the six digit pair code. The phone then shows that machine's chat: prompts, edited prompts and screenshots go to the desktop agent, the transcript mirrors the PC, and edits, writes and commands are approved from the phone.

- The PC hosts, the phone connects. Nothing is relayed through a cloud service, so both devices must be on the same network.
- The server listens on port 8790 by default (changeable in Settings) and refuses the socket upgrade unless the pair code matches. "new code" rotates it.
- Allow the app through Windows Firewall on your private network the first time it asks.
- Keep the address and code filled in on the phone and it reconnects when the app opens.
- The phone transcript follows new output only while it is scrolled to the end. Scroll up to keep your place, and a `↓ latest` chip jumps back to the newest message.

## Requirements

- JDK 17
- Android SDK with platform 34 and build-tools 34.0.0 for the Android target
- Gradle wrapper is included, no local Gradle needed

`local.properties` must point at your SDK (`sdk.dir=...`). It is gitignored.

## Build and run

Windows desktop, from a development run:

```
gradlew.bat :composeApp:run
```

Windows installer:

```
gradlew.bat :composeApp:packageMsi
```

Output lands in `composeApp/build/compose/binaries/main/msi/`. `packageExe` produces an EXE instead. On Linux or macOS use `./gradlew` with the same tasks.

Android debug APK:

```
gradlew.bat :composeApp:assembleDebug
```

Then install it:

```
adb install -r composeApp/build/outputs/apk/debug/composeApp-debug.apk
```

Release builds need your own signing config added to `composeApp/build.gradle.kts`.

## Storage

- Android: SharedPreferences.
- Desktop: JSON files in `%APPDATA%/DriveCode` on Windows, `~/.drivecode` elsewhere. One file per conversation plus `settings.json`.
- API keys are not in `settings.json`; they live in the platform secret store (`secrets.properties` behind DPAPI on Windows, AES-GCM through Android Keystore on Android) and are kept out of Android backups.

No database, no cloud sync. Deleting those folders resets the app.

## Updates

- Settings → App updates shows the version this build carries and a `check` action. The build stamps it from `-PdriveCodeVersion=1.2.0` (default `1.0.0`), so an installer only reports the number it was built with.
- The check reads the repository's newest release from GitHub and compares the dotted numbers, ignoring a leading `v` and any pre-release suffix. It says whether this build is current or names the newer release, and that release page opens in the browser.
- The repository is private, so the request needs a read-only token pasted in the same section. The token goes to the platform secret store, never `settings.json`. Without a token the check reports that the feed is unavailable instead of claiming this build is current.

## Layout

```
composeApp/src/commonMain/kotlin/com/drivecode/app/
  model/      conversation, message, settings types
  provider/   HTTP/SSE layer, OpenAI, Anthropic, Gemini adapters
  chat/       ChatController: streaming, agent loop, approvals, project instructions
  tools/      tool specs, expect runner, desktop runner and ignore rules
  storage/    Store interface and file store
  remote/     control protocol, desktop host, phone client
  ui/         App, ChatPane, RemotePane, RemoteConnect, Markdown, Settings, Theme
  platform/   expect declarations, secret store
composeApp/src/commonMain/composeResources/values/strings.xml  UI copy
composeApp/src/androidMain/  MainActivity, Platform actuals, chat-only tool stub
composeApp/src/desktopMain/  Main.kt, Platform actuals, DesktopToolRunner
```

## Status

Both targets compile: `:composeApp:compileKotlinDesktop` and `:composeApp:assembleDebug` pass. The UI has not been run or visually checked (the build environment has no display), so layout and streaming behaviour on real devices are unverified.
