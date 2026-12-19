# Implementation status (honest)

Build/test status: **NOT compiled, NOT run.** The authoring environment had no Gradle, no Android SDK and no network.
Unit tests exist (`app/src/test`) but have not been executed. Everything below is "written, unverified" until you build.
A static brace/paren balance check of every Kotlin file passed; that is NOT a compile check.

## Added in this revision (also NOT compiled here; no Kotlin compiler available)
- Phone control: `device/ShivamControlService.kt` (AccessibilityService), `device/PhoneControl.kt` (gatekeeper), `device/PhonePolicy.kt` (pure rules + session), tools `phone_start`, `screen_read`, `phone_tap`, `phone_type`, `phone_scroll`, `phone_press`; Device-tab section; manifest service + `res/xml/accessibility_config.xml`; Agent limits raised to 30 iterations / 60 calls only while phone control is ON; old screen dumps pruned from the running context; new tests `PhonePolicyTest`.
- Owner/licensing: `LICENSE` (Naresh), `THIRD_PARTY_LICENSES.md` / `NOTICE` / in-app *About & licenses* (Joyride MIT notice kept).
- Claude works through Anthropic's OpenAI-compatible endpoint (see README); no native client was added.
- NOT done yet: optional offline model download; screenshot/vision input for phone control; certificate pinning.
- Joyride's WebRTC/ChatGPT/OpenAI-Skydive parts are intentionally NOT used.

## Implemented (source present)
**AI / chat**
- OpenAI-style `/chat/completions` client: SSE streaming, tool-call accumulation, retries (429/5xx/network, Retry-After), cancellation, clear errors; HTTPS only; key in Android Keystore
- Chat UI: syntax-highlighted code blocks (copy / save to project), tool activity, sources, ONLINE label + connection dot, stop, retry, regenerate, edit last message
- Attachments: files, images, ZIP archives (extracted into `attachments/` with traversal/size limits); images sent only if "vision" is enabled in Settings
- Agent loop (8 iterations / 20 calls (30 / 60 with phone control ON) / repeat + repeated-error detection) with validated tools: list_files, read_file, search_project, search_memory, save_memory (approval), propose_edit (diff + approval + snapshot), dependency_map, web_search, fetch_page, run_command, launch_app
- Conversation summaries (older messages folded into an editable stored summary when over the context budget) and "Summarize project" (reviewed before saving)

**Memory & workspace**
- Room storage; keyword retrieval always; hybrid keyword + semantic ranking after "Build semantic index" (provider `/embeddings`); falls back to keyword if embeddings are unavailable
- Import folder / ZIP / files; editor with syntax highlighting, undo/redo, save, revert; keyword search; snapshots with restore and a snapshot-vs-current **diff viewer**; dependency map (Kotlin/Java/Python/JS/TS); ZIP export; per-project memory switch; memory add/edit/delete/export

**Web research** (OFF by default): Brave Search API or SearXNG (JSON); ranking prefers official docs/repos; URL dedupe; page fetch with SSRF protection (public hosts, https, port 443, redirect limit), robots.txt, size limit, passage extraction, retrieval time, history, open in browser; page text treated as untrusted

**Voice**: push-to-talk speech input (Android SpeechRecognizer), spoken replies (TextToSpeech, code skipped), visible mic indicator, cancel, permission handling, language/rate/offline-preference settings, on-device availability indicator

**Minecraft Studio**: RP/BP/add-on creation (fresh UUIDs; versions are user inputs), templates (entity, item, block, recipe, loot table, function, spawn rule; format_version from the pack's min_engine_version), manifest/JSON/UUID/script-entry validation, script-import-vs-dependency check, cross-pack dependency check, `.mcpack`/`.mcaddon` export (blocked on errors)

**Device tools** (all OFF by default): master + Termux + project-code + install + delete switches; command catalogue (ls, cat, head, tail, wc, grep, git read-only, pwd, echo, find, diff, which, pkg list/search/show, mkdir, touch, cp, mv, unzip, rm\*, pkg/pip install\*, python3\*, node\*, gradle\*, gradlew\* — \* = needs its own switch); approvals showing exact command; Termux RunCommand dispatch with result capture + timeout; allowlisted app launcher; protected apps; audit log; Stop button; Termux notes injected into the AI's prompt

**Other**: launcher icon, tests (command policy, secrets, retrieval/diff/chunking, Minecraft validation/templates/export, undo, vectors, HTML/robots/ranking/SSRF, dependency map), docs, Termux build script, GitHub Actions workflow

## Not implemented / known gaps
- Offline/local models (your choice: online-only)
- SQLite FTS (keyword retrieval is an in-memory scan: fine for thousands of chunks, slow for huge projects)
- WorkManager background indexing (indexing runs at import/save; semantic build runs while the Memory tab is open)
- DataStore (SharedPreferences used) · Gradle wrapper JAR (cannot be generated offline; use `gradle`)
- Voice: no voice (speaker) picker, only language + rate; offline recognition depends on the device's speech service
- Chat attachments of images are not kept on "regenerate"
- Minecraft: templates are starters (schemas vary by game version); no client-entity/geometry/animation/particle wizards; shader support is documentation-only (Bedrock shader support depends on version/platform; Java GLSL shaders don't apply)
- Termux can't read Shivam's private workspace: run commands in a Termux-side folder; move files by ZIP export/import
- Web: no per-site rate limits beyond 1 search/second; DNS-rebinding between check and fetch is not fully excluded
- No instrumented/UI tests; no certificate pinning; Room DB not encrypted at rest

## Likely first-build issues
Kotlin/Compose compile errors (this is a large unverified code base), KSP/AGP version mismatches, deprecation warnings (Icons, Divider), missing aapt2 on arm64 Termux.
